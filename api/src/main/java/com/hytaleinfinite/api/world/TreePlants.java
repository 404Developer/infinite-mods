package com.hytaleinfinite.api.world;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import javax.annotation.Nullable;

/** Native farming components found inside trees. These checks identify a plant only.
 * Each cutting tool must still authorize each position and check space and drops. */
public final class TreePlants {
    private TreePlants() {}

    /** The former sapling may retain its farming stage, never storage or another component. */
    public static boolean farmOnly(World world, long pos) {
        var ref = BlockModule.getBlockEntity(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (ref == null || !ref.isValid()) return false;
        var data = ref.getStore().getArchetype(ref);
        return data.count() == 2 && data.contains(FarmingBlock.getComponentType())
            && data.contains(BlockModule.BlockStateInfo.getComponentType());
    }

    public static boolean grown(World world, long pos, BlockType type) {
        return NaturalTree.trunk(type.getId()) && !type.isState() && type.getBlockEntity() == null
            && type.getBench() == null && type.getExplosionConfig() == null && farmOnly(world, pos);
    }

    public static boolean crystal(@Nullable BlockType trunk) {
        if (trunk == null) return false;
        return switch (trunk.getId()) {
            case "Wood_Crystal_Trunk", "Wood_Crystal_Trunk_Full" -> true;
            default -> false;
        };
    }

    public static boolean winterBush(@Nullable BlockType type) {
        return type != null && type.getId().contains("Plant_Crop_Berry_Winter_Block")
            && "Plant_Crop_Berry_Winter_Block".equals(Blocks.withoutState(type).getId());
    }

    /** A mature winter bush growing directly on crystal wood can be gathered before the
     * supporting log. A crop beside the tree or on soil is never part of its canopy. */
    public static boolean fruit(World world, long pos, BlockType type) {
        if (!winterBush(type) || !type.isState() || type.getGathering() == null || !type.getGathering().isSoft()
                || !type.getGathering().isHarvestable() || type.getBench() != null || type.getExplosionConfig() != null) return false;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return crystal(Blocks.type(world, x, y - 1, z)) && Blocks.type(world, x, y, z) == type
            && Blocks.base(world, x, y, z) == pos && Blocks.spaces(world, x, y, z).length == 1
            && Fluids.fluid(world, x, y, z) == null && !BlockMotion.occupied(world, pos)
            && !BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))
            && (BlockModule.getBlockEntity(world, x, y, z) == null || farmOnly(world, pos));
    }
}
