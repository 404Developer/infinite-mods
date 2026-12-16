package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A vertical indexer, a pair of independently geared clock hands or a one-item display. */
public final class Bearing implements Component<ChunkStore>, ItemPorts, ItemPort {
    public enum Kind { MECHANICAL, CLOCKWORK, TABLE }
    public enum State { RELEASED, STOPPED, PAUSED, TURNING, ALIGNED, BLOCKED, CHANGED }

    static final String ID = "KineticBearing";
    private static final int DOOR = 4;
    static ComponentType<ChunkStore, Bearing> type;
    public static final BuilderCodec<Bearing> CODEC = BuilderCodec.builder(Bearing.class, Bearing::new)
        .append(new KeyedCodec<>("Kind", new EnumCodec<>(Kind.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (b, v) -> b.kind = v, b -> b.kind).documentation("Mechanical, Clockwork or Table.").add()
        .append(new KeyedCodec<>("Mode", Codec.INTEGER), (b, v) -> b.mode = Math.clamp(v, 0, DOOR), b -> b.mode)
        .documentation("Indexing program, clock hand order or item display style.").add()
        .append(new KeyedCodec<>("Steps", Codec.INTEGER), (b, v) -> b.steps = Math.clamp(v, 0, 4), b -> b.steps)
        .documentation("Quarter turns remaining in the current indexed program.").add()
        .append(new KeyedCodec<>("Lower", Codec.STRING_ARRAY), (b, v) -> b.lower.load = BearingLoad.read(v), b -> b.lower.load.write())
        .documentation("Selected cells above the bearing, relative to the initial position.").add()
        .append(new KeyedCodec<>("Upper", Codec.STRING_ARRAY), (b, v) -> b.upper.load = BearingLoad.read(v), b -> b.upper.load.write())
        .documentation("Optional second clock hand on the upper deck.").add()
        .append(new KeyedCodec<>("Index", Codec.INTEGER), (b, v) -> b.lower.index = v & 3, b -> b.lower.index)
        .documentation("Last committed quarter turn of the main deck.").add()
        .append(new KeyedCodec<>("UpperIndex", Codec.INTEGER), (b, v) -> b.upper.index = v & 3, b -> b.upper.index)
        .documentation("Last committed quarter turn of the upper deck.").add()
        .append(new KeyedCodec<>("Progress", Codec.DOUBLE), (b, v) -> b.lower.progress = fraction(v), b -> b.lower.progress)
        .documentation("Partial quarter turn of the main drive.").add()
        .append(new KeyedCodec<>("UpperProgress", Codec.DOUBLE), (b, v) -> b.upper.progress = fraction(v), b -> b.upper.progress)
        .documentation("Partial quarter turn of the upper hand.").add()
        .append(new KeyedCodec<>("Sample", ItemStack.CODEC), (b, v) -> b.sample = ItemStack.isEmpty(v) ? null : v, b -> b.sample)
        .documentation("The item resting on a turntable.").add()
        .append(new KeyedCodec<>("Phase", Codec.DOUBLE), (b, v) -> b.phase = fraction(v), b -> b.phase)
        .documentation("Turntable angle in turns.").add().build();

    static final String SIGNAL_DOOR = "Signal door";
    private static final List<String> PROGRAMS = List.of("Continuous", "Quarter turn", "Half turn", "Full turn", SIGNAL_DOOR);
    private static final List<String> CLOCKS = List.of("Hours below", "Minutes below", "24 hours below");
    private static final List<String> TABLES = List.of("Centered", "Orbit");
    private static final int[] STEPS = {0, 1, 2, 4, 0};

    private Kind kind = Kind.MECHANICAL;
    private State state = State.RELEASED;
    private int mode;
    private int steps;
    private final Deck lower = new Deck();
    private final Deck upper = new Deck();
    @Nullable private BearingLoad.Turn activeTurn;
    @Nullable private ItemStack sample;
    double phase;
    long retryAt;
    long clickAt;

    private static final class Deck {
        BearingLoad load = BearingLoad.EMPTY;
        int index;
        double progress;

        void set(BearingLoad selection) {
            load = selection;
            index = 0;
            progress = 0;
        }

        void copy(Deck from) {
            load = from.load;
            index = from.index;
            progress = from.progress;
        }
    }

    private static double fraction(double v) {
        return Double.isFinite(v) ? Math.clamp(v, -1, 1) : 0;
    }

    @Nullable
    public static Bearing at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public Kind kind() { return kind; }
    public State state() { return state; }
    public int size() { return lower.load.size() + upper.load.size(); }
    public boolean attached() { return lower.load.size() > 0; }
    public int index() { return lower.index; }
    public boolean door() { return kind == Kind.MECHANICAL && mode == DOOR; }
    /** The last committed pose, even if a closing animation is in progress. */
    public boolean open() { return door() && attached() && lower.index != 0; }
    /** Fraction open, independent of the hinge direction. */
    public double swing() {
        if (!door() || !attached()) {
            return 0;
        }
        return open() ? 1 - Math.abs(lower.progress) : Math.abs(lower.progress);
    }
    public int upperIndex() { return upper.index; }
    public boolean twoHands() { return upper.load.size() > 0; }
    public double phase() { return phase; }
    public String mode() { return choices().get(mode % choices().size()); }
    boolean orbit() { return (mode & 1) == 1; }

    private List<String> choices() {
        return switch (kind) {
            case MECHANICAL -> PROGRAMS;
            case CLOCKWORK -> CLOCKS;
            case TABLE -> TABLES;
        };
    }

    String cycle() {
        mode = (mode + 1) % choices().size();
        if (door()) {
            lower.set(lower.load.rebase(lower.index));
        }
        activeTurn = null;
        retryAt = 0;
        steps = STEPS[mode];
        lower.progress = upper.progress = 0;
        return mode();
    }

    /** Freeze the selected cells on F. Later neighbours cannot join a running assembly. */
    boolean toggle(World world, long pos) {
        if (kind == Kind.TABLE) {
            return false;
        }
        if (attached()) {
            release(State.RELEASED);
            return true;
        }
        boolean clock = kind == Kind.CLOCKWORK;
        BearingLoad a = BearingLoad.attach(world, pos, 1, clock);
        BearingLoad b = clock ? BearingLoad.attach(world, pos, 2, true) : BearingLoad.EMPTY;
        if (a == null || b == null) {
            return false;
        }
        lower.set(a);
        upper.set(b);
        steps = STEPS[mode];
        state = State.STOPPED;
        retryAt = 0;
        return true;
    }

    private void release(State reason) {
        activeTurn = null;
        lower.set(BearingLoad.EMPTY);
        upper.set(BearingLoad.EMPTY);
        steps = 0;
        state = reason;
    }

    /** Closest cardinal direction clockwise from the initial face. In world yaw clockwise is negative. */
    public static int target(int value, int cycle) {
        return (-Math.floorDiv(8 * Math.floorMod(value, cycle) + cycle, 2 * cycle)) & 3;
    }

    private static int toward(int index, int target) {
        return switch ((target - index) & 3) {
            case 0 -> 0;
            case 1 -> 1;
            default -> -1;
        };
    }

    /** An index is only spent after every selected block has safely reached its new cell. */
    boolean tick(World world, long pos, float rpm, boolean signal, LongOpenHashSet touched) {
        if (kind != Kind.TABLE && !attached()) {
            return false;
        }
        if (door()) {
            return swingDoor(world, pos, rpm, signal, touched);
        }
        if (signal || rpm == 0) {
            state = signal ? State.PAUSED : State.STOPPED;
            return false;
        }
        int rate = Math.max(1, world.getTps());
        if (kind == Kind.TABLE) {
            state = State.TURNING;
            phase += rpm / (60.0 * rate);
            phase -= Math.floor(phase);
            return false;
        }
        if (world.getTick() < retryAt) {
            state = State.BLOCKED;
            return false;
        }
        // A whole assembly crosses at most four quadrants per second. The drive gear runs at shaft speed.
        double speed = Math.min(60, Math.abs(rpm)) / (15.0 * rate);
        if (kind == Kind.MECHANICAL) {
            state = State.TURNING;
            boolean moved = advance(world, pos, lower, speed * Math.signum(rpm), touched);
            if (moved && mode != 0 && --steps <= 0) {
                release(State.RELEASED);
            }
            return moved;
        }
        var time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameDateTime();
        int withinHour = time.getMinute() * 60 + time.getSecond();
        int hours = target(time.getHour() * 3600 + withinHour, (mode == 2 ? 24 : 12) * 3600);
        int minutes = target(withinHour, 3600);
        int first = toward(lower.index, mode == 1 ? minutes : hours);
        int second = twoHands() ? toward(upper.index, mode == 1 ? hours : minutes) : 0;
        state = first == 0 && second == 0 ? State.ALIGNED : State.TURNING;
        boolean moved = advance(world, pos, lower, first * speed * .5, touched);
        if (twoHands() && state == State.TURNING) {
            moved |= advance(world, pos, upper, second * speed, touched);
        }
        return moved;
    }

    /** Sample the shaft sign only on departure. A signal reversal first retraces the existing arc. */
    private boolean swingDoor(World world, long pos, float rpm, boolean signal, LongOpenHashSet touched) {
        if (lower.index == 2) {
            release(State.CHANGED);
            return false;
        }
        boolean departing = signal != open();
        if (!departing && lower.progress == 0) {
            retryAt = 0;
            state = State.ALIGNED;
            return false;
        }
        if (!Float.isFinite(rpm) || rpm == 0) {
            // The real blocks never left their last safe endpoint.
            stopDoor(State.STOPPED);
            return false;
        }
        if (world.getTick() < retryAt) {
            state = State.BLOCKED;
            return false;
        }
        int step = open() ? toward(lower.index, 0)
            : lower.progress == 0 ? (rpm < 0 ? -1 : 1) : (lower.progress < 0 ? -1 : 1);
        double speed = Math.min(60, Math.abs(rpm)) / (15.0 * Math.max(1, world.getTps()));
        double next = Math.abs(lower.progress) + (departing ? speed : -speed);
        if (next <= 1e-10) {
            stopDoor(State.ALIGNED);
            return false;
        }
        if (activeTurn == null) {
            activeTurn = lower.load.new Turn(world, pos, lower.index, step);
        }
        switch (activeTurn.advance(world, touched, next + 1e-10 >= 1)) {
            case CLEAR -> {
                lower.progress = step * next;
                state = State.TURNING;
            }
            case MOVED -> {
                lower.index = (lower.index + step) & 3;
                stopDoor(State.ALIGNED);
                return true;
            }
            case EDITED -> release(State.CHANGED);
            case BLOCKED -> {
                stopDoor(State.BLOCKED);
                retryAt = world.getTick() + Math.max(1, world.getTps() / 5);
            }
        }
        return false;
    }

    private void stopDoor(State reason) {
        lower.progress = 0;
        activeTurn = null;
        state = reason;
    }

    boolean showDoor(World world, long pos, BlockMasks masks) {
        if (activeTurn == null || !activeTurn.show(world, lower.progress)) {
            return false;
        }
        masks.show(world, pos, activeTurn.cells());
        return true;
    }

    private boolean advance(World world, long pos, Deck deck, double change, LongOpenHashSet touched) {
        if (change == 0) {
            deck.progress = 0;
            return false;
        }
        deck.progress += change;
        if (Math.abs(deck.progress) + 1e-10 < 1) {
            return false;
        }
        int step = deck.progress < 0 ? -1 : 1;
        switch (deck.load.rotate(world, pos, deck.index, step, touched)) {
            case MOVED -> {
                deck.progress -= step;
                deck.index = (deck.index + step) & 3;
                return true;
            }
            case EDITED -> release(State.CHANGED);
            case BLOCKED -> {
                deck.progress = step;
                state = State.BLOCKED;
                retryAt = world.getTick() + Math.max(1, world.getTps() / 5);
            }
        }
        return false;
    }

    @Nullable public ItemStack sample() { return sample; }
    List<ItemStack> contents() { return sample == null ? List.of() : List.of(sample); }

    @Override
    @Nullable
    public ItemPort port(@Nullable Direction side) {
        return kind == Kind.TABLE && side != Direction.DOWN ? this : null;
    }

    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        if (kind != Kind.TABLE || sample != null || ItemStack.isEmpty(stack)) {
            return 0;
        }
        if (!simulate) {
            sample = stack.withQuantity(1);
        }
        return 1;
    }

    @Nullable
    @Override
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        if (kind != Kind.TABLE || sample == null || max < 1 || !filter.test(sample)) {
            return null;
        }
        ItemStack taken = sample;
        if (!simulate) {
            sample = null;
        }
        return taken;
    }

    @Override
    public Bearing clone() {
        var copy = new Bearing();
        copy.kind = kind;
        copy.mode = mode;
        copy.state = state;
        copy.steps = steps;
        copy.lower.copy(lower);
        copy.upper.copy(upper);
        copy.sample = sample;
        copy.phase = phase;
        copy.retryAt = retryAt;
        copy.clickAt = clickAt;
        return copy;
    }
}
