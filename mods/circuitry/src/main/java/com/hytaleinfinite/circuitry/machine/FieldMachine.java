package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.UUID;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Only the controller owns the field, drive and inventory. The cursor is relative to its front. */
public final class FieldMachine implements BlockConfigSync.Configurable<FieldMachine>, EnergyStorage, ItemPorts, FluidPorts {
    public static final String ID = "CircuitryFieldMachine";
    public enum Kind { BREAKER, PLACER, CUTTER, FERTILIZER }
    public enum Status { IDLE, NO_ENERGY, NEED_ITEM, NEED_WATER, FULL, PAUSED, FRAME, WORKING }
    // Twenty 12 mB work steps, charged atomically. Neither a faster head nor a different
    // world tick rate may round a dose down or change the price partway through a stroke.
    public static final int DOSE = 240;
    static final String BOOST = "Tool_Fertilizer";
    private static final List<Integer> DEPTHS = List.of(1, 8, 64, 512);

    public static final BuilderCodec<FieldMachine> CODEC = BuilderCodec.builder(FieldMachine.class, FieldMachine::new)
        .documentation("A powered field machine and its plot.")
        .append(new KeyedCodec<>("Kind", Codec.STRING), (m, v) -> m.configure(Kind.valueOf(v)), m -> m.kind.name())
        .documentation("The mechanism fitted at the front.").add()
        .append(new KeyedCodec<>("Builder", Codec.UUID_STRING), (m, v) -> m.builder = v, m -> m.builder)
        .documentation("Builder for unattended permission checks. Older machines may be unbound.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (m, v) -> m.energy = v, FieldMachine::getAmount)
        .documentation("Stored charge.").add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.input), FieldMachine::input)
        .documentation("Material or fertilizer.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output), FieldMachine::output)
        .documentation("Collected drops.").add()
        .append(new KeyedCodec<>("Water", Codec.INTEGER), (m, v) -> m.water.set("Water", v), m -> m.water.amount())
        .documentation("Water or mineral slurry in millibuckets.").add()
        .append(new KeyedCodec<>("Slurry", Codec.BOOLEAN),
            (m, v) -> { if (v) m.water.set("MineralSlurry", m.water.amount()); }, FieldMachine::slurry).add()
        .append(new KeyedCodec<>("Burst", Codec.DOUBLE), (m, v) -> m.burst.restore(v), m -> m.burst.seconds()).add()
        .append(new KeyedCodec<>("Size", Codec.INTEGER), (m, v) -> m.size = v, FieldMachine::size)
        .documentation("The width and depth of the unmarked plot.").add()
        .append(new KeyedCodec<>("Framed", Codec.BOOLEAN), (m, v) -> m.framed = v, FieldMachine::framed)
        .documentation("Require a complete border of Area Markers before doing any work.").add()
        .append(new KeyedCodec<>("Crops", Codec.BOOLEAN), (m, v) -> m.crops = v, FieldMachine::crops)
        .documentation("Restrict the breaker to ripe crops.").add()
        .append(new KeyedCodec<>("Uproot", Codec.BOOLEAN), (m, v) -> m.uproot = v, m -> m.uproot)
        .documentation("Remove ripe plants using whole-plant drops instead of leaving perennial roots.").add()
        .append(new KeyedCodec<>("ClearLiquids", Codec.BOOLEAN), (m, v) -> m.clearLiquids = v, m -> m.clearLiquids)
        .documentation("Discard liquid in authorized Dig cells. Older machines leave it in the world.").add()
        .append(new KeyedCodec<>("Bridge", Codec.BOOLEAN), (m, v) -> m.bridge = v, FieldMachine::bridge)
        .documentation("Permit self-supporting building blocks over gaps on the Placer.").add()
        .append(new KeyedCodec<>("AllFaces", Codec.BOOLEAN), (m, v) -> m.allFaces = v, FieldMachine::allFaces)
        .documentation("Allow all six sides to access the tray and the fertilizer reservoir.").add()
        .append(new KeyedCodec<>("DigDepth", Codec.INTEGER), (m, v) -> m.digDepth = v, m -> m.digDepth)
        .documentation("Explicit block mining depth. Zero retains the old surface-only terrain filter.").add()
        .append(new KeyedCodec<>("Cursor", Codec.INTEGER), (m, v) -> m.cursor = v, m -> m.cursor)
        .documentation("Next square in the plot traversal.").add()
        .append(new KeyedCodec<>("Target", Codec.STRING), (m, v) -> m.target = v, m -> m.target)
        .documentation("Expected job at that square.").add()
        .append(new KeyedCodec<>("Tree", Codec.STRING), (m, v) -> m.tree = v, m -> m.tree)
        .documentation("Remaining timber of a partly cut crown, checked again before each stroke.").add()
        .append(new KeyedCodec<>("Progress", Codec.DOUBLE), (m, v) -> m.progress = v, m -> m.progress)
        .documentation("Fraction of a stroke. Resources are taken on contact.").add()
        .afterDecode(FieldMachine::validate)
        .build();

    private Kind kind = Kind.BREAKER;
    @Nullable UUID builder;
    private long energy;
    private int reservedCut;
    private int size = 1;
    private boolean framed;
    private boolean crops = true;
    private boolean uproot;
    private boolean clearLiquids;
    private boolean bridge;
    private boolean allFaces;
    private int digDepth;
    private UpgradeRack rack;
    final BurstDrive burst = new BurstDrive();
    private final SimpleItemContainer input = new SimpleItemContainer((short) 1);
    private SimpleItemContainer output = new SimpleItemContainer((short) 4);
    private final FluidStore water = new FluidStore(4_000);
    private final EnergyRate incoming = new EnergyRate();
    private final EnergyRate used = new EnergyRate();
    private long ticks;
    private long received;
    private boolean edited;
    private boolean paidThisTick;

    int cursor;
    String target = "";
    String tree = "";
    double progress;
    Status status = Status.IDLE;
    int wait;
    FieldWork.Job job;
    boolean marker;
    boolean extended;
    WorkArea area;
    int frameWait;

    public FieldMachine() {
        input.setSlotFilter(FilterActionType.ADD, (short) 0, (action, container, slot, stack) -> takes(stack));
    }

    public Kind kind() { return kind; }
    public Status status() { return status; }
    public boolean working() { return status == Status.WORKING; }
    public float progressShare() { return (float) progress; }
    public float inPerTick() { return incoming.perTick(ticks); }
    public float usedPerTick() { return used.perTick(ticks); }
    public int size() { return size; }
    public boolean framed() { return framed; }
    public boolean extended() { return extended; }
    public int plotWidth() { return !framed ? size : area == null ? 0 : area.width(); }
    public int plotDepth() { return !framed ? size : area == null ? 0 : area.depth(); }
    public WorkArea.State frameState() { return area == null ? WorkArea.State.NONE : area.state(); }
    int squares() { return plotWidth() * plotDepth(); }
    public boolean crops() { return crops; }
    public boolean uproot() { return kind == Kind.BREAKER && crops && uproot; }
    public boolean clearLiquids() { return kind == Kind.BREAKER && digDepth() > 0 && clearLiquids; }
    public void toggleUproot() {
        if (kind != Kind.BREAKER || !crops) return;
        uproot = !uproot;
        resetPlot();
    }
    public void toggleLiquids() {
        if (kind != Kind.BREAKER || digDepth() == 0) return;
        clearLiquids = !clearLiquids;
        resetPlot();
    }
    public boolean allFaces() { return allFaces; }
    public void toggleFaces() { allFaces = !allFaces; }
    public boolean bridge() { return kind == Kind.PLACER && bridge; }
    public void toggleBridge() {
        if (kind != Kind.PLACER) return;
        bridge = !bridge;
        resetPlot();
    }
    public int digDepth() {
        return quarry() ? Math.max(digDepth, DEPTHS.get(Math.min(3, rack.quarry()))) : digDepth;
    }
    public boolean quarry() { return kind == Kind.BREAKER && !crops && rack != null && rack.quarry() > 0; }
    boolean specimen() { return kind == Kind.BREAKER && !crops && rack != null && rack.specimen(); }
    int yieldLevel() { return kind == Kind.BREAKER && rack != null ? Math.min(3, rack.yield()) : 0; }
    public int slots() { return rack == null ? 0 : rack.limit(); }
    boolean gated() { return rack != null && rack.paused(); }
    List<UpgradeRack.Socket> sockets() { return rack == null ? List.of() : rack.sockets(); }
    boolean stillFitted(World world, long controller) {
        return kind == Kind.CUTTER || rack != null && rack.stillFitted(world, controller, this);
    }
    boolean pumping(MachineModule module) {
        for (var entry : sockets()) if (entry.module() == module && entry.pump()) return true;
        return false;
    }
    public int usedSlots() { return rack == null ? 0 : rack.used(); }
    public double burstSeconds() { return burst.seconds(); }
    public double speedFactor() { return speedFactor(0); }
    double speedFactor(double seconds) {
        return rack == null ? 1 : rack.speedFactor() * burst.factor(rack.burst(), seconds) * (quarry() ? 8 : 1);
    }
    int cost(int base) {
        return rack == null ? base : Math.max(1, (int) Math.ceil(base * rack.costFactor() / rack.speedFactor() * (quarry() ? 4 : 1)));
    }
    void fit(UpgradeRack upgrades) {
        int before = digDepth();
        boolean wasQuarry = quarry();
        rack = upgrades;
        boolean range = false;
        for (var entry : sockets()) range |= entry.range();
        if (range != extended) frameWait = 0;
        if (job != null && (before != digDepth() || wasQuarry != quarry())) clearJob();
    }
    boolean chargeBurst(double seconds) {
        return rack != null && burst.advance(rack.burst(), working() || paidThisTick, seconds);
    }
    public boolean slurry() { return "MineralSlurry".equals(water.fluid()); }
    public int strength() { return (slurry() ? 2 : 1) * (takes(input.getItemStack((short) 0)) ? 2 : 1); }
    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer output() { return output; }
    public int inputSlots() { return kind == Kind.FERTILIZER || kind == Kind.PLACER ? 1 : 0; }
    public int outputSlots() { return kind == Kind.CUTTER ? 6 : kind == Kind.BREAKER ? 4 : 0; }
    public FluidPort inlet() { return allFaces ? sharedTank : inlet; }
    public FluidPort feedReturn() { return new FeedReturn(water.output(), () -> progress > 0 ? DOSE : 0); }

    public void cycleSize() {
        if (kind != Kind.CUTTER) {
            if (framed || marker) {
                framed = !framed;
                area = null;
                extended = false;
                frameWait = 0;
            } else {
                size = size == 5 ? 1 : size + 2;
            }
            resetPlot();
        }
    }

    public void toggleCrops() {
        if (kind == Kind.BREAKER) {
            crops = !crops;
            digDepth = 0;
            resetPlot();
        }
    }

    /** The broader block filter and every deeper pass require a deliberate choice at the head. */
    public void cycleMode() {
        if (kind != Kind.BREAKER) return;
        // Fitted Quarry modules raise the minimum. Advance from the depth visible on the head.
        int next = DEPTHS.indexOf(digDepth()) + 1;
        if (crops || next >= DEPTHS.size()) {
            toggleCrops();
        } else {
            digDepth = DEPTHS.get(next);
            resetPlot();
        }
    }

    private void resetPlot() {
        clearJob();
        cursor = 0;
        edited = true;
        status = Status.IDLE;
    }

    void clearJob() {
        job = null;
        target = "";
        progress = 0;
        wait = 0;
    }

    public boolean takes(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) {
            return false;
        }
        return switch (kind) {
            case PLACER -> FieldWork.material(null, this, stack) != null;
            case FERTILIZER -> BOOST.equals(stack.getItemId()) && stack.getDurability() >= 1;
            default -> false;
        };
    }

    @Override @Nullable
    public ItemPort port(@Nullable Direction side) {
        boolean supplies = inputSlots() > 0;
        boolean normal = side == null || side == (supplies ? Direction.UP : Direction.DOWN);
        if (!allFaces && !normal) return null;
        var tray = ContainerPort.of(supplies ? input : output);
        // A pipe may still have a reference from before a mode change.
        return new ItemPort() {
            @Override public boolean canInsert() { return supplies && (normal || allFaces); }
            @Override public boolean canExtract() { return allFaces || !supplies && normal; }
            @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
                return canInsert() ? tray.insert(stack, simulate) : 0;
            }
            @Nullable @Override public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                return canExtract() ? tray.extract(max, item -> canExtract() && filter.test(item) && canExtract(), simulate) : null;
            }
        };
    }

    private final FluidPort inlet = new Reservoir(false);
    private final FluidPort sharedTank = new Reservoir(true);

    private final class Reservoir implements FluidPort {
        private final boolean shared;

        Reservoir(boolean shared) { this.shared = shared; }
        @Override @Nonnull public String fluid() { return water.fluid(); }
        @Override public int amount() { return water.amount(); }
        @Override public int capacity() { return water.capacity(); }
        @Override public boolean canExtract() { return shared && canInsert(); }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) {
            return canExtract() ? water.extract(id, amount, simulate) : 0;
        }
        @Override public boolean canInsert() { return kind == Kind.FERTILIZER && shared == allFaces; }
        @Override public int insert(@Nonnull String id, int amount, boolean simulate) {
            return canInsert() && ("Water".equals(id) || "MineralSlurry".equals(id)) ? water.insert(id, amount, simulate) : 0;
        }
    }

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        if (kind != Kind.FERTILIZER || !allFaces && side != null && side.dy != 0) return null;
        return inlet();
    }

    @Override public long getAmount() { return energy - reservedCut; }
    private long fittedCapacity() {
        if (kind == Kind.CUTTER) return 50_000;
        return 500_000L + (rack == null ? 0 : rack.capacityBonus());
    }
    @Override public long getCapacity() { return Math.max(energy, fittedCapacity()); }
    public long inputLimit() {
        return kind == Kind.CUTTER ? 4_000 : 50_000L
            + (rack == null ? 0 : rack.transferBonus());
    }
    public void setEnergy(long amount) {
        energy = reservedCut + Math.clamp(amount, 0, Math.max(0, fittedCapacity() - reservedCut));
    }
    int maxSockets() {
        return switch (kind) { case BREAKER -> 32; case PLACER -> 13; case FERTILIZER -> 5; case CUTTER -> 0; };
    }
    long portableCapacity() { return kind == Kind.CUTTER ? 50_000L : 500_000L + UpgradeRack.maxStorageBonus(maxSockets()); }
    void restoreEnergy(long amount) { energy = Math.max(reservedCut, Math.clamp(amount, 0, portableCapacity())); }
    @Override public long extract(long amount, boolean simulate) { return 0; }
    @Override public boolean canExtract() { return false; }

    @Override
    public long insert(long amount, boolean simulate) {
        long add = Math.max(0, Math.min(amount, Math.min(fittedCapacity() - energy, inputLimit() - received)));
        if (add > 0 && !simulate) {
            received += add;
            energy += add;
            incoming.add(ticks, add);
        }
        return add;
    }

    boolean beginTick() {
        ticks++;
        paidThisTick = false;
        received = 0;
        boolean changed = edited;
        edited = false;
        return changed;
    }

    /** Removal observers can disconnect or recharge this head while the world is changing.
     * Reserve the approved price first. A cutter can stop partway through a batch. */
    int cut(int budget, IntSupplier action) {
        int price = cost(budget);
        if (reservedCut != 0 || energy < price) return 0;
        // Hide the approved energy but keep its storage occupied until the final count.
        // A supply connected to the native drop callback may only fill existing room.
        reservedCut = price;
        int spent;
        try {
            spent = action.getAsInt();
        } finally {
            reservedCut = 0;
        }
        if (spent > 0) {
            // Breaker strokes are indivisible. Only a cutter can stop after some of its
            // logs or leaves, and it prices each directly without a rack or Quarry mode.
            int paid = spent == budget ? price : spent;
            energy -= paid;
            recordCost(paid);
        }
        return spent;
    }

    void pay(FieldWork.Job job) {
        int charge = cost(job.cost());
        energy -= charge;
        recordCost(charge);
        if (kind != Kind.FERTILIZER) return;
        water.extract(job.feed(), DOSE, false);
        // Wear listeners can supply a new bag, dose and charge immediately.
        var boost = job.offered();
        if (job.change().equals("Water") || !takes(boost) || !boost.equals(input.getItemStack((short) 0))) return;
        if (boost.getDurability() < 2) input.removeItemStackFromSlot((short) 0);
        else input.setItemStackForSlot((short) 0, boost.withDurability(boost.getDurability() - 1), false);
    }

    private void recordCost(int cost) {
        paidThisTick = true;
        used.add(ticks, cost);
    }

    List<ItemStack> contents() {
        var stacks = Containers.stacks(input);
        stacks.addAll(Containers.stacks(output));
        return stacks;
    }

    private void configure(Kind fitted) {
        kind = fitted;
        if (outputSlots() > 0 && output.getCapacity() != outputSlots()) {
            var resized = new SimpleItemContainer((short) outputSlots());
            Containers.copy(output, resized);
            output = resized;
        }
    }

    private void validate() {
        restoreEnergy(energy);
        if (kind != Kind.BREAKER || crops || !DEPTHS.contains(digDepth)) digDepth = 0;
        if (kind == Kind.CUTTER || size != 3 && size != 5) {
            size = 1;
        }
        if (kind == Kind.CUTTER) {
            framed = false;
        }
        // A saved marker plot must be found again in the loaded world before interpreting its cursor.
        cursor = Math.floorMod(cursor, framed ? (WorkArea.LIMIT - 2) * (WorkArea.LIMIT - 2) : size * size);
        if (target.isEmpty() || !Double.isFinite(progress) || progress <= 0 || progress > 1) {
            clearJob();
        }
    }

    @Override
    public void copySettingsFrom(@Nonnull FieldMachine template) {
        if (kind != template.kind) {
            configure(template.kind);
            resetPlot();
        }
        validate();
    }

    @Override
    public FieldMachine clone() {
        var copy = new FieldMachine();
        copy.configure(kind);
        copy.builder = builder;
        copy.energy = getAmount();
        copy.size = size;
        copy.framed = framed;
        copy.crops = crops;
        copy.uproot = uproot;
        copy.clearLiquids = clearLiquids;
        copy.bridge = bridge;
        copy.allFaces = allFaces;
        copy.digDepth = digDepth;
        copy.rack = rack;
        copy.burst.restore(burst.seconds());
        copy.cursor = cursor;
        copy.target = target;
        copy.tree = tree;
        copy.progress = progress;
        copy.status = status;
        copy.water.set(water.fluid(), water.amount());
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
        return copy;
    }
}
