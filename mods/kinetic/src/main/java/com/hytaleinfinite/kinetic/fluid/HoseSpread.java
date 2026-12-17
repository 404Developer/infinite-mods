package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticSettings;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Comparator;
import java.util.PriorityQueue;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** Open filling follows gravity, then spreads over the lowest available surface.
 * The queue survives partial buckets. Inspect the live route before every payment. */
final class HoseSpread {
    private record Cell(long pos, int distance, Cell via) {}
    private final PriorityQueue<Cell> queue = new PriorityQueue<>(Comparator
        .comparingInt((Cell c) -> y(c.pos)).thenComparingInt(Cell::distance).thenComparingLong(Cell::pos));
    private final LongOpenHashSet seen = new LongOpenHashSet();
    private final int range = KineticSettings.current().hoseRange();
    private final int limit = KineticSettings.current().hoseFillLimit();
    private final long nozzle;
    private final String liquid;
    private long tick = Long.MIN_VALUE;
    private long retry;
    private int budget;

    HoseSpread(long nozzle, String liquid) {
        this.nozzle = nozzle;
        this.liquid = liquid;
        reset();
    }

    private void reset() {
        queue.clear();
        seen.clear();
        queue.add(new Cell(nozzle, 0, null));
        seen.add(nozzle);
        retry = 0;
    }

    boolean matches(long nozzle, String liquid) {
        return this.nozzle == nozzle && this.liquid.equals(liquid);
    }

    private boolean open(World world, long pos) {
        var block = Blocks.type(world, x(pos), y(pos), z(pos));
        if (!WorldLiquids.permeable(block)) return false;
        var fluid = Fluids.fluid(world, x(pos), y(pos), z(pos));
        return fluid == null || liquid.equals(WorldLiquids.liquid(fluid));
    }

    private boolean full(World world, long pos) {
        return WorldLiquids.source(Fluids.fluid(world, x(pos), y(pos), z(pos)));
    }

    private boolean connected(World world, Cell cell) {
        for (Cell c = cell; c != null; c = c.via) {
            if (!open(world, c.pos)) return false;
            // A vertical drop can cross air. A lateral step needs the previous source.
            if (c.via != null && y(c.pos) == y(c.via.pos) && !full(world, c.via.pos)) return false;
        }
        return true;
    }

    private boolean enqueue(World world, Cell via, Direction direction) {
        if (via.distance >= range || seen.size() >= limit) return false;
        long pos = BlockPos.offset(via.pos, direction);
        if (y(pos) <= 0 || y(pos) != y(via.pos) + direction.dy || x(pos) != x(via.pos) + direction.dx
                || z(pos) != z(via.pos) + direction.dz || seen.contains(pos) || !open(world, pos)) return false;
        seen.add(pos);
        queue.add(new Cell(pos, via.distance + 1, via));
        return true;
    }

    private void advance(World world, Cell cell) {
        queue.remove();
        for (Direction d : Direction.ALL) {
            if (d != Direction.UP) enqueue(world, cell, d);
        }
    }

    HoseBasin.Target find(World world) {
        long now = world.getTick();
        if (now != tick) {
            tick = now;
            budget = KineticSettings.current().hoseScanRate();
        }
        if (queue.isEmpty() && now >= retry) reset();
        while (!queue.isEmpty() && budget > 0) {
            Cell cell = queue.element();
            long pos = cell.pos;
            if (!open(world, pos)) {
                budget--;
                queue.remove();
                continue;
            }
            if (full(world, pos)) {
                budget--;
                advance(world, cell);
                continue;
            }
            if (enqueue(world, cell, Direction.DOWN)) {
                budget--;
                continue;
            }
            long below = BlockPos.offset(pos, Direction.DOWN);
            var floor = Blocks.type(world, x(below), y(below), z(below));
            if (floor == null || !((open(world, below) && full(world, below))
                    || floor.getMaterial() == BlockMaterial.Solid && Fluids.fluid(world, x(below), y(below), z(below)) == null)) {
                budget--;
                queue.remove();
                continue;
            }
            if (!connected(world, cell)) {
                budget--;
                reset();
                continue;
            }
            return new HoseBasin.Target(BlockMotion.occupied(world, pos)
                ? HoseBasin.Result.OCCUPIED : HoseBasin.Result.READY, pos);
        }
        if (!queue.isEmpty()) return new HoseBasin.Target(HoseBasin.Result.SEARCHING, 0);
        if (now >= retry) retry = now + Math.max(1, world.getTps());
        return new HoseBasin.Target(seen.size() >= limit ? HoseBasin.Result.TOO_LARGE : HoseBasin.Result.FULL, 0);
    }
}
