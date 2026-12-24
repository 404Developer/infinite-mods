package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockStateFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockTypeFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.mining.QuarryGround;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;

/** A crop and its planned regrowth, checked on the world thread before any drops are rolled. */
public final class CropHarvest {
    private CropHarvest() {}

    public enum Mode { PICK, UPROOT, ALLOW_YOUNG }

    @Nullable
    static Crop inspect(World world, long pos, FieldMachine machine) {
        return inspect(world, pos, machine.uproot() ? Mode.UPROOT : Mode.PICK, machine.yieldLevel(), List.of());
    }

    private record Regrowth(String set, String state, BlockType type) {}

    public record Crop(long pos, Ref<ChunkStore> ref, BlockSection section, short revision, BlockType type, int rotation,
                       @Nullable FarmingBlock plant, int generation, @Nullable String set, float progress, boolean stalk,
                       @Nullable Regrowth regrowth, HarvestLoot loot, List<String> voids) {
        public String product() { return loot.maximum().getFirst().getItemId(); }

        private SimpleItemContainer copy(SimpleItemContainer output) {
            var copy = new SimpleItemContainer(output.getCapacity());
            Containers.copy(output, copy);
            return copy;
        }

        public boolean fits(SimpleItemContainer output) {
            return loot.reserve(ContainerPort.of(copy(output)), voids::contains);
        }

        /** The native harvest helper can emit drops before checking the regrowth stage. Reserve
         * the actual roll and award it only after a verified edit to the same plant. */
        public boolean collect(World world, SimpleItemContainer output) {
            return collect(world, output, item -> FieldDrops.deliver(world, pos, output, item));
        }

        /** A powered tool can deliver the measured roll after it has committed the paid stroke. */
        public boolean collect(World world, SimpleItemContainer output, Consumer<ItemStack> give) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            if (!world.isInThread() || !ref.isValid() || !ref.equals(Blocks.sectionRef(world, x, y, z))
                    || section.getLocalChangeCounter() != revision || Blocks.type(world, x, y, z) != type
                    || BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z) != plant
                    || plant != null && plant.getGeneration() != generation
                    || plant == null && !FieldFixtures.noData(world, x, y, z)) return false;
            var drops = loot.roll();
            var trial = ContainerPort.of(copy(output));
            for (var item : drops) {
                if (!voids.contains(item.getItemId()) && trial.insert(item, false) != item.getQuantity()) return false;
            }
            if (!change(world, x, y, z, this)) return false;
            QuarryGround.protect(world, pos);
            for (var item : drops) {
                if (!voids.contains(item.getItemId())) give.accept(item);
            }
            return true;
        }
    }

    public static boolean growing(BlockType base, FarmingBlock plant, String state) {
        var data = base.getFarming();
        if (data == null || data.getStages() == null) return false;
        var set = plant.getCurrentStageSet();
        var steps = data.getStages().get(set == null ? data.getStartingStageSet() : set);
        if (steps == null || steps.length < 2) return false;
        // The picker lists these crops under the harvested flower. The lens sees the live
        // root first. Recognizing that root for waiting must never authorize a young cut.
        boolean flower = steps[steps.length - 1] instanceof BlockTypeFarmingStageData end
            && end.getBlock() != null && FieldFlowers.matches(base.getId(), end.getBlock())
            && HarvestCrops.matches(HarvestCrops.ALL, BlockType.getAssetMap().getAsset(end.getBlock()));
        if (!flower && !HarvestCrops.matches(HarvestCrops.ALL, base)) return false;
        for (int i = 0; i < steps.length - 1; i++) {
            if (steps[i] instanceof BlockStateFarmingStageData stage && state.equals(stage.getState())
                    || flower && steps[i] instanceof BlockTypeFarmingStageData root && base.getId().equals(root.getBlock())) return true;
        }
        return false;
    }

    /** Only known farming stages qualify. A fruiting tree, sap tap or trap is not a crop. */
    @Nullable
    public static Crop inspect(World world, long pos, Mode mode, int bonus, List<String> voids) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!world.isInThread() || y <= 0) return null;
        var type = Blocks.type(world, x, y, z);
        if (type == null || type.getGathering() == null || type.getBench() != null
                || type.getExplosionConfig() != null || Assembly.of(type) != null
                || !HarvestCrops.matches(HarvestCrops.ALL, type) || Blocks.base(world, x, y, z) != pos) return null;
        var rules = world.getGameplayConfig().getWorldConfig();
        if (!rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(type)
                || Fluids.fluid(world, x, y, z) != null || BlockMotion.occupied(world, pos)
                || BlockEntities.get(ItemContainerBlock.getComponentType(), world, x, y, z) != null) return null;
        var plant = BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z);
        var ref = Blocks.sectionRef(world, x, y, z);
        boolean flower = FieldFlowers.ripe(type);
        if (ref == null || flower && plant != null || plant == null && !FieldFixtures.noData(world, x, y, z)) return null;
        var section = ref.getStore().getComponent(ref, BlockSection.getComponentType());
        if (section == null) return null;
        int rotation = section.getRotationIndex(ChunkUtil.indexBlock(x, y, z));
        if (!FieldWork.cropFits(type, rotation)) return null;

        var base = Blocks.withoutState(type);
        var data = base.getFarming();
        boolean cap = FieldSeeds.cap(type);
        if (cap) {
            // A cap is a direct pickup, never an inventory, owned fitting or controller.
            var root = BlockModule.getBlockEntity(world, x, y, z);
            if (root == null || !root.isValid() || root.getStore().getArchetype(root).count() != 2) return null;
        }
        boolean ripe = (type.isState() || cap || flower) && type.getGathering().isHarvestable();
        // Natural growth retires the FarmingBlock. Accept only an exact terminal state with
        // harvest loot and no block data. An incomplete plant without its clock is never ripe.
        if (plant == null && !flower && (!ripe || !terminal(base, type))) return null;
        Regrowth next = null;
        if (!ripe) {
            if (plant == null || mode != Mode.ALLOW_YOUNG || !type.getGathering().isSoft()
                    || !growing(base, plant, Blocks.state(world, x, y, z))) return null;
        } else if (!flower && mode != Mode.UPROOT && data.getStageSetAfterHarvest() != null) {
            var set = data.getStageSetAfterHarvest();
            var steps = data.getStages().get(set);
            if (steps == null || steps.length == 0 || !(steps[0] instanceof BlockStateFarmingStageData first)) return null;
            var stage = type.getBlockForState(first.getState());
            if (stage == null || stage == type || Blocks.withoutState(stage) != base || !FieldWork.cropFits(stage, rotation)
                    || stage.getGathering() != null && stage.getGathering().isHarvestable()
                    || Blocks.template(stage, ItemContainerBlock.getComponentType()) != null
                    || Assembly.of(stage) != null) return null;
            if (plant == null && (Blocks.template(stage, FarmingBlock.getComponentType()) == null
                    || stage.getBlockEntity().getArchetype().count() != 1)) return null;
            next = new Regrowth(set, first.getState(), stage);
        }
        // A second occupied cell must be this plant's own filler, never an adjacent fixture.
        boolean stalk = !FieldWork.single(type) || next != null && !FieldWork.single(next.type);
        if (stalk) {
            var upper = Blocks.type(world, x, y + 1, z);
            if (upper == null || upper != BlockType.EMPTY && Blocks.origin(world, x, y + 1, z) != pos
                    || BlockModule.getBlockEntity(world, x, y + 1, z) != null
                    || Fluids.fluid(world, x, y + 1, z) != null
                    || BlockMotion.occupied(world, BlockPos.offset(pos, Direction.UP))) return null;
        }
        var loot = ripe ? HarvestLoot.crop(type, mode == Mode.UPROOT, bonus) : HarvestLoot.inspect(type, false, 0);
        if (loot == null || loot.maximum().isEmpty()) return null;
        if (plant == null) return new Crop(pos, ref, section, section.getLocalChangeCounter(), type, rotation,
            null, 0, null, 0, stalk, next, loot, voids);
        return new Crop(pos, ref, section, section.getLocalChangeCounter(), type, rotation, plant, plant.getGeneration(),
            plant.getCurrentStageSet(), plant.getGrowthProgress(), stalk, next, loot, voids);
    }

    private static boolean terminal(BlockType base, BlockType type) {
        var data = base.getFarming();
        if (!type.isState() || data == null || data.getStages() == null) return false;
        for (var steps : data.getStages().values()) {
            if (steps != null && steps.length != 0 && steps[steps.length - 1] instanceof BlockStateFarmingStageData last
                    && base.getBlockForState(last.getState()) == type) return true;
        }
        return false;
    }

    private static boolean change(World world, int x, int y, int z, Crop crop) {
        var next = crop.regrowth;
        if (next == null) {
            return BlockOperations.setBlock(world.getChunkStore(), crop.ref, x, y, z, BlockType.EMPTY_ID, BlockType.EMPTY,
                RotationTuple.NONE_INDEX, FillerBlockUtil.NO_FILLER, SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK)
                && Blocks.type(world, x, y, z) == BlockType.EMPTY;
        }
        if (crop.plant == null) {
            // Recreate the verified native farm component for the first post-harvest stage.
            if (!BlockOperations.setBlock(world.getChunkStore(), crop.ref, x, y, z,
                    BlockType.getAssetMap().getIndex(next.type.getId()), next.type, crop.rotation, FillerBlockUtil.NO_FILLER,
                    SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK)) return false;
        } else if (!Blocks.setState(world, x, y, z, next.state)) return false;
        if (Blocks.type(world, x, y, z) != next.type) return false;
        var plant = BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z);
        if (plant == null) return false;
        var now = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        plant.setCurrentStageSet(next.set);
        plant.setExecutions(0);
        plant.setGrowthProgress(0);
        plant.setGeneration(crop.generation + 1);
        plant.setLastTickGameTime(now);
        crop.section.scheduleTick(ChunkUtil.indexBlock(x, y, z), now);
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }
}
