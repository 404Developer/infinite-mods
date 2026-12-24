package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Objects;
import java.util.function.LongConsumer;

/** The interior of a level rectangle, in the head's local coordinates. No world or chunk references. */
public record WorkArea(long first, Direction front, int width, int depth, State state) {
    public static final String MARKER = "Circuitry_Area_Marker";
    public static final int STANDARD = 64;
    public static final int LIMIT = 128;
    public enum State { NONE, INCOMPLETE, TOO_LARGE, UNLOADED, READY }

    private static WorkArea empty(State state) {
        return new WorkArea(0, Direction.SOUTH, 0, 0, state);
    }

    public boolean valid() { return state == State.READY; }
    public boolean present() { return state != State.NONE; }
    public boolean unloaded() { return state == State.UNLOADED; }
    public int count() { return width * depth; }

    /** Check every column occupied by a model, including its off-centre filler cells. */
    public boolean containsColumn(long pos) {
        int x = BlockPos.x(pos) - BlockPos.x(first), z = BlockPos.z(pos) - BlockPos.z(first);
        int across = x * front.dz - z * front.dx;
        int along = x * front.dx + z * front.dz;
        return valid() && across >= 0 && along >= 0 && across < width && along < depth;
    }

    /** Row-major from the near edge. Never returns a marker cell. */
    public long cell(int index) {
        Objects.checkIndex(index, count());
        int across = index % width, along = index / width;
        return marker(across, along);
    }

    /** Trace only the validated perimeter. Interior material and neighbouring rectangles stay independent. */
    void markers(LongConsumer visit) {
        if (!valid()) return;
        for (int across = -1; across <= width; across++) {
            visit.accept(marker(across, -1));
            visit.accept(marker(across, depth));
        }
        for (int along = 0; along < depth; along++) {
            visit.accept(marker(-1, along));
            visit.accept(marker(width, along));
        }
    }

    private long marker(int across, int along) {
        return BlockPos.offset(first, front.dz * across + front.dx * along, 0, front.dz * along - front.dx * across);
    }

    /**
     * Follow just the four edges, starting at the marker directly ahead. The controller may be
     * anywhere along the near edge. Missing chunks must never look like an absent or shorter frame.
     */
    public static WorkArea find(World world, long controller, Direction front, int start, int limit) {
        if (front.dy != 0 || start < 1 || start > LIMIT || limit < 3 || limit > LIMIT) {
            return empty(State.INCOMPLETE);
        }
        long anchor = BlockPos.offset(controller, start * front.dx, 0, start * front.dz);
        var block = FieldWork.block(world, anchor);
        if (block == null) {
            return empty(State.UNLOADED);
        }
        if (!MARKER.equals(Blocks.withoutState(block).getId())) {
            return empty(State.NONE);
        }
        Direction across = Direction.of(front.dz, 0, -front.dx);
        int left = run(world, anchor, across.opposite(), limit);
        int right = run(world, anchor, across, limit);
        if (left < 0 || right < 0) {
            return empty(State.UNLOADED);
        }
        int width = left + right - 1;
        if (width < 1 || width > limit - 2) {
            return empty(width < 1 ? State.INCOMPLETE : State.TOO_LARGE);
        }
        long a = BlockPos.offset(anchor, -left * across.dx, 0, -left * across.dz);
        long b = BlockPos.offset(anchor, right * across.dx, 0, right * across.dz);
        int side = run(world, a, front, limit);
        int other = run(world, b, front, limit);
        if (side < 0 || other < 0) {
            return empty(State.UNLOADED);
        }
        if (side >= limit || other >= limit) {
            return empty(State.TOO_LARGE);
        }
        if (side != other || side < 2) {
            return empty(State.INCOMPLETE);
        }
        long far = BlockPos.offset(a, side * front.dx, 0, side * front.dz);
        int end = run(world, far, across, width + 1);
        if (end != width + 1) {
            return empty(end < 0 ? State.UNLOADED : State.INCOMPLETE);
        }
        // Edges alone do not prove that an interior chunk of a wide plot is loaded.
        long first = BlockPos.offset(a, front.dx + across.dx, 0, front.dz + across.dz);
        for (int i = 0; i < width; i += ChunkUtil.SIZE_MASK + 1) {
            for (int j = 0; j < side - 1; j += ChunkUtil.SIZE_MASK + 1) {
                if (Blocks.sectionRef(world, BlockPos.x(first) + across.dx * i + front.dx * j, BlockPos.y(first),
                        BlockPos.z(first) + across.dz * i + front.dz * j) == null) {
                    return empty(State.UNLOADED);
                }
            }
        }
        return new WorkArea(first, front, width, side - 1, State.READY);
    }

    /** Consecutive markers after the starting cell. A negative result means the edge left loaded space. */
    private static int run(World world, long pos, Direction step, int limit) {
        for (int n = 0; n < limit; n++) {
            pos = BlockPos.offset(pos, step);
            var block = FieldWork.block(world, pos);
            if (block == null) {
                return -1;
            }
            if (!MARKER.equals(Blocks.withoutState(block).getId())) {
                return n;
            }
        }
        return limit;
    }
}
