package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyRate;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import com.hytaleinfinite.circuitry.transport.ItemFaces;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Research makes a chip. Calibration binds one chip to the player who requested the operation. */
public final class Lab implements BlockConfigSync.Configurable<Lab>, EnergyStorage, ItemPorts.Station, ItemFaces.Controller {
    public static final String ID = "CircuitryLab";
    public enum Status { IDLE, WORKING, PAUSED, NO_ENERGY, FULL, MISSING }

    public static final BuilderCodec<Lab> CODEC = BuilderCodec.builder(Lab.class, Lab::new)
        .documentation("A research or calibration bench.")
        .append(new KeyedCodec<>("Research", Codec.BOOLEAN), Lab::configure, Lab::research)
        .documentation("Research uses the three material slots. Calibration uses one chip slot.").add()
        .append(new KeyedCodec<>("AllFacesBy", Codec.UUID_STRING),
            (m, v) -> m.faces = new ItemFaces(v), m -> m.faces.operator()).add()
        .append(new KeyedCodec<>("Arcane", Codec.BOOLEAN), (m, v) -> m.arcane = v, Lab::arcane).add()
        .append(new KeyedCodec<>("Discoveries", Codec.STRING_ARRAY), (m, v) -> AugmentProfile.read(m.library, v),
            m -> AugmentProfile.write(m.library)).add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), Lab::setEnergy, Lab::getAmount)
        .documentation("Energy held by the station, including reservations.").add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.input), Lab::input)
        .documentation("The materials supplied by players and pipes.").add()
        .append(new KeyedCodec<>("Stock", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.stock), Lab::stock)
        .documentation("Shared materials for permanent research and fitting, separate from chip jobs.").add()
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
        .append(new KeyedCodec<>("StepRemainder", Codec.DOUBLE), (m, v) -> m.fraction = PowerClock.remainder(v), m -> m.fraction)
        .documentation("Fraction of one calibration step carried into the next server tick.").add()
        .afterDecode(Lab::validate)
        .build();

    private static final Set<String> MATERIALS = materials(false);
    private static final Set<String> ARCANE_MATERIALS = materials(true);

    private static Set<String> materials(boolean arcane) {
        var accepted = new HashSet<String>();
        for (var design : Implant.values()) {
            if (arcane && design.discipline != Implant.Discipline.ARCANE) continue;
            for (var part : design.research) accepted.addAll(StudyMaterials.options(design, part));
            if (!arcane) for (var part : design.fitting) accepted.addAll(StudyMaterials.options(design, part));
        }
        return Set.copyOf(accepted);
    }

    private final EnergyRate incoming = new EnergyRate();
    private final EnergyRate used = new EnergyRate();
    private SimpleItemContainer input;
    private final SimpleItemContainer stock = new SimpleItemContainer((short) 5);
    private final SimpleItemContainer output = new SimpleItemContainer((short) 1);
    private ItemFaces faces = new ItemFaces(null);
    private boolean research;
    private boolean arcane;
    private final EnumSet<Implant> library = EnumSet.noneOf(Implant.class);
    private Augment job;
    @Nullable private UUID wearer;
    private Status status = Status.IDLE;
    private long energy;
    private long reserved;
    private long received;
    private long ticks;
    private double fraction;

    public Lab() {
        configure(false);
        for (short i = 0; i < stock.getCapacity(); i++) {
            stock.setSlotFilter(FilterActionType.ADD, i, (action, box, slot, stack) -> acceptsStock(stack));
        }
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
        if (job == null || !research && wearer == null) {
            clear(Status.IDLE);
        } else {
            reserved = Math.clamp(reserved, 0, Math.min(energy, cost() - 1));
        }
    }

    public boolean research() { return research; }
    public boolean arcane() { return arcane; }
    public boolean knows(Implant design) { return library.contains(design); }
    void learn(Implant design) { library.add(design); }
    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer stock() { return stock; }
    public boolean supportsStock() { return !research || arcane; }
    public boolean acceptsStock(@Nullable ItemStack stack) {
        return supportsStock() && !ItemStack.isEmpty(stack)
            && (arcane ? ARCANE_MATERIALS.contains(stack.getItemId())
                : MATERIALS.contains(stack.getItemId()) || StudyMaterials.plant(stack.getItemId()))
            && StudyMaterials.plain(stack);
    }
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
    @Override public long getCapacity() { return research && !arcane ? 250_000 : 500_000_000; }
    public long inputLimit() { return research && !arcane ? 2_500 : 50_000_000; }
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

    @Override public ItemFaces itemFaces() { return faces; }
    @Override public boolean changeFaces(ItemFaces shown, UUID user) {
        if (shown != faces || user == null) return false;
        faces = faces.next(user);
        return true;
    }
    @Override public boolean installed(World world, int x, int y, int z) {
        return Augmentations.at(world, x, y, z) == this;
    }

    @Override
    public ItemPort port(@Nullable Direction side) {
        boolean lateral = side != null && side.dy == 0;
        if (supportsStock() && lateral && !faces.all()) return faces.bind(this, new StockPort(true));
        List<ItemContainer> supply = !supportsStock() ? List.of(input) : lateral ? List.of(stock, input) : List.of(input, stock);
        var trays = new ContainerPort(faces.all() || side != Direction.DOWN ? supply : List.of(),
            faces.all() || side == null || side == Direction.DOWN ? List.of(output) : List.of());
        if (!faces.all() || side == null) return faces.bind(this, trays);
        // Pull finished chips first. Only a targeted request may recover idle materials.
        var idle = new ContainerPort(List.of(), supply);
        return faces.bind(this, new ItemPort() {
            private boolean recover() { return !busy() && status != Status.PAUSED; }
            @Override public int insert(@Nonnull ItemStack stack, boolean simulate) { return trays.insert(stack, simulate); }
            @Override public boolean canInsertAll(@Nonnull List<ItemStack> stacks) { return trays.canInsertAll(stacks); }
            @Override @Nonnull public ItemPort outputsOnly() { return trays; }
            @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                var taken = trays.extract(max, filter, simulate);
                if (!ItemStack.isEmpty(taken) || !recover()) return taken;
                return idle.extract(max, item -> recover() && filter.test(item) && recover(), simulate);
            }
        });
    }

    @Override public ItemPort handPort(Direction side, @Nullable ItemStack held) {
        return port(side).outputsOnly();
    }

    /** Side feeds reserve overlapping arcane ingredients for research. Top feeds still fill chip trays first. */
    private final class StockPort implements ItemPort {
        private final ContainerPort materials = new ContainerPort(List.of(stock), List.of(stock));
        private final ContainerPort chips = new ContainerPort(List.of(input), List.of());
        private final boolean filtered;

        StockPort(boolean filtered) { this.filtered = filtered; }

        @Override public int insert(@Nonnull ItemStack item, boolean simulate) {
            return (acceptsStock(item) ? materials : chips).insert(item, simulate);
        }

        @Override public boolean canInsertAll(@Nonnull List<ItemStack> items) {
            var parts = new ArrayList<ItemStack>();
            var other = new ArrayList<ItemStack>();
            for (var item : items) (acceptsStock(item) ? parts : other).add(item);
            return !items.isEmpty() && (parts.isEmpty() || materials.canInsertAll(parts))
                && (other.isEmpty() || chips.canInsertAll(other));
        }

        @Override public boolean canExtract() { return filtered && !busy() && status != Status.PAUSED; }

        @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return canExtract() ? materials.extract(max,
                item -> canExtract() && filter.test(item) && canExtract(), simulate) : null;
        }

        @Override @Nonnull public ItemPort outputsOnly() { return filtered ? new StockPort(false) : this; }
    }

    List<ItemStack> contents() {
        var items = new ArrayList<>(Containers.stacks(input));
        items.addAll(Containers.stacks(stock));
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
        return startResearch(design, profile, null);
    }

    boolean startResearch(Augment design, AugmentProfile profile, @Nullable UUID researcher) {
        if (!research || busy() || !profile.canLearn(design) || !supplied(design) || !output.isEmpty()) {
            return false;
        }
        job = design;
        wearer = researcher;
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

    /** Each step reserves 128 E for research or 64 E for fitting. Core quality shortens the cycle. */
    public static double stepsPerTick(int tps, float quality) {
        int hundredths = 100 + Math.round((Math.clamp(quality, 1f, 7f) - 1) * 10);
        return PowerClock.units(hundredths, 1.0 / Math.max(tps, 1)) / 100;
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
        fraction += stepsPerTick(tps, quality);
        boolean changed = false;
        while (true) {
            long step = Math.min(research ? 128 : 64, cost() - reserved);
            if (energy < reserved + step) {
                status = Status.NO_ENERGY;
                fraction = 0;
                break;
            }
            status = Status.WORKING;
            if (PowerClock.whole(fraction) < 1) {
                break;
            }
            fraction = Math.max(0, fraction - 1);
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
            if (target != null) target.learn(job);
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
        arcane = template.arcane;
        configure(template.research);
        validate();
    }

    @Override
    public Lab clone() {
        Lab copy = new Lab();
        copy.arcane = arcane;
        copy.library.addAll(library);
        copy.configure(research);
        copy.faces = new ItemFaces(faces.operator());
        copy.energy = energy;
        copy.job = job;
        copy.wearer = wearer;
        copy.reserved = reserved;
        copy.status = status;
        copy.fraction = fraction;
        Containers.copy(input, copy.input);
        Containers.copy(stock, copy.stock);
        Containers.copy(output, copy.output);
        return copy;
    }
}
