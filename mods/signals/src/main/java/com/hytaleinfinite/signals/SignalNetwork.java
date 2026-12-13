package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalInputs.Receiver;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * One clock per world. Every step samples all switch positions together, settles every wire,
 * then publishes all input levels before delivering any edges. No hash or placement order
 * participates in the result. Nothing is walked while the circuit is unchanged.
 */
public final class SignalNetwork {
    static final String ON = "On";
    private static final int STEPS_PER_SECOND = 20;
    private static final Map<World, SignalNetwork> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());

    private final LongOpenHashSet edits = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<Part> parts = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Receiver> machines = new Long2ObjectOpenHashMap<>();
    private Long2IntOpenHashMap inputs = new Long2IntOpenHashMap();
    private int clock;
    private int previousRate;
    private long solves;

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

    int input(long pos) {
        return inputs.get(pos);
    }

    void changed(long pos) {
        edits.add(pos);
    }

    void tick(World world) {
        int rate = Math.max(1, world.getTps());
        if (previousRate != 0 && rate != previousRate) {
            clock = (int) ((long) clock * rate / previousRate);
        }
        previousRate = rate;
        clock += STEPS_PER_SECOND;
        while (clock >= rate) {
            clock -= rate;
            if (!edits.isEmpty()) {
                sample(world);
            }
        }
    }

    /** One wire lies flat on the face it was placed on. The mask follows its model's local axes. */
    private static final class Part {
        private static final Direction[] LOCAL = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
        final long pos;
        final boolean lever;
        final Direction normal;
        final Direction[] sides = new Direction[4];
        final Part[] links = new Part[4];
        final boolean on;
        int mask;
        int level;

        Part(long pos, boolean lever, boolean on, RotationTuple rotation) {
            this.pos = pos;
            this.lever = lever;
            this.on = on;
            normal = Direction.of(Blocks.rotate(rotation, 0, 1, 0));
            for (int i = 0; i < sides.length; i++) {
                Direction d = LOCAL[i];
                sides[i] = Direction.of(Blocks.rotate(rotation, d.dx, d.dy, d.dz));
            }
        }

        String state() {
            if (lever) {
                return on ? ON : Blocks.DEFAULT_STATE;
            }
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
                Part next = new Part(pos, part.lever, part.lever && ON.equals(Blocks.state(world, x, y, z)),
                    Blocks.rotation(world, x, y, z));
                if (old == null || old.lever != next.lever || old.on != next.on || !Arrays.equals(old.sides, next.sides)
                        || !old.state().equals(Blocks.state(world, x, y, z))) {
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
            } else if (machines.put(pos, receiver) != receiver || inputs.containsKey(pos)) {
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
            int offered = from.lever ? from.level : from.level - 1;
            if (offered <= 0) {
                continue;
            }
            for (Part wire : from.links) {
                if (wire != null && !wire.lever && offered > wire.level) {
                    wire.level = offered;
                    queue.addLast(wire);
                }
            }
        }

        Long2IntOpenHashMap next = new Long2IntOpenHashMap();
        for (Part part : parts.values()) {
            long pos = part.pos;
            if (!part.lever) {
                Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), part.state());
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
            lines.add((part.lever ? "Switch" : "Wire") + " signal: " + part.level + " / " + SignalInputs.MAX);
        }
    }
}
