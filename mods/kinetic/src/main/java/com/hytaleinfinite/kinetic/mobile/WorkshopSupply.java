package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.builtin.randomtick.procedures.SpreadToProcedure;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.farm.FarmSupplies;
import com.hytaleinfinite.kinetic.mobile.ToolSettings.Mode;
import com.hytaleinfinite.kinetic.mobile.WorkshopJobs.Stroke;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Only real, paid items leave a moving store. No synthetic player or general interaction dispatch. */
final class WorkshopSupply {
    private static final String SEEDS = "Plant_Seeds_";
    private static final String SAPLING = "Plant_Sapling_";
    private static final int WATER = 250;

    private WorkshopSupply() {}

    @Nullable
    static ToolSettings sample(String name, ToolSettings settings, ItemStack held) {
        String id = held.getItemId();
        Mode mode = settings.mode(name);
        if (ROLLER.equals(name)) return paving(held) ? settings.withSample(id) : null;
        if (mode != Mode.FEED) {
            if (FarmSupplies.DRESSING.equals(id)) mode = Mode.DRESS;
            else if (plant(id) != null) mode = Mode.PLANT;
            else if (paving(held)) mode = Mode.BUILD;
            else return null;
        }
        return new ToolSettings(mode.name(), id, settings.extended());
    }

    /** One plain cube per paid item. Reject metadata, active machines, falling blocks and oversized shapes. */
    static boolean paving(ItemStack stack) {
        String id = stack.getItemId();
        if (!(id.startsWith("Rock_") || id.startsWith("Wood_") || id.startsWith("Glass_")
            || id.startsWith("Cloth_Block_") || id.startsWith("Metal_") || id.startsWith("Kinetic_Riveted_")
            || WorkshopJobs.STONE.contains(id)) || !id.equals(stack.getBlockKey())
            || !stack.isStackableWith(new ItemStack(id, 1))) return false;
        var block = BlockType.getAssetMap().getAsset(id);
        return block != null && id.equals(block.getId()) && !block.isUnknown() && !block.isState()
            && block.isCubeDrawType() && block.getMaterial() == BlockMaterial.Solid && block.getBlockEntity() == null
            && block.getBench() == null && block.getFarming() == null && block.getFallingBlockSettings() == null
            && block.getExplosionConfig() == null && block.getDamageToEntities() <= 0 && !block.isTrigger()
            && block.getBeds() == null && block.getSeats() == null && block.getTickProcedure() == null
            && (block.getInteractions() == null || block.getInteractions().isEmpty())
            && (block.getRandomTickProcedure() == null || block.getRandomTickProcedure() instanceof SpreadToProcedure)
            && (!block.hasSupport() || block.shouldIgnoreSupportWhenPlaced())
            && BlockBreaking.hardness(block) >= 0 && single(block);
    }

    private static boolean single(BlockType block) {
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        return boxes != null && !boxes.protrudesUnitBox();
    }

    @Nullable
    private static String plant(String item) {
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

    static boolean floor(WorkshopJobs jobs, long pos) {
        BlockType type = jobs.block(pos);
        return type != null && !type.isUnknown() && type.isCubeDrawType()
            && (type.isFullySupportive() || WorkshopJobs.STONE.contains(type.getId()) || "Rock_Stone_Cobble".equals(type.getId()))
            && type.getBlockEntity() == null && BlockModule.getBlockEntity(jobs.world(), BlockPos.x(pos), BlockPos.y(pos),
                BlockPos.z(pos)) == null && !jobs.frame().contains(pos);
    }

    /** On a refusal, return the actual stack including its metadata to cargo. */
    static boolean spend(WorkshopJobs jobs, long pos, ItemStack preview, Predicate<ItemStack> action) {
        var paid = jobs.freight().extract(1, s -> preview.equals(s.withQuantity(1)), false);
        if (ItemStack.isEmpty(paid)) return false;
        if (action.test(paid)) return true;
        if (jobs.freight().insert(paid, false) != 1) {
            DroppedItems.scatter(jobs.world(), BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), List.of(paid));
        }
        return false;
    }

    static void replant(WorkshopJobs jobs, long pos, String trunk) {
        if (!jobs.clear(pos) || !jobs.world().getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return;
        String packet = SAPLING + trunk.substring("Wood_".length(), trunk.lastIndexOf("_Trunk"));
        String plant = plant(packet);
        if (plant == null || !id(jobs.world(), BlockPos.offset(pos, Direction.DOWN)).startsWith("Soil_")) return;
        var sapling = jobs.freight().extract(1, s -> packet.equals(s.getItemId()), true);
        if (!ItemStack.isEmpty(sapling)) spend(jobs, pos, sapling, paid -> put(jobs, pos, plant));
    }

    static boolean put(WorkshopJobs jobs, long pos, String id) {
        return jobs.clear(pos) && Blocks.place(jobs.world(), BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), id, Direction.UP);
    }

    @Nullable
    static Stroke plan(WorkshopJobs jobs, long pos, Direction forward, MobileTool tool) {
        var world = jobs.world();
        var settings = tool.settings;
        Mode mode = settings.mode(DEPLOYER);
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (mode == Mode.FEED) {
            var into = ItemLookup.find(world, x, y, z, forward.opposite());
            if (into == null || !into.canInsert() || jobs.frame().contains(into.storageBase(pos))) return null;
            var offer = jobs.freight().extract(1, s -> settings.accepts(s.getItemId())
                && into.insert(s.withQuantity(1), true) == 1, true);
            if (ItemStack.isEmpty(offer)) return null;
            return new Stroke(pos + "/supply/" + offer.getItemId(), .2,
                () -> spend(jobs, pos, offer, paid -> into.insert(paid, false) == 1));
        }
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return null;
        if (mode == Mode.WATER) return water(jobs, pos, tool);
        if (mode == Mode.DRESS) {
            if (!FarmSupplies.canFertilize(world, x, y, z)) return null;
            var dressing = jobs.freight().extract(1, s -> FarmSupplies.DRESSING.equals(s.getItemId()), true);
            if (ItemStack.isEmpty(dressing)) {
                tool.status = "Supply Field Dressing in a Mobile Chest";
                return null;
            }
            return new Stroke(pos + "/dress/" + id(world, pos), .2,
                () -> spend(jobs, pos, dressing, paid -> FarmSupplies.fertilize(world, x, y, z)));
        }
        if (!jobs.clear(pos)) return null;
        long below = BlockPos.offset(pos, Direction.DOWN);
        boolean tilled = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y - 1, z) != null;
        boolean dirt = id(world, below).startsWith("Soil_") && !tilled;
        boolean support = !tilled && floor(jobs, below);
        var offer = jobs.freight().extract(1, s -> {
            String item = s.getItemId();
            if (!settings.accepts(item)) return false;
            if (item.startsWith(SEEDS)) return mode != Mode.BUILD && tilled && plant(item) != null;
            if (item.startsWith(SAPLING)) return mode == Mode.PLANT && dirt && plant(item) != null;
            return mode != Mode.PLANT && support && paving(s);
        }, true);
        if (ItemStack.isEmpty(offer)) {
            tool.status = "Check the sample, supplies and supporting ground";
            return null;
        }
        String crop = plant(offer.getItemId());
        String target = crop != null ? crop : offer.getItemId();
        return new Stroke(pos + "/place/" + target, .15,
            () -> spend(jobs, pos, offer, paid -> put(jobs, pos, target)));
    }

    @Nullable
    private static Stroke water(WorkshopJobs jobs, long pos, MobileTool tool) {
        var world = jobs.world();
        long ground = id(world, pos).startsWith("Plant_Crop_") ? BlockPos.offset(pos, Direction.DOWN) : pos;
        if (!jobs.available(ground)) return null;
        int x = BlockPos.x(ground), y = BlockPos.y(ground), z = BlockPos.z(ground);
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y, z);
        if (soil == null || soil.hasExternalWater()) return null;
        var now = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        if (soil.getWateredUntil() != null && soil.getWateredUntil().isAfter(now)) return null;
        for (long at : jobs.holds()) {
            var tank = MobileHold.at(world, at);
            if (tank == null || !tank.tank || tank.liquid.extract("Water", WATER, true) != WATER) continue;
            return new Stroke(ground + "/water", .2, () -> {
                if (tank.liquid.extract("Water", WATER, false) != WATER) return false;
                soil.setWateredUntil(now.plusSeconds(WorldTimeResource.SECONDS_PER_DAY));
                BlockEntities.markChanged(world, x, y, z);
                changed(world, at);
                return true;
            });
        }
        tool.status = "Supply 250 mB of water in a Mobile Tank";
        return null;
    }
}
