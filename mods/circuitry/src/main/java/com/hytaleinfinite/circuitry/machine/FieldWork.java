package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockStateFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.farming.FarmingStageData;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Kind;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Forward-facing plots. A saved cursor is an index, never permission to edit a saved world position. */
final class FieldWork {
    static final int SEARCH = 32;
    private static final Set<String> TERRAIN = Set.of("Rock_Stone", "Rock_Basalt", "Rock_Marble", "Rock_Slate",
        "Rock_Sandstone", "Soil_Dirt", "Soil_Grass", "Soil_Sand", "Soil_Clay");
    private static final String SEEDS = "Plant_Seeds_";
    private static final String ETERNAL = "_Eternal";

    private FieldWork() {}

    record Cell(long pos, BlockType block) {
        int x() { return BlockPos.x(pos); }
        int y() { return BlockPos.y(pos); }
        int z() { return BlockPos.z(pos); }
        boolean unchanged(World world) {
            return block == Blocks.type(world, x(), y(), z()) && Fluids.fluid(world, x(), y(), z()) == null;
        }
    }

    record Job(Cell at, String change, int cost, double seconds, List<Cell> drops) {
        String key() {
            return at.pos() + "/" + at.block().getId() + "/" + change + "/" + cost;
        }

        boolean matches(World world, FieldMachine m) {
            if (!at.unchanged(world)) {
                return false;
            }
            if (m.kind() == Kind.PLACER) {
                var block = material(m.input().getItemStack((short) 0));
                return block != null && change.equals(block.getId());
            }
            return true;
        }
    }

    @Nullable
    static Job find(World world, long from, Direction front, FieldMachine m) {
        int count = m.squares();
        int scan = Math.min(count, SEARCH);
        for (int step = 0; step < scan; step++) {
            int index = (m.cursor + step) % count;
            Job job = plan(world, from, front, m, index);
            if (job != null) {
                m.cursor = index;
                return job;
            }
        }
        if (count > scan) {
            m.cursor = (m.cursor + scan) % count;
        }
        return null;
    }

    @Nullable
    static Job plan(World world, long from, Direction front, FieldMachine m, int index) {
        if (front.dy != 0 || index < 0 || index >= m.squares()) {
            return null;
        }
        // Build the farthest row first so a new wall cannot obstruct the remaining placements.
        int width = m.plotWidth();
        int column = index % width;
        int depth = index / width;
        if (m.kind() == Kind.PLACER) {
            depth = m.plotDepth() - 1 - depth;
        }
        long pos;
        if (m.framed()) {
            pos = m.area.cell(depth * width + column);
        } else {
            int across = column - width / 2;
            int reach = depth + (m.kind() == Kind.BREAKER ? 2 : 1);
            pos = BlockPos.offset(from, across * front.dz + reach * front.dx, 0, reach * front.dz - across * front.dx);
        }
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var here = block(world, pos);
        if (here == null || here.isUnknown() || y < 1
                || (m.kind() == Kind.PLACER) != (here == BlockType.EMPTY)
                || Blocks.base(world, x, y, z) != pos || Fluids.fluid(world, x, y, z) != null) {
            return null;
        }
        var rules = world.getGameplayConfig().getWorldConfig();
        Cell at = new Cell(pos, here);
        Job candidate = switch (m.kind()) {
            case PLACER -> rules.isBlockPlacementAllowed() ? placement(world, at, m) : null;
            case FERTILIZER -> rules.isBlockPlacementAllowed() && crop(here) ? growth(world, at, m) : null;
            case CUTTER -> rules.isBlockGatheringAllowed() ? FieldTree.plan(world, at) : null;
            case BREAKER -> {
                if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(here)) {
                    yield null;
                }
                boolean allowed = m.crops() ? crop(here) && here.isState() && here.getGathering() != null
                    && here.getGathering().isHarvestable() && cropSpace(world, at, here)
                    && BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z) != null
                    : exposed(world, from, at, m.framed());
                yield allowed ? MachineModule.harvest(world, from, front, m.crops(),
                    new Job(at, "", 15 * 8 + 40 * 128, 2.75, List.of(at))) : null;
            }
        };
        // Trace the row only for a viable target. Empty beds in a large plot stay cheap to skip.
        if (candidate == null) {
            return null;
        }
        for (int distance = 1; distance <= depth; distance++) {
            long point = BlockPos.offset(pos, -distance * front.dx, 0, -distance * front.dz);
            var between = block(world, point);
            if (between == null || between != BlockType.EMPTY && !crop(between)
                    || Fluids.fluid(world, BlockPos.x(point), BlockPos.y(point), BlockPos.z(point)) != null) {
                return null;
            }
        }
        return candidate;
    }

    @Nullable
    static BlockType block(World world, long pos) {
        return Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** No containers, machine components, fillers or larger models on either side of a transfer. */
    static boolean plain(World world, Cell at) {
        return !at.block.isState() && BlockBreaking.hardness(at.block) >= 0
            && Blocks.base(world, at.x(), at.y(), at.z()) == at.pos
            && Blocks.spaces(world, at.x(), at.y(), at.z()).length == 1
            && BlockModule.getBlockEntity(world, at.x(), at.y(), at.z()) == null
            && Fluids.fluid(world, at.x(), at.y(), at.z()) == null;
    }

    private static boolean exposed(World world, long controller, Cell at, boolean framed) {
        if (!TERRAIN.contains(at.block.getId()) || !plain(world, at)) {
            return false;
        }
        for (Direction direction : Direction.ALL) {
            long pos = BlockPos.offset(at.pos, direction);
            var neighbour = block(world, pos);
            if (neighbour == null || Fluids.fluid(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != null) {
                return false;
            }
            if (framed && direction.dy == 0 && WorkArea.MARKER.equals(neighbour.getId())) {
                continue;
            }
            if (neighbour != BlockType.EMPTY && (direction == Direction.UP || !TERRAIN.contains(neighbour.getId())
                    && Blocks.base(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != controller)) {
                return false;
            }
        }
        return !occupied(world, at, 2);
    }

    /** Match real seed packets to single-crop plantings. Wild mixes, saplings and machines are excluded. */
    @Nullable
    static BlockType material(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) {
            return null;
        }
        String id = stack.getItemId();
        if (TERRAIN.contains(id) || id.equals("Rock_Stone_Cobble")) {
            var block = BlockType.getAssetMap().getAsset(id);
            return block != null && block.isCubeDrawType() && block.getBlockEntity() == null
                && single(block) && BlockBreaking.hardness(block) >= 0 ? block : null;
        }
        if (!id.startsWith(SEEDS)) {
            return null;
        }
        String name = id.substring(SEEDS.length());
        String crop = name.endsWith(ETERNAL) ? name.substring(0, name.length() - ETERNAL.length()) + "_Block" + ETERNAL
            : name + "_Block";
        var block = BlockType.getAssetMap().getAsset("Plant_Crop_" + crop);
        return block != null && crop(block) && single(block) && block.getBlockForState("StageFinal") != null ? block : null;
    }

    private static boolean single(BlockType block) {
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        return boxes != null && !boxes.protrudesUnitBox();
    }

    private static boolean crop(BlockType block) {
        var base = Blocks.withoutState(block);
        return base != null && base.getFarming() != null
            && (base.getId().startsWith("Plant_Crop_") || HarvestCrops.matches(HarvestCrops.ALL, base))
            && Assembly.of(block) == null && Blocks.template(block, ItemContainerBlock.getComponentType()) == null;
    }

    @Nullable
    private static Job placement(World world, Cell at, FieldMachine m) {
        var place = material(m.input().getItemStack((short) 0));
        int x = at.x(), y = at.y(), z = at.z();
        BlockType below = Blocks.type(world, x, y - 1, z);
        if (place == null || below == null || BlockModule.getBlockEntity(world, x, y, z) != null
                || Blocks.base(world, x, y - 1, z) != BlockPos.pack(x, y - 1, z)) {
            return null;
        }
        if (crop(place)) {
            if (BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y - 1, z) == null) {
                return null;
            }
        } else if (below.getMaterial() != BlockMaterial.Solid || !below.isCubeDrawType() || !single(below)
                || !below.isFullySupportive() && !TERRAIN.contains(below.getId()) && !below.getId().equals("Rock_Stone_Cobble")
                || BlockModule.getBlockEntity(world, x, y - 1, z) != null) {
            return null;
        }
        return occupied(world, at, 1) ? null : new Job(at, place.getId(), 10 * 8 + 5 * 64, .75, List.of());
    }

    /** Keep both feet and heads out of a new solid block. Check the supporting surface when removing a block. */
    static boolean occupied(World world, Cell at, int height) {
        int x = at.x(), y = at.y(), z = at.z();
        return !Creatures.touching(world, new Vector3d(x, y, z), new Vector3d(x + 1, y + height, z + 1)).isEmpty();
    }

    /** A growth stage can occupy its own column at most two blocks high. */
    static boolean cropFits(BlockType stage, int rotation) {
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(stage.getHitboxTypeIndex());
        if (boxes == null) {
            return false;
        }
        var box = boxes.get(rotation).getBoundingBox();
        return box.min.x >= 0 && box.min.z >= 0 && box.min.y >= 0 && box.max.x <= 1 && box.max.z <= 1 && box.max.y <= 2;
    }

    /** The only extra space a crop may use is its own stalk directly above it. */
    private static boolean cropSpace(World world, Cell at, BlockType next) {
        if (BlockEntities.get(ItemContainerBlock.getComponentType(), world, at.x(), at.y(), at.z()) != null) {
            return false;
        }
        if (single(at.block) && single(next)) {
            return true;
        }
        if (!cropFits(next, Blocks.rotation(world, at.x(), at.y(), at.z()).index())) {
            return false;
        }
        int x = at.x(), y = at.y() + 1, z = at.z();
        var upper = Blocks.type(world, x, y, z);
        return upper != null && (upper == BlockType.EMPTY || Blocks.origin(world, x, y, z) == at.pos)
            && Fluids.fluid(world, x, y, z) == null && !occupied(world, at, 2);
    }

    private record Stage(String set, int index, String state) {}

    /** Read the crop's actual sequence, including the shorter regrowth cycle on perennial plants. */
    @Nullable
    private static Stage advance(World world, Cell at, int stages) {
        var crop = Blocks.withoutState(at.block);
        var data = crop.getFarming();
        var plant = BlockEntities.get(FarmingBlock.getComponentType(), world, at.x(), at.y(), at.z());
        if (plant == null || data.getStages() == null || at.block.getGathering() == null || at.block.getGathering().isHarvestable()) {
            return null;
        }
        String set = plant.getCurrentStageSet();
        if (set == null || !data.getStages().containsKey(set)) {
            set = data.getStartingStageSet();
        }
        FarmingStageData[] steps = data.getStages().get(set);
        if (steps == null) {
            return null;
        }
        String state = Blocks.state(world, at.x(), at.y(), at.z());
        for (int i = 0; i < steps.length - 1; i++) {
            if (steps[i] instanceof BlockStateFarmingStageData current && state.equals(current.getState())) {
                int index = Math.min(i + stages, steps.length - 1);
                if (steps[index] instanceof BlockStateFarmingStageData next) {
                    BlockType grown = crop.getBlockForState(next.getState());
                    if (grown != null && grown != at.block && cropSpace(world, at, grown)) {
                        return new Stage(set, index, next.getState());
                    }
                }
                break;
            }
        }
        return null;
    }

    @Nullable
    private static Job growth(World world, Cell at, FieldMachine m) {
        var stage = advance(world, at, m.takes(m.input().getItemStack((short) 0)) ? 2 : 1);
        return stage == null ? null : new Job(at, stage.state, 10 * 8 + 20 * 128, 1.5, List.of());
    }

    private static boolean grow(World world, Cell at, FieldMachine m) {
        ItemStack boost = m.input().getItemStack((short) 0);
        boolean enriched = m.takes(boost);
        Stage stage = advance(world, at, enriched ? 2 : 1);
        int x = at.x(), y = at.y(), z = at.z();
        if (stage == null || !Blocks.setState(world, x, y, z, stage.state) || !stage.state.equals(Blocks.state(world, x, y, z))) {
            return false;
        }
        var now = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        var plant = BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z);
        if (plant != null) {
            plant.setCurrentStageSet(stage.set);
            plant.setGrowthProgress(stage.index);
            plant.setLastTickGameTime(now);
            BlockEntities.markChanged(world, x, y, z);
        }
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y - 1, z);
        if (soil != null && (soil.getWateredUntil() == null || soil.getWateredUntil().isBefore(now))) {
            soil.setWateredUntil(now.plusSeconds(WorldTimeResource.SECONDS_PER_DAY));
            BlockEntities.markChanged(world, x, y - 1, z);
        }
        if (enriched) {
            if (boost.getDurability() < 2) {
                m.input().removeItemStackFromSlot((short) 0);
            } else {
                m.input().setItemStackForSlot((short) 0, boost.withDurability(boost.getDurability() - 1), false);
            }
        }
        return true;
    }

    private static boolean place(World world, Cell at, FieldMachine m, String id) {
        var stock = m.input().getItemStack((short) 0);
        if (!m.input().removeItemStackFromSlot((short) 0, 1).succeeded()) {
            return false;
        }
        if (Blocks.place(world, at.x(), at.y(), at.z(), id, Direction.UP)) {
            return true;
        }
        m.input().setItemStackForSlot((short) 0, stock, false);
        return false;
    }

    static int finish(World world, FieldMachine m, Job job) {
        if (MachineModule.lifting(job)) {
            return MachineModule.lift(world, m, job);
        }
        return switch (m.kind()) {
            case PLACER -> place(world, job.at, m, job.change) ? job.cost : 0;
            case FERTILIZER -> grow(world, job.at, m) ? job.cost : 0;
            case CUTTER, BREAKER -> FieldDrops.harvest(world, m, job);
        };
    }
}
