package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** The controller holds the charge, paid work and output for its entire assembly. */
public final class MiningMachine implements BlockConfigSync.Configurable<MiningMachine>, EnergyStorage, ItemPorts {
    public static final String ID = "CircuitryMiningMachine";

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
        .documentation("Extracts ore or fine dust from a mineral deposit.")
        .append(new KeyedCodec<>("Kind", Codec.STRING), (m, v) -> m.configure(Kind.valueOf(v)), m -> m.kind.name())
        .documentation("The extraction mechanism.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), MiningMachine::setEnergy, MiningMachine::getAmount)
        .documentation("Buffered energy.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output), MiningMachine::output)
        .documentation("Collected resources.").add()
        .append(new KeyedCodec<>("Cursor", Codec.INTEGER), (m, v) -> m.cursor = v, m -> m.cursor)
        .documentation("Where to resume searching after a successful extraction.").add()
        .append(new KeyedCodec<>("Position", Codec.LONG), (m, v) -> m.position = v, m -> m.position)
        .documentation("Selected deposit.").add()
        .append(new KeyedCodec<>("Metal", Codec.STRING), (m, v) -> m.metal = v, m -> m.metal)
        .documentation("Mineral found at that position.").add()
        .append(new KeyedCodec<>("Quarry", Codec.BOOLEAN), (m, v) -> m.quarry = v, MiningMachine::quarry)
        .documentation("Whether the laser is following a marked perimeter.").add()
        .append(new KeyedCodec<>("Steps", Codec.INTEGER), (m, v) -> m.steps = v, m -> m.steps)
        .documentation("Work already paid for at this deposit.").add()
        .append(new KeyedCodec<>("Plot", QuarryPlan.CODEC), (m, v) -> m.plan = v, m -> m.plan)
        .documentation("Laser ownership, perimeter and depth selection.").add()
        .afterDecode(MiningMachine::validate)
        .build();

    private Kind kind = Kind.DRILL;
    private long energy;
    private SimpleItemContainer output = new SimpleItemContainer((short) Kind.DRILL.slots);
    private final EnergyRate incoming = new EnergyRate();
    private final EnergyRate used = new EnergyRate();
    private long ticks;
    private int received;
    private int steps;
    private String metal = "";
    private long position;
    private boolean quarry;
    QuarryPlan plan = new QuarryPlan();
    int cursor;
    int fraction;
    int retry;
    Status status = Status.IDLE;
    boolean covered;

    public Kind kind() { return kind; }
    public Status status() { return status; }
    public boolean working() { return status == Status.WORKING; }
    public float inPerTick() { return incoming.perTick(ticks); }
    public float usedPerTick() { return used.perTick(ticks); }
    public float progressShare() { return steps / (float) kind.steps; }
    public int cost() { return kind.steps * kind.charge; }
    int nextCharge() { return cutting() ? cost() : kind.charge; }
    public int outputSlots() { return kind.slots; }
    public SimpleItemContainer output() { return output; }
    public String target() { return metal.isEmpty() ? "None" : metal; }
    public boolean quarry() { return quarry; }
    public boolean covered() { return status == Status.NO_NODE && covered; }
    public boolean locked() { return plan.locked(); }
    public boolean cutting() { return plan.cutting; }
    public boolean permits(UUID player) { return plan.permits(player); }
    public int width() { return plan.width; }
    public int length() { return plan.length; }
    public int depth() { return plan.depth; }
    public String filter() { return plan.filter; }
    public long inputLimit() { return kind.limit; }
    long position() { return position; }

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return 20_000; }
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

    /** Sampling pays by step. Excavation reserves its full price until the owner's cut succeeds. */
    boolean advance(MiningTargets.Site site) {
        return advance(site, () -> false);
    }

    boolean advance(MiningTargets.Site site, BooleanSupplier cut) {
        if (energy < nextCharge()) {
            status = Status.NO_ENERGY;
            return false;
        }
        if (!matches(site.pos(), site.metal(), site.quarry())) {
            steps = 0;
        }
        if (steps + 1 == kind.steps) {
            if (cutting() && !cut.getAsBoolean()) {
                status = Status.PROTECTED;
                return false;
            }
            var added = output.addItemStack(new ItemStack(site.product()), false, false, true);
            if (!added.succeeded() || !ItemStack.isEmpty(added.getRemainder())) {
                status = Status.FULL;
                return false;
            }
        }
        metal = site.metal();
        position = site.pos();
        quarry = site.quarry();
        cursor = site.index();
        status = Status.WORKING;
        if (!cutting() || steps + 1 == kind.steps) {
            int spent = nextCharge();
            energy -= spent;
            used.add(ticks, spent);
        }
        if (++steps == kind.steps) {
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
        if (kind != Kind.LASER) {
            plan = new QuarryPlan();
        }
        cursor = Math.max(0, cursor);
        if (metal.isEmpty()) {
            clearTarget(quarry && kind == Kind.LASER);
        } else if (!(cutting() ? QuarryGround.cover(metal) : Deposits.METALS.contains(metal))
                || steps < 0 || steps >= kind.steps || quarry && kind != Kind.LASER) {
            clearTarget(false);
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
        copy.status = status;
        copy.covered = covered;
        copy.plan = plan.copy();
        if (cutting()) copy.restartSurvey();
        Containers.copy(output, copy.output);
        return copy;
    }
}
