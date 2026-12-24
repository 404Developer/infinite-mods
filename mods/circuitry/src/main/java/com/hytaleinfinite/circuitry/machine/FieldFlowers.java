package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockTypeFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;

/** These plants finish as another block, losing the farming component at maturity. */
final class FieldFlowers {
    static final String SUNFLOWER = "Plant_Sunflower_Stage_0";
    private static final String LAVENDER = "Plant_Lavender_Stage_0";
    static final Set<String> SEEDS = Set.of(SUNFLOWER, LAVENDER, "Plant_Sunflower_Block", "Plant_Lavender_Block");
    static final String WALL_LEAF = "Plant_Crop_Health3_Block";

    private FieldFlowers() {}

    /** The crystal packet needs a soil tile under the seed and two full backing faces at maturity.
     * A machine, a filler or a wet cell must not become an implicit trellis. */
    @Nullable
    static List<Cell> wall(World world, Cell at, BlockType leaf, RotationTuple pose) {
        var side = FieldMount.support(world, at, leaf, pose);
        var mature = BlockType.getAssetMap().getAsset("Plant_Crop_Health3");
        if (side == null || side.dy != 0 || mature == null || !FieldMount.valid(world, at.pos(), leaf, pose)
                || FieldMount.support(world, at, mature, pose) != side
                || !FieldMount.valid(world, at.pos(), mature, pose)) return null;
        int x = at.x() + side.dx, y = at.y(), z = at.z() + side.dz;
        var lower = backing(world, x, y, z);
        var upper = backing(world, x, y + 1, z);
        return lower != null && upper != null ? List.of(lower, upper) : null;
    }

    @Nullable
    private static Cell backing(World world, int x, int y, int z) {
        var type = Blocks.type(world, x, y, z);
        long pos = BlockPos.pack(x, y, z);
        if (type == null || type.isUnknown() || type == BlockType.EMPTY || type.getBlockEntity() != null
                || Blocks.base(world, x, y, z) != pos || BlockModule.getBlockEntity(world, x, y, z) != null
                || Fluids.fluid(world, x, y, z) != null) return null;
        return Cell.read(world, pos, type);
    }

    @Nullable
    private static String origin(String flower) {
        return switch (flower) {
            case "Plant_Flower_Tall_Yellow" -> SUNFLOWER;
            case "Plant_Flower_Tall_Purple" -> LAVENDER;
            case "Plant_Crop_Health1", "Plant_Crop_Health2", "Plant_Crop_Health3",
                 "Plant_Crop_Mana1", "Plant_Crop_Mana2", "Plant_Crop_Mana3",
                 "Plant_Crop_Stamina1", "Plant_Crop_Stamina2", "Plant_Crop_Stamina3" -> flower + "_Block";
            default -> null;
        };
    }

    static boolean matches(String root, String flower) {
        String seed = origin(flower);
        return root.equals(seed) || SUNFLOWER.equals(seed) && "Plant_Sunflower_Block".equals(root)
            || LAVENDER.equals(seed) && "Plant_Lavender_Block".equals(root);
    }

    static boolean ripe(BlockType type) {
        if (type.isState() || type.getId() == null) return false;
        String seed = origin(type.getId());
        if (seed == null || type.getFarming() != null || type.getBlockEntity() != null
                || type.getBench() != null || type.getExplosionConfig() != null || type.getDamageToEntities() > 0
                || type.getGathering() == null || !type.getGathering().isHarvestable() || !type.getGathering().isSoft()
                || !FieldWork.cropFits(type, RotationTuple.NONE_INDEX) || !HarvestLoot.specimen(type)
                || Assembly.of(type) != null) return false;
        var root = BlockType.getAssetMap().getAsset(seed);
        var data = root == null ? null : root.getFarming();
        if (data == null || data.getStages() == null || data.getStartingStageSet() == null) return false;
        var stages = data.getStages().get(data.getStartingStageSet());
        return stages != null && stages.length > 1 && stages[stages.length - 1] instanceof BlockTypeFarmingStageData end
            && type.getId().equals(end.getBlock());
    }

    /** No component except the seed's native farming state may be retired by this edit. */
    static boolean ready(World world, Cell at, @Nullable BlockType flower) {
        if (flower == null || !ripe(flower) || !matches(Blocks.withoutState(at.block()).getId(), flower.getId())
                || at.source() == null || !at.source().isValid() || !at.unchanged(world)
                || !FieldMount.valid(world, at.pos(), flower, at.rotation()) || BlockMotion.occupied(world, at.pos())) return false;
        var live = at.source().getStore().getArchetype(at.source());
        // advance() verifies the stamp, original component, owner and site before each transition.
        int expected = SurvivalFixtures.stamped(at.source()) ? (at.placement() == null ? 3 : 4) : 2;
        return live.count() == expected && live.contains(FarmingBlock.getComponentType())
            && live.contains(BlockModule.BlockStateInfo.getComponentType());
    }

    static boolean bloom(World world, Cell at, BlockType flower) {
        var section = Blocks.sectionRef(world, at.x(), at.y(), at.z());
        if (section == null || !ready(world, at, flower)) return false;
        int flags = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK;
        return BlockOperations.setBlock(world.getChunkStore(), section, at.x(), at.y(), at.z(),
            BlockType.getAssetMap().getIndex(flower.getId()), flower, at.rotation().index(), FillerBlockUtil.NO_FILLER, flags)
            && Blocks.type(world, at.x(), at.y(), at.z()) == flower;
    }
}
