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
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** A pour is legal only after inspecting the whole enclosure, including its floor and rim. */
final class HoseBasin {
    enum Cell { EMPTY, FULL, WALL, UNSAFE }
    @FunctionalInterface
    interface View {
        Cell read(long pos);
    }

    enum Result { SEARCHING, READY, FULL, TOO_LARGE, OPEN, OCCUPIED }
    record Target(Result result, long pos) {
        boolean ready() { return result == Result.READY; }
    }

    private HoseBasin() {}

    static Target find(World world, long nozzle, String fluid) {
        String source = WorldLiquids.sourceId(fluid);
        Target target = search(nozzle, pos -> {
            var block = Blocks.type(world, x(pos), y(pos), z(pos));
            if (block == null) return Cell.UNSAFE;
            var liquid = Fluids.fluid(world, x(pos), y(pos), z(pos));
            if (HosePulley.air(block)) {
                if (liquid == null) return Cell.EMPTY;
                return source.equals(liquid.getId()) ? Cell.FULL : Cell.UNSAFE;
            }
            // A gate, a plant or a piece of machinery cannot seal a reservoir.
            return liquid == null && block.getMaterial() == BlockMaterial.Solid && block.isCubeDrawType()
                ? Cell.WALL : Cell.UNSAFE;
        });
        return target.ready() && BlockMotion.occupied(world, target.pos) ? new Target(Result.OCCUPIED, 0) : target;
    }

    /** Lowest dry space wins. Breadth first order breaks ties in favour of the nearest one. */
    static Target search(long nozzle, View view) {
        var seen = new LongOpenHashSet();
        var queue = new LongArrayList();
        seen.add(nozzle);
        queue.add(nozzle);
        Target target = new Target(Result.FULL, 0);
        int count = 0;
        int radius = KineticSettings.current().hoseRange();
        int limit = KineticSettings.current().hoseFillLimit();
        for (int i = 0; i < queue.size(); i++) {
            long pos = queue.getLong(i);
            Cell cell = view.read(pos);
            if (cell == Cell.WALL && i != 0) continue;
            if (cell == Cell.UNSAFE || cell == Cell.WALL || y(pos) <= 0) return new Target(Result.OPEN, 0);
            if (++count > limit || Math.abs(x(pos) - x(nozzle)) > radius
                || Math.abs(z(pos) - z(nozzle)) > radius || y(nozzle) - y(pos) > radius) {
                return new Target(Result.TOO_LARGE, 0);
            }
            if (cell == Cell.EMPTY && (!target.ready() || y(pos) < y(target.pos))) {
                target = new Target(Result.READY, pos);
            }
            for (Direction d : Direction.ALL) {
                if (d == Direction.UP) continue;
                long next = BlockPos.offset(pos, d);
                if (x(next) != x(pos) + d.dx || z(next) != z(pos) + d.dz) return new Target(Result.OPEN, 0);
                if (seen.add(next)) queue.add(next);
            }
        }
        return target;
    }
}
