package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalInputs.Directional;
import com.hytaleinfinite.api.signal.SignalInputs.Receiver;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalOutputs.Output;
import com.hytaleinfinite.api.signal.SignalOutputs.Source;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.signals.SignalLogic.Kind;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectAVLTreeMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.ref.WeakReference;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nullable;

/**
 * One clock per world. Switches and due outputs settle the wires together. Every control
 * reads the same settled levels and schedules any response for a later step. Machine inputs
 * are published together before delivering edges. A change solves only the circuits it touches,
 * and every other circuit keeps its settled levels.
 */
public final class SignalNetwork {
    static final String ON = "On";
    static final int STEPS_PER_SECOND = 20;
    private static final WorldCache<SignalNetwork> WORLDS = new WorldCache<>();

    /** Self tests compare every partial solve with a complete one. */
    private static final boolean AUDIT = Boolean.getBoolean("infinite.signals.audit");
    private static final List<String> FAULTS = new CopyOnWriteArrayList<>();
    private static volatile long audits;

    private final LongOpenHashSet edits = new LongOpenHashSet();
    // Only the rotation of each part. The blocks around the wires belong to their circuits.
    private final SignalTerrain bearings = new SignalTerrain();
    private final Set<Circuit> circuits = new LinkedHashSet<>();
    private final Set<Circuit> touched = new LinkedHashSet<>();
    private LongOpenHashSet looseMachines = new LongOpenHashSet();
    private List<SurfaceRisers.Strip> looseStrips = new ArrayList<>();
    private final Long2LongOpenHashMap covered = new Long2LongOpenHashMap();
    private final Long2IntOpenHashMap poweredMounts = new Long2IntOpenHashMap();
    private final Long2ObjectAVLTreeMap<Part> controls = new Long2ObjectAVLTreeMap<>();
    private final List<Part> observers = new ArrayList<>();
    private final Long2ObjectAVLTreeMap<Part> outputs = new Long2ObjectAVLTreeMap<>();
    private final LongOpenHashSet pressed = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<Part> parts = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Machine> machines = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectAVLTreeMap<SignalTimer> timers = new Long2ObjectAVLTreeMap<>();
    private final LongArrayList dueLamps = new LongArrayList();
    private Long2IntOpenHashMap inputs = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap landings = new Long2IntOpenHashMap();
    private final Clock clock = new Clock();
    final WirePulse pulse = new WirePulse();
    final SignalMounts fittings = new SignalMounts();
    final SignalBoundary boundary = new SignalBoundary();
    final RailPower rails = new RailPower();
    private final RailCarts carts = new RailCarts();
    private final SurfaceRisers risers = new SurfaceRisers();
    private long solves;
    private long steps;

    private SignalHistory history;

    private SignalNetwork() {}

    /** The mod is being unloaded: keep what reloading needs, and clear the wire drawn between blocks. */
    static void leave() {
        WORLDS.forEach((world, network) -> {
            if (!world.isAlive()) return;
            if (network.history != null) SignalInputs.leave(world, network.history.save());
            ItemDisplays.dismiss(world, network.risers.drawn());
        });
    }

    public static SignalNetwork of(World world) {
        return WORLDS.computeIfAbsent(world, ignored -> new SignalNetwork());
    }

    /** Exact strength on the wire or output itself at the last settled step. */
    public int strength(int x, int y, int z) {
        Part part = parts.get(BlockPos.pack(x, y, z));
        if (part != null && part.bitwise()) {
            return part.logic.channels() == 0 ? 0 : SignalInputs.MAX;
        }
        return part == null ? 0 : part.strongest();
    }

    /** Last settled level on the piece against a particular supporting block. */
    public int surfaceLevel(int x, int y, int z, Direction support) {
        Part part = parts.get(BlockPos.pack(x, y, z));
        Part panel = part == null || part.surface == null ? null : part.surface.plane(support.opposite());
        return panel == null ? 0 : panel.level;
    }

    /** One isolated channel of a cable or selector, from 1 (white) to 16 (black). */
    public int channelLevel(int x, int y, int z, int channel) {
        Part part = parts.get(BlockPos.pack(x, y, z));
        if (part != null && part.bitwise()) {
            return channel >= 1 && channel <= 16 && (part.logic.channels() & 1 << (channel - 1)) != 0 ? SignalInputs.MAX : 0;
        }
        return part == null || part.cable == null ? 0 : part.cable.read(channel, part.level);
    }

    /** For profiling and checking that idle circuits do no work. */
    public long solveCount() {
        return solves;
    }

    /** How often the circuit through this position has been solved. */
    public long solveCount(int x, int y, int z) {
        Part part = parts.get(BlockPos.pack(x, y, z));
        return part == null ? 0 : part.circuit.solves;
    }

    /** Partial solves compared with a complete one so far, in every world. */
    public static long auditCount() {
        return audits;
    }

    /** What the self-test audit found. Empty unless the audit is on and has failed. */
    public static List<String> auditFaults() {
        return List.copyOf(FAULTS);
    }

    public long stepCount() {
        return steps;
    }

    int wireLevel(long pos) {
        Part wire = parts.get(pos);
        return wire != null && wire.plainWire() ? wire.strongest() : 0;
    }

    /**
     * Every level carried by the wire at a position, for an observer watching it. The model shows
     * only a few brightness steps. Zero without a wire, or -1 if its circuit has not been read yet.
     */
    long watchedLevels(World world, long pos) {
        Part wire = parts.get(pos);
        if (wire == null) {
            return SignalPart.of(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))) == null ? 0 : -1;
        }
        if (wire.source) {
            return 0;
        }
        if (wire.surface != null) {
            long levels = 0;
            for (Part panel : wire.surface.planes) {
                levels |= (long) panel.level << 4 * panel.normal.ordinal();
            }
            return levels;
        }
        return wire.bundle() ? wire.cable.mask() : wire.level | wire.across << 4;
    }

    void track(long pos, SignalTimer timer) {
        if (timer.remaining > 0) {
            timers.put(pos, timer);
        } else {
            timers.remove(pos);
        }
    }

    /** State animations keep the same component. A new block of the same type has a new one. */
    private record Machine(Receiver receiver, @Nullable Direction front, WeakReference<BlockModule.BlockStateInfo> owner, long[] spaces) {
        /** Whether the machine takes signals at the spaces beyond its own. An upper half can be missing. */
        boolean whole(World world, long pos) {
            return !(receiver instanceof SignalInputs.Tall tall) || tall.hasTop(world, pos);
        }

        boolean belongsTo(World world, int x, int y, int z) {
            return owner.get() == BlockEntities.get(BlockModule.BlockStateInfo.getComponentType(), world, x, y, z)
                && receiver == SignalInputs.receiver(Blocks.type(world, x, y, z));
        }

        boolean accepts(Direction face) {
            return !(receiver instanceof Directional ports) || ports.accepts(front, face);
        }
    }

    // One snapshot per machine. The low four bits hold its strongest input, followed by
    // four bits per world face. Even a handoff with no change in the maximum updates the faces.
    private static int faceShift(Direction face) {
        return (face.ordinal() + 1) * 4;
    }

    boolean sampled(long pos) {
        return machines.containsKey(pos) && !boundary.sleeping(pos);
    }

    int input(long pos) {
        return inputs.get(pos) & SignalInputs.MAX;
    }

    private static int bundledOutput(@Nullable Part part, Direction face) {
        if (part == null || part.output == null || part.dormant) return -1;
        return part.output.bundled(face);
    }

    /** Only a bundle lying in the plane of this contact can carry its channels. */
    int bundled(long pos, Direction face) {
        Part adjacent = parts.get(BlockPos.offset(pos, face));
        if (adjacent == null || adjacent.dormant) return 0;
        if (adjacent.bundle() && adjacent.normal.axis() != face.axis()) return adjacent.cable.mask();
        return Math.max(0, bundledOutput(adjacent, face.opposite()));
    }

    int input(long pos, Direction face) {
        return (inputs.get(pos) >>> faceShift(face)) & SignalInputs.MAX;
    }

    void changed(long pos) {
        edits.add(pos);
    }

    /** The whole last input of a machine, with every face it came from. */
    int held(long pos) { return inputs.get(pos); }

    /** A machine that keeps nothing of its own has moved here, and this was its last input. */
    void landed(long pos, int input) {
        landings.put(pos, input);
        edits.add(pos);
    }

    /** Solve again whatever just stopped or resumed at the edge of the loaded world. */
    private void wake() {
        for (long pos : boundary.flipped) {
            Part part = parts.get(pos);
            if (part != null) {
                touch(part.circuit);
            }
            if (machines.containsKey(pos)) {
                looseMachines.add(pos);
            }
        }
    }

    /** Carry exact fractions of a step through server speed changes, including non-divisible rates. */
    public static final class Clock {
        private int rate;
        private BigInteger unit = BigInteger.ONE;
        private BigInteger fraction = BigInteger.ZERO;
        private BigInteger increment;

        public int advance(int ticksPerSecond) {
            int next = Math.max(1, ticksPerSecond);
            if (rate != next) {
                rate = next;
                BigInteger denominator = BigInteger.valueOf(rate);
                BigInteger scale = denominator.divide(unit.gcd(denominator));
                fraction = fraction.multiply(scale);
                unit = unit.multiply(scale);
                increment = unit.divide(denominator).multiply(BigInteger.valueOf(STEPS_PER_SECOND));
            }
            fraction = fraction.add(increment);
            int elapsed = 0;
            while (fraction.compareTo(unit) >= 0) {
                fraction = fraction.subtract(unit);
                elapsed++;
            }
            return elapsed;
        }
    }

    void tick(World world) {
        int due = clock.advance(world.getTps());
        if (history == null) {
            history = SignalHistory.of(world);
            var notes = SignalInputs.takeOver(world);
            if (notes != null) {
                history.load(notes);
                // The server says nothing about blocks that were loaded before this copy of the mod.
                BlockEntities.visitLoaded(world, BlockModule.BlockStateInfo.getComponentType(), SignalSystem::join);
                // Machines tick next, and must find their inputs settled.
                due = Math.max(1, due);
            }
        }
        for (int n = due; n > 0; n--) {
            steps++;
            // Carts roll on what the last step decided. Every detector then sees them in one place.
            carts.step(world);
            bearings.turned(world, edits);
            boolean terrainChanged = false;
            for (Circuit circuit : circuits) {
                if (circuit.terrain.changed(world, edits)) {
                    touch(circuit);
                    terrainChanged = true;
                }
            }
            fittings.refresh(world, edits);
            boundary.refresh(world, edits, terrainChanged);
            wake();
            LongOpenHashSet found = new LongOpenHashSet();
            boundary.findPlain(world, found);
            if (!found.isEmpty()) {
                boundary.refresh(world, found, false);
                wake();
                edits.addAll(found);
            }
            if (!timers.isEmpty()) {
                advanceTimers(world);
            }
            if (!edits.isEmpty()) {
                sample(world);
            } else if (unsettled() || !controls.isEmpty() || !outputs.isEmpty()) {
                stepSignals(world, new LongOpenHashSet());
            }
            rails.step(world, this);
            // A source returning on this very step takes priority over a pending shutoff.
            for (int i = 0; i < dueLamps.size(); i++) {
                long pos = dueLamps.getLong(i);
                if (input(pos) == 0) {
                    Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), Blocks.DEFAULT_STATE);
                }
            }
            dueLamps.clear();
            Pistons.step(world);
            pulse.refresh(world, this);
            risers.pulse(world);
            if (steps % STEPS_PER_SECOND == 0) {
                risers.refresh(world);
            }
            // See one committed picture, including lamps, wires and every control's latest state.
            // A pulse can only change a future step, independent of the order of the observers.
            for (Part control : observers) {
                if (control.logic.observe(world, this, control.pos, control.normal)) {
                    long pos = control.pos;
                    BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                }
            }
            observers.clear();
        }
    }

    /** Expire all sources before sampling. A replacement at the same position has its own clock. */
    private void advanceTimers(World world) {
        var it = timers.long2ObjectEntrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            long pos = entry.getLongKey();
            SignalTimer timer = entry.getValue();
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            if (SignalTimer.at(world, x, y, z) != timer) {
                it.remove();
                continue;
            }
            if (boundary.sleeping(pos)) {
                continue;
            }
            BlockEntities.markChanged(world, x, y, z);
            if (--timer.remaining > 0) {
                continue;
            }
            SignalPart part = SignalPart.of(Blocks.type(world, x, y, z));
            if (part != null && part.wooden && TargetContacts.resting(world, pos)) {
                timer.remaining = part.pulse();
                continue;
            }
            it.remove();
            if (part != null && part.button) {
                Blocks.setState(world, x, y, z, SwitchAppearance.move(Blocks.state(world, x, y, z), false));
                LeverInteraction.sound(world, x, y, z, "Release");
                changed(pos);
            } else {
                dueLamps.add(pos);
            }
        }
    }

    /** A cell keeps one port plane per real piece. Only planes that share an edge are soldered. */
    private static final class Surface {
        final RotationTuple rotation;
        final int installed;
        final int active;
        final Part[] planes;
        final boolean joined;
        // Local, ordinal-sorted tangent bits used by the model for the single-plane case.
        final int[] arms = new int[4];

        Surface(long pos, RotationTuple rotation, int installed, int active) {
            this.rotation = rotation;
            this.installed = installed;
            this.active = active;
            joined = active != 3 && active != 12 && active != 48 && Integer.bitCount(active) > 1;
            planes = new Part[Integer.bitCount(installed)];
            int n = 0;
            for (Direction d : Direction.ALL) {
                int bit = SurfaceWires.bit(d);
                if ((installed & bit) == 0) {
                    continue;
                }
                Direction normal = SurfaceWires.turn(rotation, d).opposite();
                var face = RotationTuple.get(Blocks.rotationFacing(normal));
                Part panel = new Part(pos, false, false, face, null);
                panel.surface = this;
                panel.mount = bit;
                panel.dormant = (active & bit) == 0;
                planes[n++] = panel;
                if (planes.length == 1) {
                    int k = 0;
                    for (Direction local : Direction.ALL) {
                        if (local.axis() != d.axis()) {
                            Direction tangent = SurfaceWires.turn(rotation, local);
                            for (int i = 0; i < 4; i++) {
                                if (panel.sides[i] == tangent) {
                                    arms[k++] = 1 << i;
                                }
                            }
                        }
                    }
                }
            }
        }

        static boolean same(@Nullable Surface a, @Nullable Surface b) {
            return a == b || a != null && b != null && a.installed == b.installed
                && a.active == b.active && a.rotation.index() == b.rotation.index();
        }

        @Nullable
        Part plane(Direction normal) {
            for (Part panel : planes) {
                if (!panel.dormant && panel.normal == normal) {
                    return panel;
                }
            }
            return null;
        }

        int level() {
            int highest = 0;
            for (Part panel : planes) {
                highest = Math.max(highest, panel.level);
            }
            return highest;
        }

        // A receiver fixed to a surface reads its own line. Full blocks touch all exposed leads.
        int toward(Direction side, @Nullable Direction normal, boolean through) {
            int highest = 0;
            for (Part panel : planes) {
                if (panel.touches(side, normal) && (!through || panel.pointsAt(side))) {
                    highest = Math.max(highest, panel.level);
                }
            }
            return highest;
        }

        /** For a simple inside bend, only draw the two leads actually leaving the fold. */
        private String bend(boolean powered) {
            if (planes.length != 2 || planes[0].normal.axis() == planes[1].normal.axis()) {
                return "";
            }
            int ends = 0, inlets = 0;
            for (int i = 0; i < 2; i++) {
                Part panel = planes[i];
                Direction away = planes[1 - i].normal;
                int drawn = panel.mask | panel.terminals;
                for (int arm = 0; arm < panel.sides.length; arm++) {
                    if ((drawn & 1 << arm) == 0) {
                        continue;
                    }
                    Direction side = panel.sides[arm];
                    if (side == away) {
                        ends |= 1 << i;
                        if ((panel.incoming & 1 << arm) != 0) {
                            inlets |= 1 << i;
                        }
                    } else if (side != away.opposite()) {
                        return ""; // The other axis needs the branching terminal.
                    }
                }
            }
            // Planes are in local support-bit order even when this elbow is on a wall.
            // The default two-ended clip feeds from the first plane. A reversal or
            // equal supplies need a different clip even if the strength is unchanged.
            int defaultInlets = ends == 3 ? 1 : 0;
            return powered && inlets != defaultInlets ? "_" + ends + "_" + inlets : "_" + ends;
        }

        String state() {
            if (planes.length > 1) {
                int live = 0;
                for (Part face : planes) {
                    if (face.level > 0) {
                        live |= face.mount;
                    }
                }
                if (live == 0) {
                    return "D" + installed + bend(false);
                }
                boolean parallel = installed == 3 || installed == 12 || installed == 48;
                return "P" + installed + (parallel && live != installed ? "_" + live : bend(true));
            }
            Part only = planes[0];
            int drawn = only.mask | only.terminals;
            int code = 0;
            for (int i = 3; i >= 0; i--) {
                int digit = (drawn & arms[i]) == 0 ? 0 : (only.incoming & arms[i]) == 0 ? 1 : 2;
                code = only.level == 0 ? code * 2 + Math.min(1, digit) : code * 3 + digit;
            }
            return (only.level == 0 ? "F" : "L") + installed + "_" + code;
        }
    }

    /** One wire lies flat on its support. The side mask follows that plane's local axes. */
    private static final class Part {
        final long pos;
        Circuit circuit;
        int slot;
        final boolean source;
        final Direction normal;
        final Direction[] sides = new Direction[4];
        final Part[] links = new Part[4];
        final boolean on;
        final SignalLogic logic;
        final boolean eye;
        final Source provider;
        boolean floorSensor;
        Output output;
        // The arms that lead somewhere, and those among them that lead to more wiring. Only the second
        // kind turns a line. A powered block beside a cable takes a lead but no direction.
        int mask;
        int route;
        /** The player's choice for a wire on its own: no arms, so it powers only its block. */
        boolean dot;
        int rise;
        int uphillOnly;
        int terminals;
        int level;
        // A crossing's local east/west line never shares the north/south maximum.
        int across;
        boolean crossing;
        boolean junction;
        int closed;
        SignalCable cable;
        Surface surface;
        int mount;
        boolean dormant;
        int incoming;
        int animatedLevel;
        int rear;
        int measuredRear;
        int left;
        int right;
        boolean through;

        Part(long pos, boolean source, boolean on, RotationTuple rotation, SignalLogic logic) {
            this.pos = pos;
            this.source = source;
            this.on = on;
            this.logic = logic;
            provider = null;
            normal = Direction.of(Blocks.rotate(rotation, 0, 1, 0));
            eye = logic != null && logic.kind == Kind.OBSERVER;
            for (int i = 0; i < sides.length; i++) {
                Direction d = SignalPart.LOCAL[i];
                sides[i] = Direction.of(Blocks.rotate(rotation, d.dx, d.dy, d.dz));
            }
        }

        /** Shared outputs specify a world face and have no switch mount or surface leads. */
        Part(long pos, Source provider) {
            this.pos = pos;
            this.provider = provider;
            source = true;
            on = false;
            logic = null;
            eye = false;
            normal = null;
        }

        long support() {
            return BlockPos.offset(pos, normal.opposite());
        }

        Direction front() { return sides[2]; }
        // Looking along the output (+Z), the player's left is local +X.
        Direction leftFace() { return sides[1]; }
        Direction rightFace() { return sides[3]; }

        int strongest() {
            return surface == null ? Math.max(level, across) : surface.level();
        }

        boolean touches(Direction side, @Nullable Direction plane) {
            return !dormant && normal != side && (plane == null || plane.axis() == side.axis() || plane == normal);
        }

        /** This arm turns into another plane of the same cell, sharing its level. */
        boolean folds(Direction side) {
            return surface != null && surface.joined && surface.plane(side.opposite()) != null;
        }

        /** As above for a neighbour. A switch feeds any run beside it, except one on the opposite plane. */
        boolean touches(Direction side, Part other) {
            return touches(side, other.toggle() && other.normal.axis() != normal.axis() ? null : other.normal);
        }

        /** Two adjacent edge contacts must share a mounting plane. A full block has no such limit. */
        boolean meets(Part other, Direction side) {
            return !flat() || !other.flat() || normal == other.normal
                || normal.axis() == side.axis() || other.normal.axis() == side.axis()
                || (toggle() || other.toggle()) && normal.axis() != other.normal.axis();
        }

        /** A lever or button. Its base reaches the floor beside the wall it is on. */
        private boolean toggle() {
            return source && logic == null && provider == null;
        }

        private boolean flat() {
            return normal != null && (logic == null || logic.directional() || logic.kind == Kind.PLATE);
        }

        /** Sends its signal straight at one neighbour, or a latch at two. */
        boolean aims() { return eye || logic != null && logic.directional(); }

        boolean selector() { return cable != null && cable.selector(); }
        boolean bundle() { return cable != null && cable.kind == SignalCable.Kind.BUNDLE; }
        boolean bitwise() { return logic != null && logic.kind == Kind.BUNDLED_GATE; }
        boolean routed() { return crossing || junction || selector(); }
        boolean plainWire() { return !source && !routed() && cable == null; }

        /** A selector reads a bundle at its back. Only a tap has an ordinary front terminal. */
        boolean compatible(Part other, Direction side) {
            if (bitwise()) {
                return other.bundle() && connects(side) && normal == other.normal;
            }
            if (other.bitwise()) {
                return other.compatible(this, side.opposite());
            }
            if (selector()) {
                return side == front().opposite() ? other.bundle()
                    : side == front() && cable.kind == SignalCable.Kind.TAP && other.cable == null;
            }
            if (other.selector()) {
                return other.compatible(this, side.opposite());
            }
            if (bundle() || other.bundle()) {
                return cable != null && other.cable != null;
            }
            return cable == null || other.cable == null || cable.channel == other.cable.channel;
        }

        boolean accepts(Direction side) {
            if (selector()) {
                return side == front().opposite() || side == front() && cable.kind == SignalCable.Kind.TAP;
            }
            if (!routed()) {
                return true;
            }
            for (int i = 0; i < sides.length; i++) {
                if (sides[i] == side) {
                    return (closed & (1 << i)) == 0;
                }
            }
            return false;
        }

        /** Only the conductor touched by this edge can change. */
        void offer(Direction side, int strength, ArrayDeque<Part> queue) {
            if (source || !accepts(side) || selector() || bundle()) {
                return;
            }
            raise(side, strength, queue);
        }

        private void raise(Direction side, int strength, ArrayDeque<Part> queue) {
            if (dormant) {
                return;
            }
            if (surface != null && surface.joined) {
                if (strength > level) {
                    for (Part panel : surface.planes) {
                        if (!panel.dormant) {
                            panel.level = strength;
                            queue.addLast(panel);
                        }
                    }
                }
            } else if (crossing && side.axis() == leftFace().axis()) {
                if (strength > across) {
                    across = strength;
                    queue.addLast(this);
                }
            } else if (strength > level) {
                level = strength;
                queue.addLast(this);
            }
        }

        /** Ordinary wire loses a level per step. The insulated conductors preserve their input. */
        int offerTo(Direction side, Part next) {
            if (uphillOnly != 0) {
                for (int i = 0; i < sides.length; i++) {
                    if (side == sides[i] && (uphillOnly & 1 << i) != 0) {
                        return 0;
                    }
                }
            }
            int strength = powerTo(side);
            return source || selector() || next.cable != null ? strength : strength - 1;
        }

        void changedChannels(int raised, ArrayDeque<Part> queue) {
            level = Math.max(level, raised);
            if (bundle() && !cable.queued) {
                cable.queued = true;
                queue.addLast(this);
            }
        }

        int inputChannels(int index) {
            Part input = links[index];
            return input == null ? 0 : input.cable.mask();
        }

        /** Propagate each changed colour across compatible links. A bundle's maximum only lights
         * its jacket and must never be used as a channel value or an ordinary output. */
        void send(Part next, Direction side, ArrayDeque<Part> queue) {
            if (next.cable != null && next.cable.multi()) {
                if (cable != null && !selector()) {
                    int raised = next.cable.receive(cable, level);
                    if (raised > 0) {
                        next.changedChannels(raised, queue);
                    }
                }
            } else if (bundle()) {
                // Either an insulated lead or a tap takes just its own colour.
                next.raise(side.opposite(), cable.read(next.cable.channel, 0), queue);
            } else {
                next.offer(side.opposite(), offerTo(side, next), queue);
            }
        }

        int powerTo(Direction side) {
            if (output != null) return output.toward(side);
            if (crossing && side.axis() == leftFace().axis()) {
                return across;
            }
            if (logic != null && logic.kind == Kind.LATCH && side == front().opposite()) {
                return logic.rearOutput();
            }
            return emits(side) ? level : 0;
        }

        boolean emits(Direction side) {
            if (bitwise()) {
                return false;
            }
            if (bundle() || selector()) {
                return cable.kind == SignalCable.Kind.TAP && side == front();
            }
            if (routed()) {
                return accepts(side);
            }
            if (output != null) {
                return output.emits(side);
            }
            if (logic == null || logic.kind == Kind.PLATE || logic.kind == Kind.DAYLIGHT) {
                return true;
            }
            if (eye) {
                return side == normal.opposite();
            }
            return logic.kind == Kind.TORCH ? side != normal.opposite() : side == front();
        }

        boolean connects(Direction side) {
            if (routed()) {
                return accepts(side);
            }
            if (output != null || eye) {
                return emits(side);
            }
            if (logic != null && logic.gate()) {
                return side == front() || (logic.gateRear() || logic.kind == Kind.LATCH) && side == front().opposite()
                    || logic.gateSides() && (side == leftFace() || side == rightFace());
            }
            return logic == null || logic.kind != Kind.REPEATER || side.axis() == front().axis();
        }

        long drivenBlock() {
            if (logic == null || logic.kind == Kind.PLATE || eye) {
                return support();
            }
            return BlockPos.offset(pos, logic.kind == Kind.TORCH ? Direction.UP : front());
        }

        /** Signal Wire on its own reaches every way or none. With one connection it runs straight on. */
        int ends() {
            if (route == 0) return dot ? 0 : 15;
            return Integer.bitCount(route) == 1 ? route | (route << 2 | route >> 2) & 15 : route;
        }

        /** Whether some piece here has no connection, so that being a dot makes a difference. */
        boolean lone() {
            if (!plainWire()) return false;
            if (surface == null) return route == 0;
            for (Part panel : surface.planes) {
                if (!panel.dormant && panel.route == 0) return true;
            }
            return false;
        }

        /** A line with one connection continues straight into the block at its other end. */
        boolean pointsAt(Direction face) {
            if (bundle() || selector()) {
                return emits(face);
            }
            if (routed()) {
                return accepts(face);
            }
            if (face == normal.opposite()) {
                return true;
            }
            for (int i = 0; i < sides.length; i++) {
                if (cable == null) {
                    if (sides[i] == face) return (terminals & 1 << i) != 0;
                } else if (sides[i] == face && (route == 0 || (route & (1 << i)) != 0 || route == (1 << ((i + 2) % 4)))) {
                    terminals |= 1 << i;
                    return true;
                }
            }
            return false;
        }

        String wireState() {
            if (surface != null) {
                return surface.state();
            }
            if (cable != null) {
                return cable.state(mask | terminals, rise, level);
            }
            if (crossing) {
                return level > 0 ? (across > 0 ? "Both" : "Along") : (across > 0 ? "Across" : Blocks.DEFAULT_STATE);
            }
            if (junction) {
                return closed == 0 && level == 0 ? Blocks.DEFAULT_STATE : (level == 0 ? "Dark" : "Live") + (15 ^ closed);
            }
            int drawn = mask | terminals;
            if (drawn == 0 && level == 0) {
                return Blocks.DEFAULT_STATE;
            }
            String band = level == 0 ? "Dark" : level <= 5 ? "Low" : level <= 10 ? "Warm" : "Bright";
            return band + drawn + (rise == 0 ? "" : "Up" + rise) + (incoming == 0 ? "" : "From" + incoming);
        }
    }

    // Everything a part can act on: across a face, around an edge, and through one solid block.
    private static final int EDGES = 18;
    private static final int OTHERS = 24;
    private static final int[][] REACH = reach();

    /** The last one is a part's own cell. A wireless receiver can power the block that it reads. */
    private static int[][] reach() {
        int[][] cells = new int[OTHERS + 1][];
        int n = 0;
        for (Direction d : Direction.ALL) {
            cells[n++] = new int[] {d.dx, d.dy, d.dz};
        }
        for (Direction a : Direction.ALL) {
            for (Direction b : Direction.ALL) {
                if (a.axis() < b.axis()) {
                    cells[n++] = new int[] {a.dx + b.dx, a.dy + b.dy, a.dz + b.dz};
                }
            }
        }
        for (Direction d : Direction.ALL) {
            cells[n++] = new int[] {2 * d.dx, 2 * d.dy, 2 * d.dz};
        }
        cells[n] = new int[3];
        return cells;
    }

    private static long reach(long pos, int index) {
        int[] d = REACH[index];
        return BlockPos.offset(pos, d[0], d[1], d[2]);
    }

    /** A block never carries power from one wire to another, so two wires a block apart are separate. */
    private static boolean related(Part a, Part b, int index) {
        return index < EDGES || a.source || b.source;
    }

    /**
     * Parts within reach of each other, whatever the terrain between them. Nothing outside a
     * circuit can change a level inside it, so each one is solved on its own. One circuit may hold
     * several separate lines. That costs a little time and never changes a result.
     */
    private static final class Circuit {
        final ArrayList<Part> parts = new ArrayList<>();
        /** Every receiver in reach. Some may be gone, or have lost the part that reached them. */
        final LongOpenHashSet machines = new LongOpenHashSet();
        final LongOpenHashSet driven = new LongOpenHashSet();
        final SignalTerrain terrain = new SignalTerrain();
        List<SurfaceRisers.Strip> strips = new ArrayList<>();
        /** A part has left since the last walk, so this may now be more than one circuit. */
        boolean loose;
        long walkedAt = Long.MIN_VALUE / 2;
        long solvedAt;
        long solves;

        void add(Part part) {
            part.circuit = this;
            part.slot = parts.size();
            parts.add(part);
        }

        void remove(Part part) {
            Part last = parts.removeLast();
            if (last != part) {
                parts.set(part.slot, last);
                last.slot = part.slot;
            }
            loose = true;
        }
    }

    private void touch(Circuit circuit) {
        touched.add(circuit);
    }

    private boolean unsettled() {
        return !touched.isEmpty() || !looseMachines.isEmpty() || !looseStrips.isEmpty();
    }

    /** Put a part in place of another, either of which can be absent. */
    private void install(long pos, @Nullable Part old, @Nullable Part next) {
        if (next == null) {
            parts.remove(pos);
        } else {
            parts.put(pos, next);
        }
        if (old != null && next != null && old.source == next.source) {
            next.circuit = old.circuit;
            next.slot = old.slot;
            next.circuit.parts.set(next.slot, next);
            touch(next.circuit);
            return;
        }
        if (old != null) {
            old.circuit.remove(old);
            touch(old.circuit);
            if (old.circuit.parts.isEmpty()) {
                looseMachines.addAll(old.circuit.machines);
                release(old.circuit, looseStrips);
                circuits.remove(old.circuit);
                touched.remove(old.circuit);
            }
        }
        if (next != null) {
            Circuit home = null;
            for (int i = 0; i < OTHERS; i++) {
                Part other = parts.get(reach(pos, i));
                if (other != null && other.circuit != home && related(next, other, i)) {
                    home = home == null ? other.circuit : merge(home, other.circuit);
                }
            }
            if (home == null) {
                home = new Circuit();
                circuits.add(home);
            }
            home.add(next);
            findMachines(pos, home);
            touch(home);
        }
    }

    private Circuit merge(Circuit a, Circuit b) {
        Circuit large = a.parts.size() >= b.parts.size() ? a : b, small = large == a ? b : a;
        for (Part part : small.parts) {
            large.add(part);
        }
        large.machines.addAll(small.machines);
        large.driven.addAll(small.driven);
        large.strips.addAll(small.strips);
        large.loose |= small.loose;
        large.solves = Math.max(large.solves, small.solves);
        circuits.remove(small);
        touched.remove(small);
        touch(large);
        return large;
    }

    /** Forget what this circuit powered through blocks and collect the strips it drew. */
    private void release(Circuit circuit, List<SurfaceRisers.Strip> worn) {
        for (long pos : circuit.driven) {
            poweredMounts.remove(pos);
        }
        circuit.driven.clear();
        worn.addAll(circuit.strips);
        circuit.strips = new ArrayList<>();
    }

    /** Separate the lines left by a removal. A long line is walked less often, as it costs more. */
    private void split(Circuit circuit, List<Circuit> pieces) {
        if (!circuit.loose || steps - circuit.walkedAt < (circuit.parts.size() > 4096 ? 200 : 20)) {
            pieces.add(circuit);
            return;
        }
        int first = pieces.size();
        for (Part seed : circuit.parts) {
            if (seed.circuit != circuit) {
                continue;
            }
            Circuit piece = new Circuit();
            piece.walkedAt = steps;
            piece.solves = circuit.solves;
            piece.add(seed);
            for (int n = 0; n < piece.parts.size(); n++) {
                Part part = piece.parts.get(n);
                for (int i = 0; i < OTHERS; i++) {
                    Part other = parts.get(reach(part.pos, i));
                    if (other != null && other.circuit == circuit && related(part, other, i)) {
                        piece.add(other);
                    }
                }
            }
            pieces.add(piece);
            circuits.add(piece);
        }
        circuits.remove(circuit);
        for (Circuit piece : pieces.subList(first, pieces.size())) {
            if (pieces.size() == first + 1) {
                piece.machines.addAll(circuit.machines);
            } else {
                for (Part part : piece.parts) {
                    findMachines(part.pos, piece);
                }
            }
        }
    }

    /** List the receivers a part can reach, including through any other space a large one fills. */
    private void findMachines(long pos, Circuit circuit) {
        for (int i = 0; i < REACH.length; i++) {
            long at = reach(pos, i);
            if (machines.containsKey(at)) {
                circuit.machines.add(at);
            }
            if (covered.containsKey(at)) {
                circuit.machines.add(covered.get(at));
            }
        }
    }

    /** A receiver changes the leads drawn beside it and the inputs read from every circuit in reach. */
    private void install(long pos, @Nullable Machine old, @Nullable Machine next) {
        if (next == null) {
            machines.remove(pos);
        } else {
            machines.put(pos, next);
        }
        looseMachines.add(pos);
        if (old != null) {
            for (long space : old.spaces) {
                if (covered.get(space) == pos) covered.remove(space);
            }
            touchAround(pos, old, false);
        }
        if (next != null) {
            for (long space : next.spaces) {
                if (space != pos) covered.put(space, pos);
            }
            touchAround(pos, next, true);
        }
    }

    private void touchAround(long pos, Machine machine, boolean joins) {
        for (long space : machine.spaces) {
            for (int i = 0; i < REACH.length; i++) {
                Part part = parts.get(reach(space, i));
                if (part != null) {
                    touch(part.circuit);
                    if (joins) part.circuit.machines.add(pos);
                }
            }
        }
    }

    private static long[] spaces(World world, long pos, Receiver receiver) {
        return switch (receiver) {
            case SignalInputs.Tall ignored -> new long[] {pos, BlockPos.offset(pos, Direction.UP)};
            case SignalInputs.Filling filling -> filling.spaces(world, pos);
            default -> new long[] {pos};
        };
    }

    /** Re-read only cells whose block, rotation or switch position could have changed. */
    private void sample(World world) {
        long[] pending = edits.toLongArray();
        edits.clear();
        Arrays.sort(pending);
        LongOpenHashSet fresh = new LongOpenHashSet();
        for (long pos : pending) {
            if (boundary.awaiting(pos)) {
                continue;
            }
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            BlockType type = Blocks.type(world, x, y, z);
            SignalPart part = SignalPart.of(type);
            Part old = parts.get(pos);
            rails.sample(world, pos, type);
            Surface surface = null;
            if (part != null && SurfaceWires.ITEM.equals(Blocks.withoutState(type).getId())) {
                var data = SurfaceWires.at(world, x, y, z);
                if (data == null) {
                    // The section can arrive before its components are available.
                    edits.add(pos);
                    continue;
                }
                var rotation = Blocks.rotation(world, x, y, z);
                int active = data.refresh(world, pos, rotation);
                if (data.faces() == 0) {
                    // A lost backing can leave one ordinary wire. Read its restored
                    // block and rotation in this solve, without a one-step power cut.
                    type = Blocks.type(world, x, y, z);
                    part = SignalPart.of(type);
                } else {
                    surface = new Surface(pos, rotation, data.faces(), active);
                }
            }
            SignalLogic logic = Blocks.template(type, SignalLogic.type) == null ? null : SignalLogic.at(world, x, y, z);
            Source provider = logic == null ? SignalOutputs.source(type) : null;
            if (logic != null) {
                Part next = new Part(pos, true, false, Blocks.rotation(world, x, y, z), logic);
                if (old == null || old.logic != logic || !Arrays.equals(old.sides, next.sides)) {
                    controls.put(pos, next);
                    install(pos, old, next);
                }
            } else if (provider != null) {
                if (old == null || old.provider != provider) {
                    Part next = new Part(pos, provider);
                    next.floorSensor = Blocks.template(type, SignalSensor.type) != null;
                    outputs.put(pos, next);
                    install(pos, old, next);
                }
            } else if (part != null) {
                String state = Blocks.state(world, x, y, z);
                boolean on = part.source() && SwitchAppearance.powered(state);
                if (on && part.button) {
                    // A copied block can have the pressed picture without a live timer.
                    SignalTimer button = SignalTimer.at(world, x, y, z);
                    if (button == null || button.remaining <= 0) {
                        state = SwitchAppearance.move(state, false);
                        Blocks.setState(world, x, y, z, state);
                        on = false;
                    } else {
                        track(pos, button);
                    }
                }
                Part next = surface == null ? new Part(pos, part.source(), on, Blocks.rotation(world, x, y, z), null)
                    : surface.planes[0];
                next.crossing = part.crossing;
                next.junction = part.junction;
                if (next.plainWire() && !part.cable()) {
                    SignalPart saved = BlockEntities.get(SignalPart.type, world, x, y, z);
                    next.dot = saved != null && saved.dot;
                    if (surface != null) for (Part panel : surface.planes) panel.dot = next.dot;
                }
                if (part.cable()) {
                    next.cable = new SignalCable(part, part.selector() ? BlockEntities.get(SignalPart.type, world, x, y, z) : null);
                }
                if (part.junction) {
                    SignalPart saved = BlockEntities.get(SignalPart.type, world, x, y, z);
                    next.closed = saved == null ? 0 : saved.closed;
                }
                if (old == null || old.logic != null || old.provider != null || old.source != next.source
                        || old.crossing != next.crossing || old.junction != next.junction || old.closed != next.closed
                        || !SignalCable.same(old.cable, next.cable) || !Surface.same(old.surface, next.surface)
                        || old.on != next.on || old.dot != next.dot || !Arrays.equals(old.sides, next.sides)
                        || !state.equals(old.source ? SwitchAppearance.connect(state, old.mask) : old.wireState())) {
                    install(pos, old, next);
                }
            } else if (old != null) {
                install(pos, old, (Part) null);
            }
            if (logic == null && old != null && old.logic != null) {
                controls.remove(pos);
            }
            if (provider == null && old != null && old.provider != null) {
                outputs.remove(pos);
            }
            if (old != null && old != parts.get(pos)) {
                pulse.forget(pos);
            }
            Receiver receiver = SignalInputs.receiver(type);
            boolean landed = landings.containsKey(pos);
            int brought = landings.remove(pos);
            if (receiver != null && boundary.ignores(type, pos)) {
                // Nothing here can reach it, so its power has just gone.
                if (brought != 0) receiver.changed(world, x, y, z, brought & SignalInputs.MAX, 0);
                receiver = null;
            }
            bearings.trackRotation(world, pos, part != null || logic != null || receiver instanceof Directional);
            if (receiver == null) {
                Machine previous = machines.get(pos);
                if (previous != null) {
                    install(pos, previous, (Machine) null);
                }
            } else {
                Direction front = receiver instanceof Directional
                    ? Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1)) : null;
                Machine previous = machines.get(pos);
                var owner = BlockEntities.get(BlockModule.BlockStateInfo.getComponentType(), world, x, y, z);
                long[] spaces = spaces(world, pos, receiver);
                if (landed || previous == null || previous.receiver != receiver || previous.front != front || previous.owner.get() != owner
                        || !Arrays.equals(previous.spaces, spaces)) {
                    install(pos, previous, new Machine(receiver, front, new WeakReference<>(owner), spaces));
                    // Restore only a verified previous reading before a relay samples this step.
                    // Replacements have no such history and start at zero.
                    boundary.restoreInput(pos, inputs);
                    if (landed && brought == 0) inputs.remove(pos);
                    else if (landed) inputs.put(pos, brought);
                    fresh.add(pos);
                }
            }
        }
        stepSignals(world, fresh);
    }

    private void stepSignals(World world, LongOpenHashSet fresh) {
        // Sample in position order, including zero outputs. Publish levels only after all sources
        // have sampled the previous step. A face change also changes the visible wire connections.
        for (Part part : outputs.values()) {
            long pos = part.pos;
            if (boundary.awaiting(pos)) {
                continue;
            }
            Output output = part.provider.sample(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            if (!output.equals(part.output)) {
                part.output = output;
                touch(part.circuit);
            }
        }
        advanceControls(world);
        if (unsettled()) {
            settle(world, fresh);
        }
        for (Part control : controls.values()) {
            if (control.logic.sleeping()) {
                continue;
            }
            readControl(world, control, control.circuit.solvedAt == steps);
            if (control.eye) {
                observers.add(control);
            }
        }
    }

    private void advanceControls(World world) {
        boolean sampledFeet = false;
        for (Part part : controls.values()) {
            SignalLogic logic = part.logic;
            if (logic.sleeping(boundary, part.pos)) {
                continue;
            }
            if (logic.kind == Kind.DAYLIGHT) {
                int x = BlockPos.x(part.pos), y = BlockPos.y(part.pos), z = BlockPos.z(part.pos);
                if (logic.daylight(world, x, y, z, steps % STEPS_PER_SECOND == 0)) {
                    BlockEntities.markChanged(world, x, y, z);
                    touch(part.circuit);
                }
                continue;
            }
            boolean plate = logic.kind == Kind.PLATE;
            if (plate && !sampledFeet && logic.remaining() <= 1) {
                PlateContacts.sample(world, pressed);
                sampledFeet = true;
            }
            boolean loaded = plate && (pressed.contains(part.pos)
                || logic.wooden && logic.remaining() <= 1 && PlateContacts.loaded(world, part.pos));
            if (logic.advance(loaded)) {
                int x = BlockPos.x(part.pos), y = BlockPos.y(part.pos), z = BlockPos.z(part.pos);
                BlockEntities.markChanged(world, x, y, z);
                // Latch and bundle outputs can change without a change in scalar strength.
                if (part.level != logic.output() || logic.kind == Kind.LATCH || part.bitwise()) {
                    touch(part.circuit);
                    if (plate) {
                        LeverInteraction.sound(world, x, y, z, logic.output() == 0 ? "Release" : "Press");
                    }
                }
            }
        }
    }

    @Nullable
    private static SignalReadings.Reading reading(World world, long pos) {
        return SignalReadings.read(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), SignalReadings.Kind.AUTO);
    }

    private void readControl(World world, Part part, boolean dirty) {
        long pos = part.pos;
        SignalLogic logic = part.logic;
        int rear = part.rear;
        // A storage or machine reading can change without a wiring edit. Empty is a valid reading.
        if (logic.kind == Kind.COMPARATOR) {
            Direction back = part.front().opposite();
            long behind = BlockPos.offset(pos, back);
            // Only an explicit analog reading can override a source's settled face.
            Part source = parts.get(behind);
            if (source != null && source.output != null && source.output.comparator() >= 0) {
                rear = source.output.comparator();
            } else if (source == null) {
                SignalReadings.Reading measured = reading(world, behind);
                if (measured == null && rear < SignalInputs.MAX && part.through) {
                    measured = reading(world, BlockPos.offset(behind, back));
                }
                if (measured != null) {
                    rear = measured.level();
                }
            }
        }
        part.measuredRear = rear;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        boolean scheduled = logic.sample(rear, part.left, part.right);
        if (scheduled) {
            BlockEntities.markChanged(world, x, y, z);
        }
        if (dirty || scheduled || logic.travelling()) {
            String current = Blocks.state(world, x, y, z);
            String state = logic.appearance(current, part.mask, rear, part.left, part.right);
            if (!current.equals(state)) {
                Blocks.setState(world, x, y, z, state);
            }
        }
    }

    private int sideInput(Part part, Direction side) {
        Part adjacent = parts.get(BlockPos.offset(part.pos, side));
        if (adjacent == null) {
            return 0;
        }
        boolean counts = adjacent.logic != null && adjacent.logic.repeaterOrComparator();
        // Only a repeater or comparator locks a repeater. A comparator also weighs wire, the Signal Source
        // and every part that aims its output here. A switch, torch, plate or sensor only sheds power sideways.
        if (part.logic.kind == Kind.COMPARATOR) {
            if (adjacent.surface != null) {
                return adjacent.surface.toward(side.opposite(), part.normal, false);
            }
            counts |= !adjacent.source || adjacent.provider == SignalsPlugin.SOURCE || adjacent.aims()
                || adjacent.output != null && adjacent.output.face() != null;
        }
        return counts && part.meets(adjacent, side) ? adjacent.powerTo(side.opposite()) : 0;
    }

    /** The strongest signal aimed at this block. Wire, switches and torches beside it don't count. */
    int aimed(long pos) {
        int level = 0;
        for (Direction side : Direction.ALL) {
            Part part = parts.get(BlockPos.offset(pos, side));
            if (part != null && part.aims()) level = Math.max(level, part.powerTo(side.opposite()));
        }
        return level;
    }

    /** Signal Wire runs a machine only if an end points into it or it is the block under the wire. */
    private int readFace(World world, long pos, Direction side) {
        long at = BlockPos.offset(pos, side);
        Part adjacent = parts.get(at);
        if (adjacent != null) {
            Part receiver = controls.get(pos);
            if (adjacent.surface != null) {
                return adjacent.surface.toward(side.opposite(), receiver == null ? null : receiver.normal, receiver == null);
            }
            if (receiver == null && adjacent.plainWire() && !adjacent.pointsAt(side.opposite())) {
                return 0;
            }
            return receiver == null || receiver.meets(adjacent, side) ? adjacent.powerTo(side.opposite()) : 0;
        }
        int level = poweredMounts.get(at);
        for (Direction d : Direction.ALL) {
            Part wire = parts.get(BlockPos.offset(at, d));
            if (wire != null && !wire.source && wire.circuit.terrain.conducts(world, at)) {
                if (wire.surface != null) {
                    level = Math.max(level, wire.surface.toward(d.opposite(), null, true));
                } else if (wire.pointsAt(d.opposite())) {
                    level = Math.max(level, wire.powerTo(d.opposite()));
                }
            }
        }
        return level;
    }

    private void drive(World world, Circuit circuit, long driven, int level) {
        if (!parts.containsKey(driven) && circuit.terrain.conducts(world, driven)) {
            circuit.driven.add(driven);
            if (level > poweredMounts.get(driven)) {
                poweredMounts.put(driven, level);
            }
        }
    }

    private void settle(World world, LongOpenHashSet fresh) {
        solves++;
        LongOpenHashSet targets = looseMachines;
        looseMachines = new LongOpenHashSet();
        targets.addAll(fresh);
        List<SurfaceRisers.Strip> worn = looseStrips;
        looseStrips = new ArrayList<>();
        List<Circuit> work = new ArrayList<>();
        for (Circuit circuit : touched) {
            circuit.machines.removeIf((long pos) -> !machines.containsKey(pos));
            targets.addAll(circuit.machines);
            release(circuit, worn);
            split(circuit, work);
        }
        touched.clear();
        for (Circuit circuit : work) {
            circuit.solves++;
            circuit.solvedAt = steps;
            solve(world, circuit);
        }
        Long2IntOpenHashMap next = new Long2IntOpenHashMap();
        long[] order = targets.toLongArray();
        Arrays.sort(order);
        for (long pos : order) {
            Machine machine = machines.get(pos);
            if (machine == null) {
                next.put(pos, 0);
            } else if (!boundary.defer(pos, inputs, fresh)) {
                int faces = readMachine(world, pos, machine);
                next.put(pos, faces);
                boundary.remember(world, pos, faces);
            }
        }
        for (Circuit circuit : work) {
            readInputs(world, circuit);
        }
        if (AUDIT) {
            audit(world, next);
        }
        risers.begin(worn);
        for (Circuit circuit : work) {
            draw(world, circuit);
        }
        risers.finish(world, worn);
        // Publish every input before the first callback. A fresh receiver also learns a steady
        // level after loading. It can remember a held pulse in its own saved state.
        Long2IntOpenHashMap previous = new Long2IntOpenHashMap();
        for (long pos : order) {
            if (next.containsKey(pos)) {
                int level = next.get(pos);
                previous.put(pos, level == 0 ? inputs.remove(pos) : inputs.put(pos, level));
            }
        }
        for (long pos : order) {
            Machine machine = machines.get(pos);
            if (machine == null || !next.containsKey(pos)) {
                continue;
            }
            int before = previous.get(pos);
            if (before != next.get(pos) || fresh.contains(pos)) {
                // Another callback earlier this step may have removed or replaced this target.
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                if (machine.belongsTo(world, x, y, z)) {
                    machine.receiver.changed(world, x, y, z, before & SignalInputs.MAX, input(pos));
                } else {
                    changed(pos);
                }
            }
        }
    }

    /** Settle every conductor of one circuit from its sources. */
    private void solve(World world, Circuit circuit) {
        SignalTerrain terrain = circuit.terrain;
        terrain.clear();
        ArrayDeque<Part> queue = new ArrayDeque<>();
        for (Part part : circuit.parts) {
            if (part.output != null) {
                if (part.floorSensor) {
                    terrain.watch(world, BlockPos.offset(part.pos, Direction.DOWN), Direction.UP);
                }
                part.level = part.output.level();
                if (part.output.support() != null) {
                    drive(world, circuit, BlockPos.offset(part.pos, part.output.support()), part.level);
                }
                continue;
            }
            if (part.surface != null) {
                for (Part panel : part.surface.planes) {
                    panel.level = 0;
                    panel.incoming = 0;
                    terrain.watch(world, panel.support(), panel.normal);
                }
                continue;
            }
            if (!part.eye) {
                terrain.watch(world, part.support(), part.normal);
            }
            part.level = part.logic != null ? part.logic.output() : part.on ? SignalInputs.MAX : 0;
            part.across = 0;
            if (part.cable != null) {
                part.cable.clear();
            }
            if (!part.source || part.bitwise() || part.logic != null && part.logic.kind == Kind.DAYLIGHT) {
                continue;
            }
            drive(world, circuit, part.drivenBlock(), part.level);
            if (part.logic != null && part.logic.kind == Kind.LATCH) {
                drive(world, circuit, BlockPos.offset(part.pos, part.front().opposite()), part.logic.rearOutput());
            }
        }
        for (Part part : circuit.parts) {
            if (part.surface != null) {
                for (Part panel : part.surface.planes) {
                    if (!panel.dormant) {
                        connect(world, circuit, panel);
                    }
                }
            } else if (part.output == null) {
                connect(world, circuit, part);
            }
            if (part.bundle() && !part.dormant) {
                int bits = 0;
                for (Direction side : part.sides) {
                    Part neighbour = parts.get(BlockPos.offset(part.pos, side));
                    bits |= Math.max(0, bundledOutput(neighbour, side.opposite()));
                }
                if (bits != 0) {
                    part.cable.drive(bits);
                    part.changedChannels(SignalInputs.MAX, queue);
                }
            } else if (part.bitwise()) {
                Part front = part.links[2];
                if (front != null && part.logic.channels() != 0) {
                    front.cable.drive(part.logic.channels());
                    front.changedChannels(SignalInputs.MAX, queue);
                }
            } else if (part.source && (part.level > 0 || part.logic != null && part.logic.rearOutput() > 0)) {
                if (part.logic == null && part.output == null) {
                    queue.addLast(part); // Includes surface connections round an outside corner.
                }
                energize(part.pos, part.level, part, queue);
            }
        }
        for (long pos : circuit.driven) {
            energize(pos, poweredMounts.get(pos), null, queue);
        }
        // Each conductor only rises toward its strongest source, even around a lossless loop.
        while (!queue.isEmpty()) {
            Part from = queue.removeFirst();
            if (from.bundle()) {
                from.cable.queued = false;
            }
            for (int i = 0; i < from.links.length; i++) {
                Part wire = from.links[i];
                if (wire != null && !wire.source && (from.uphillOnly & 1 << i) == 0) {
                    from.send(wire, from.sides[i], queue);
                }
            }
        }
    }

    /**
     * Read direct signals and powered blocks through the same faces as the logic components.
     * A block powered by a wire can run a receiver, but cannot start another wire.
     */
    private int readMachine(World world, long pos, Machine machine) {
        int faces = 0;
        int strongest = 0;
        boolean whole = machine.whole(world, pos);
        for (Direction face : Direction.ALL) {
            if (machine.accepts(face)) {
                int level = 0;
                for (long space : machine.spaces) {
                    if (whole || space == pos) level = Math.max(level, readFace(world, space, face));
                }
                faces |= level << faceShift(face);
                strongest = Math.max(strongest, level);
            }
        }
        return faces | strongest;
    }

    /** Freeze all logic inputs together. Sampling through a block also marks its wire terminal. */
    private void readInputs(World world, Circuit circuit) {
        for (Part part : circuit.parts) {
            if (part.logic == null) {
                continue;
            }
            if (part.bitwise()) {
                part.left = part.inputChannels(1);
                part.right = part.inputChannels(3);
            } else if (part.logic.gate()) {
                if (part.logic.gateSides()) {
                    part.left = readFace(world, part.pos, part.leftFace());
                    part.right = readFace(world, part.pos, part.rightFace());
                }
                if (part.logic.gateRear()) {
                    part.rear = readFace(world, part.pos, part.front().opposite());
                }
            } else if (part.logic.repeaterOrComparator()) {
                Direction back = part.front().opposite();
                part.rear = readFace(world, part.pos, back);
                part.left = sideInput(part, part.leftFace());
                part.right = sideInput(part, part.rightFace());
                part.through = part.logic.kind == Kind.COMPARATOR
                    && circuit.terrain.conducts(world, BlockPos.offset(part.pos, back));
            } else if (part.logic.kind == Kind.TORCH) {
                part.rear = readFace(world, part.pos, part.normal.opposite());
            }
        }
    }

    private void draw(World world, Circuit circuit) {
        for (Part part : circuit.parts) {
            if (part.logic != null || part.output != null || boundary.sleeping(part.pos)) {
                continue;
            }
            long pos = part.pos;
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            String current = Blocks.state(world, x, y, z);
            if (part.source) {
                Blocks.setState(world, x, y, z, SwitchAppearance.connect(current, part.mask));
                continue;
            }
            if (part.routed() || part.cable != null) {
                String state = part.wireState();
                if (!state.equals(current)) {
                    Blocks.setState(world, x, y, z, state);
                }
                continue;
            }
            if (part.dot && !part.lone()) {
                join(world, part);
            }
            if (part.surface == null) {
                part.incoming = inlets(part);
                showBends(world, circuit, part);
            } else {
                for (Part panel : part.surface.planes) {
                    if (panel.dormant) {
                        continue;
                    }
                    panel.incoming = inlets(panel);
                    showBends(world, circuit, panel);
                    for (int i = 0; i < panel.sides.length; i++) {
                        if ((panel.rise & 1 << i) != 0) {
                            risers.show(world, pos, panel.normal, panel.sides[i], panel.level > 0, circuit.strips);
                        }
                    }
                }
            }
            String appearance = part.wireState();
            int animated = part.strongest();
            if (!appearance.equals(current) || part.animatedLevel != animated) {
                if (Blocks.setState(world, x, y, z, appearance)) {
                    pulse.changed(world, pos, animated);
                    part.animatedLevel = animated;
                }
            }
        }
    }

    /** A connection turns a dot into ordinary wire. Nothing reads the choice until the wire is alone again. */
    private static void join(World world, Part part) {
        int x = BlockPos.x(part.pos), y = BlockPos.y(part.pos), z = BlockPos.z(part.pos);
        SignalPart saved = BlockEntities.get(SignalPart.type, world, x, y, z);
        if (saved == null) return;
        saved.dot = false;
        BlockEntities.markChanged(world, x, y, z);
        part.dot = false;
        if (part.surface != null) for (Part panel : part.surface.planes) panel.dot = false;
    }

    /** Switch a wire on its own between a cross and a dot. Null if it has a connection, or is no wire. */
    @Nullable
    Boolean reshape(World world, long pos) {
        Part wire = parts.get(pos);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        SignalPart saved = BlockEntities.get(SignalPart.type, world, x, y, z);
        if (wire == null || saved == null || !wire.lone() || boundary.sleeping(pos)) return null;
        saved.dot = !saved.dot;
        BlockEntities.markChanged(world, x, y, z);
        changed(pos);
        return saved.dot;
    }

    // --- Self-test audit --------------------------------------------------------------------------

    private static void record(Part part, StringBuilder out) {
        out.append(part.level).append(',').append(part.across).append(',').append(part.mask).append(',').append(part.route)
            .append(',').append(part.rise).append(',').append(part.uphillOnly).append(',').append(part.terminals)
            .append(',').append(part.rear).append(',').append(part.left).append(',').append(part.right).append(',')
            .append(part.through).append(',').append(part.bundle() ? part.cable.mask() : 0).append(';');
    }

    private Long2ObjectOpenHashMap<String> picture() {
        var picture = new Long2ObjectOpenHashMap<String>();
        for (Part part : parts.values()) {
            var out = new StringBuilder();
            if (part.surface == null) {
                record(part, out);
            } else {
                for (Part panel : part.surface.planes) {
                    record(panel, out);
                }
            }
            picture.put(part.pos, out.toString());
        }
        return picture;
    }

    /** Solve everything again and compare. An untouched circuit must already hold the same answer. */
    private void audit(World world, Long2IntOpenHashMap next) {
        for (Part part : parts.values()) {
            if (part.circuit.parts.get(part.slot) != part || !circuits.contains(part.circuit)) {
                fault("lost its circuit", part.pos);
            }
            for (int i = 0; i < REACH.length; i++) {
                long at = reach(part.pos, i);
                Part other = parts.get(at);
                if (other != null && other.circuit != part.circuit && related(part, other, i)) {
                    fault("is cut off from " + BlockPos.toString(at), part.pos);
                }
                if (machines.containsKey(at) && !part.circuit.machines.contains(at)) {
                    fault("does not know the receiver at " + BlockPos.toString(at), part.pos);
                }
                if (covered.containsKey(at) && !part.circuit.machines.contains(covered.get(at))) {
                    fault("does not know the receiver filling " + BlockPos.toString(at), part.pos);
                }
            }
        }
        var before = picture();
        var inlets = new IdentityHashMap<Part, Integer>();
        for (Part part : parts.values()) {
            if (part.surface != null) {
                for (Part panel : part.surface.planes) {
                    inlets.put(panel, panel.incoming);
                }
            }
        }
        var mounts = new Long2IntOpenHashMap(poweredMounts);
        poweredMounts.clear();
        for (Circuit circuit : circuits) {
            circuit.driven.clear();
            solve(world, circuit);
        }
        for (var entry : machines.long2ObjectEntrySet()) {
            long pos = entry.getLongKey();
            int faces = readMachine(world, pos, entry.getValue());
            if (!boundary.sleeping(pos) && faces != (next.containsKey(pos) ? next.get(pos) : inputs.get(pos))) {
                fault("reads " + faces + " instead of " + (next.containsKey(pos) ? next.get(pos) : inputs.get(pos)), pos);
            }
        }
        for (Circuit circuit : circuits) {
            readInputs(world, circuit);
        }
        for (var entry : picture().long2ObjectEntrySet()) {
            String was = before.get(entry.getLongKey());
            if (!entry.getValue().equals(was)) {
                fault("settles at " + entry.getValue() + " instead of " + was, entry.getLongKey());
            }
        }
        // Drawing works these out afterwards, and only for the circuits being drawn.
        inlets.forEach((panel, arms) -> panel.incoming = arms);
        if (!mounts.equals(poweredMounts)) {
            fault("powers other blocks in a complete solve", 0);
        }
        audits++;
    }

    private void fault(String what, long pos) {
        if (FAULTS.size() < 20) {
            FAULTS.add("step " + steps + " · " + BlockPos.toString(pos) + " " + what);
        }
    }

    /** A convex edge belongs to both traces. Draw its shared outer strip only once. */
    private void showBends(World world, Circuit circuit, Part panel) {
        for (int i = 0; i < panel.sides.length; i++) {
            Part other = panel.links[i];
            if (other != null && !other.source && other.cable == null && other.normal == panel.sides[i]
                    && panel.normal.ordinal() < other.normal.ordinal() && panel.support() == other.support()
                    && (panel.surface != null || other.surface != null
                        || circuit.terrain.clearCorner(world, BlockPos.offset(panel.pos, other.normal), other.normal.opposite()))) {
                risers.bend(world, panel.support(), panel.normal, other.normal,
                    Math.max(panel.level, other.level), panel.surface != null || other.surface != null, circuit.strips);
            }
        }
    }

    /** All strongest incoming arms carry the crest into the junction, regardless of traversal order. */
    private int inlets(Part wire) {
        if (wire.level == 0) {
            return 0;
        }
        int result = 0;
        for (int i = 0; i < wire.sides.length; i++) {
            if (((wire.mask | wire.terminals) & 1 << i) == 0) {
                continue;
            }
            Direction side = wire.sides[i];
            Part other = wire.links[i];
            int offered = poweredMounts.get(BlockPos.offset(wire.pos, side));
            if (other != null) {
                offered = Math.max(offered, other.offerTo(side.opposite(), wire));
            }
            if (offered == wire.level) {
                result |= 1 << i;
            }
        }
        return result;
    }

    /** Each terminal drives its own face. A powered solid block supplies all six neighbours. */
    private void energize(long pos, int blockLevel, Part source, ArrayDeque<Part> queue) {
        for (Direction face : Direction.ALL) {
            int level = source == null ? blockLevel : source.powerTo(face);
            if (level == 0) {
                continue;
            }
            long adjacent = BlockPos.offset(pos, face);
            Part wire = parts.get(adjacent);
            if (wire == null) {
                continue;
            }
            if (wire.surface == null) {
                if (source == null || wire.meets(source, face)) {
                    wire.offer(face.opposite(), level, queue);
                }
            } else {
                for (Part panel : wire.surface.planes) {
                    if (source == null ? panel.touches(face.opposite(), (Direction) null) : panel.touches(face.opposite(), source)) {
                        panel.offer(face.opposite(), level, queue);
                    }
                }
            }
        }
    }

    @Nullable
    private static Part inPlane(@Nullable Part part, Direction normal) {
        return part == null || part.surface == null ? part : part.surface.plane(normal);
    }

    private void connect(World world, Circuit circuit, Part part) {
        SignalTerrain terrain = circuit.terrain;
        part.mask = 0;
        part.route = 0;
        part.rise = 0;
        part.uphillOnly = 0;
        part.terminals = 0;
        for (int i = 0; i < part.sides.length; i++) {
            Direction side = part.sides[i];
            if (!part.accepts(side)) {
                part.links[i] = null;
                continue;
            }
            if (part.folds(side)) {
                // The seam is already connected by raise(). Count it when deciding
                // where a free end points, but never run a second wire up the tread
                // behind it. The wall's own far edge handles any outside turn.
                part.mask |= 1 << i;
                part.route |= 1 << i;
                part.links[i] = null;
                continue;
            }
            long pos = BlockPos.offset(part.pos, side);
            Part occupied = parts.get(pos);
            Part other = inPlane(occupied, part.normal);
            Machine machine = machines.get(pos);
            if (machine == null && occupied == null && covered.containsKey(pos)) {
                long base = covered.get(pos);
                var large = machines.get(base);
                if (large != null && large.whole(world, base)) {
                    machine = large;
                }
            }
            // Signal Wire turns toward parts that give or carry a signal, never toward a lamp or another machine.
            boolean carries = machine != null && (machine.receiver instanceof Directional
                || part.plainWire() && occupied != null && occupied.provider != null);
            boolean visible = machine != null ? (carries || !part.plainWire()) && machine.accepts(side.opposite())
                : !part.plainWire() && circuit.driven.contains(pos);
            if (occupied == null) {
                Part below = parts.get(BlockPos.offset(pos, part.normal.opposite()));
                Part corner = inPlane(below, side);
                Part down = inPlane(below, part.normal);
                Part up = inPlane(parts.get(BlockPos.offset(pos, part.normal)), part.normal);
                if (machine == null && corner != null && !corner.eye && corner.normal == side
                        && !part.routed() && !corner.routed() && terrain.clearCorner(world, pos, side.opposite())) {
                    // Around the outside corner of the same support.
                    other = corner;
                } else if (!part.source && !part.routed() && up != null && !up.source && up.normal == part.normal
                    && up.accepts(side.opposite()) && !up.folds(side.opposite())
                    && terrain.step(world, pos, BlockPos.offset(part.pos, part.normal)) != SignalTerrain.Cell.OPEN) {
                    other = up;
                    part.rise |= 1 << i;
                } else if (!part.source && down != null && !down.source && !down.routed() && down.normal == part.normal
                        && !down.folds(side.opposite())) {
                    SignalTerrain.Cell tread = terrain.step(world, part.support(), pos);
                    if (tread == SignalTerrain.Cell.INSULATOR) {
                        // Keep the incoming edge for the crest on the upper wire. The stair
                        // supports a rising lead but cannot return power through its air gap.
                        part.uphillOnly |= 1 << i;
                        other = down;
                    } else if (tread == SignalTerrain.Cell.CONDUCTOR) {
                        other = down;
                    }
                }
            } else if (other == null || !other.connects(side.opposite()) || !part.meets(other, side)
                    || other.normal != part.normal && !other.source
                    || part.surface != null && !part.touches(side, other)) {
                // Only draw a terminal on the plane that actually touches a mounted control.
                other = null;
            }
            if (other != null && !part.compatible(other, side)) {
                other = null;
                part.rise &= ~(1 << i);
                visible = false;
            }
            if (part.bundle()) {
                visible = bundledOutput(occupied, side.opposite()) >= 0;
            }
            part.links[i] = other;
            // A switch only grows a lead where an actual cable meets its base.
            if (part.source ? other != null && !other.source : other != null || visible) {
                part.mask |= 1 << i;
            }
            // The aimed input of a timer or latch is part of the line, like the back of a repeater.
            if (other != null || visible && carries) {
                part.route |= 1 << i;
            }
        }
        if (part.plainWire()) {
            part.terminals = part.ends();
        }
    }

    static void inspect(World world, int x, int y, int z, List<String> lines) {
        Part part = of(world).parts.get(BlockPos.pack(x, y, z));
        if (part != null && part.logic != null) {
            if (part.eye) {
                lines.add("Watching " + part.normal.name().toLowerCase(Locale.ROOT)
                    + " · output " + part.normal.opposite().name().toLowerCase(Locale.ROOT));
            }
            part.logic.inspect(lines, part.measuredRear, part.left, part.right);
        } else if (part != null && part.output != null) {
            lines.add("Signal output: " + part.level + " / " + SignalInputs.MAX);
        } else if (part != null && part.surface != null) {
            for (Part panel : part.surface.planes) {
                String support = panel.normal.opposite().name().toLowerCase(Locale.ROOT);
                lines.add("Wire against " + support + " · " + (panel.dormant ? "waiting for support" : panel.level + " / 15"));
            }
            if (part.surface.planes.length > 1) {
                lines.add(part.surface.joined ? "Connected around the inside corner" : "Separate parallel lines");
            }
        } else if (part != null && part.cable != null) {
            part.cable.inspect(lines, part.level);
        } else if (part != null && part.crossing) {
            for (int i = 0; i < 2; i++) {
                Direction side = part.sides[i];
                lines.add(side.name() + " / " + side.opposite().name() + " · " + part.powerTo(side) + " / 15");
            }
        } else if (part != null && part.junction) {
            lines.add("Junction · " + part.level + " / 15 · " + (4 - Integer.bitCount(part.closed)) + " open");
            lines.add("Wrench an end to disconnect or reconnect it.");
        } else if (part != null) {
            lines.add((part.source ? "Switch" : "Wire") + " signal: " + part.level + " / " + SignalInputs.MAX);
            var control = SignalPart.of(Blocks.type(world, x, y, z));
            if (control != null && control.button) lines.add(control.wooden ? "Pulse 1.5 s · Arrows press it too" : "Pulse 1 s");
        }
        if (part != null && part.plainWire()) {
            if (part.lone()) {
                lines.add(part.dot ? "Dot · powers only its block · F for a cross" : "Cross · powers every side · F for a dot");
            }
            if (part.surface == null || part.surface.planes.length < Direction.ALL.length) {
                lines.add("Right-click with Signal Wire to turn corners. Opposite faces stay separate until a third face joins them.");
            }
            if (part.surface != null && part.surface.planes.length > 1) {
                lines.add("Crouch and use the Infinite Wrench to peel off one wire");
            }
        }
        int strong = of(world).poweredMounts.get(BlockPos.pack(x, y, z));
        if (strong > 0) {
            lines.add("Strong signal: " + strong + " / " + SignalInputs.MAX);
        }
        SignalTimer timer = of(world).timers.get(BlockPos.pack(x, y, z));
        if (timer != null) {
            lines.add((part == null ? "Lamp turns off in " : "Button releases in ") + timer.remaining + " steps");
        }
    }
}
