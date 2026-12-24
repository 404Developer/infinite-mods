package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockTypeFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.spread.DirectionalGrowthBehaviour;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.spread.SpreadFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.PlaceBlockInteraction;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.heightmap.HeightmapColumn;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** Resolve the initial plant using the same SeedId interaction as the packet in a player's hand. */
final class FieldSeeds {
    static final String SPORES = "Plant_Crop_Mushroom_Block";
    static final String RED = "Plant_Crop_Mushroom_Cap_Red";

    private FieldSeeds() {}

    static boolean packet(ItemStack stack) {
        return stack.getItemId().startsWith("Plant_Seeds_") && !stack.getItemId().equals("Plant_Seeds_Pine");
    }

    /** Edible and poisonous caps are ripe in their own base block. Their only later stage
     * spreads more caps. Exclude seed beds, decorative fungus, trees and explosive variants. */
    static boolean cap(BlockType type) {
        if (type.isState() || type.getId() == null || !type.getId().startsWith("Plant_Crop_Mushroom_")
                || type.getFarming() == null || type.getFarming().getStages() == null || type.getFarming().getStartingStageSet() == null
                || type.getExplosionConfig() != null || type.getDamageToEntities() > 0
                || type.getGathering() == null || !type.getGathering().isHarvestable() || !type.getGathering().isSoft()
                || type.getBlockEntity() == null || type.getBlockEntity().getArchetype().count() != 1
                || !type.getBlockEntity().getArchetype().contains(FarmingBlock.getComponentType())
                || !FieldWork.single(type) || !HarvestLoot.specimen(type)) return false;
        var stages = type.getFarming().getStages().get(type.getFarming().getStartingStageSet());
        return stages != null && stages.length == 2 && stages[0] instanceof BlockTypeFarmingStageData first
            && type.getId().equals(first.getBlock()) && stages[1] instanceof SpreadFarmingStageData;
    }

    /** A cap requires its own solid surface. Preserve the live support through both approvals. */
    @Nullable
    static FieldMount capBed(World world, Cell at, BlockType type, FieldMount facing) {
        long pos = BlockPos.offset(at.pos(), Direction.DOWN);
        var support = FieldWork.block(world, pos);
        if (support == null || support.isUnknown() || support == BlockType.EMPTY
                || !FieldMount.valid(world, at.pos(), type, facing.turn())) return null;
        var floor = Cell.read(world, pos, support);
        if (floor.fluid() != null || Blocks.base(world, floor.x(), floor.y(), floor.z()) != pos) return null;
        if (BlockModule.getBlockEntity(world, floor.x(), floor.y(), floor.z()) != null) {
            var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, floor.x(), floor.y(), floor.z());
            if (soil == null || soil.isPlanted()) return null;
        }
        return new FieldMount(facing.front(), facing.turn(), List.of(floor));
    }

    record Spread(FieldMount mount, List<Cell> cells) {}

    /** The packet reaches the heightmap two blocks away. A planted cap can spread four
     * blocks across and up or down two cells. Check the first generation before payment. */
    @Nullable
    static Spread spread(World world, FieldMachine machine, Cell at, BlockType seed, FieldMount mount) {
        boolean packet = SPORES.equals(seed.getId());
        int radius = packet ? 2 : 4;
        var data = seed.getFarming();
        if (data.getStages() == null || data.getStartingStageSet() == null) return null;
        var steps = data.getStages().get(data.getStartingStageSet());
        if (steps == null || steps.length != (packet ? 3 : 2)
                || packet && (!(steps[1] instanceof BlockTypeFarmingStageData empty) || !BlockType.EMPTY_KEY.equals(empty.getBlock()))
                || !(steps[steps.length - 1] instanceof SpreadFarmingStageData spread)
                || spread.getSpreadGrowthBehaviours() == null || spread.getSpreadGrowthBehaviours().length != 1
                || !(spread.getSpreadGrowthBehaviours()[0] instanceof DirectionalGrowthBehaviour dir)
                || dir.getBlockTypes() == null || dir.getBlockTypes().size() != 1
                || !(packet ? RED : seed.getId()).equals(dir.getBlockTypes().get(0d).getBlockTypeKey())
                || dir.getHorizontalRange() == null || dir.getHorizontalRange().getInclusiveMin() != radius
                || dir.getHorizontalRange().getInclusiveMax() != radius) return null;
        var vertical = dir.getVerticalRange();
        if (packet ? vertical != null : vertical == null || vertical.getInclusiveMin() != 0
                || vertical.getInclusiveMax() != 2) return null;
        int tag = AssetRegistry.getTagIndex("Type=Soil");
        if (tag == AssetRegistry.TAG_NOT_FOUND) return null;
        var cells = new ArrayList<Cell>();
        cells.add(at);
        var supports = new ArrayList<>(mount.supports());
        var grid = world.getChunkStore();
        for (int dx = -radius; dx <= radius; dx++) for (int dz = -radius; dz <= radius; dz++) {
            // Exact lattice points reached by rounding the two projected offsets.
            int square = dx * dx + dz * dz;
            if (packet ? square < 2 || square > 5 : square < 13 || square > 20) continue;
            int x = at.x() + dx, z = at.z() + dz;
            var column = grid.getChunkReference(ChunkUtil.indexChunk(ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(z)));
            if (column == null || !column.isValid()) return null;
            int min = Math.max(1, at.y() - 2), max = at.y() + 2;
            if (packet) {
                var heights = column.getStore().getComponent(column, HeightmapColumn.getComponentType());
                if (heights == null) return null;
                int top = heights.getHeight(x, z);
                if (top == Integer.MIN_VALUE) continue;
                min = max = top + 1;
            }
            for (int y = min; y <= max; y++) {
                if (!grid.canContainSection(ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z))) continue;
                var floor = Blocks.type(world, x, y - 1, z);
                if (floor == null || floor.isUnknown()) return null;
                if (!floor.hasTag(tag)) continue;
                var target = Blocks.type(world, x, y, z);
                if (target == null || target.isUnknown()) return null;
                if (target != BlockType.EMPTY) continue;
                long pos = BlockPos.pack(x, y, z);
                if (packet && y != at.y() || machine.framed() && !machine.area.containsColumn(pos)
                        || !BlockMotion.clear(world, pos) || Fluids.fluid(world, x, y, z) != null
                        || Fluids.fluid(world, x, y - 1, z) != null) return null;
                supports.add(Cell.read(world, BlockPos.pack(x, y - 1, z), floor));
                cells.add(new Cell(pos, BlockType.EMPTY));
            }
        }
        // A cap can be picked directly. A packet without a possible spread site would be wasted.
        if (packet && cells.size() == 1) return null;
        return new Spread(new FieldMount(mount.front(), mount.turn(), List.copyOf(supports)), List.copyOf(cells));
    }

    /** A mushroom bed becomes Empty before its Spread stage. Preserve its original type on
     * the native component so the next scheduled farming tick can still find that stage. */
    static void planted(World world, Cell at) {
        var seed = Blocks.type(world, at.x(), at.y(), at.z());
        if (seed == null || !SPORES.equals(seed.getId())) return;
        var plant = BlockEntities.get(FarmingBlock.getComponentType(), world, at.x(), at.y(), at.z());
        if (plant == null || plant.getPreviousBlockType() != null) return;
        plant.setPreviousBlockType(SPORES);
        BlockEntities.markChanged(world, at.x(), at.y(), at.z());
    }

    /** Only the native seed interaction and direct mushroom planting are recognized. Never execute
     * a replacement interaction or follow an arbitrary packet to a machine or decorative block. */
    @Nullable
    static BlockType crop(ItemStack stack) {
        var item = stack.getItem();
        var vars = item.getInteractionVars();
        String action = item.getInteractions() == null ? null : item.getInteractions().get(InteractionType.Secondary);
        boolean standard = "Seed_Condition".equals(action) || "Seed_Condition_Crystal".equals(action);
        String key = standard && vars != null ? vars.get("SeedId")
            : stack.getItemId().equals("Plant_Seeds_Mushroom") ? action : null;
        var root = key == null ? null : RootInteraction.getAssetMap().getAsset(key);
        if (root == null || root.getInteractionIds() == null) return null;
        BlockType plant = null;
        for (String id : root.getInteractionIds()) {
            var step = Interaction.getAssetMap().getAsset(id);
            if (plant != null || step == null || !(step.toPacket() instanceof PlaceBlockInteraction place)
                    || !place.removeItemInHand || place.blockId <= 0) return null;
            plant = BlockType.getAssetMap().getAsset(place.blockId);
        }
        if (plant == null || plant.isState() || plant.getFarming() == null || !FieldWork.single(plant)
                || plant.getBlockEntity() == null || plant.getBlockEntity().getArchetype().count() != 1
                || !plant.getBlockEntity().getArchetype().contains(FarmingBlock.getComponentType())) return null;
        String name = plant.getId();
        return name.startsWith("Plant_Crop_") || name.startsWith("Plant_Sapling_")
            || name.equals("Plant_Sunflower_Stage_0") ? plant : null;
    }

    /** Keep the precise soil, planter or loose mushroom bed through both permission checks. */
    @Nullable
    static FieldMount bed(World world, Cell at, ItemStack packet, BlockType plant, FieldMount facing) {
        int x = at.x(), y = at.y() - 1, z = at.z();
        long pos = BlockPos.offset(at.pos(), Direction.DOWN);
        var below = FieldWork.block(world, pos);
        if (below == null || below == BlockType.EMPTY || below.isUnknown() || Blocks.base(world, x, y, z) != pos
                || Fluids.fluid(world, x, y, z) != null) return null;
        String action = packet.getItem().getInteractions().get(InteractionType.Secondary);
        if ("Seed_Condition_Crystal".equals(action)) {
            if (!"Soil_Dirt_Crystal".equals(below.getId()) || BlockModule.getBlockEntity(world, x, y, z) != null) return null;
            if (FieldFlowers.WALL_LEAF.equals(plant.getId())) {
                if (facing.supports().size() != 2) return null;
                return new FieldMount(facing.front(), facing.turn(),
                    List.of(Cell.read(world, pos, below), facing.supports().getFirst(), facing.supports().getLast()));
            }
        } else {
            if (!FieldMount.valid(world, at.pos(), plant, facing.turn())) return null;
            if ("Soil_Dirt_Tilled".equals(Blocks.withoutState(below).getId())) {
                var tilled = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y, z);
                if (tilled == null || tilled.isPlanted()) return null;
            } else {
                boolean mushroom = packet.getItemId().equals("Plant_Seeds_Mushroom");
                int tag = AssetRegistry.getTagIndex(mushroom ? "Type=Soil" : "SubType=Planter");
                if (tag == AssetRegistry.TAG_NOT_FOUND || !below.hasTag(tag)
                        || BlockModule.getBlockEntity(world, x, y, z) != null) return null;
            }
        }
        return new FieldMount(facing.front(), facing.turn(), List.of(Cell.read(world, pos, below)));
    }
}
