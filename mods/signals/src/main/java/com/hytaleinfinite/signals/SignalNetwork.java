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
 * participates in the result. Between changes only active timers need to run.
 */
public final class SignalNetwork {
    static final String ON = "On";
    private static final int STEPS_PER_SECOND = 20;
    private static final Map<World, SignalNetwork> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());

    private final LongOpenHashSet edits = new LongOpenHashSet();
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
            if (!edits.isEmpty()) {
                sample(world);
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
                Blocks.setState(world, x, y, z, "Off");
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

        String wireState() {
            if (mask == 0 && level == 0) {
                return Blocks.DEFAULT_STATE;
            }
            String band = level == 0 ? "Dark" : level <= 5 ? "Low" : level <= 10 ? "Warm" : "Bright";
            return band + mask;
        }
    }

    /** Re-read only cells whose block, rotation or switch position could have changed. */
    private void sample(World world) {
        long[] pending = edits.toLongArray();
        edits.clear();
        LongOpenHashSet fresh = new LongOpenHashSet();
        boolean dirty = false;
        for (long pos : pending) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            BlockType type = Blocks.type(world, x, y, z);
            SignalPart part = SignalPart.of(type);
            Part old = parts.get(pos);
            if (part != null) {
                boolean on = part.source() && ON.equals(Blocks.state(world, x, y, z));
                if (on && part.button) {
                    // A copied block can have the pressed picture without a live timer.
                    SignalTimer button = SignalTimer.at(world, x, y, z);
                    if (button == null || button.remaining <= 0) {
                        Blocks.setState(world, x, y, z, "Off");
                        on = false;
                    } else {
                        track(pos, button);
                    }
                }
                Part next = new Part(pos, part.source(), on, Blocks.rotation(world, x, y, z));
                if (old == null || old.source != next.source || old.on != next.on || !Arrays.equals(old.sides, next.sides)
                        || (!part.source() && !old.wireState().equals(Blocks.state(world, x, y, z)))) {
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
        ArrayDeque<Part> queue = new ArrayDeque<>();
        for (Part part : parts.values()) {
            part.level = part.on ? SignalInputs.MAX : 0;
            if (part.on) {
                queue.addLast(part);
            }
            connect(part);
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

        Long2IntOpenHashMap next = new Long2IntOpenHashMap();
        for (Part part : parts.values()) {
            long pos = part.pos;
            if (!part.source) {
                Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), part.wireState());
            }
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

    private void connect(Part part) {
        part.mask = 0;
        for (int i = 0; i < part.sides.length; i++) {
            Direction side = part.sides[i];
            long pos = BlockPos.offset(part.pos, side);
            Part other = parts.get(pos);
            if (other == null && !machines.containsKey(pos)) {
                // Around the outside corner of the same support, meeting along its shared edge.
                Part around = parts.get(BlockPos.offset(pos, part.normal.opposite()));
                if (around != null && around.normal == side) {
                    other = around;
                }
            } else if (other != null && other.normal != part.normal) {
                other = null; // An occupied corner cannot also route a wire around the edge.
            }
            part.links[i] = other;
            if (other != null || machines.containsKey(pos)) {
                part.mask |= 1 << i;
            }
        }
    }

    static void inspect(World world, int x, int y, int z, List<String> lines) {
        Part part = of(world).parts.get(BlockPos.pack(x, y, z));
        if (part != null) {
            lines.add((part.source ? "Switch" : "Wire") + " signal: " + part.level + " / " + SignalInputs.MAX);
        }
        SignalTimer timer = of(world).timers.get(BlockPos.pack(x, y, z));
        if (timer != null) {
            lines.add((part == null ? "Lamp turns off in " : "Button releases in ") + timer.remaining + " steps");
        }
    }
}
