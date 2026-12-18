package com.hytaleinfinite.kinetic.building;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;

/** Matching workshop slabs use the equivalent full cut on a drawing. Native pairs use two halves. */
public final class Masonry {
    private Masonry() {}

    public static boolean cut(String id) {
        return id != null && (id.startsWith("Kinetic_Masonry_") || id.startsWith("Kinetic_Copperwork_"));
    }

    public static boolean pair(@Nullable BlockType type) {
        if (type == null || !type.isState() || !"Block".equals(type.getCurrentInteractionState())) return false;
        return BlockMotion.buildingShape(type) && Blocks.withoutState(type).getId().endsWith("_Half");
    }

    @Nullable public static BlockType stock(@Nullable BlockType type) {
        var base = Blocks.buildingBase(type);
        if (base == null || !cut(base.getId()) || !pair(type)) return base;
        String id = base.getId();
        return BlockType.getAssetMap().getAsset(id.substring(0, id.length() - "_Half".length()));
    }
}
