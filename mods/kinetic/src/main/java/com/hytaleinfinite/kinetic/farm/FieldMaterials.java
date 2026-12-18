package com.hytaleinfinite.kinetic.farm;

import com.hypixel.hytale.builtin.randomtick.procedures.SpreadToProcedure;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.BlockBreaking;
import javax.annotation.Nullable;

/** Shared single-cell building and planting materials for fixed and mounted tools. */
public final class FieldMaterials {
    public static final String SEEDS = "Plant_Seeds_";
    public static final String SAPLING = "Plant_Sapling_";

    private FieldMaterials() {}

    /** One plain cube per paid item. Reject metadata, active machines, unstable blocks and oversized shapes. */
    public static boolean paving(ItemStack stack) {
        var block = plain(stack);
        return block != null && block.isCubeDrawType();
    }

    /** Only an actual flat lower half cube, in its default upright orientation, can finish a track shoulder. */
    public static boolean halfBlock(ItemStack stack) {
        var block = plain(stack);
        if (block == null || block.getFallingBlockSettings() != null) return false;
        String id = block.getId();
        if (!id.endsWith("_Half") && !id.endsWith("_Slab")) return false;
        var hit = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        var shape = hit.get(com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple.NONE_INDEX);
        if (shape == null || shape.hasDetailBoxes() && shape.getDetailBoxes().length != 1) return false;
        var box = shape.hasDetailBoxes() ? shape.getDetailBoxes()[0] : shape.getBoundingBox();
        return box != null && Math.abs(box.min.x) < 1e-7 && Math.abs(box.min.y) < 1e-7 && Math.abs(box.min.z) < 1e-7
            && Math.abs(box.max.x - 1) < 1e-7 && Math.abs(box.max.y - .5) < 1e-7 && Math.abs(box.max.z - 1) < 1e-7;
    }

    @Nullable private static BlockType plain(ItemStack stack) {
        String id = stack.getItemId();
        if (!id.equals(stack.getBlockKey()) || !stack.isStackableWith(new ItemStack(id, 1))) return null;
        var block = BlockType.getAssetMap().getAsset(id);
        return block != null && id.equals(block.getId()) && !block.isUnknown() && !block.isState()
            && block.getMaterial() == BlockMaterial.Solid && block.getBlockEntity() == null
            && block.getBench() == null && block.getFarming() == null
            && (block.getFallingBlockSettings() == null || id.equals("Soil_Gravel") || id.equals("Soil_Sand"))
            && block.getExplosionConfig() == null && block.getDamageToEntities() <= 0 && !block.isTrigger()
            && block.getBeds() == null && block.getSeats() == null && block.getTickProcedure() == null
            && (block.getInteractions() == null || block.getInteractions().isEmpty())
            && (block.getRandomTickProcedure() == null || block.getRandomTickProcedure() instanceof SpreadToProcedure)
            && (!block.hasSupport() || block.shouldIgnoreSupportWhenPlaced())
            && BlockBreaking.hardness(block) >= 0 && single(block) ? block : null;
    }

    private static boolean single(BlockType block) {
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        return boxes != null && !boxes.protrudesUnitBox();
    }

    @Nullable
    public static String plant(String item) {
        String id;
        if (item.startsWith(SEEDS)) {
            String crop = item.substring(SEEDS.length());
            id = "Plant_Crop_" + (crop.endsWith("_Eternal")
                ? crop.substring(0, crop.length() - "_Eternal".length()) + "_Block_Eternal" : crop + "_Block");
        } else if (item.startsWith(SAPLING)) {
            id = item;
        } else return null;
        var type = BlockType.getAssetMap().getAsset(id);
        return type != null && !type.isUnknown() && !type.isState() && id.equals(type.getId())
            && type.getFarming() != null && single(type) ? id : null;
    }
}
