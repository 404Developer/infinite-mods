package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/** The link and the tool both consult the same unobstructed shelves, including across chunk borders. */
public final class ArcanePower {
    private ArcanePower() {}

    /** Returns -1 away from a bench and 0 through 15 on a bench. */
    public static int read(World world, int x, int y, int z) {
        long bench = Blocks.base(world, x, y, z);
        x = BlockPos.x(bench);
        y = BlockPos.y(bench);
        z = BlockPos.z(bench);
        if (!"Bench_Arcane".equals(Instruments.block(world, x, y, z))) return -1;
        var shelves = new LongOpenHashSet();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (Math.max(Math.abs(dx), Math.abs(dz)) != 2) continue;
            for (int h = y; h <= y + 1; h++) {
                int bx = x + dx / 2, bz = z + dz / 2;
                if (!Blocks.isClear(Blocks.type(world, bx, h, bz)) && Blocks.base(world, bx, h, bz) != bench) continue;
                long pos = Blocks.base(world, x + dx, h, z + dz);
                String id = Instruments.block(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
                if (id.startsWith("Furniture_") && (id.contains("Bookshelf") || id.contains("Bookcase"))) shelves.add(pos);
            }
        }
        return Math.min(15, shelves.size());
    }

    public static int level(int shelves) {
        return Math.clamp(shelves, 0, 15) * 2;
    }

    public static int batch(int shelves) {
        return 1 + level(shelves) * 4 / 30;
    }
}
