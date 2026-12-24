package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.fluid.FluidContainers;

/** A fresh reading of the whole shaft. Only the open cells above the first obstruction count. */
record PumpIntake(int length, End end, String liquid) {
    PumpIntake(int length, End end) { this(length, end, ""); }
    enum End {
        WATER, LAVA, OIL, SOURCE, LOWERING, BLOCKED, FLOWING, UNLOADED, FLOOR
    }

    String fluid() {
        return switch (end) {
            case WATER -> "Water";
            case LAVA -> "Lava";
            case OIL -> "CrudeOil";
            case SOURCE, FLOWING -> liquid;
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
            if (OIL_SAND.equals(block.getId())) return new PumpIntake(depth, End.OIL);
            if (!Blocks.isClear(block)) {
                return new PumpIntake(depth, End.BLOCKED);
            }
            var fluid = Fluids.fluid(world, x, here, z);
            if (fluid != null) {
                String id = WorldLiquids.liquid(fluid);
                if (Fluids.isSource(fluid) && "Water".equals(id)) {
                    return new PumpIntake(depth, End.WATER);
                }
                if ("Lava_Source".equals(fluid.getId())) return new PumpIntake(depth, End.LAVA);
                if (WorldLiquids.source(fluid) && FluidContainers.supported(id)) return new PumpIntake(depth, End.SOURCE, id);
                // A finite current can lead to a still source. Flowing water is never
                // a substitute for the direct renewable water source.
                if (!"Water".equals(id) && id.equals(fluid.getId()) && WorldLiquids.hasSource(id)
                        && FluidContainers.supported(id)) return new PumpIntake(depth, End.FLOWING, id);
                return new PumpIntake(depth, End.FLOWING);
            }
            if (depth >= reach) {
                return new PumpIntake(depth, End.LOWERING);
            }
        }
        return new PumpIntake(y, End.FLOOR);
    }

    static final String OIL_SAND = "Circuitry_Oil_Sand";
}
