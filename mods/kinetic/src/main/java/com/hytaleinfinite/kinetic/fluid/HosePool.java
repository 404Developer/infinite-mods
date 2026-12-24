package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticSettings;
import it.unimi.dsi.fastutil.longs.LongArrayList;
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
    private List<Cell> search = new ArrayList<>();
    private final String liquid;
    private final long nozzle;
    private LongOpenHashSet seen = new LongOpenHashSet();
    private final int limit;
    private final boolean renewable;
    private int next;
    private long verifyAt;
    private HosePool review;

    HosePool(World world, long start, String fluid, boolean basin) {
        KineticSettings settings = KineticSettings.current();
        renewable = !basin && ("Water".equals(fluid) && settings.endlessWater()
            || "Lava".equals(fluid) && settings.endlessLava());
        limit = renewable ? settings.hoseThreshold() : Math.min(MAX_SOURCES, Math.max(10_000, settings.hoseThreshold()));
        nozzle = start;
        liquid = fluid;
        visit(world, new Cell(start, null, 0));
        seen.add(start);
    }

    private void visit(World world, Cell cell) {
        search.add(cell);
        if (WorldLiquids.source(Fluids.fluid(world, x(cell.pos), y(cell.pos), z(cell.pos)))) pool.add(cell);
    }

    private boolean matches(World world, long pos) {
        if (y(pos) < 0 || !world.getChunkStore().canContainSection(ChunkUtil.chunkCoordinate(x(pos)),
                ChunkUtil.chunkCoordinate(y(pos)), ChunkUtil.chunkCoordinate(z(pos)))) return false;
        var block = Blocks.type(world, x(pos), y(pos), z(pos));
        if (!WorldLiquids.permeable(block) && (block == null || block.isCubeDrawType()
                || block.getBlockEntity() != null || Blocks.reservedPart(block))) return false;
        return liquid.equals(WorldLiquids.liquid(Fluids.fluid(world, x(pos), y(pos), z(pos))));
    }

    /** Keep a valid supply online during an incremental recount. Never retain a detached pool. */
    HosePool survey(World world, long start, String fluid, boolean basin) {
        if (ready() && world.getTick() >= verifyAt) {
            if (review == null) review = new HosePool(world, start, fluid, basin);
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
        while (next < search.size() && pool.size() < limit && search.size() < MAX_SOURCES) {
            if (next == stop) {
                return;
            }
            Cell cell = search.get(next++);
            if (cell.distance < settings.hoseRange()) {
                for (Direction d : Direction.ALL) {
                    if (d == Direction.DOWN) {
                        continue; // The lowered nozzle sets the bottom of the pool to drain.
                    }
                    long neighbour = BlockPos.offset(cell.pos, d);
                    if (x(neighbour) == x(cell.pos) + d.dx && z(neighbour) == z(cell.pos) + d.dz
                            && y(neighbour) == y(cell.pos) + d.dy && seen.add(neighbour) && matches(world, neighbour)) {
                        visit(world, new Cell(neighbour, cell, cell.distance + 1));
                        if (pool.size() == limit || search.size() == MAX_SOURCES) {
                            break;
                        }
                    }
                }
            }
        }
        pool.sort(Comparator.comparingInt((Cell c) -> y(c.pos)).thenComparingInt(Cell::distance));
        search = null;
        seen = null;
        verifyAt = world.getTick() + 5L * world.getTps();
    }

    boolean endless() {
        return ready() && renewable && pool.size() >= limit;
    }

    boolean ready() {
        return seen == null;
    }

    boolean supplies(World world) {
        return ready() && !pool.isEmpty() && connected(world);
    }

    /** Another pump may have taken this source or a block linking it to the nozzle. */
    boolean connected(World world) {
        if (pool.isEmpty()) {
            var fluid = Fluids.fluid(world, x(nozzle), y(nozzle), z(nozzle));
            return liquid.equals(WorldLiquids.liquid(fluid)) && (!ready()
                || !WorldLiquids.source(fluid) && world.getTick() < verifyAt);
        }
        Cell last = pool.getLast();
        if (!WorldLiquids.source(Fluids.fluid(world, x(last.pos), y(last.pos), z(last.pos)))
                || !Fluids.writeReady(world, x(last.pos), y(last.pos), z(last.pos), null)) return false;
        for (Cell c = last; c != null; c = c.via) {
            if (!matches(world, c.pos)) {
                return false;
            }
        }
        return true;
    }

    boolean consume(World world) {
        if (!supplies(world)) {
            return false;
        }
        if (endless()) return true;
        long pos = pool.getLast().pos;
        if (!Fluids.set(world, x(pos), y(pos), z(pos), null, 0) || matches(world, pos)) {
            return false;
        }
        Cell removed = pool.removeLast();
        clearRunoff(world, removed);
        return true;
    }

    /** Flow is a route to a source, never a second paid bucket. Leave all blocks in place. */
    private void clearRunoff(World world, Cell removed) {
        var settings = KineticSettings.current();
        int budget = settings.hoseScanRate();
        var adjacent = new LongArrayList();
        long origin = removed.pos;
        adjacent.add(origin);
        for (int i = 0; i < adjacent.size() && i < budget; i++) {
            long pos = adjacent.getLong(i);
            for (Direction d : Direction.ALL) {
                long next = BlockPos.offset(pos, d);
                if (y(next) < y(nozzle) || x(next) != x(pos) + d.dx || z(next) != z(pos) + d.dz
                        || y(next) != y(pos) + d.dy || Math.abs(x(next) - x(nozzle)) + Math.abs(z(next) - z(nozzle))
                        + y(next) - y(nozzle) > settings.hoseRange()) continue;
                var fluid = Fluids.fluid(world, x(next), y(next), z(next));
                if (fluid == null || WorldLiquids.source(fluid) || !matches(world, next)) continue;
                if (!pool.isEmpty() && y(next) <= y(origin)) continue;
                if (Fluids.set(world, x(next), y(next), z(next), null, 0)) adjacent.add(next);
                if (adjacent.size() > budget) return;
            }
        }
    }
}
