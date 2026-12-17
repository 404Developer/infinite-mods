package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import javax.annotation.Nullable;

/** Resolve the stone formed at a meeting of two liquids. Only a stationary lava source yields cooled magma. */
final class Cooling {
    private Cooling() {}

    @Nullable
    static String product(String poured, String other, boolean source) {
        boolean intoLava = other.equals("Lava");
        if (!intoLava && !poured.equals("Lava")) return null;
        String stone = switch (intoLava ? poured : other) {
            case "Water" -> source ? "Rock_Stone" : "Rock_Stone_Cobble";
            case "Honey" -> "Rock_Calcite";
            case "Chocolate" -> "Rock_Volcanic";
            default -> null;
        };
        return stone != null && intoLava && source ? "Rock_Magma_Cooled" : stone;
    }

    @Nullable
    static String into(World world, long at, String liquid, @Nullable Fluid other) {
        if (other == null) return null;
        String product = product(liquid, WorldLiquids.liquid(other), WorldLiquids.source(other));
        if (product == null || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()
                || BlockMotion.occupied(world, at)) return null;
        var block = Blocks.type(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at));
        return block != null && BlockType.EMPTY_KEY.equals(block.getId()) ? product : null;
    }

    static boolean place(World world, long at, String product, Fluid other) {
        int x = BlockPos.x(at), y = BlockPos.y(at), z = BlockPos.z(at);
        int level = Fluids.level(world, x, y, z);
        if (!Fluids.set(world, x, y, z, null, 0)) return false;
        if (Blocks.place(world, x, y, z, product, Direction.UP)) return true;
        Fluids.set(world, x, y, z, other.getId(), level);
        return false;
    }
}
