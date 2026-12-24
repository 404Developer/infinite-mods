package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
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
import it.unimi.dsi.fastutil.longs.Long2ObjectAVLTreeMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.ref.WeakReference;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nullable;

/**
 * One clock per world. Switches and due outputs settle the wires together. Every control
 * reads the same settled levels and schedules any response for a later step. Machine inputs
 * are published together before delivering edges. Idle networks keep their settled levels.
 */
public final class SignalNetwork {
    static final String ON = "On";
    private static final int STEPS_PER_SECOND = 20;
    private static final WorldCache<SignalNetwork> WORLDS = new WorldCache<>();

    private final LongOpenHashSet edits = new LongOpenHashSet();
    private final SignalTerrain terrain = new SignalTerrain();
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
    private final Clock clock = new Clock();
    final WirePulse pulse = new WirePulse();
    final SignalMounts fittings = new SignalMounts();
    final SignalBoundary boundary = new SignalBoundary();
    private final SurfaceRisers risers = new SurfaceRisers();
    private long solves;
    private long steps;

    private SignalNetwork() {}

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

    public long stepCount() {
        return steps;
    }

    int wireLevel(long pos) {
        Part wire = parts.get(pos);
        return wire != null && wire.plainWire() ? wire.strongest() : 0;
    }

    void track(long pos, SignalTimer timer) {
        if (timer.remaining > 0) {
            timers.put(pos, timer);
        } else {
            timers.remove(pos);
        }
    }

    /** State animations keep the same component. A new block of the same type has a new one. */
    private record Machine(Receiver receiver, @Nullable Direction front, WeakReference<BlockModule.BlockStateInfo> owner) {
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

    int input(long pos) {
        return inputs.get(pos) & SignalInputs.MAX;
    }

    int input(long pos, Direction face) {
        return (inputs.get(pos) >>> faceShift(face)) & SignalInputs.MAX;
    }

    void changed(long pos) {
        edits.add(pos);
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
        for (int n = clock.advance(world.getTps()); n > 0; n--) {
            steps++;
            boolean terrainChanged = terrain.changed(world, edits);
            fittings.refresh(world, edits);
            terrainChanged |= boundary.refresh(world, edits, terrainChanged);
            if (!timers.isEmpty()) {
                advanceTimers(world);
            }
            if (!edits.isEmpty() || terrainChanged) {
                sample(world, terrainChanged);
            } else if (!controls.isEmpty() || !outputs.isEmpty()) {
                stepSignals(world, false, null);
            }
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
                if (control.logic.observe(world, control.pos, control.normal)) {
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
            it.remove();
            SignalPart part = SignalPart.of(Blocks.type(world, x, y, z));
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
        int mask;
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

        /** Two adjacent edge contacts must share a mounting plane. A full block has no such limit. */
        boolean meets(Part other, Direction side) {
            return !flat() || !other.flat() || normal == other.normal
                || normal.axis() == side.axis() || other.normal.axis() == side.axis();
        }

        private boolean flat() {
            return normal != null && (logic == null || logic.directional() || logic.kind == Kind.PLATE);
        }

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
                if (sides[i] == face && (mask == 0 || (mask & (1 << i)) != 0 || mask == (1 << ((i + 2) % 4)))) {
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

    /** Re-read only cells whose block, rotation or switch position could have changed. */
    private void sample(World world, boolean dirty) {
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
                    parts.put(pos, next);
                    dirty = true;
                }
            } else if (provider != null) {
                if (old == null || old.provider != provider) {
                    Part next = new Part(pos, provider);
                    next.floorSensor = Blocks.template(type, SignalSensor.type) != null;
                    outputs.put(pos, next);
                    parts.put(pos, next);
                    dirty = true;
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
                        || old.on != next.on || !Arrays.equals(old.sides, next.sides)
                        || !state.equals(old.source ? SwitchAppearance.connect(state, old.mask) : old.wireState())) {
                    parts.put(pos, next);
                    dirty = true;
                }
            } else if (old != null) {
                parts.remove(pos);
                dirty = true;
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
            terrain.trackRotation(world, pos, part != null || logic != null || receiver instanceof Directional);
            if (receiver == null) {
                if (machines.remove(pos) != null) {
                    dirty = true;
                }
            } else {
                Direction front = receiver instanceof Directional
                    ? Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1)) : null;
                Machine previous = machines.get(pos);
                var owner = BlockEntities.get(BlockModule.BlockStateInfo.getComponentType(), world, x, y, z);
                if (previous == null || previous.receiver != receiver || previous.front != front || previous.owner.get() != owner) {
                    machines.put(pos, new Machine(receiver, front, new WeakReference<>(owner)));
                    // Restore only a verified previous reading before a relay samples this step.
                    // Replacements have no such history and start at zero.
                    boundary.restoreInput(pos, inputs);
                    fresh.add(pos);
                    dirty = true;
                }
            }
        }
        stepSignals(world, dirty, fresh);
    }

    private void stepSignals(World world, boolean dirty, LongOpenHashSet fresh) {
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
                dirty = true;
            }
        }
        dirty |= advanceControls(world);
        if (dirty) {
            settle(world, fresh == null ? new LongOpenHashSet() : fresh);
        }
        for (Part control : controls.values()) {
            if (control.logic.sleeping()) {
                continue;
            }
            readControl(world, control, dirty);
            if (control.eye) {
                observers.add(control);
            }
        }
    }

    private boolean advanceControls(World world) {
        boolean sampledFeet = false;
        boolean changed = false;
        for (Part part : controls.values()) {
            SignalLogic logic = part.logic;
            if (logic.sleeping(boundary, part.pos)) {
                continue;
            }
            if (logic.kind == Kind.DAYLIGHT) {
                int x = BlockPos.x(part.pos), y = BlockPos.y(part.pos), z = BlockPos.z(part.pos);
                if (logic.daylight(world, x, y, z, steps % STEPS_PER_SECOND == 0)) {
                    BlockEntities.markChanged(world, x, y, z);
                    changed = true;
                }
                continue;
            }
            boolean plate = logic.kind == Kind.PLATE;
            if (plate && !sampledFeet && logic.remaining() <= 1) {
                PlateContacts.sample(world, pressed);
                sampledFeet = true;
            }
            if (logic.advance(plate && pressed.contains(part.pos))) {
                int x = BlockPos.x(part.pos), y = BlockPos.y(part.pos), z = BlockPos.z(part.pos);
                BlockEntities.markChanged(world, x, y, z);
                // Latch and bundle outputs can change without a change in scalar strength.
                if (part.level != logic.output() || logic.kind == Kind.LATCH || part.bitwise()) {
                    changed = true;
                    if (plate) {
                        LeverInteraction.sound(world, x, y, z, logic.output() == 0 ? "Release" : "Press");
                    }
                }
            }
        }
        return changed;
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
        if (adjacent == null || !adjacent.emits(side.opposite())) {
            return 0;
        }
        // Aimed repeaters and comparators lock a repeater. Logic gates do not.
        boolean locks = adjacent.logic != null && adjacent.logic.repeaterOrComparator();
        boolean comparison = part.logic.kind == Kind.COMPARATOR && (!adjacent.source || adjacent.output != null);
        if (comparison && adjacent.surface != null) {
            return adjacent.surface.toward(side.opposite(), part.normal, false);
        }
        return (locks || comparison) && part.meets(adjacent, side) ? adjacent.powerTo(side.opposite()) : 0;
    }

    private int readFace(World world, long pos, Direction side) {
        long at = BlockPos.offset(pos, side);
        Part adjacent = parts.get(at);
        if (adjacent != null) {
            Part receiver = controls.get(pos);
            if (adjacent.surface != null) {
                return adjacent.surface.toward(side.opposite(), receiver == null ? null : receiver.normal, false);
            }
            return receiver == null || receiver.meets(adjacent, side) ? adjacent.powerTo(side.opposite()) : 0;
        }
        int level = poweredMounts.get(at);
        for (Direction d : Direction.ALL) {
            Part wire = parts.get(BlockPos.offset(at, d));
            if (wire != null && !wire.source && terrain.conducts(world, at)) {
                if (wire.surface != null) {
                    level = Math.max(level, wire.surface.toward(d.opposite(), null, true));
                } else if (wire.pointsAt(d.opposite())) {
                    level = Math.max(level, wire.powerTo(d.opposite()));
                }
            }
        }
        return level;
    }

    private void drive(World world, LongOpenHashSet mounts, long driven, int level) {
        if (!parts.containsKey(driven) && terrain.conducts(world, driven)) {
            mounts.add(driven);
            if (level > poweredMounts.get(driven)) {
                poweredMounts.put(driven, level);
            }
        }
    }

    private void settle(World world, LongOpenHashSet fresh) {
        solves++;
        terrain.clear();
        risers.begin();
        poweredMounts.clear();
        LongOpenHashSet mounts = new LongOpenHashSet();
        Long2IntOpenHashMap next = new Long2IntOpenHashMap();
        ArrayDeque<Part> queue = new ArrayDeque<>();
        for (Part part : parts.values()) {
            if (part.output != null) {
                if (part.floorSensor) {
                    terrain.watch(world, BlockPos.offset(part.pos, Direction.DOWN), Direction.UP);
                }
                part.level = part.output.level();
                if (part.output.support() != null) {
                    drive(world, mounts, BlockPos.offset(part.pos, part.output.support()), part.level);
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
            drive(world, mounts, part.drivenBlock(), part.level);
            if (part.logic != null && part.logic.kind == Kind.LATCH) {
                drive(world, mounts, BlockPos.offset(part.pos, part.front().opposite()), part.logic.rearOutput());
            }
        }
        for (Part part : parts.values()) {
            if (part.surface != null) {
                for (Part panel : part.surface.planes) {
                    if (!panel.dormant) {
                        connect(world, panel, mounts);
                    }
                }
            } else if (part.output == null) {
                connect(world, part, mounts);
            }
            if (part.bitwise()) {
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
        for (var entry : poweredMounts.long2IntEntrySet()) {
            energize(entry.getLongKey(), entry.getIntValue(), null, queue);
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

        // Read direct signals and powered blocks through the same faces as the logic components.
        // A block powered by a wire can run a receiver, but cannot start another wire.
        for (var entry : machines.long2ObjectEntrySet()) {
            long pos = entry.getLongKey();
            Machine machine = entry.getValue();
            if (boundary.defer(pos, inputs, next, fresh)) {
                continue;
            }
            int faces = 0;
            int strongest = 0;
            boolean upper = machine.receiver instanceof SignalInputs.Tall tall && tall.hasTop(world, pos);
            for (Direction face : Direction.ALL) {
                if (machine.accepts(face)) {
                    int level = readFace(world, pos, face);
                    if (upper) level = Math.max(level, readFace(world, BlockPos.offset(pos, Direction.UP), face));
                    faces |= level << faceShift(face);
                    strongest = Math.max(strongest, level);
                }
            }
            if (strongest > 0) {
                next.put(pos, faces | strongest);
            }
            boundary.remember(world, pos, faces | strongest);
        }
        // Freeze all logic inputs together. Sampling through a block also marks its wire terminal.
        for (Part part : controls.values()) {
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
                part.through = part.logic.kind == Kind.COMPARATOR && terrain.conducts(world, BlockPos.offset(part.pos, back));
            } else if (part.logic.kind == Kind.TORCH) {
                part.rear = readFace(world, part.pos, part.normal.opposite());
            }
        }
        for (Part part : parts.values()) {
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
            if (part.surface == null) {
                part.incoming = inlets(part);
                showBends(world, part);
            } else {
                for (Part panel : part.surface.planes) {
                    if (panel.dormant) {
                        continue;
                    }
                    panel.incoming = inlets(panel);
                    showBends(world, panel);
                    for (int i = 0; i < panel.sides.length; i++) {
                        if ((panel.rise & 1 << i) != 0) {
                            risers.show(world, pos, panel.normal, panel.sides[i], panel.level > 0);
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
        risers.finish(world);
        Long2IntOpenHashMap previous = inputs;
        inputs = next;
        // Include disconnected machines for the falling edge. A fresh receiver also learns
        // a steady level after loading. It can remember a held pulse in its own saved state.
        LongOpenHashSet changed = new LongOpenHashSet(previous.keySet());
        changed.addAll(next.keySet());
        changed.addAll(fresh);
        long[] targets = changed.toLongArray();
        Arrays.sort(targets);
        for (long pos : targets) {
            Machine machine = machines.get(pos);
            int before = previous.get(pos);
            if (machine != null && (before != next.get(pos) || fresh.contains(pos))) {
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

    /** A convex edge belongs to both traces. Draw its shared outer strip only once. */
    private void showBends(World world, Part panel) {
        for (int i = 0; i < panel.sides.length; i++) {
            Part other = panel.links[i];
            if (other != null && !other.source && other.cable == null && other.normal == panel.sides[i]
                    && panel.normal.ordinal() < other.normal.ordinal() && panel.support() == other.support()
                    && (panel.surface != null || other.surface != null
                        || terrain.clearCorner(world, BlockPos.offset(panel.pos, other.normal), other.normal.opposite()))) {
                risers.bend(world, panel.support(), panel.normal, other.normal,
                    Math.max(panel.level, other.level), panel.surface != null || other.surface != null);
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
            if ((wire.mask & 1 << i) == 0) {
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
                Direction plane = source == null ? null : source.normal;
                for (Part panel : wire.surface.planes) {
                    if (panel.touches(face.opposite(), plane)) {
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

    private void connect(World world, Part part, LongOpenHashSet mounts) {
        part.mask = 0;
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
                part.links[i] = null;
                continue;
            }
            long pos = BlockPos.offset(part.pos, side);
            Part occupied = parts.get(pos);
            Part other = inPlane(occupied, part.normal);
            Machine machine = machines.get(pos);
            if (machine == null) {
                long base = BlockPos.offset(pos, Direction.DOWN);
                var lower = machines.get(base);
                if (lower != null && lower.receiver instanceof SignalInputs.Tall tall && tall.hasTop(world, base)) {
                    machine = lower;
                }
            }
            boolean visible = machine != null ? machine.accepts(side.opposite()) : mounts.contains(pos);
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
                    || part.surface != null && !part.touches(side, other.normal)) {
                // Only draw a terminal on the plane that actually touches a mounted control.
                other = null;
            }
            if (other != null && !part.compatible(other, side)) {
                other = null;
                part.rise &= ~(1 << i);
                visible = false;
            }
            if (part.bundle()) {
                visible = false; // A plain machine or powered solid has no bundled terminal.
            }
            part.links[i] = other;
            // A switch only grows a lead where an actual cable meets its base.
            if (part.source ? other != null && !other.source : other != null || visible) {
                part.mask |= 1 << i;
            }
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
        }
        if (part != null && part.plainWire()) {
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
