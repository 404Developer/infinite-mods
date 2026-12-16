package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The controller holds the charge, paid work and output for its entire assembly. */
public final class MiningMachine implements BlockConfigSync.Configurable<MiningMachine>, EnergyStorage, ItemPorts {
    public static final String ID = "CircuitryMiningMachine";
    private static final int CAPACITY = 20_000;
    private static final int BASE_COST = 1024;

    public enum Kind {
        DRILL(20, 1024, 20_000, 1), LASER(8, 128, 1024, 3);

        final int steps, charge, limit, slots;

        Kind(int steps, int charge, int limit, int slots) {
            this.steps = steps;
            this.charge = charge;
            this.limit = limit;
            this.slots = slots;
        }
    }

    public enum Status { IDLE, NO_NODE, NO_ENERGY, FULL, PAUSED, WORKING, UNLOADED, BLOCKED,
        SCANNING, BORDER_CHANGED, PROTECTED, OWNER_AWAY, COMPLETE }

    public static final BuilderCodec<MiningMachine> CODEC = BuilderCodec.builder(MiningMachine.class, MiningMachine::new)
        .documentation("Drills a deposit or mines physical blocks with an authorized laser.")
        .append(new KeyedCodec<>("Kind", Codec.STRING), (m, v) -> m.configure(Kind.valueOf(v)), m -> m.kind.name())
        .documentation("The extraction mechanism.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), MiningMachine::setEnergy, MiningMachine::getAmount)
        .documentation("Buffered energy.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output), MiningMachine::output)
        .documentation("Collected resources.").add()
        .append(new KeyedCodec<>("VoidProducts", Codec.STRING_ARRAY), MiningMachine::readVoidProducts,
            m -> m.voidProducts.toArray(String[]::new))
        .documentation("Exact drop IDs to discard on extraction. Empty by default.").add()
        .append(new KeyedCodec<>("Cursor", Codec.INTEGER), (m, v) -> m.cursor = v, m -> m.cursor)
        .documentation("Where to resume searching after a successful extraction.").add()
        .append(new KeyedCodec<>("Position", Codec.LONG), (m, v) -> m.position = v, m -> m.position)
        .documentation("Selected work position.").add()
        .append(new KeyedCodec<>("Metal", Codec.STRING), (m, v) -> m.metal = v, m -> m.metal)
        .documentation("Deposit metal or laser target block ID.").add()
        .append(new KeyedCodec<>("Quarry", Codec.BOOLEAN), (m, v) -> m.quarry = v, MiningMachine::quarry)
        .documentation("Whether the laser is following a marked perimeter.").add()
        .append(new KeyedCodec<>("Steps", Codec.INTEGER), (m, v) -> m.steps = v, m -> m.steps)
        .documentation("Completed steps. Only drill progress is restored on load.").add()
        .append(new KeyedCodec<>("Plot", QuarryPlan.CODEC), (m, v) -> m.plan = v, m -> m.plan)
        .documentation("Laser ownership, perimeter and depth selection.").add()
        .afterDecode(MiningMachine::validate)
        .build();

    public static final int VOID_SLOTS = 9;
    private List<String> voidProducts = List.of();
    private Kind kind = Kind.DRILL;
    private long energy;
    private SimpleItemContainer output = new SimpleItemContainer((short) Kind.DRILL.slots);
    private final EnergyRate incoming = new EnergyRate();
    private final EnergyRate used = new EnergyRate();
    private long ticks;
    private int received;
    private int steps;
    private int laserPrice = BASE_COST;
    private String metal = "";
    private long position;
    private boolean quarry;
    QuarryPlan plan = new QuarryPlan();
    int cursor;
    int fraction;
    int retry;
    Status status = Status.IDLE;
    private String product = "";

    private void readVoidProducts(String[] ids) {
        var selection = new ArrayList<String>(VOID_SLOTS);
        for (String id : ids) {
            if (id != null && !id.isBlank() && !selection.contains(id)) selection.add(id);
            if (selection.size() == VOID_SLOTS) break;
        }
        voidProducts = List.copyOf(selection);
    }

    /** Stable snapshot for a menu. Editing one controller never changes another. */
    public List<String> voidList() { return voidProducts; }

    public boolean voids(String product) {
        return kind == Kind.LASER && product != null && voidProducts.contains(product);
    }

    public boolean toggleVoid(String product) {
        if (kind != Kind.LASER || product == null || product.isBlank()) return false;
        var next = new ArrayList<>(voidProducts);
        if (!next.remove(product)) {
            if (next.size() == VOID_SLOTS) return false;
            next.add(product);
        }
        voidProducts = List.copyOf(next);
        retry = 0;
        return true;
    }

    public void clearVoid() { voidProducts = List.of(); }

    // Apply the same rule before committing the block break and when delivering its drop.
    boolean canCollect(String product) {
        return voids(product) || output.canAddItemStack(new ItemStack(product), false, true);
    }

    boolean collect(String product) {
        if (voids(product)) return true;
        var added = output.addItemStack(new ItemStack(product), false, false, true);
        return added.succeeded() && ItemStack.isEmpty(added.getRemainder());
    }

    public Kind kind() { return kind; }
    public Status status() { return status; }
    public boolean working() { return status == Status.WORKING; }
    public float inPerTick() { return incoming.perTick(ticks); }
    public float usedPerTick() { return used.perTick(ticks); }
    /** The source rock sets the price, even if its drop is on the void list. */
    public static int laserCost(String sourceBlockId) {
        if (sourceBlockId == null || sourceBlockId.isBlank()) return BASE_COST;
        var store = BlockType.getAssetStore();
        if (store == null) return BASE_COST;
        return laserCost(BlockBreaking.hardness(store.getAssetMap().getAsset(sourceBlockId)));
    }

    static int laserCost(float hardness) {
        if (!Float.isFinite(hardness) || hardness < 0) return BASE_COST;
        return Math.clamp((int) (BASE_COST * Math.sqrt(hardness)), 1, CAPACITY);
    }

    private int workSteps() { return kind == Kind.LASER ? Math.ceilDiv(laserPrice, kind.charge) : kind.steps; }
    public float progressShare() { return steps / (float) workSteps(); }
    public int cost() { return kind == Kind.LASER ? laserPrice : kind.steps * kind.charge; }
    int nextCharge() { return kind == Kind.LASER ? cost() : kind.charge; }
    public int outputSlots() { return kind.slots; }
    public SimpleItemContainer output() { return output; }
    public String target() { return metal.isEmpty() ? "None" : metal; }
    public String product() { return product.isEmpty() ? "None" : product; }
    public boolean quarry() { return quarry; }
    public boolean locked() { return plan.locked(); }
    public boolean running() { return kind == Kind.LASER && plan.run != null; }
    public boolean cutting() { return running(); }
    public boolean permits(UUID player) { return plan.permits(player); }
    public int width() { return plan.width; }
    public int length() { return plan.length; }
    public int depth() { return plan.depth; }
    public long inputLimit() { return kind.limit; }
    long position() { return position; }

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return CAPACITY; }
    public void setEnergy(long amount) { energy = Math.clamp(amount, 0, getCapacity()); }
    @Override public boolean canExtract() { return false; }
    @Override public long extract(long amount, boolean simulate) { return 0; }

    @Override
    public long insert(long amount, boolean simulate) {
        long accepted = Math.max(0, Math.min(amount, Math.min(getCapacity() - energy, inputLimit() - received)));
        if (accepted > 0 && !simulate) {
            energy += accepted;
            received += (int) accepted;
            incoming.add(ticks, accepted);
        }
        return accepted;
    }

    @Override @Nullable
    public ItemPort port(@Nullable Direction side) {
        return side == null || side == Direction.DOWN ? new ContainerPort(List.of(), List.of(output)) : null;
    }

    List<ItemStack> contents() { return Containers.stacks(output); }

    void beginTick() {
        received = 0;
        ticks++;
    }

    // A loaded laser can tick before its adjacent lever has published its first level.
    // Allow two signal samples before starting a paid step in a newly loaded section.
    boolean awaitingSignals(int rate) {
        return kind == Kind.LASER && ticks <= Math.ceilDiv(rate * 2, 20);
    }

    boolean clearTarget(boolean area) {
        boolean changed = !metal.isEmpty() || quarry != area || steps != 0;
        steps = 0;
        position = 0;
        metal = "";
        product = "";
        laserPrice = BASE_COST;
        quarry = area;
        return changed;
    }

    boolean matches(long pos, String material, boolean area) {
        return position == pos && metal.equals(material) && quarry == area;
    }

    boolean paid() { return steps > 0; }

    void restartSurvey() {
        clearTarget(locked());
        plan.resetSearch();
        cursor = 0;
        retry = 0;
        fraction = 0;
        status = Status.IDLE;
    }

    void stop(Status reason) {
        plan.run = null;
        restartSurvey();
        status = reason;
    }

    /** Reprice a replacement before testing the reserve. Never carry steps from a different face. */
    boolean ready(MiningTargets.Site site) {
        if (kind == Kind.LASER && !running()) return false;
        if (!matches(site.pos(), site.metal(), site.quarry())) {
            steps = 0;
            if (kind == Kind.LASER) laserPrice = laserCost(site.metal());
            metal = site.metal();
            product = site.product();
            position = site.pos();
            quarry = site.quarry();
        }
        cursor = site.index();
        if (energy < nextCharge()) {
            status = Status.NO_ENERGY;
            return false;
        }
        return true;
    }

    /** The drill pays per step. A laser pays for a successful physical extraction, including voided drops. */
    boolean advance(MiningTargets.Site site, BooleanSupplier cut, Runnable spill) {
        boolean laser = kind == Kind.LASER;
        if (!ready(site)) return false;
        boolean complete = steps + 1 == workSteps();
        if (complete) {
            if (!canCollect(site.product())) {
                status = Status.FULL;
                return false;
            }
            if (laser && !cut.getAsBoolean()) {
                status = Status.PROTECTED;
                return false;
            }
            if (!collect(site.product())) {
                if (!laser) {
                    status = Status.FULL;
                    return false;
                }
                // If another handler filled the tray during removal, the block is already gone.
                spill.run();
            }
        }
        status = Status.WORKING;
        if (!laser || complete) {
            int spent = nextCharge();
            energy -= spent;
            used.add(ticks, spent);
        }
        if (++steps == workSteps()) {
            steps = 0;
            cursor = (cursor + 1) % site.count();
        }
        return true;
    }

    private void configure(Kind value) {
        kind = value;
        if (kind.slots != output.getCapacity()) {
            var resized = new SimpleItemContainer((short) kind.slots);
            Containers.copy(output, resized);
            output = resized;
        }
    }

    private void validate() {
        setEnergy(energy);
        if (kind == Kind.LASER) {
            // Old saves can contain partly paid sampling work. It cannot authorize a block break.
            if (!running()) restartSurvey();
            return;
        }
        clearVoid();
        plan = new QuarryPlan();
        cursor = Math.max(0, cursor);
        if (!Deposits.METALS.contains(metal) || steps < 0 || steps >= kind.steps || quarry) {
            clearTarget(false);
        } else {
            product = "Ore_" + metal;
        }
    }

    @Override
    public void copySettingsFrom(@Nonnull MiningMachine template) {
        if (kind != template.kind) {
            configure(template.kind);
            plan = new QuarryPlan();
            cursor = 0;
            clearTarget(false);
        }
        validate();
    }

    @Override
    public MiningMachine clone() {
        var copy = new MiningMachine();
        copy.configure(kind);
        copy.energy = energy;
        copy.cursor = cursor;
        copy.position = position;
        copy.metal = metal;
        copy.quarry = quarry;
        copy.steps = steps;
        copy.laserPrice = laserPrice;
        copy.status = status;
        copy.product = product;
        copy.plan = plan.copy();
        copy.voidProducts = voidProducts;
        if (running()) copy.restartSurvey();
        Containers.copy(output, copy.output);
        return copy;
    }
}
