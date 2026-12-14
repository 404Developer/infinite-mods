package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;

/** A fresh reading of the whole shaft. Only the open cells above the first obstruction count. */
record PumpIntake(int length, End end) {
    enum End {
        WATER, LAVA, LOWERING, BLOCKED, FLOWING, UNLOADED, FLOOR
    }

    String fluid() {
        return switch (end) {
            case WATER -> "Water";
            case LAVA -> "Lava";
            default -> "";
        };
    }

    /** A direct source needs no extension. An unloaded section must never look like more air. */
    static PumpIntake trace(World world, int x, int y, int z, int reach) {
        for (int depth = 0; depth < y; depth++) {
            int here = y - depth - 1;
            var block = Blocks.type(world, x, here, z);
            if (block == null) {
                return new PumpIntake(depth, End.UNLOADED);
            }
            if (!Blocks.isClear(block)) {
                return new PumpIntake(depth, End.BLOCKED);
            }
            var fluid = Fluids.fluid(world, x, here, z);
            if (fluid != null) {
                if (Fluids.isSource(fluid) && Fluids.isWater(fluid)) {
                    return new PumpIntake(depth, End.WATER);
                }
                return new PumpIntake(depth, "Lava_Source".equals(fluid.getId()) ? End.LAVA : End.FLOWING);
            }
            if (depth >= reach) {
                return new PumpIntake(depth, End.LOWERING);
            }
        }
        return new PumpIntake(y, End.FLOOR);
    }
}
