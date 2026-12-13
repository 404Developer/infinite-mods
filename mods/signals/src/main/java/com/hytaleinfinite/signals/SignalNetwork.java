package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalInputs.Receiver;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectAVLTreeMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * One clock per world. Every step samples all switch positions together, settles every wire,
 * then publishes all input levels before delivering any edges. No hash or placement order
 * participates in the result. Between changes check only timers and ordinary blocks that
 * support a switch, carry a step or separate a wire from a receiver.
 */
public final class SignalNetwork {
    static final String ON = "On";
    private static final int STEPS_PER_SECOND = 20;
    private static final Map<World, SignalNetwork> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());

    private final LongOpenHashSet edits = new LongOpenHashSet();
    private final SignalTerrain terrain = new SignalTerrain();
    private final LongOpenHashSet poweredMounts = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<Part> parts = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Receiver> machines = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectAVLTreeMap<SignalTimer> timers = new Long2ObjectAVLTreeMap<>();
    private final LongArrayList dueLamps = new LongArrayList();
    private Long2IntOpenHashMap inputs = new Long2IntOpenHashMap();
    private final Clock clock = new Clock();
    private long solves;
    private long steps;

    private SignalNetwork() {}

    public static SignalNetwork of(World world) {
        return WORLDS.computeIfAbsent(world, ignored -> new SignalNetwork());
    }

    /** Exact strength on the surface wire or switch itself. */
    public int strength(int x, int y, int z) {
        Part part = parts.get(BlockPos.pack(x, y, z));
        return part == null ? 0 : part.level;
    }

    /** For profiling and checking that idle circuits do no work. */
    public long solveCount() {
        return solves;
    }

    public long stepCount() {
        return steps;
    }

    void track(long pos, SignalTimer timer) {
        if (timer.remaining > 0) {
            timers.put(pos, timer);
        } else {
            timers.remove(pos);
        }
    }

    int input(long pos) {
        return inputs.get(pos);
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
            if (!timers.isEmpty()) {
                advanceTimers(world);
            }
            boolean terrainChanged = terrain.changed(world);
            if (!edits.isEmpty() || terrainChanged) {
                sample(world, terrainChanged);
            }
            // A source returning on this very step takes priority over a pending shutoff.
            for (int i = 0; i < dueLamps.size(); i++) {
                long pos = dueLamps.getLong(i);
                if (input(pos) == 0) {
                    Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), Blocks.DEFAULT_STATE);
                }
            }
            dueLamps.clear();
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

    /** One wire lies flat on the face it was placed on. The mask follows its model's local axes. */
    private static final class Part {
        private static final Direction[] LOCAL = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        final long pos;
        final boolean source;
        final Direction normal;
        final Direction[] sides = new Direction[4];
        final Part[] links = new Part[4];
        final boolean on;
        int mask;
        int rise;
        int terminals;
        int level;

        Part(long pos, boolean source, boolean on, RotationTuple rotation) {
            this.pos = pos;
            this.source = source;
            this.on = on;
            normal = Direction.of(Blocks.rotate(rotation, 0, 1, 0));
            for (int i = 0; i < sides.length; i++) {
                Direction d = LOCAL[i];
                sides[i] = Direction.of(Blocks.rotate(rotation, d.dx, d.dy, d.dz));
            }
        }

        long support() {
            return BlockPos.offset(pos, normal.opposite());
        }

        /** A line with one connection continues straight into the block at its other end. */
        boolean pointsAt(Direction face) {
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
            int drawn = mask | terminals;
            if (drawn == 0 && level == 0) {
                return Blocks.DEFAULT_STATE;
            }
            String band = level == 0 ? "Dark" : level <= 5 ? "Low" : level <= 10 ? "Warm" : "Bright";
            return band + drawn + (rise == 0 ? "" : "Up" + rise);
        }
    }

    /** Re-read only cells whose block, rotation or switch position could have changed. */
    private void sample(World world, boolean dirty) {
        long[] pending = edits.toLongArray();
        edits.clear();
        LongOpenHashSet fresh = new LongOpenHashSet();
        for (long pos : pending) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            BlockType type = Blocks.type(world, x, y, z);
            SignalPart part = SignalPart.of(type);
            Part old = parts.get(pos);
            if (part != null) {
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
                Part next = new Part(pos, part.source(), on, Blocks.rotation(world, x, y, z));
                if (old == null || old.source != next.source || old.on != next.on || !Arrays.equals(old.sides, next.sides)
                        || !state.equals(old.source ? SwitchAppearance.connect(state, old.mask) : old.wireState())) {
                    parts.put(pos, next);
                    dirty = true;
                }
            } else if (old != null) {
                parts.remove(pos);
                dirty = true;
            }
            Receiver receiver = SignalInputs.receiver(type);
            if (receiver == null) {
                if (machines.remove(pos) != null) {
                    dirty = true;
                }
            } else if (machines.put(pos, receiver) != receiver || inputs.containsKey(pos) || Blocks.template(type, SignalTimer.type) != null) {
                fresh.add(pos);
                dirty = true;
            }
        }
        if (dirty) {
            settle(world, fresh);
        }
    }

    private void settle(World world, LongOpenHashSet fresh) {
        solves++;
        terrain.clear();
        poweredMounts.clear();
        LongOpenHashSet mounts = new LongOpenHashSet();
        Long2IntOpenHashMap next = new Long2IntOpenHashMap();
        ArrayDeque<Part> queue = new ArrayDeque<>();
        for (Part part : parts.values()) {
            part.level = part.on ? SignalInputs.MAX : 0;
            if (part.source && terrain.conducts(world, part.support())) {
                mounts.add(part.support());
                if (part.on) {
                    poweredMounts.add(part.support());
                }
            }
        }
        for (Part part : parts.values()) {
            connect(world, part, mounts);
            if (part.on) {
                queue.addLast(part); // Includes surface connections round an outside corner.
                energize(part.pos, queue, next);
            }
        }
        for (long support : poweredMounts) {
            energize(support, queue, next);
        }
        // All sources enter together. The first wire receives 15, each further wire loses one.
        // Taking the maximum gives the same answer at a branch or loop from either end.
        while (!queue.isEmpty()) {
            Part from = queue.removeFirst();
            int offered = from.source ? from.level : from.level - 1;
            if (offered <= 0) {
                continue;
            }
            for (Part wire : from.links) {
                if (wire != null && !wire.source && offered > wire.level) {
                    wire.level = offered;
                    queue.addLast(wire);
                }
            }
        }

        // A block powered by a wire can run a receiver, but cannot start another wire.
        // Only do this after all wire levels have settled.
        for (long receiver : machines.keySet()) {
            throughBlock(world, receiver, next);
        }
        for (Part part : parts.values()) {
            long pos = part.pos;
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            String appearance = part.source
                ? SwitchAppearance.connect(Blocks.state(world, x, y, z), part.mask) : part.wireState();
            Blocks.setState(world, x, y, z, appearance);
            if (part.level > 0) {
                for (Direction face : Direction.ALL) {
                    long neighbour = BlockPos.offset(pos, face);
                    if (machines.containsKey(neighbour) && part.level > next.get(neighbour)) {
                        next.put(neighbour, part.level);
                    }
                }
            }
        }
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
            Receiver receiver = machines.get(pos);
            if (receiver != null && (previous.get(pos) != next.get(pos) || fresh.contains(pos))) {
                receiver.changed(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), previous.get(pos), next.get(pos));
            }
        }
    }

    /** A switch and the single solid block it is attached to supply all six neighbours. */
    private void energize(long pos, ArrayDeque<Part> queue, Long2IntOpenHashMap next) {
        for (Direction face : Direction.ALL) {
            long adjacent = BlockPos.offset(pos, face);
            Part wire = parts.get(adjacent);
            if (wire != null && !wire.source && wire.level < SignalInputs.MAX) {
                wire.level = SignalInputs.MAX;
                queue.addLast(wire);
            }
            if (machines.containsKey(adjacent)) {
                next.put(adjacent, SignalInputs.MAX);
            }
        }
    }

    private void throughBlock(World world, long receiver, Long2IntOpenHashMap next) {
        for (Direction face : Direction.ALL) {
            long between = BlockPos.offset(receiver, face);
            if (parts.containsKey(between)) {
                continue;
            }
            for (Direction side : Direction.ALL) {
                Part wire = parts.get(BlockPos.offset(between, side));
                if (wire != null && !wire.source && terrain.conducts(world, between)
                    && wire.pointsAt(side.opposite()) && wire.level > next.get(receiver)) {
                    next.put(receiver, wire.level);
                }
            }
        }
    }

    private void connect(World world, Part part, LongOpenHashSet mounts) {
        part.mask = 0;
        part.rise = 0;
        part.terminals = 0;
        for (int i = 0; i < part.sides.length; i++) {
            Direction side = part.sides[i];
            long pos = BlockPos.offset(part.pos, side);
            Part other = parts.get(pos);
            boolean visible = machines.containsKey(pos) || mounts.contains(pos);
            if (other == null) {
                Part down = parts.get(BlockPos.offset(pos, part.normal.opposite()));
                Part up = parts.get(BlockPos.offset(pos, part.normal));
                if (!machines.containsKey(pos) && down != null && down.normal == side) {
                    // Around the outside corner of the same support.
                    other = down;
                } else if (!part.source && up != null && !up.source && up.normal == part.normal
                    && terrain.step(world, pos, BlockPos.offset(part.pos, part.normal)) != SignalTerrain.Cell.OPEN) {
                    other = up;
                    part.rise |= 1 << i;
                } else if (!part.source && down != null && !down.source && down.normal == part.normal) {
                    SignalTerrain.Cell tread = terrain.step(world, part.support(), pos);
                    visible |= tread == SignalTerrain.Cell.INSULATOR;
                    if (tread == SignalTerrain.Cell.CONDUCTOR) {
                        other = down;
                    }
                }
            } else if (other.normal != part.normal && !other.source) {
                other = null; // An occupied corner cannot also route a wire around the edge.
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
        if (part != null) {
            lines.add((part.source ? "Switch" : "Wire") + " signal: " + part.level + " / " + SignalInputs.MAX);
        }
        if (of(world).poweredMounts.contains(BlockPos.pack(x, y, z))) {
            lines.add("Strong signal: " + SignalInputs.MAX + " / " + SignalInputs.MAX);
        }
        SignalTimer timer = of(world).timers.get(BlockPos.pack(x, y, z));
        if (timer != null) {
            lines.add((part == null ? "Lamp turns off in " : "Button releases in ") + timer.remaining + " steps");
        }
    }
}
