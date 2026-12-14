package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** Search outwards from the nozzle, then take finite sources from the edge back towards it. */
final class HosePool {
    private static final int LIMIT = 10_000;
    private static final int PER_TICK = 96;
    private record Cell(long pos, Cell via, int distance) {}
    private final List<Cell> pool = new ArrayList<>();
    private LongOpenHashSet seen = new LongOpenHashSet();
    private int next;

    HosePool(long start) {
        pool.add(new Cell(start, null, 0));
        seen.add(start);
    }

    private static boolean lava(World world, long pos) {
        if (y(pos) < 0 || !HosePulley.air(Blocks.type(world, x(pos), y(pos), z(pos)))) {
            return false;
        }
        var fluid = Fluids.fluid(world, x(pos), y(pos), z(pos));
        return fluid != null && "Lava_Source".equals(fluid.getId());
    }

    void advance(World world) {
        if (ready()) {
            return;
        }
        int stop = next + PER_TICK;
        while (next < pool.size() && pool.size() < LIMIT) {
            if (next == stop) {
                return;
            }
            Cell cell = pool.get(next++);
            if (cell.distance < HosePulley.REACH) {
                for (Direction d : Direction.ALL) {
                    if (d == Direction.DOWN) {
                        continue; // The lowered nozzle sets the bottom of the pool to drain.
                    }
                    long neighbour = BlockPos.offset(cell.pos, d);
                    if (seen.add(neighbour) && lava(world, neighbour)) {
                        pool.add(new Cell(neighbour, cell, cell.distance + 1));
                        if (pool.size() == LIMIT) {
                            break;
                        }
                    }
                }
            }
        }
        seen = null;
    }

    boolean ready() {
        return seen == null;
    }

    /** Another pump may have taken this source or a block linking it to the nozzle. */
    boolean connected(World world) {
        if (pool.isEmpty()) {
            return false;
        }
        for (Cell c = pool.getLast(); c != null; c = c.via) {
            if (!lava(world, c.pos)) {
                return false;
            }
        }
        return true;
    }

    boolean consume(World world) {
        if (!ready() || !connected(world)) {
            return false;
        }
        long pos = pool.getLast().pos;
        if (!Fluids.set(world, x(pos), y(pos), z(pos), null, 0) || lava(world, pos)) {
            return false;
        }
        pool.removeLast();
        return true;
    }
}
