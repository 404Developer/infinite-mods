package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticSettings;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** Search outwards and up. Consume the highest, most distant sources before their supporting path. */
final class HosePool {
    private static final int MAX_SOURCES = 100_000;
    private record Cell(long pos, Cell via, int distance) {}
    private final List<Cell> pool = new ArrayList<>();
    private final String source;
    private LongOpenHashSet seen = new LongOpenHashSet();
    private final int limit;
    private final boolean renewable;
    private int next;
    private long verifyAt;
    private HosePool review;

    HosePool(long start, String fluid, boolean basin) {
        KineticSettings settings = KineticSettings.current();
        renewable = !basin && ("Water".equals(fluid) ? settings.endlessWater() : settings.endlessLava());
        limit = renewable ? settings.hoseThreshold() : Math.min(MAX_SOURCES, Math.max(10_000, settings.hoseThreshold()));
        source = fluid + "_Source";
        pool.add(new Cell(start, null, 0));
        seen.add(start);
    }

    private boolean matches(World world, long pos) {
        if (y(pos) < 0 || !world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x(pos)),
                ChunkUtil.chunkCoordinate(y(pos)), ChunkUtil.chunkCoordinate(z(pos)))
                || !HosePulley.air(Blocks.type(world, x(pos), y(pos), z(pos)))) {
            return false;
        }
        var fluid = Fluids.fluid(world, x(pos), y(pos), z(pos));
        return fluid != null && source.equals(fluid.getId());
    }

    /** Keep a valid supply online during an incremental recount. Never retain a detached pool. */
    HosePool survey(World world, long start, String fluid, boolean basin) {
        if (ready() && world.getTick() >= verifyAt) {
            if (review == null) review = new HosePool(start, fluid, basin);
            review.advance(world);
            if (review.ready() || !endless()) return review;
        } else {
            advance(world);
        }
        return this;
    }

    private void advance(World world) {
        if (ready()) {
            return;
        }
        var settings = KineticSettings.current();
        int stop = next + settings.hoseScanRate();
        while (next < pool.size() && pool.size() < limit) {
            if (next == stop) {
                return;
            }
            Cell cell = pool.get(next++);
            if (cell.distance < settings.hoseRange()) {
                for (Direction d : Direction.ALL) {
                    if (d == Direction.DOWN) {
                        continue; // The lowered nozzle sets the bottom of the pool to drain.
                    }
                    long neighbour = BlockPos.offset(cell.pos, d);
                    if (x(neighbour) == x(cell.pos) + d.dx && z(neighbour) == z(cell.pos) + d.dz
                            && y(neighbour) == y(cell.pos) + d.dy && seen.add(neighbour) && matches(world, neighbour)) {
                        pool.add(new Cell(neighbour, cell, cell.distance + 1));
                        if (pool.size() == limit) {
                            break;
                        }
                    }
                }
            }
        }
        pool.sort(Comparator.comparingInt((Cell c) -> y(c.pos)).thenComparingInt(Cell::distance));
        seen = null;
        verifyAt = world.getTick() + 5L * world.getTps();
    }

    boolean endless() {
        return ready() && renewable && pool.size() >= limit;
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
            if (!matches(world, c.pos)) {
                return false;
            }
        }
        return true;
    }

    boolean consume(World world) {
        if (!ready() || !connected(world)) {
            return false;
        }
        if (endless()) return true;
        long pos = pool.getLast().pos;
        if (!Fluids.set(world, x(pos), y(pos), z(pos), null, 0) || matches(world, pos)) {
            return false;
        }
        pool.removeLast();
        return true;
    }
}
