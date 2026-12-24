package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongFunction;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A closed, flat path is defined by physical sockets, even where two unrelated runs are side by side. */
record FieldLoop(List<Gate> gates, int detectors, String layout, String problem) {
    static final int LIMIT = 128;

    record Gate(long pos, String id, RotationTuple rotation) {
        Direction local(int x, int z) {
            return Direction.of(Blocks.rotate(rotation, x, 0, z));
        }

        boolean upright() {
            return Direction.of(Blocks.rotate(rotation, 0, 1, 0)) == Direction.UP;
        }

        @Nullable Direction exit(Direction entry) {
            if (!upright()) {
                return null;
            }
            Direction a = local(-1, 0);
            Direction b = Accelerators.BEND.equals(id) ? local(0, -1) : a.opposite();
            return entry == a ? b : entry == b ? a : null;
        }

        boolean unchanged(World world) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var actual = Blocks.withoutState(Blocks.type(world, x, y, z));
            return actual != null && id.equals(actual.getId()) && rotation.equals(Blocks.rotation(world, x, y, z))
                && (!Accelerators.CHANNEL.equals(id) || Accelerators.steering(world, pos) == 0);
        }
    }

    boolean closed() { return problem.isEmpty(); }

    boolean intact(World world) {
        for (Gate gate : gates) {
            if (!gate.unchanged(world)) {
                return false;
            }
        }
        return true;
    }

    static FieldLoop scan(World world, long start, boolean reverse) {
        return trace(start, reverse, pos -> {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var base = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (base != null && Accelerators.CHANNEL.equals(base.getId()) && Accelerators.steering(world, pos) != 0) {
                return new Gate(pos, "Angled", RotationTuple.NONE);
            }
            return base == null ? null : new Gate(pos, base.getId(), Blocks.rotation(world, x, y, z));
        });
    }

    private static FieldLoop fault(List<Gate> path, int sensors, String why, long pos) {
        return new FieldLoop(List.copyOf(path), sensors, "", why + " · " + BlockPos.toString(pos));
    }

    /** Follow a single socket chain. Stop at the first fault and report the actual repair location. */
    static FieldLoop trace(long start, boolean reverse, LongFunction<Gate> read) {
        Gate origin = read.apply(start);
        if (origin == null || !Accelerators.ID.equals(origin.id) || !origin.upright()) {
            return fault(List.of(), 0, "Check controller", start);
        }
        List<Gate> path = new ArrayList<>();
        path.add(origin);
        var visited = new LongOpenHashSet();
        var layout = new StringBuilder();
        Direction initial = origin.local(reverse ? -1 : 1, 0);
        Direction travel = initial;
        long next = BlockPos.offset(start, travel);
        int sensors = 0;
        int x0 = BlockPos.x(start), x1 = x0, z0 = BlockPos.z(start), z1 = z0;
        while (next != start) {
            if (path.size() >= LIMIT) {
                return fault(path, sensors, "Over 128 blocks", next);
            }
            if (!visited.add(next)) {
                return fault(path, sensors, "Loop crosses itself", next);
            }
            Gate gate = read.apply(next);
            if (gate == null) {
                return fault(path, sensors, "Track unloaded", next);
            }
            if (Accelerators.ID.equals(gate.id)) {
                return fault(path, sensors, "Second controller", next);
            }
            if (!Accelerators.track(gate.id)) {
                return fault(path, sensors, "Missing track", next);
            }
            Direction exit = gate.exit(travel.opposite());
            if (exit == null) {
                return fault(path, sensors, "Turn the track", next);
            }
            path.add(gate);
            x0 = Math.min(x0, BlockPos.x(next));
            x1 = Math.max(x1, BlockPos.x(next));
            z0 = Math.min(z0, BlockPos.z(next));
            z1 = Math.max(z1, BlockPos.z(next));
            boolean detector = Accelerators.DETECTOR.equals(gate.id);
            if (detector) {
                sensors++;
            }
            // Store relative shape and detector sites, never a world or a chunk handle.
            layout.append((char) ((detector ? 'a' : 'A') + travel.ordinal()));
            next = BlockPos.offset(next, exit);
            travel = exit;
        }
        if (travel != initial) {
            return fault(path, sensors, "Use both side ports", start);
        }
        if (path.size() < 8 || x1 - x0 < 2 || z1 - z0 < 2) {
            return fault(path, sensors, "Build at least 3 × 3", start);
        }
        return new FieldLoop(List.copyOf(path), sensors, layout.toString(), "");
    }

    /** A quadratic arc through the two face centres rounds each bend, tangent to the next track. */
    Vector3d position(double distance) {
        int n = gates.size();
        int middle = (int) Math.floor(distance + 0.5);
        double t = distance + 0.5 - middle;
        long a = gates.get(Math.floorMod(middle - 1, n)).pos;
        long b = gates.get(middle % n).pos;
        long c = gates.get((middle + 1) % n).pos;
        double before = 0.5 * (1 - t) * (1 - t), after = 0.5 * t * t;
        return new Vector3d(BlockPos.x(b) + .5 + before * (BlockPos.x(a) - BlockPos.x(b)) + after * (BlockPos.x(c) - BlockPos.x(b)),
            BlockPos.y(b) + .5, BlockPos.z(b) + .5 + before * (BlockPos.z(a) - BlockPos.z(b)) + after * (BlockPos.z(c) - BlockPos.z(b)));
    }
}
