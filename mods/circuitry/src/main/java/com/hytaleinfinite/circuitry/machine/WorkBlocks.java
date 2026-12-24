package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import com.hytaleinfinite.api.world.BlockBreaking;
import javax.annotation.Nullable;

/** Solid, single-cell material that can be handled without serializing a machine or container. */
public final class WorkBlocks {
    private WorkBlocks() {}

    public static boolean ordinary(@Nullable BlockType block) {
        if (block == null || block.isUnknown() || block.isState() || block.getMaterial() != BlockMaterial.Solid
                || block.getBlockEntity() != null || block.getBench() != null || block.getFarming() != null
                || block.getExplosionConfig() != null || block.getDamageToEntities() > 0
                || WorkArea.MARKER.equals(block.getId()) || Assembly.of(block) != null || AssemblyPart.of(block) != null
                || BlockBreaking.hardness(block) < 0) return false;
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        return boxes != null && !boxes.protrudesUnitBox();
    }
}
