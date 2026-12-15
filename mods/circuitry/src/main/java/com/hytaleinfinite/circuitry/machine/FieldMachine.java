package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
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
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Only the controller owns the field, drive and inventory. The cursor is relative to its front. */
public final class FieldMachine implements BlockConfigSync.Configurable<FieldMachine>, EnergyStorage, ItemPorts, FluidPorts {
    public static final String ID = "CircuitryFieldMachine";
    public enum Kind { BREAKER, PLACER, CUTTER, FERTILIZER }
    public enum Status { IDLE, NO_ENERGY, NEED_ITEM, NEED_WATER, FULL, PAUSED, FRAME, WORKING }
    public static final int DOSE = 250;
    static final String BOOST = "Tool_Fertilizer";

    public static final BuilderCodec<FieldMachine> CODEC = BuilderCodec.builder(FieldMachine.class, FieldMachine::new)
        .documentation("A powered field machine and its plot.")
        .append(new KeyedCodec<>("Kind", Codec.STRING), (m, v) -> m.configure(Kind.valueOf(v)), m -> m.kind.name())
        .documentation("The mechanism fitted at the front.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (m, v) -> m.energy = v, FieldMachine::getAmount)
        .documentation("Stored charge.").add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.input), FieldMachine::input)
        .documentation("Material or fertilizer.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output), FieldMachine::output)
        .documentation("Collected drops.").add()
        .append(new KeyedCodec<>("Water", Codec.INTEGER), (m, v) -> m.water.set("Water", v), m -> m.water.amount())
        .documentation("Water in millibuckets.").add()
        .append(new KeyedCodec<>("Size", Codec.INTEGER), (m, v) -> m.size = v, FieldMachine::size)
        .documentation("The width and depth of the unmarked plot.").add()
        .append(new KeyedCodec<>("Framed", Codec.BOOLEAN), (m, v) -> m.framed = v, FieldMachine::framed)
        .documentation("Require a complete border of Area Markers before doing any work.").add()
        .append(new KeyedCodec<>("Crops", Codec.BOOLEAN), (m, v) -> m.crops = v, FieldMachine::crops)
        .documentation("Restrict the breaker to ripe crops.").add()
        .append(new KeyedCodec<>("Cursor", Codec.INTEGER), (m, v) -> m.cursor = v, m -> m.cursor)
        .documentation("Next square in the plot traversal.").add()
        .append(new KeyedCodec<>("Target", Codec.STRING), (m, v) -> m.target = v, m -> m.target)
        .documentation("Expected job at that square.").add()
        .append(new KeyedCodec<>("Progress", Codec.DOUBLE), (m, v) -> m.progress = v, m -> m.progress)
        .documentation("Fraction of a stroke. Resources are taken on contact.").add()
        .afterDecode(FieldMachine::validate)
        .build();

    private Kind kind = Kind.BREAKER;
    private long energy;
    private int size = 1;
    private boolean framed;
    private boolean crops = true;
    private final SimpleItemContainer input = new SimpleItemContainer((short) 1);
    private SimpleItemContainer output = new SimpleItemContainer((short) 4);
    private final FluidStore water = new FluidStore(4_000);
    private final EnergyRate incoming = new EnergyRate();
    private final EnergyRate used = new EnergyRate();
    private long ticks;
    private long received;
    private boolean edited;

    int cursor;
    String target = "";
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
    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer output() { return output; }
    public int inputSlots() { return kind == Kind.FERTILIZER || kind == Kind.PLACER ? 1 : 0; }
    public int outputSlots() { return kind == Kind.CUTTER ? 6 : kind == Kind.BREAKER ? 4 : 0; }
    public FluidPort inlet() { return inlet; }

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
            case PLACER -> FieldWork.material(stack) != null;
            case FERTILIZER -> BOOST.equals(stack.getItemId()) && stack.getDurability() >= 1;
            default -> false;
        };
    }

    @Override @Nullable
    public ItemPort port(@Nullable Direction side) {
        if (inputSlots() > 0) {
            return side == null || side == Direction.UP ? new ContainerPort(List.of(input), List.of()) : null;
        }
        return side == null || side == Direction.DOWN ? new ContainerPort(List.of(), List.of(output)) : null;
    }

    private final FluidPort inlet = new FluidPort() {
        @Override @Nonnull public String fluid() { return water.fluid(); }
        @Override public int amount() { return water.amount(); }
        @Override public int capacity() { return water.capacity(); }
        @Override public boolean canExtract() { return false; }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) { return 0; }
        @Override public boolean canInsert() { return kind == Kind.FERTILIZER; }
        @Override public int insert(@Nonnull String id, int amount, boolean simulate) {
            return canInsert() && "Water".equals(id) ? water.insert(id, amount, simulate) : 0;
        }
    };

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return kind == Kind.FERTILIZER && (side == null || side.dy == 0) ? inlet : null;
    }

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return kind == Kind.CUTTER ? 50_000 : 500_000; }
    public long inputLimit() { return kind == Kind.CUTTER ? 4_000 : 50_000; }
    public void setEnergy(long amount) { energy = Math.clamp(amount, 0, getCapacity()); }
    @Override public long extract(long amount, boolean simulate) { return 0; }
    @Override public boolean canExtract() { return false; }

    @Override
    public long insert(long amount, boolean simulate) {
        long add = Math.max(0, Math.min(amount, Math.min(getCapacity() - energy, inputLimit() - received)));
        if (add > 0 && !simulate) {
            received += add;
            energy += add;
            incoming.add(ticks, add);
        }
        return add;
    }

    boolean beginTick() {
        ticks++;
        received = 0;
        boolean changed = edited;
        edited = false;
        return changed;
    }

    void pay(int cost) {
        energy -= cost;
        used.add(ticks, cost);
        if (kind == Kind.FERTILIZER) {
            water.extract("Water", DOSE, false);
        }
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
        setEnergy(energy);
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
        copy.energy = energy;
        copy.size = size;
        copy.framed = framed;
        copy.crops = crops;
        copy.cursor = cursor;
        copy.target = target;
        copy.progress = progress;
        copy.status = status;
        copy.water.set("Water", water.amount());
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
        return copy;
    }
}
