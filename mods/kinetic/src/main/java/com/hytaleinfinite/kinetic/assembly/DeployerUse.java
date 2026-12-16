package com.hytaleinfinite.kinetic.assembly;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.farm.FarmSupplies;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mixing.Burners;
import java.util.Set;
import javax.annotation.Nullable;

/** One downward stroke into the world. A change of tool, support or target cancels the stroke. */
record DeployerUse(Action action, String supply, String product, BlockType target, BlockType floor) {
    enum Action { BUILD, SOW, GROW, FEED }

    private static final Set<String> MATERIALS = Set.of(
        "Soil_Dirt", "Soil_Grass", "Soil_Clay", "Soil_Gravel", "Soil_Sand",
        "Rock_Stone_Cobble", "Rock_Shale", "Rock_Marble", "Rock_Lime", "Rock_Sandstone",
        "Wood_Hardwood_Planks", "Wood_Softwood_Planks", "Wood_Lightwood_Planks", "Wood_Darkwood_Planks",
        "Wood_Redwood_Planks", "Wood_Goldenwood_Planks", "Wood_Blackwood_Planks", "Wood_Deadwood_Planks",
        "Wood_Drywood_Planks", "Wood_Greenwood_Planks", "Wood_Tropicalwood_Planks");
    private static final Set<String> PAVING = Set.of("Rock_Stone", "Rock_Aqua", "Rock_Basalt", "Rock_Calcite",
        "Rock_Chalk", "Rock_Quartzite", "Rock_Slate", "Rock_Volcanic");
    private static final String SEEDS = "Plant_Seeds_";

    private static boolean material(String id) {
        if (MATERIALS.contains(id)) return true;
        if (id.endsWith("_Brick_Smooth")) return PAVING.contains(id.substring(0, id.length() - "_Brick_Smooth".length()));
        if (id.endsWith("_Brick")) return PAVING.contains(id.substring(0, id.length() - "_Brick".length()));
        return PAVING.contains(id);
    }

    /** Many seeds grow trees or special plants. Only take seeds for an actual single-cell crop. */
    @Nullable
    private static BlockType crop(String id) {
        if (!id.startsWith(SEEDS)) return null;
        String seed = id.substring(SEEDS.length());
        String name = "Plant_Crop_" + (seed.endsWith("_Eternal")
            ? seed.substring(0, seed.length() - "_Eternal".length()) + "_Block_Eternal" : seed + "_Block");
        var crop = BlockType.getAssetMap().getAsset(name);
        if (crop == null || crop.isUnknown() || crop.isState() || crop.getFarming() == null
                || crop.getBlockForState("StageFinal") == null) return null;
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(crop.getHitboxTypeIndex());
        return boxes != null && !boxes.protrudesUnitBox() ? crop : null;
    }

    private static boolean fuel(String id) {
        return id.equals("Ingredient_Charcoal") || id.equals("Ingredient_Fire_Essence");
    }

    static boolean accepts(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getItem() == null) return false;
        String id = stack.getItemId();
        return material(id) || crop(id) != null || FarmSupplies.DRESSING.equals(id) || fuel(id);
    }

    @Nullable
    static DeployerUse plan(World world, int x, int y, int z, @Nullable ItemStack hand) {
        if (!world.isInThread() || ItemStack.isEmpty(hand) || hand.getItem() == null || y < 1) return null;
        String id = hand.getItemId();
        BlockType crop = crop(id);
        if (crop == null && !material(id) && !fuel(id) && !FarmSupplies.DRESSING.equals(id)) return null;
        long pos = BlockPos.pack(x, y, z);
        var type = Blocks.type(world, x, y, z);
        var floor = Blocks.type(world, x, y - 1, z);
        if (type == null || floor == null || type.isUnknown() || floor.isUnknown()
                || Fluids.fluid(world, x, y, z) != null || KineticNetworks.of(world).isSwept(x, y, z)
                || Blocks.base(world, x, y, z) != pos || Bonds.group(world, pos).length > 1
                || KineticNetworks.of(world).isSwept(x, y + 1, z)
                || !BlockMotion.clear(world, BlockPos.offset(pos, Direction.UP))) return null;
        if (fuel(id)) {
            var burner = Burners.at(world, x, y, z);
            return burner != null && burner.insert(hand, true) == 1
                ? new DeployerUse(Action.FEED, id, "", type, floor) : null;
        }
        if (FarmSupplies.DRESSING.equals(id)) {
            return FarmSupplies.canFertilize(world, x, y, z)
                ? new DeployerUse(Action.GROW, id, "", type, floor) : null;
        }
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                || !BlockMotion.clear(world, pos) || Blocks.base(world, x, y - 1, z) != BlockPos.offset(pos, Direction.DOWN)
                || KineticNetworks.of(world).isSwept(x, y - 1, z)) return null;
        if (crop != null) {
            if (BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y - 1, z) == null) return null;
            return new DeployerUse(Action.SOW, id, crop.getId(), type, floor);
        }
        if (!floor.isCubeDrawType() || BlockModule.getBlockEntity(world, x, y - 1, z) != null
                || !floor.isFullySupportive() && !material(floor.getId())) return null;
        var placed = BlockType.getAssetMap().getAsset(id);
        if (placed == null || placed.isUnknown() || placed.isState() || placed.getBlockEntity() != null
                || !placed.isCubeDrawType() || BlockBreaking.hardness(placed) < 0) return null;
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(placed.getHitboxTypeIndex());
        if (boxes == null || boxes.protrudesUnitBox()) return null;
        return new DeployerUse(Action.BUILD, id, id, type, floor);
    }

    /** Recompute immediately before the world edit. Inventory is charged only after a successful edit. */
    boolean apply(World world, int x, int y, int z, ItemStack hand) {
        if (!equals(plan(world, x, y, z, hand))) return false;
        return switch (action) {
            case GROW -> FarmSupplies.fertilize(world, x, y, z);
            case FEED -> Burners.use(world, x, y, z, hand) == 1;
            case SOW, BUILD -> Blocks.place(world, x, y, z, product, Direction.UP);
        };
    }

    String describe() {
        return switch (action) {
            case GROW -> "Advance the crop one stage";
            case FEED -> "Refill the burner";
            case SOW -> "Sow the tilled bed";
            case BUILD -> "Place one block on the support";
        };
    }
}
