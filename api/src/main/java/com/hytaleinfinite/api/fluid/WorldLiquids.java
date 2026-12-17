package com.hytaleinfinite.api.fluid;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;

/** Resolve portable fluid names against the server's actual world source assets. */
public final class WorldLiquids {
    private static final String SOURCE = "_Source";

    private WorldLiquids() {}

    public static boolean hasSource(String id) {
        if (id == null || id.isBlank() || id.length() > 128) return false;
        var source = Fluid.getAssetMap().getAsset(id + SOURCE);
        return source != null && !source.isUnknown() && (id + SOURCE).equals(source.getId());
    }

    public static boolean source(@Nullable Fluid fluid) {
        return fluid != null && !fluid.isUnknown() && fluid.getId() != null
            && (fluid.getId().endsWith(SOURCE) || "Water_Source_NoRegen".equals(fluid.getId()));
    }

    /** Do not split ids at the first underscore. Slime_Red and Tar_Void are distinct liquids. */
    public static String liquid(@Nullable Fluid fluid) {
        if (fluid == null || fluid.isUnknown() || fluid.getId() == null) return "";
        String id = fluid.getId();
        if ("Water_Source_NoRegen".equals(id) || "Water_NoRegen".equals(id) || "Water_Finite".equals(id)) return "Water";
        if (id.endsWith(SOURCE)) return id.substring(0, id.length() - SOURCE.length());
        return hasSource(id) ? id : "";
    }

    /** Non-destructive pours may share a cell with ordinary foliage. */
    public static boolean permeable(@Nullable BlockType block) {
        return block != null && (BlockType.EMPTY_KEY.equals(block.getId())
            || block.getId().startsWith("Plant_") && Blocks.isClear(block) && block.getBlockEntity() == null);
    }
}
