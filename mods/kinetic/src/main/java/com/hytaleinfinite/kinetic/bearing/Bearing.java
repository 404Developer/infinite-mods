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
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.motion.AssemblyIssue;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.motion.StopMode;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A spindle, a pair of independently geared clock hands or a one-item display. */
public final class Bearing implements Component<ChunkStore>, ItemPorts, ItemPort {
    public enum Kind { MECHANICAL, CLOCKWORK, TABLE }
    public enum State { RELEASED, STOPPED, PAUSED, TURNING, ALIGNED, BLOCKED, CHANGED, WORKING }

    static final String ID = "KineticBearing";
    private static final int DOOR = 4;
    static ComponentType<ChunkStore, Bearing> type;
    public static final BuilderCodec<Bearing> CODEC = BuilderCodec.builder(Bearing.class, Bearing::new)
        .append(new KeyedCodec<>("Kind", new EnumCodec<>(Kind.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (b, v) -> b.kind = v, b -> b.kind).documentation("Mechanical, Clockwork or Table.").add()
        .append(new KeyedCodec<>("Mode", Codec.INTEGER), (b, v) -> b.mode = Math.clamp(v, 0, DOOR), b -> b.mode)
        .documentation("Indexing program, clock hand order or item display style.").add()
        .append(new KeyedCodec<>("StopMode", Codec.STRING), (b, v) -> b.stopMode = StopMode.read(v), b -> b.stopMode.name())
        .documentation("How a continuous mechanical bearing settles when shaft power stops.").add()
        .append(new KeyedCodec<>("Driven", Codec.BOOLEAN), (b, v) -> b.driven = v, b -> b.driven)
        .documentation("Driven since the last manual attachment. A stationary new build stays attached.").add()
        .append(new KeyedCodec<>("ThroughTerrain", Codec.BOOLEAN), (b, v) -> b.through = v, b -> b.through)
        .documentation("Allow intermediate angles through terrain while protecting physical endpoints.").add()
        .append(new KeyedCodec<>("Steps", Codec.INTEGER), (b, v) -> b.steps = Math.clamp(v, 0, 4), b -> b.steps)
        .documentation("Quarter turns remaining in the current indexed program.").add()
        .append(new KeyedCodec<>("Held", Codec.BOOLEAN), (b, v) -> b.held = v, b -> b.held)
        .documentation("Manual clutch held at the current angle until released.").add()
        .append(new KeyedCodec<>("Lower", Codec.STRING_ARRAY), (b, v) -> b.lower.load = BearingLoad.read(v), b -> b.lower.load.write())
        .documentation("Selected cells relative to the spindle in its starting orientation.").add()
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
    @Nullable private AssemblyIssue issue;

    @Nullable public AssemblyIssue issue() { return issue; }

    void problem(World world, long at, String reason) {
        if (issue == null) issue = AssemblyIssue.at(world, at, reason);
    }
    private int mode;
    private int steps;
    private boolean held;
    StopMode stopMode = StopMode.HOLD;
    private boolean driven;
    public StopMode stopMode() { return stopMode; }
    public boolean continuous() { return kind == Kind.MECHANICAL && mode == 0; }
    private boolean through;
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
        @Nullable BearingLoad.Turn motion;

        void set(BearingLoad selection) {
            load = selection;
            index = 0;
            progress = 0;
            motion = null;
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
    public boolean held() { return held; }
    public boolean throughTerrain() { return through; }

    boolean clearance() {
        through = !through;
        activeTurn = lower.motion = upper.motion = null;
        retryAt = 0;
        return through;
    }

    boolean clutch() {
        if (!attached() || door() || kind == Kind.TABLE) return false;
        held = !held;
        return true;
    }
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
    /** Instantaneous signed angle relative to the original build, wrapped to a full turn. */
    public double degrees(boolean upperHand) {
        var deck = upperHand ? upper : lower;
        double angle = (deck.index + deck.progress) * 90;
        return angle - 360 * Math.floor(angle / 360);
    }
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
        return program((mode + 1) % choices().size());
    }

    public int[] settings() {
        return new int[]{mode, stopMode.ordinal(), through ? 1 : 0};
    }

    @Nullable
    public static String describe(String id, int[] values) {
        if (values == null || values.length != 3 || values[0] < 0 || values[1] < 0 || values[1] >= StopMode.values().length
                || values[2] < 0 || values[2] > 1) return null;
        var programs = switch (id) {
            case Bearings.MECHANICAL -> PROGRAMS;
            case Bearings.CLOCKWORK -> CLOCKS;
            case Bearings.TABLE -> TABLES;
            default -> List.<String>of();
        };
        if (values[0] >= programs.size() || !Bearings.MECHANICAL.equals(id) && values[1] != StopMode.HOLD.ordinal()
                || Bearings.TABLE.equals(id) && values[2] != 0) return null;
        return programs.get(values[0]) + (Bearings.MECHANICAL.equals(id) && values[0] == 0
            ? " · " + StopMode.values()[values[1]].label() : "") + (values[2] == 1 ? " · Pass through" : "");
    }

    /** Program selection may rebase a door, so only configure an unattached bearing. */
    public boolean configure(String id, int[] values) {
        if (attached() || describe(id, values) == null ||
                !id.equals(switch (kind) {
                    case MECHANICAL -> Bearings.MECHANICAL;
                    case CLOCKWORK -> Bearings.CLOCKWORK;
                    case TABLE -> Bearings.TABLE;
                })) return false;
        if (mode != values[0]) program(values[0]);
        stopMode = StopMode.values()[values[1]];
        if (through != (values[2] == 1)) clearance();
        return true;
    }

    private String program(int selected) {
        mode = selected;
        driven = false;
        if (kind == Kind.CLOCKWORK) return mode(); // The hands catch up from their current angles.
        if (door()) {
            lower.set(lower.load.rebase(lower.index));
            held = false;
        }
        activeTurn = null;
        retryAt = 0;
        steps = STEPS[mode];
        lower.progress = upper.progress = 0;
        lower.motion = upper.motion = null;
        return mode();
    }

    /** Freeze the selected cells on F. Later neighbours cannot join a running assembly. */
    boolean toggle(World world, long pos) {
        issue = null;
        if (kind == Kind.TABLE) {
            return false;
        }
        if (attached()) {
            release(State.RELEASED);
            return true;
        }
        boolean clock = kind == Kind.CLOCKWORK;
        int first = clock ? BearingLoad.nextHand(this, world, pos, 1) : 1;
        if (first <= 0) {
            problem(world, BlockPos.offset(pos, BearingLoad.face(world, pos)), "Mount a clock hand in front of the spindle");
            return false;
        }
        int second = clock ? BearingLoad.nextHand(this, world, pos, first + 1) : 0;
        if (second < 0) return false;
        BearingLoad a = BearingLoad.attach(this, world, pos, first, clock);
        BearingLoad b = second > 0 ? BearingLoad.attach(this, world, pos, second, true) : BearingLoad.EMPTY;
        if (a == null || b == null) return false;
        int limit = com.hytaleinfinite.kinetic.KineticSettings.current().movingBlocks();
        if (a.size() + b.size() > limit) {
            problem(world, b.cell(pos, BearingLoad.face(world, pos), limit - a.size()), "Both hands together exceed " + limit + " blocks");
            return false;
        }
        lower.set(a);
        upper.set(b);
        held = false;
        steps = STEPS[mode];
        state = State.STOPPED;
        retryAt = 0;
        return true;
    }

    /** A one-shot program releases its load at each stop. Inspect a new selection without
     * arming the bearing or replacing the player's last diagnostic. */
    @Nullable
    long[] restingCells(World world, long pivot, Direction axis) {
        var load = attached() ? lower.load : BearingLoad.attach(new Bearing(), world, pivot, 1, false);
        return load == null ? null : load.cells(world, pivot, axis, attached() ? lower.index : 0);
    }

    private void release(State reason) {
        issue = null;
        driven = false;
        held = false;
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
        if (world.getTick() >= retryAt) issue = null;
        if (door()) {
            return swingDoor(world, pos, rpm, signal, touched);
        }
        int rate = Math.max(1, world.getTps());
        if (kind == Kind.TABLE) {
            if (signal || !Float.isFinite(rpm) || rpm == 0) {
                state = signal ? State.PAUSED : State.STOPPED;
                return false;
            }
            state = State.TURNING;
            phase += rpm / (60.0 * rate);
            phase -= Math.floor(phase);
            return false;
        }
        if (world.getTick() < retryAt) {
            state = State.BLOCKED;
            return false;
        }
        boolean panel = lower.load.paused(world, pos, lower.index) || upper.load.paused(world, pos, upper.index);
        if (!held && !panel && !signal && rpm == 0 && continuous() && driven && stopMode != StopMode.HOLD) {
            double angle = degrees(false);
            if (stopMode == StopMode.PLACE || Math.min(angle, 360 - angle) <= 22.5 + 1e-7) {
                return settle(world, pos, touched, rate);
            }
        }
        if (held || panel || signal || !Float.isFinite(rpm) || rpm == 0) {
            state = held || panel || signal ? State.PAUSED : State.STOPPED;
            // Expose the switch at its real position so it can be used to resume.
            if (panel) {
                lower.motion = upper.motion = null;
            } else {
                advance(world, pos, lower, 0, false, touched);
                if (twoHands()) advance(world, pos, upper, 0, false, touched);
            }
            return false;
        }
        double speed = Math.min(1, Math.abs(rpm) / (15.0 * rate));
        if (kind == Kind.MECHANICAL) {
            driven = continuous();
            state = State.TURNING;
            boolean moved = advance(world, pos, lower, speed * Math.signum(rpm), false, touched);
            if (moved && attached() && mode != 0 && --steps <= 0) {
                release(State.RELEASED);
            }
            return moved;
        }
        var time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameDateTime();
        double withinHour = time.getMinute() * 60 + time.getSecond() + time.getNano() * 1e-9;
        double hours = -4 * (time.getHour() * 3600 + withinHour) / ((mode == 2 ? 24 : 12) * 3600);
        double minutes = -4 * withinHour / 3600;
        double first = approach(lower, mode == 1 ? minutes : hours, Math.min(.49, speed * .5));
        double second = twoHands() ? approach(upper, mode == 1 ? hours : minutes, Math.min(.49, speed)) : 0;
        state = first == 0 && second == 0 ? State.ALIGNED : State.TURNING;
        boolean moved = advance(world, pos, lower, first, true, touched);
        if (twoHands() && state != State.BLOCKED) {
            moved |= advance(world, pos, upper, second, true, touched);
        }
        return moved;
    }

    /** Take the shortest route across midnight. One unit is a quarter revolution. */
    private static double approach(Deck hand, double target, double speed) {
        double distance = target - hand.index - hand.progress;
        distance -= 4 * Math.floor((distance + 2) / 4);
        return Math.clamp(distance, -speed, speed);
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
            activeTurn = lower.load.plan(world, pos, lower.index, step, false);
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
        if (activeTurn == null || !activeTurn.show(world, pos, lower.progress)) {
            return false;
        }
        masks.show(world, pos, activeTurn.cells());
        return true;
    }

    void show(World world, long pivot, BlockMasks masks, LongArrayList active) {
        if (door()) {
            if (showDoor(world, pivot, masks)) active.add(pivot);
        } else if (attached() && state != State.BLOCKED && state != State.WORKING) {
            showDeck(world, pivot, masks, active, lower);
            // The upper hand uses the same spindle and an independent visual slot
            // on the lower hub. A hub cannot itself be a second bearing.
            if (twoHands()) showDeck(world, BlockPos.offset(pivot, BearingLoad.face(world, pivot)), masks, active, upper);
        }
    }

    private static void showDeck(World world, long view, BlockMasks masks, LongArrayList active, Deck deck) {
        var motion = deck.motion;
        if (motion != null && motion.show(world, view, deck.progress)) {
            masks.show(world, view, motion.cells());
            active.add(view);
        }
    }

    /** Ease to the closest safe cardinal pose. Never release through an obstructed final sweep. */
    private boolean settle(World world, long pos, LongOpenHashSet touched, int rate) {
        double target = Math.abs(lower.progress) >= .5 ? Math.signum(lower.progress) : 0;
        double gap = target - lower.progress;
        state = State.TURNING;
        boolean moved = advance(world, pos, lower, Math.clamp(gap, -3.0 / rate, 3.0 / rate), false, touched);
        if (attached() && state == State.TURNING && lower.progress == 0 && (target == 0 || moved)) {
            release(State.RELEASED);
        }
        return moved;
    }

    private boolean advance(World world, long pos, Deck deck, double change, boolean hand, LongOpenHashSet touched) {
        double next = deck.progress + change;
        if (Math.abs(next) < 1e-7) {
            deck.progress = 0;
            deck.motion = null;
            return false;
        }
        int step = next < 0 ? -1 : 1;
        if (deck.motion == null || deck.motion.direction() != step) {
            deck.motion = deck.load.plan(world, pos, deck.index, step, kind == Kind.CLOCKWORK);
        }
        // Clock hands straddle their nearest physical pose. An indexer must finish
        // a complete quarter before it can spend a step or release its payload.
        boolean commit = change != 0 && (hand ? next <= -.5 || next > .5 : Math.abs(next) >= 1 - 1e-7);
        var outcome = deck.motion.advance(world, touched, commit, null, change != 0 && deck.progress == 0,
            deck.progress, commit ? step : next);
        boolean moved = outcome == BearingLoad.Result.MOVED;
        if (moved) {
            var landed = deck.motion;
            deck.index = (deck.index + step) & 3;
            deck.progress = 0;
            deck.motion = null;
            // A working clock also starts its next visit from the new real cells. The time
            // reading supplies the remaining angle on its next tick.
            if (deck.load.workshop) return true;
            next -= step;
            if (Math.abs(next) < 1e-7) {
                // Keep the same props over exact 90-degree boundaries while
                // the shaft runs. A stop retires them at this real landing.
                if (!hand) deck.motion = deck.load.plan(world, pos, deck.index, step, kind == Kind.CLOCKWORK);
                return true;
            }
            // Retain the fraction beyond the cell boundary, but only after
            // validating the next sweep. The two arcs share their endpoint.
            deck.motion = deck.load.plan(world, pos, deck.index, next < 0 ? -1 : 1, kind == Kind.CLOCKWORK);
            outcome = deck.motion.advance(world, touched, false, landed, false, 0, 0);
        }
        switch (outcome) {
            case CLEAR -> deck.progress = next;
            case WORKING -> state = State.WORKING;
            case MOVED -> {
                throw new IllegalStateException("A bearing preview cannot commit a second turn");
            }
            case EDITED -> release(State.CHANGED);
            case BLOCKED -> {
                deck.motion = null;
                state = State.BLOCKED;
                retryAt = world.getTick() + Math.max(1, world.getTps() / 5);
            }
        }
        return moved;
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

    boolean carry(World world, long pos, java.util.function.LongPredicate include) {
        return lower.progress == 0 && upper.progress == 0 && activeTurn == null && sample == null
            && lower.load.carry(world, pos, lower.index, include)
            && upper.load.carry(world, pos, upper.index, include);
    }

    @Override
    public Bearing clone() {
        var copy = new Bearing();
        copyTo(copy);
        return copy;
    }

    void copyTo(Bearing copy) {
        copy.activeTurn = null;
        copy.lower.motion = copy.upper.motion = null;
        copy.kind = kind;
        copy.mode = mode;
        copy.state = state;
        copy.steps = steps;
        copy.held = held;
        copy.stopMode = stopMode;
        copy.driven = driven;
        copy.through = through;
        copy.lower.copy(lower);
        copy.upper.copy(upper);
        copy.sample = sample;
        copy.phase = phase;
        copy.retryAt = retryAt;
        copy.clickAt = clickAt;
    }
}
