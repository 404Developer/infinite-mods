package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockStateFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockTypeFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemQuality;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;

/** Direct planting of a paid block item. Keep packet interactions and living plants separate. */
final class FieldPlants {
    private static final String WATER = "Plant_Crop_Mana3_Block", GOLD = "Plant_Crop_Stamina3_Block";
    private static final Set<String> APPLES = Set.of("Plant_Crop_Apple_Block", "Plant_Crop_Apple_Block_Wall");
    private static final Set<String> BERRIES = Set.of("Plant_Crop_Berry_Block", "Plant_Crop_Berry_Wet_Block",
        "Plant_Crop_Berry_Winter_Block");
    private static final Set<String> CRYSTAL = Set.of("Plant_Crop_Health1_Block", "Plant_Crop_Health2_Block",
        FieldFlowers.WALL_LEAF, "Plant_Crop_Mana1_Block", "Plant_Crop_Mana2_Block", WATER,
        "Plant_Crop_Stamina1_Block", "Plant_Crop_Stamina2_Block", GOLD);
    static final Set<String> STARTS;
    static {
        var starts = new HashSet<>(FieldFlowers.SEEDS);
        starts.addAll(BERRIES);
        starts.addAll(CRYSTAL);
        starts.add("Plant_Crop_Wild_Grass_Block");
        for (String name : List.of("Aubergine", "Carrot", "Cauliflower", "Chilli", "Corn", "Cotton",
                "Lettuce", "Onion", "Potato", "Pumpkin", "Rice", "Tomato", "Turnip", "Wheat")) {
            String block = "Plant_Crop_" + name + "_Block";
            starts.add(block);
            starts.add(block + "_Eternal");
        }
        STARTS = Set.copyOf(starts);
    }

    private FieldPlants() {}

    static boolean apple(String id) { return APPLES.contains(id); }

    /** No break payout on apple buds. A short-lived mushroom bed can already be about to spread. */
    static boolean plantingOnly(String id) { return apple(id) || FieldSeeds.SPORES.equals(id); }

    static boolean stock(String id) { return STARTS.contains(id) || plantingOnly(id); }

    static boolean supported(BlockType block) {
        var item = block.getItem();
        var data = block.getBlockEntity();
        var farm = block.getFarming();
        if (item == null || item.getInteractions() == null
                || !"Block_Secondary".equals(item.getInteractions().get(InteractionType.Secondary))
                || !FieldWork.single(block) || !HarvestLoot.specimen(block) || !block.hasSupport() || block.isTrigger()
                || block.getGathering() == null || !block.getGathering().isSoft() || block.getGathering().isHarvestable()
                || data == null || data.getArchetype().count() != 1 || !data.getArchetype().contains(FarmingBlock.getComponentType())
                || farm == null || farm.getStages() == null || farm.getStartingStageSet() == null) return false;
        var quality = ItemQuality.getAssetMap().getAsset(item.getQualityIndex());
        if (quality == null || quality.isHiddenFromSearch()
                || !"Default".equals(quality.getId()) && !"Uncommon".equals(quality.getId())) return false;
        var id = block.getId();
        var stages = farm.getStages().get(farm.getStartingStageSet());
        if (stages == null || stages.length < 2 || stages[0].getDuration() == null
                || !(stages[0] instanceof BlockStateFarmingStageData state && "default".equals(state.getState())
                    || stages[0] instanceof BlockTypeFarmingStageData root && id.equals(root.getBlock()))) return false;
        if (FieldSeeds.SPORES.equals(id)) return FieldSeeds.crop(new ItemStack("Plant_Seeds_Mushroom")) == block;
        if (stages[0].getDuration().min < 1_000) return false;
        if (apple(id)) return true;
        var drops = HarvestLoot.digging(block, 0);
        if (drops == null || drops.maximum().isEmpty()) return false;
        if (FieldFlowers.SEEDS.contains(id)) return drops.maximum().equals(List.of(new ItemStack("Ingredient_Fibre")))
            && stages.length == 2 && stages[1] instanceof BlockTypeFarmingStageData grown
            && FieldFlowers.matches(id, grown.getBlock());
        if (BERRIES.contains(id)) return ("Drops_" + id).equals(drops.table())
            && drops.maximum().stream().noneMatch(stack -> BERRIES.contains(stack.getItemId()));
        // The root must be the actual crop named by the same packet it drops.
        var seed = drops.maximum().getFirst();
        return drops.maximum().size() == 1 && seed.getQuantity() == 1 && FieldSeeds.packet(seed)
            && FieldSeeds.crop(seed) == block;
    }

    @Nullable
    static FieldMount bed(World world, Cell at, BlockType type, FieldMount facing, boolean planting) {
        var id = type.getId();
        if (at.y() < 2 || !FieldMount.valid(world, at.pos(), type, facing.turn())) return null;
        if (apple(id)) {
            if (facing.supports().size() != 1) return null;
            var pad = facing.supports().getFirst();
            return stable(world, pad) && pad.fluid() == null ? facing : null;
        }
        long pos = BlockPos.offset(at.pos(), Direction.DOWN);
        var below = FieldWork.block(world, pos);
        // Packets always require crystal dirt. Direct tier-three stock instead uses its actual
        // native attachment, which can be a wall over air, water below or a gold neighbour.
        boolean attached = FieldFlowers.WALL_LEAF.equals(id) || needsContact(id);
        if (below == null || below.isUnknown() || !attached && below == BlockType.EMPTY) return null;
        var pad = Cell.read(world, pos, below);
        if (pad.fluid() != null && (!WATER.equals(id) || !water(pad))
                || Blocks.base(world, pad.x(), pad.y(), pad.z()) != pos) return null;
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, pad.x(), pad.y(), pad.z());
        if (soil == null ? !stable(world, pad) : planting && soil.isPlanted()) return null;
        var supports = new ArrayList<Cell>();
        if (below != BlockType.EMPTY || pad.fluid() != null) supports.add(pad);
        if (CRYSTAL.contains(id)) {
            if (!attached && !"Soil_Dirt_Crystal".equals(below.getId())) return null;
            if (FieldFlowers.WALL_LEAF.equals(id)) {
                var wall = FieldFlowers.wall(world, at, type, facing.turn());
                if (wall == null) return null;
                supports.addAll(wall);
            } else if (needsContact(id)) {
                var contacts = contacts(world, at, id);
                if (contacts == null || contacts.isEmpty()) return null;
                for (var side : contacts) if (side.pos() != pos) supports.add(side);
            }
        }
        return new FieldMount(facing.front(), facing.turn(), List.copyOf(supports));
    }

    static boolean needsContact(String id) { return WATER.equals(id) || GOLD.equals(id); }

    /** Native All support accepts any matching face. Include each in both permission passes. */
    @Nullable
    static List<Cell> contacts(World world, Cell at, String id) {
        var contacts = new ArrayList<Cell>();
        int gold = AssetRegistry.getTagIndex("Family=Gold");
        for (var side : Direction.ALL) {
            long target = BlockPos.offset(at.pos(), side);
            var block = FieldWork.block(world, target);
            if (block == null || block.isUnknown()) return null;
            var cell = Cell.read(world, target, block);
            boolean match = WATER.equals(id) ? water(cell) : gold != AssetRegistry.TAG_NOT_FOUND && block.hasTag(gold);
            if (!match) continue;
            if (!stable(world, cell)) return null;
            contacts.add(cell);
        }
        return contacts;
    }

    private static boolean water(Cell at) {
        return at.fluid() != null && ("Water".equals(at.fluid().getId()) || "Water_Source".equals(at.fluid().getId()));
    }

    private static boolean stable(World world, Cell at) {
        return Blocks.base(world, at.x(), at.y(), at.z()) == at.pos()
            && FieldFixtures.noData(world, at.x(), at.y(), at.z());
    }
}
