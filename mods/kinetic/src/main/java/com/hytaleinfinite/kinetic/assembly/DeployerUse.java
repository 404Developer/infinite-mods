package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.farm.FarmSupplies;
import com.hytaleinfinite.kinetic.farm.FieldMaterials;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mixing.Burners;
import javax.annotation.Nullable;

/** One stroke into the world. A change of tool, support or target cancels the stroke. */
record DeployerUse(Action action, String supply, String product, BlockType target, BlockType support, Direction face) {
    enum Action { BUILD, SOW, PLANT, GROW, FEED }

    static boolean accepts(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getItem() == null) return false;
        String id = stack.getItemId();
        return FarmSupplies.DRESSING.equals(id) || FieldMaterials.plant(id) != null
            || Burners.fuel(stack) || FieldMaterials.paving(stack);
    }

    @Nullable
    static DeployerUse plan(World world, int x, int y, int z, Direction face, @Nullable ItemStack hand) {
        if (!world.isInThread() || ItemStack.isEmpty(hand) || hand.getItem() == null || y < 1) return null;
        String id = hand.getItemId();
        long pos = BlockPos.pack(x, y, z);
        var type = Blocks.type(world, x, y, z);
        var floor = Blocks.type(world, x, y - 1, z);
        var drive = KineticNetworks.of(world);
        if (type == null || floor == null || type.isUnknown() || floor.isUnknown()
                || Fluids.fluid(world, x, y, z) != null || drive.isSwept(x, y, z)
                || Blocks.base(world, x, y, z) != pos || Bonds.group(world, pos).length > 1
                || drive.isSwept(x, y + 1, z) || BlockMotion.occupied(world, pos)
                || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))) return null;

        // Wood can be fuel or a building material. The target, including its intake rule, decides.
        var burner = Burners.at(world, x, y, z);
        if (burner != null && burner.insert(hand, true) == 1) {
            return new DeployerUse(Action.FEED, id, "", type, floor, face);
        }
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return null;
        if (FarmSupplies.DRESSING.equals(id)) {
            return FarmSupplies.canFertilize(world, x, y, z)
                ? new DeployerUse(Action.GROW, id, "", type, floor, face) : null;
        }
        if (!BlockMotion.clear(world, pos)) return null;
        String plant = FieldMaterials.plant(id);
        if (plant != null) {
            if (Blocks.base(world, x, y - 1, z) != BlockPos.offset(pos, Direction.DOWN)
                    || drive.isSwept(x, y - 1, z) || !BlockMotion.clear(world, BlockPos.offset(pos, Direction.UP))) return null;
            boolean bed = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y - 1, z) != null;
            boolean tree = id.startsWith(FieldMaterials.SAPLING);
            if (tree ? bed || !floor.getId().startsWith("Soil_") : !bed) return null;
            return new DeployerUse(tree ? Action.PLANT : Action.SOW, id, plant, type, floor, face);
        }
        if (!FieldMaterials.paving(hand)) return null;
        // Build on a floor, against a wall or under a ceiling. A support never supplies an item.
        BlockType support = solid(world, x, y - 1, z);
        if (support == null && face != Direction.DOWN) {
            support = solid(world, x + face.dx, y + face.dy, z + face.dz);
        }
        return support == null ? null : new DeployerUse(Action.BUILD, id, id, type, support, face);
    }

    @Nullable
    private static BlockType solid(World world, int x, int y, int z) {
        var support = Blocks.type(world, x, y, z);
        if (support == null || support.isUnknown() || !support.isCubeDrawType()
                || Blocks.base(world, x, y, z) != BlockPos.pack(x, y, z) || KineticNetworks.of(world).isSwept(x, y, z)
                || BlockModule.getBlockEntity(world, x, y, z) != null) return null;
        String id = support.getId();
        return support.isFullySupportive() || id.startsWith("Rock_") || id.startsWith("Soil_")
            || id.startsWith("Wood_") ? support : null;
    }

    /** Recompute immediately before the world edit. Inventory is charged only after a successful edit. */
    boolean apply(World world, int x, int y, int z, ItemStack hand) {
        if (!equals(plan(world, x, y, z, face, hand))) return false;
        return switch (action) {
            case GROW -> FarmSupplies.fertilize(world, x, y, z);
            case FEED -> Burners.use(world, x, y, z, hand) == 1;
            case SOW, PLANT, BUILD -> Blocks.place(world, x, y, z, product, Direction.UP);
        };
    }

    String describe() {
        return switch (action) {
            case GROW -> "Advance the crop one stage";
            case FEED -> "Refill the burner";
            case SOW -> "Sow the tilled bed";
            case PLANT -> "Plant a sapling on soil";
            case BUILD -> "Place one block against the support";
        };
    }
}
