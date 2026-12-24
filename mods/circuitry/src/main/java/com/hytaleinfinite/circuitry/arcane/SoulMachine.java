package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.transport.ItemFaces;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.IntPredicate;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Soul storage, binding and creature imprinting share inventory rules, ownership and a saved work order. */
public final class SoulMachine implements BlockConfigSync.Configurable<SoulMachine>, EnergyStorage, ItemPorts.Station, ItemFaces.Controller {
    public static final String CRUCIBLE = "Circuitry_Soul_Crucible";
    public static final String INFUSER = "Circuitry_Rune_Infuser";
    public static final String BEACON = "Circuitry_Brood_Beacon";
    public static final String CAGE = "Circuitry_Cage_Frame";
    public static final String BLOOM = "Circuitry_Soul_Bloom";
    public static final String PHASE = "Circuitry_Phase_Crystal";
    public enum Kind { CRUCIBLE, INFUSER, BEACON, BLOOM }
    public enum Mode { BIND, AWAKEN }
    public enum Ranks { ONE, MAX, OVERCHARGE }
    private static final int EMPTY_BEACON_CAPACITY = 100_000;
    public enum State {
        IDLE("Ready"), PAUSED("Signal paused"), WAITING("Insert the required materials"), NO_SOULS("Waiting for souls"),
        GROUP("Charge more crucibles within 15 blocks"),
        NO_ENERGY("Supply 512 E per step"), FULL("Collect the result"), WORK("Working"), DONE("Finished"),
        NO_SPACE("Clear room around the cage"), CAGE("Complete the cage below"), ARMED("Waiting for a creature on top"),
        BOUND("Imprint bound to this beacon"),
        BLOCKED("Creature spawning disabled"), OVER("Unstable! Restore power"), VENT("Excess souls released"),
        MAX("Change the glyph or use a crucible"), NEED_BOOK("Use a full-rank book"),
        UNKNOWN("Enchantment unavailable");
        public final String title;
        State(String title) { this.title = title; }
    }

    public static final BuilderCodec<SoulMachine> CODEC = BuilderCodec.builder(SoulMachine.class, SoulMachine::new)
        .append(new KeyedCodec<>("Kind", Codec.STRING), (m, s) -> m.kind = Kind.valueOf(s), m -> m.kind.name()).add()
        .append(new KeyedCodec<>("Mode", Codec.STRING), (m, s) -> m.mode = Mode.valueOf(s), m -> m.mode.name()).add()
        .append(new KeyedCodec<>("Ranks", Codec.STRING), (m, s) -> m.ranks = switch (s) {
            case "MAX" -> Ranks.MAX;
            case "OVERCHARGE" -> Ranks.OVERCHARGE;
            default -> Ranks.ONE;
        }, m -> m.ranks.name()).add()
        .append(new KeyedCodec<>("Glyph", Codec.STRING), (m, s) -> m.design = Enchantments.canonical(s), m -> m.design).add()
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (m, v) -> m.owner = v, m -> m.owner).add()
        .append(new KeyedCodec<>("AllFacesBy", Codec.UUID_STRING),
            (m, v) -> m.faces = new ItemFaces(v), m -> m.faces.operator()).add()
        .append(new KeyedCodec<>("Pipes", Codec.BOOLEAN), (m, v) -> m.pipes = v, m -> m.pipes).add()
        .append(new KeyedCodec<>("Group", Codec.BOOLEAN), (m, v) -> m.group = v, m -> m.group).add()
        .append(new KeyedCodec<>("Loop", Codec.BOOLEAN), (m, v) -> m.repeat = v, m -> m.repeat).add()
        .append(new KeyedCodec<>("Run", Codec.BOOLEAN), (m, v) -> m.run = v, m -> m.run).add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (m, v) -> m.energy = v, m -> m.energy).add()
        .append(new KeyedCodec<>("Souls", Codec.INTEGER), (m, v) -> m.souls = v, m -> m.souls).add()
        .append(new KeyedCodec<>("Stability", Codec.INTEGER), (m, v) -> m.stability = v, m -> m.stability).add()
        .append(new KeyedCodec<>("Overload", Codec.INTEGER), (m, v) -> m.over = v, m -> m.over).add()
        .append(new KeyedCodec<>("Capturing", Codec.BOOLEAN), (m, v) -> m.capturing = v, m -> m.capturing).add()
        .append(new KeyedCodec<>("Bound", ItemStack.CODEC), (m, v) -> m.bound = v, m -> m.bound).add()
        .append(new KeyedCodec<>("Progress", Codec.INTEGER), (m, v) -> m.progress = v, SoulMachine::savedProgress).add()
        .append(new KeyedCodec<>("Input", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.input), m -> m.input).add()
        .append(new KeyedCodec<>("Output", SimpleItemContainer.CODEC), (m, v) -> Containers.copy(v, m.output), m -> m.output).add()
        .afterDecode(SoulMachine::validate).build();

    private Kind kind = Kind.CRUCIBLE;
    private Mode mode = Mode.BIND;
    private Ranks ranks = Ranks.ONE;
    private String design = Enchantments.id(Glyph.EDGE);
    private ItemFaces faces = new ItemFaces(null);
    private UUID owner;
    private final SimpleItemContainer input = new SimpleItemContainer((short) 2);
    private final SimpleItemContainer output = new SimpleItemContainer((short) 2);
    private boolean pipes, repeat, run;
    private boolean group;
    // The most recent live count is feedback only. Never resume a saved authorization.
    int available = -1;
    private long revision;
    long revision() { return revision; }
    private long energy, received;
    private int souls, stability = 50, over, progress;
    private ItemStack workingOn, workingWith;
    private boolean capturing;
    private ItemStack bound;
    private ItemStack sampledStack;
    private MobContainer.Imprint imprint;
    private State state = State.IDLE;
    boolean paused, assembled;
    int clock, flash;

    public SoulMachine() {
        for (short slot = 0; slot < 2; slot++) {
            input.setSlotFilter(FilterActionType.ADD, slot, (op, items, i, stack) -> accepts(i, stack));
        }
    }

    private void validate() {
        if (faces.all() && (kind == Kind.BLOOM || !owner(faces.operator()))) faces = new ItemFaces(null);
        setEnergy(energy);
        stability = Math.clamp(stability, 50, 500_050);
        over = Math.clamp(over, 0, 60);
        souls = Math.clamp(souls, 0, kind == Kind.CRUCIBLE ? 500_050 : kind == Kind.BEACON ? EMPTY_BEACON_CAPACITY : 0);
        if (kind != Kind.CRUCIBLE) mode = Mode.BIND;
        if (owner == null || kind != Kind.CRUCIBLE || mode != Mode.BIND) ranks = Ranks.ONE;
        if (owner == null) pipes = repeat = run = false;
        if (owner == null || kind != Kind.INFUSER) group = false;
        if (kind != Kind.BEACON) bound = null;
        if (kind != Kind.BEACON || owner == null || run || bound != null || !ItemStack.isEmpty(input.getItemStack((short) 0))) {
            capturing = false;
        }
        // Decode without invoking provider callbacks. A temporarily unavailable design must not
        // erase the energy and souls already paid for an unfinished infusion.
        progress = switch (kind) {
            case BLOOM -> Math.clamp(progress, 0, 7);
            case BEACON -> 0;
            case INFUSER -> run ? Math.clamp(progress, 0, Enchantments.MAX_INFUSION_STEPS) : 0;
            case CRUCIBLE -> run ? Math.clamp(progress, 0, 20) : 0;
        };
        workingOn = input.getItemStack((short) 0);
        workingWith = input.getItemStack((short) 1);
    }

    public Kind kind() { return kind; }
    public Mode mode() { return mode; }
    public Ranks ranks() { return ranks; }
    /** The original selector, when it points to a built-in design. */
    @Nullable public Glyph glyph() {
        for (var glyph : Glyph.values()) if (Enchantments.id(glyph).equals(design)) return glyph;
        return null;
    }
    @Nullable public Enchantments.Design enchantment() {
        if (kind == Kind.BEACON || kind == Kind.BLOOM) return null;
        var book = input.getItemStack((short) (kind == Kind.CRUCIBLE ? 1 : 0));
        var stored = Enchantments.stored(book);
        return Enchantments.find(stored == null ? design : stored.id());
    }
    public State state() { return state; }
    public boolean running() { return run; }
    public boolean repeat() { return repeat; }
    public boolean pipes() { return pipes; }
    public boolean grouped() { return group; }

    String sources() {
        if (!group) return "Nearest · 15";
        var order = binding();
        if (order == null) return "Group · 15";
        int needed = minimum(order);
        return run && available >= 0 ? "Group " + available + "/" + needed : "Need " + needed;
    }

    private int minimum(Enchantments.Binding order) {
        return group ? order.design().weight() + order.rank() : 1;
    }

    public int souls() { return souls; }
    public int progress() { return progress; }
    /** A player can swap the order between two work steps just before the chunk unloads. */
    private int savedProgress() {
        if (progress == 0 || kind == Kind.BLOOM) return progress;
        return java.util.Objects.equals(input.getItemStack((short) 0), workingOn)
            && java.util.Objects.equals(input.getItemStack((short) 1), workingWith) ? progress : 0;
    }
    public boolean owned() { return owner != null; }
    public boolean owner(UUID id) { return id != null && id.equals(owner); }
    @Nullable UUID ownerId() { return owner; }
    public int overloadTicks() { return over; }
    public SimpleItemContainer input() { return input; }
    public SimpleItemContainer output() { return output; }
    public boolean working() { return !paused && (flash > 0 || state == State.WORK || state == State.OVER); }

    public boolean claim(UUID id) {
        if (owner == null && kind != Kind.BLOOM) owner = id;
        return owner(id);
    }

    public boolean accepts(int slot, @Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || slot < 0 || slot > 1) return false;
        return switch (kind) {
            case CRUCIBLE -> {
                boolean material = ArcaneMachine.CRYSTAL.equals(stack.getItemId()) || PHASE.equals(stack.getItemId())
                    || BLOOM.equals(stack.getItemId()) || Enchantments.book(stack);
                yield slot == 0 ? Enchantments.single(stack) && (!material || !Enchantments.book(stack)
                    && mode == Mode.BIND && Enchantments.stored(input.getItemStack((short) 1)) != null)
                    : material && (!Enchantments.book(stack) || Enchantments.stored(stack) != null);
            }
            case INFUSER -> slot == 0 && Enchantments.infusable(stack);
            case BEACON -> slot == 0 ? !capturing && bound == null && MobContainer.sample(stack) != null
                : BLOOM.equals(stack.getItemId());
            case BLOOM -> false;
        };
    }

    @Nullable public MobContainer.Imprint sample() {
        if (kind != Kind.BEACON) return null;
        var stack = bound != null ? bound : input.getItemStack((short) 0);
        // Avoid decoding a model and alarm store for every cost, page refresh and spawn attempt.
        // Recheck role eligibility after a registry reload even when the stack hasn't changed.
        if (stack == sampledStack && imprint != null) return MobContainer.allowed(imprint.role()) ? imprint : null;
        sampledStack = stack;
        imprint = MobContainer.sample(stack);
        return imprint;
    }

    public boolean capturing() { return capturing; }
    public boolean bound() { return bound != null; }

    /** A directly captured sample has no physical container to remove, return to a pipe or drop. */
    void bind(ItemStack sample) {
        bound = sample;
        capturing = false;
        state = State.BOUND;
        flash = 8;
    }

    public int cost() {
        if (kind == Kind.BLOOM) return 0;
        if (kind == Kind.BEACON) {
            var sample = sample();
            return sample == null ? 0 : sample.price();
        }
        if (mode == Mode.AWAKEN) return 50;
        var binding = binding();
        return binding == null ? 0 : binding.souls();
    }

    @Nullable private Enchantments.Binding binding() {
        var reagent = input.getItemStack((short) 1);
        if (ranks != Ranks.ONE && !Enchantments.book(reagent)) return null;
        var order = Enchantments.plan(enchantment(), input.getItemStack((short) 0), reagent, kind == Kind.CRUCIBLE);
        return order != null && ranks == Ranks.MAX && order.rank() > order.design().normal() ? null : order;
    }

    public int steps() {
        return switch (kind) {
            case BLOOM -> 7;
            case BEACON, INFUSER -> Math.max(1, cost());
            case CRUCIBLE -> 20;
        };
    }

    public int capacity() {
        if (kind == Kind.CRUCIBLE) return stability;
        if (kind != Kind.BEACON) return 0;
        return bound == null && ItemStack.isEmpty(input.getItemStack((short) 0)) ? EMPTY_BEACON_CAPACITY : cost();
    }

    @Override public long getAmount() { return energy; }
    @Override public long getCapacity() {
        return kind == Kind.CRUCIBLE ? 10_000_000 : kind == Kind.INFUSER ? 50_000 : 0;
    }
    public void setEnergy(long value) { energy = Math.clamp(value, 0, getCapacity()); }
    @Override public boolean canExtract() { return false; }
    @Override public boolean canInsert() { return getCapacity() > 0; }
    @Override public long extract(long amount, boolean simulate) { return 0; }
    @Override public long insert(long amount, boolean simulate) {
        long limit = kind == Kind.INFUSER ? 1000 : getCapacity();
        long accepted = Math.max(0, Math.min(Math.min(amount, getCapacity() - energy), limit - received));
        if (!simulate && accepted > 0) {
            received += accepted;
            energy += accepted;
        }
        return accepted;
    }

    public boolean choose(UUID user, int delta, Mode action) {
        if (!owner(user) || run || kind == Kind.BEACON || action == Mode.AWAKEN && kind != Kind.CRUCIBLE) return false;
        if (delta != 0) {
            var book = input.getItemStack((short) (kind == Kind.CRUCIBLE ? 1 : 0));
            if (Enchantments.stored(book) != null) return false;
            var selected = Enchantments.browse(design, delta, input.getItemStack((short) 0));
            if (selected == null) return false;
            design = selected.id();
        }
        mode = action;
        ranks = Ranks.ONE;
        progress = 0;
        state = State.IDLE;
        revision++;
        return true;
    }

    public boolean command(UUID user, String action) {
        if (!owner(user)) return false;
        switch (action) {
            case "Pipes" -> {
                pipes = !pipes;
                if (faces.all()) faces = new ItemFaces(faces.operator());
            }
            case "Group", "Nearest" -> {
                if (run || kind != Kind.INFUSER) return false;
                group = action.equals("Group");
                available = -1;
                state = State.IDLE;
            }
            case "Repeat" -> repeat = !repeat;
            case "Max", "Overcharge" -> {
                if (run || mode != Mode.BIND || kind != Kind.CRUCIBLE) return false;
                var book = Enchantments.stored(input.getItemStack((short) 1));
                var glyph = book == null ? null : Enchantments.find(book.id());
                if (glyph == null || book.rank() != glyph.normal()) return false;
                var goal = action.equals("Max") ? Ranks.MAX : Ranks.OVERCHARGE;
                ranks = ranks == goal ? Ranks.ONE : goal;
                state = State.IDLE;
            }
            case "Capture" -> {
                if (kind != Kind.BEACON || run || bound != null || !ItemStack.isEmpty(input.getItemStack((short) 0))) return false;
                capturing = !capturing;
                state = capturing ? State.ARMED : State.IDLE;
            }
            case "Forget" -> {
                if (kind != Kind.BEACON || run || bound == null) return false;
                bound = null;
                state = State.IDLE;
            }
            case "Start" -> {
                if (capturing) return false;
                available = -1;
                run = true;
            }
            case "Stop" -> {
                run = false;
                capturing = false;
                progress = 0;
                state = State.IDLE;
            }
            default -> { return false; }
        }
        revision++;
        return true;
    }

    boolean receptive() {
        // Stop always disarms a beacon. A signal holds spawning, but passing souls can still be banked.
        return souls < capacity() && (kind == Kind.CRUCIBLE && !paused || kind == Kind.BEACON && run);
    }

    boolean collect() {
        if (!receptive()) return false;
        souls++;
        flash = 6;
        return true;
    }

    boolean supply() {
        if (paused || kind != Kind.CRUCIBLE || souls <= 0) return false;
        souls--;
        flash = 6;
        return true;
    }

    boolean canLendTo(SoulMachine machine) {
        return kind == Kind.CRUCIBLE && souls > 0 && !paused && (pipes || owner(machine.owner));
    }

    boolean begin(boolean signal) {
        paused = signal;
        received = 0;
        if (flash > 0) flash--;
        if (kind == Kind.BLOOM) return false;
        int before = stability;
        long spending = energy;
        int warning = over;
        if (kind == Kind.CRUCIBLE) {
            int desired = 50 + (int) (energy / 20);
            energy = 0;
            stability += Integer.compare(desired, stability);
            over = souls > stability ? over + 1 : 0;
            if (over > 60) return true;
        }
        if (over > 0) state = State.OVER;
        else if (paused) state = State.PAUSED;
        else if (capturing) state = State.ARMED;
        else if (state == State.OVER || state == State.PAUSED) state = State.IDLE;
        if (!paused && (kind != Kind.BEACON || assembled && sample() != null) && receptive()) {
            var bloom = input.getItemStack((short) 1);
            if (!ItemStack.isEmpty(bloom) && BLOOM.equals(bloom.getItemId())
                    && input.removeItemStackFromSlot((short) 1, 1).succeeded()) {
                collect();
                return true;
            }
        }
        return before != stability || spending != energy || warning != over;
    }

    /** If protection denies the explosion, discharge once and leave the owner's inventory in place. */
    void vent() {
        souls = 50;
        over = 0;
        state = State.VENT;
        flash = 14;
    }

    boolean advance(IntPredicate draw) {
        if (!run || paused || over > 0 || kind == Kind.BLOOM || kind == Kind.BEACON) return false;
        var stack = input.getItemStack((short) 0);
        var reagent = input.getItemStack((short) 1);
        if (!output.isEmpty()) return waitFor(State.FULL);
        if (progress > 0 && (!java.util.Objects.equals(stack, workingOn)
                || !java.util.Objects.equals(reagent, workingWith))) progress = 0;
        workingOn = stack;
        workingWith = reagent;
        if (ItemStack.isEmpty(stack)) return waitFor(State.WAITING);
        boolean awaken = mode == Mode.AWAKEN;
        var order = awaken ? null : binding();
        if (!awaken && order == null) {
            var selected = enchantment();
            if (selected == null) return waitFor(State.UNKNOWN);
            if (ranks == Ranks.MAX && selected.level(stack) >= selected.normal()) return waitFor(State.MAX);
            if (ranks != Ranks.ONE) return waitFor(State.NEED_BOOK);
            return waitFor(Enchantments.book(reagent) ? State.NEED_BOOK : State.MAX);
        }
        int cost = awaken ? 50 : order.souls();
        if (kind == Kind.CRUCIBLE) {
            if (ItemStack.isEmpty(reagent)) return waitFor(State.WAITING);
            boolean ready = awaken ? PHASE.equals(reagent.getItemId()) && MobContainer.empty(stack)
                : ArcaneMachine.CRYSTAL.equals(reagent.getItemId()) || Enchantments.book(reagent);
            if (!ready) return waitFor(State.WAITING);
            if (souls < cost) return waitFor(State.NO_SOULS);
        } else if (progress < cost) {
            if (energy < 512) return waitFor(State.NO_ENERGY);
            if (!draw.test(minimum(order))) return run && !paused ? waitFor(group ? State.GROUP : State.NO_SOULS) : false;
            energy -= 512;
        }
        state = State.WORK;
        int total = kind == Kind.CRUCIBLE ? 20 : cost;
        if (progress < total) progress++;
        if (progress < total) return true;
        var result = awaken ? new ItemStack(MobContainer.INTELLIGENCE) : order.finish(stack);
        if (result == null) return waitFor(State.UNKNOWN);
        // Rebind the same physical item. The material stays in its own slot through every normal rank.
        if (!awaken && ranks != Ranks.ONE && !order.spendReagent()
                && (order.rank() < order.design().normal() || ranks == Ranks.OVERCHARGE)) {
            if (!stack.equals(input.getItemStack((short) 0)) || !reagent.equals(input.getItemStack((short) 1))
                    || !input.setItemStackForSlot((short) 0, result, false).succeeded()) return waitFor(State.WAITING);
            souls -= cost;
            progress = 0;
            return true;
        }
        if (!stack.equals(input.getItemStack((short) 0))
                || !java.util.Objects.equals(reagent, input.getItemStack((short) 1))
                || !input.removeItemStackFromSlot((short) 0, stack, 1).succeeded()) {
            return waitFor(State.WAITING);
        }
        boolean spend = awaken || order.spendReagent();
        boolean paid = !spend || input.removeItemStackFromSlot((short) 1, reagent, 1).succeeded();
        if (!paid || !output.setItemStackForSlot((short) 0, result, false).succeeded()) {
            input.setItemStackForSlot((short) 0, stack, false);
            if (paid && spend) input.setItemStackForSlot((short) 1, reagent, false);
            return waitFor(State.FULL);
        }
        if (kind == Kind.CRUCIBLE) souls -= cost;
        complete();
        return true;
    }

    private boolean waitFor(State next) {
        state = next;
        return false;
    }

    private void complete() {
        progress = 0;
        workingOn = null;
        workingWith = null;
        run = repeat;
        flash = 8;
        state = State.DONE;
    }

    void spawning(State outcome, int price) {
        if (outcome == State.DONE) {
            // A spawn observer may have removed or exchanged the imprint after the child appeared.
            souls = Math.max(0, souls - price);
            complete();
        } else state = outcome;
    }

    boolean grow() {
        if (kind != Kind.BLOOM || progress >= 7) return false;
        progress++;
        return true;
    }

    boolean pick() {
        if (kind != Kind.BLOOM || progress != 7) return false;
        progress = 0;
        return true;
    }

    @Override public ItemFaces itemFaces() { return faces; }
    @Override public boolean changeFaces(ItemFaces shown, UUID user) {
        if (shown != faces || user == null || kind == Kind.BLOOM || !owner(user)) return false;
        faces = faces.next(user);
        return true;
    }
    @Override public boolean installed(World world, int x, int y, int z) {
        return SoulMachines.at(world, x, y, z) == this;
    }

    @Override @Nullable public ItemPort handPort(Direction side, @Nullable ItemStack held) { return null; }

    @Override @Nullable public ItemPort port(@Nullable Direction side) {
        if (kind == Kind.BLOOM) return null;
        return faces.bind(this, port(side, side != null && (faces.all() || side.dy == 0)));
    }

    /** A targeted pull may also recover an idle book, specimen or reagent. Ordinary pickups leave them in place. */
    private ItemPort port(@Nullable Direction side, boolean filtered) {
        var trays = new ContainerPort(List.of(input), List.of(output));
        var idle = new ContainerPort(List.of(), List.of(input));
        boolean products = faces.all() || side == null || side == Direction.DOWN;
        return new ItemPort() {
            private boolean open() { return pipes && !paused; }
            private boolean recover() { return filtered && open() && !run && !capturing; }
            @Override public boolean canInsert() { return open() && (faces.all() || side != Direction.DOWN); }
            @Override public boolean canExtract() { return products && open() || recover(); }
            @Override @Nonnull public ItemPort outputsOnly() {
                return filtered ? port(side, false) : this;
            }
            @Override public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
                return canInsert() && trays.canInsertAll(stacks);
            }
            @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
                return canInsert() ? trays.insert(stack, simulate) : 0;
            }
            @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                if (products && open()) {
                    var taken = trays.extract(max, item -> open() && filter.test(item) && open(), simulate);
                    if (!ItemStack.isEmpty(taken)) return taken;
                }
                return recover() ? idle.extract(max, item -> recover() && filter.test(item) && recover(), simulate) : null;
            }
        };
    }

    List<ItemStack> contents() {
        var items = new ArrayList<>(Containers.stacks(input));
        items.addAll(Containers.stacks(output));
        return items;
    }

    @Override public void copySettingsFrom(@Nonnull SoulMachine template) {
        kind = template.kind;
        validate();
    }

    @Override @Nonnull public SoulMachine clone() {
        var copy = new SoulMachine();
        copy.kind = kind;
        copy.owner = owner;
        copy.design = design;
        copy.mode = mode;
        copy.ranks = ranks;
        copy.run = run;
        copy.repeat = repeat;
        copy.pipes = pipes;
        copy.group = group;
        copy.capturing = capturing;
        copy.bound = bound;
        copy.souls = souls;
        copy.faces = new ItemFaces(faces.operator());
        copy.energy = energy;
        copy.progress = savedProgress();
        copy.stability = stability;
        copy.over = over;
        Containers.copy(input, copy.input);
        Containers.copy(output, copy.output);
        copy.validate();
        return copy;
    }
}
