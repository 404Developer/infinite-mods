package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Research makes a chip. Calibration binds one chip to the player who requested the operation. */
public final class Lab implements BlockConfigSync.Configurable<Lab>, EnergyStorage, ItemPorts.Station {
    public static final String ID = "CircuitryLab";
    public enum Status { IDLE, WORKING, PAUSED, NO_ENERGY, FULL, MISSING }

    public static final BuilderCodec<Lab> CODEC = BuilderCodec.builder(Lab.class, Lab::new)
        .documentation("A research or calibration bench.")
        .append(new KeyedCodec<>("Research", Codec.BOOLEAN), Lab::configure, Lab::research)
        .documentation("Research uses the three material slots. Calibration uses one chip slot.").add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), Lab::setEnergy, Lab::getAmount)
        .documentation("Energy held by the station, including reservations.").add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.input), Lab::input)
        .documentation("The materials supplied by players and pipes.").add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output), Lab::output)
        .documentation("Finished or removed chips.").add()
        .append(new KeyedCodec<>("Design", Codec.STRING), (m, v) -> m.job = Augment.named(v),
            m -> m.job == null ? "" : m.job.name())
        .documentation("The selected operation, kept independent of open screens.").add()
        .append(new KeyedCodec<>("Wearer", Codec.STRING),
            (m, v) -> m.wearer = v.isEmpty() ? null : UUID.fromString(v),
            m -> m.wearer == null ? "" : m.wearer.toString())
        .documentation("In-world character identifier for an active calibration.").add()
        .append(new KeyedCodec<>("Reserved", Codec.LONG), (m, v) -> m.reserved = v, m -> m.reserved)
        .documentation("Work reserved toward this cycle.").add()
        .afterDecode(Lab::validate)
        .build();

    private final EnergyRate incoming = new EnergyRate();
    private final EnergyRate used = new EnergyRate();
    private SimpleItemContainer input;
    private final SimpleItemContainer output = new SimpleItemContainer((short) 1);
    private boolean research;
    private Augment job;
    @Nullable private UUID wearer;
    private Status status = Status.IDLE;
    private long energy;
    private long reserved;
    private long received;
    private long ticks;
    private int fraction;

    public Lab() {
        configure(false);
    }

    private void configure(boolean value) {
        research = value;
        short slots = (short) (research ? 3 : 1);
        if (input != null && input.getCapacity() == slots) {
            return;
        }
        var next = new SimpleItemContainer(slots);
        if (input != null) {
            Containers.copy(input, next);
        }
        input = next;
        for (short i = 0; i < slots; i++) {
            input.setSlotFilter(FilterActionType.ADD, i, (action, box, slot, stack) -> takes(slot, stack));
        }
    }

    private void validate() {
        setEnergy(energy);
        if (job == null || research != (wearer == null)) {
            clear(Status.IDLE);
        } else {
            reserved = Math.clamp(reserved, 0, Math.min(energy, cost() - 1));
        }
    }

    public boolean research() { return research; }
    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer output() { return output; }
    public boolean working() { return status == Status.WORKING; }
    public boolean busy() { return job != null; }
    public Status status() { return status; }
    public float inPerTick() { return incoming.perTick(ticks); }
    public float usedPerTick() { return used.perTick(ticks); }
    public float progressShare() { return job == null ? 0 : (float) reserved / cost(); }
    @Nullable public Augment job() { return job; }
    public String operation() { return job == null ? "Idle" : (research ? "Research " : "Fit ") + job.title(); }
    public long cost() { return job == null ? 0 : research ? job.cost() : Augmentations.FIT_COST; }
    @Nullable UUID wearer() { return wearer; }

    public boolean takes(int slot, @Nullable ItemStack stack) {
        if (!ItemStack.isEmpty(stack)) {
            for (Augment design : Augment.values()) {
                if (design.takes(research, slot, stack.getItemId())) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() { return 250_000; }
    public long inputLimit() { return 2_500; }
    public void setEnergy(long value) { energy = Math.clamp(value, 0, getCapacity()); }
    @Override public boolean canExtract() { return false; }
    @Override public long extract(long amount, boolean simulate) { return 0; }

    @Override
    public long insert(long amount, boolean simulate) {
        long accepted = Math.max(0, Math.min(amount, Math.min(inputLimit() - received, getCapacity() - energy)));
        if (accepted > 0 && !simulate) {
            energy += accepted;
            received += accepted;
            incoming.add(ticks, accepted);
        }
        return accepted;
    }

    @Override
    public ItemPort port(@Nullable Direction side) {
        return new ContainerPort(side == Direction.DOWN ? List.of() : List.of(input),
            side == null || side == Direction.DOWN ? List.of(output) : List.of());
    }

    List<ItemStack> contents() {
        var items = new ArrayList<>(Containers.stacks(input));
        items.addAll(Containers.stacks(output));
        return items;
    }

    boolean supplied(Augment design) {
        for (short slot = 0; slot < input.getCapacity(); slot++) {
            var stack = input.getItemStack(slot);
            if (ItemStack.isEmpty(stack) || !design.takes(research, slot, stack.getItemId())
                    || stack.getQuantity() < design.quantity(research, slot)) {
                return false;
            }
        }
        return true;
    }

    /** A research request is accepted only with the caller's prerequisites and all three inputs. */
    public boolean startResearch(Augment design, AugmentProfile profile) {
        if (!research || busy() || !profile.canLearn(design) || !supplied(design) || !output.isEmpty()) {
            return false;
        }
        job = design;
        return true;
    }

    void calibrate(Augment design, UUID player) {
        job = design;
        wearer = player;
    }

    boolean eject(Augment design, AugmentProfile profile) {
        if (research || busy() || !profile.fitted(design) || !produce(design)) {
            return false;
        }
        profile.uninstall(design);
        return true;
    }

    void beginTick() {
        received = 0;
        ticks++;
    }

    void pause() {
        status = Status.PAUSED;
    }

    void clear(Status result) {
        job = null;
        wearer = null;
        reserved = 0;
        fraction = 0;
        status = result;
    }

    /** Reserve energy as work progresses. Only a successful delivery consumes the reservation and materials. */
    boolean work(int tps, float quality, @Nullable AugmentProfile target) {
        if (job == null) {
            if (status != Status.MISSING) {
                status = Status.IDLE;
            }
            return false;
        }
        if (!supplied(job) || !research && (target == null || !target.canFit(job))) {
            clear(Status.MISSING);
            return true;
        }
        if (research && !output.isEmpty()) {
            status = Status.FULL;
            return false;
        }
        int period = Math.max(tps, 1) * 100;
        fraction += 20 * (100 + Math.round((Math.clamp(quality, 1f, 7f) - 1) * 10));
        boolean changed = false;
        while (true) {
            long step = Math.min(research ? 128 : 64, cost() - reserved);
            if (energy < reserved + step) {
                status = Status.NO_ENERGY;
                fraction = 0;
                break;
            }
            status = Status.WORKING;
            if (fraction < period) {
                break;
            }
            fraction -= period;
            boolean finish = reserved + step == cost();
            if (finish && !commit(target)) {
                status = Status.FULL;
                fraction = 0;
                break;
            }
            reserved += step;
            used.add(ticks, step);
            changed = true;
            if (finish) {
                energy -= reserved;
                clear(Status.IDLE);
                break;
            }
        }
        return changed;
    }

    private boolean produce(Augment design) {
        return output.isEmpty() && output.setItemStackForSlot((short) 0, new ItemStack(design.item())).succeeded();
    }

    /** No held player or inventory references survive this world-thread transaction. */
    private boolean commit(@Nullable AugmentProfile target) {
        var before = new ItemStack[input.getCapacity()];
        for (short slot = 0; slot < before.length; slot++) {
            before[slot] = input.getItemStack(slot);
            if (!input.removeItemStackFromSlot(slot, before[slot], job.quantity(research, slot)).succeeded()) {
                restore(before);
                return false;
            }
        }
        if (research) {
            if (!produce(job)) {
                restore(before);
                return false;
            }
        } else if (target != null && target.canFit(job)) {
            target.install(job);
        } else {
            restore(before);
            return false;
        }
        return true;
    }

    private void restore(ItemStack[] before) {
        for (short i = 0; i < before.length; i++) {
            if (before[i] != null) {
                input.setItemStackForSlot(i, before[i], false);
            }
        }
    }

    @Override
    public void copySettingsFrom(@Nonnull Lab template) {
        configure(template.research);
        validate();
    }

    @Override
    public Lab clone() {
        Lab copy = new Lab();
        copy.configure(research);
        copy.energy = energy;
        copy.job = job;
        copy.wearer = wearer;
        copy.reserved = reserved;
        copy.status = status;
        copy.fraction = fraction;
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
        return copy;
    }
}
