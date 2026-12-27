package com.hytaleinfinite.kinetic.farm;

import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockStateFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.TreeGrowth;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CropGrowth;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Fluids;
import java.time.Instant;
import java.util.List;
import javax.annotation.Nullable;

/** Shared field operations for the seed wheel, hand feeding and both kinds of deployer. */
public final class FarmSupplies {
    public static final String DRESSING = "Kinetic_Field_Dressing";
    public static final String TREE = "Kinetic_Tree_Dressing";
    public static final String WHEEL = "Kinetic_Seed_Wheel";

    private FarmSupplies() {}

    /** Carry the farming clock and the soil's watering and fertilizing records with a planted bed. */
    public static void registerPlants() {
        var soil = TilledSoilBlock.getComponentType();
        var growth = FarmingBlock.getComponentType();
        BlockType.getAssetMap().getAssetMap().forEach((id, type) -> {
            if (type.isState() || type.isUnknown() || type.getDamageToEntities() > 0 || type.getExplosionConfig() != null
                    || type.getBlockEntity() != null && type.getBlockEntity().getArchetype().count() > 1) return;
            if (id.startsWith("Soil_") && Blocks.template(type, soil) != null) {
                BlockMotion.registerCultivated(id, (world, pos) -> CarriedComponent.capture(world, pos, soil, null));
            } else if (id.startsWith("Plant_") && type.hasSupport() && type.getGathering() != null
                    && type.getGathering().isSoft() && type.getGathering().getSoft() != null) {
                if (Blocks.template(type, growth) != null) {
                    BlockMotion.registerPlant(id, (world, pos) -> CarriedComponent.capture(world, pos, growth, null));
                } else if (type.getBlockEntity() == null && type.getFarming() == null) {
                    BlockMotion.registerPlant(id, (world, pos) -> (target, cell) -> true);
                }
            }
        });
    }

    public static void setup(JavaPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register("KineticFarmUse", FarmUse.class, FarmUse.CODEC);
        Inspector.register(FarmSupplies::inspect);
    }

    public static boolean dressing(String item) {
        return DRESSING.equals(item) || TREE.equals(item);
    }

    public static boolean canFeed(World world, int x, int y, int z, String item) {
        return TREE.equals(item) ? TreeGrowth.ready(world, x, y, z) : DRESSING.equals(item) && canFertilize(world, x, y, z);
    }

    public static boolean feed(World world, int x, int y, int z, ItemStack stack, boolean creative) {
        if (ItemStack.isEmpty(stack)) return false;
        return TREE.equals(stack.getItemId()) ? TreeGrowth.grow(world, x, y, z, creative ? null : stack.withQuantity(1))
            : DRESSING.equals(stack.getItemId()) && fertilize(world, x, y, z);
    }

    /** Check only. The target is the base of a growing crop, one cell above the tilled soil. */
    public static boolean canFertilize(World world, int x, int y, int z) {
        return next(world, x, y, z) != null;
    }

    /** Apply exactly one step. A caller pays one dressing for a true result. Never touches inventories. */
    public static boolean fertilize(World world, int x, int y, int z) {
        Step step = next(world, x, y, z);
        if (step == null || !Blocks.setState(world, x, y, z, step.state)
                || !step.state.equals(Blocks.state(world, x, y, z))) {
            return false;
        }

        // The setter may have replaced the component. Keep natural growth and the regrowth set in
        // sync with the new stage so leaving the chunk or waiting a tick cannot undo the feeding.
        var now = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        var crop = BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z);
        if (crop != null) {
            crop.setCurrentStageSet(step.set);
            crop.setGrowthProgress(step.index);
            crop.setLastTickGameTime(now);
            BlockEntities.markChanged(world, x, y, z);
        }
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y - 1, z);
        if (soil != null && !watered(soil, now)) {
            soil.setWateredUntil(now.plusSeconds(WorldTimeResource.SECONDS_PER_DAY));
            BlockEntities.markChanged(world, x, y - 1, z);
        }
        scatterSound(world, x, y, z);
        return true;
    }

    static void scatterSound(World world, int x, int y, int z) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Sow", -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y + .35, z + .5, world.getEntityStore().getStore());
        }
    }

    static boolean bed(World world, int x, int y, int z) {
        if (!world.isInThread() || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed() || y <= 0) {
            return false;
        }
        long pos = BlockPos.pack(x, y, z);
        return BlockPos.x(pos) == x && BlockPos.y(pos) == y && BlockPos.z(pos) == z
            && Blocks.base(world, x, y - 1, z) == BlockPos.pack(x, y - 1, z)
            && (BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y - 1, z) != null
                || permanentBed(world, x, y - 1, z));
    }

    // A permanent tilled planter has no watering clock. Exclude decorative pots and hosted inventories.
    private static boolean permanentBed(World world, int x, int y, int z) {
        var soil = Blocks.type(world, x, y, z);
        int planter = AssetRegistry.getTagIndex("SubType=Planter");
        int tilled = AssetRegistry.getTagIndex("SubType=Tilled");
        return soil != null && planter != AssetRegistry.TAG_NOT_FOUND && tilled != AssetRegistry.TAG_NOT_FOUND
            && soil.hasTag(planter) && soil.hasTag(tilled) && soil.getBlockEntity() == null
            && com.hypixel.hytale.server.core.modules.block.BlockModule.getBlockEntity(world, x, y, z) == null;
    }

    private static boolean watered(TilledSoilBlock soil, Instant now) {
        return soil.hasExternalWater() || soil.getWateredUntil() != null && soil.getWateredUntil().isAfter(now);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var base = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (base == null) return;
        boolean crop = base.getFarming() != null && base.getId().startsWith("Plant_Crop_");
        if (!crop && !base.getId().startsWith("Soil_")) return;
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, crop ? y - 1 : y, z);
        if (soil == null) return;
        var now = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameTime();
        lines.add(watered(soil, now) ? "Watered bed" : "Dry bed");
        if (!crop) {
            if (Blocks.type(world, x, y + 1, z) == BlockType.EMPTY) {
                lines.add("Aim a Seed Wheel at the middle bed with seeds in the next hotbar slot");
            }
            return;
        }
        var block = Blocks.type(world, x, y, z);
        if (block.getGathering() != null && block.getGathering().isHarvestable()) {
            lines.add("Ready to harvest");
            return;
        }
        Step step = next(world, x, y, z);
        if (step == null) {
            lines.add("Keep the crop and the space above it clear for feeding");
        } else {
            lines.add("Growth stage " + step.index + " of " + step.stages);
            lines.add(step.index + 1 == step.stages ? "One Field Dressing to ripen" : "One Field Dressing advances one stage");
        }
    }

    private record Step(String set, int index, int stages, String state) {}

    @Nullable
    private static Step next(World world, int x, int y, int z) {
        if (!bed(world, x, y, z) || Blocks.base(world, x, y, z) != BlockPos.pack(x, y, z)
                || Fluids.fluid(world, x, y, z) != null || BlockMotion.occupied(world, BlockPos.pack(x, y, z))) {
            return null;
        }
        var block = Blocks.type(world, x, y, z);
        var base = Blocks.withoutState(block);
        if (base == null || !base.getId().startsWith("Plant_Crop_") || base.getFarming() == null
                || block.getGathering() == null || block.getGathering().isHarvestable() || Assembly.of(base) != null
                || BlockEntities.get(ItemContainerBlock.getComponentType(), world, x, y, z) != null) {
            return null;
        }
        var crop = BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z);
        var data = base.getFarming();
        if (crop == null || data.getStages() == null) return null;
        String set = crop.getCurrentStageSet();
        if (set == null || !data.getStages().containsKey(set)) set = data.getStartingStageSet();
        set = CropGrowth.stageSet(world, x, y, z, base.getId(), set);
        var steps = set == null ? null : data.getStages().get(set);
        if (steps == null) return null;
        String state = Blocks.state(world, x, y, z);
        // After harvest the same visual stage may sit at a different index in a shorter sequence.
        for (int i = 1; i < steps.length; i++) {
            if (steps[i - 1] instanceof BlockStateFarmingStageData prior && state.equals(prior.getState())
                    && steps[i] instanceof BlockStateFarmingStageData after && !state.equals(after.getState())) {
                var grown = base.getBlockForState(after.getState());
                if (grown == null || grown == block || !fits(world, x, y, z, grown)) return null;
                return new Step(set, i, steps.length, after.getState());
            }
        }
        return null;
    }

    private static boolean fits(World world, int x, int y, int z, BlockType grown) {
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(grown.getHitboxTypeIndex());
        if (boxes == null) return false;
        if (!boxes.protrudesUnitBox()) return true;
        var box = boxes.get(Blocks.rotation(world, x, y, z).index()).getBoundingBox();
        if (box.min.x < 0 || box.min.y < 0 || box.min.z < 0 || box.max.x > 1 || box.max.y > 2 || box.max.z > 1) {
            return false;
        }
        long upper = BlockPos.pack(x, y + 1, z);
        if (BlockPos.y(upper) != y + 1) return false;
        // A tall crop may reuse its own upper half, never another block or a passing player.
        return BlockMotion.clear(world, upper)
            || (Blocks.origin(world, x, y + 1, z) == BlockPos.pack(x, y, z)
                && Fluids.fluid(world, x, y + 1, z) == null && !BlockMotion.occupied(world, upper));
    }
}
