package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.BlockTypeFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.spread.DirectionalGrowthBehaviour;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.spread.SpreadFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.heightmap.HeightmapColumn;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Attended planting of ordinary thorns. Their native collision and growth resume after placement. */
final class FieldThorns {
    private static final Set<String> BRIARS = Set.of("Plant_Bramble_Dead_Lavathorn", "Plant_Bramble_Dead_Twisted",
        "Plant_Bramble_Dry_Magic", "Plant_Bramble_Dry_Sandthorn", "Plant_Bramble_Dry_Twisted",
        "Plant_Bramble_Moss_Twisted", "Plant_Bramble_Winter", "Plant_Bush_Bramble");
    private static final String BALL = "Plant_Cactus_Ball_1";
    private static final Set<String> FLAT = Set.of("Plant_Cactus_Flat_1", "Plant_Cactus_Flat_2", "Plant_Cactus_Flat_3");
    private static final Set<String> TIPS = Set.of("Plant_Cactus_1", "Plant_Cactus_2", "Plant_Cactus_3", "Plant_Cactus_Flower");
    static final Set<String> CACTI = Set.of("Plant_Cactus_1", "Plant_Cactus_2", BALL,
        "Plant_Cactus_Flat_1", "Plant_Cactus_Flat_2", "Plant_Cactus_Flat_3");

    private FieldThorns() {}

    static boolean candidate(String id) {
        return BRIARS.contains(id) || CACTI.contains(id);
    }

    static boolean supported(BlockType type) {
        var id = type.getId();
        var contacts = type.getInteractions();
        var event = "Plant_Bush_Bramble".equals(id) ? InteractionType.CollisionEnter : InteractionType.Collision;
        if (!candidate(id) || !FieldWork.single(type) || !HarvestLoot.specimen(type) || type.isState()
                || !type.hasSupport() || !type.isTrigger() || type.getGathering() == null
                || contacts == null || contacts.size() != 1 || !"Environmental_Block_Damage".equals(contacts.get(event))) return false;
        if (BRIARS.contains(id)) {
            var drops = type.getGathering().getSoft();
            return type.getBlockEntity() == null && type.getFarming() == null && type.getTickProcedure() == null
                && drops != null && "Plant_Bush".equals(drops.getDropListId());
        }
        var data = type.getBlockEntity();
        var farm = type.getFarming();
        var drops = type.getGathering().getBreaking();
        if (data == null || data.getArchetype().count() != 1 || !data.getArchetype().contains(FarmingBlock.getComponentType())
                || farm == null || farm.getStages() == null || !"Default".equals(farm.getStartingStageSet())
                || drops == null || drops.getQuantity() > 1 || drops.getDropListId() != null
                || drops.getItemId() != null && !id.equals(drops.getItemId())) return false;
        var stages = farm.getStages().get("Default");
        if (stages == null || stages.length != (FLAT.contains(id) ? 3 : 2)
                || !(stages[0] instanceof BlockTypeFarmingStageData root) || !id.equals(root.getBlock())
                || root.getDuration() == null || root.getDuration().min < 1_000) return false;
        for (int i = 1; i < stages.length; i++) {
            if (!(stages[i] instanceof SpreadFarmingStageData spread) || spread.getSpreadGrowthBehaviours() == null
                    || spread.getSpreadGrowthBehaviours().length != 1
                    || !(spread.getSpreadGrowthBehaviours()[0] instanceof DirectionalGrowthBehaviour dir)
                    || dir.getBlockTypes() == null) return false;
            var names = new HashSet<String>();
            dir.getBlockTypes().forEach(entry -> names.add(entry.getBlockTypeKey()));
            if (!names.equals(offspring(id))) return false;
            var across = dir.getHorizontalRange();
            var up = dir.getVerticalRange();
            if (BALL.equals(id) || i == 2) {
                if (up != null || across == null || across.getInclusiveMin() != 1 || across.getInclusiveMax() != 2) return false;
            } else if (across != null || up == null || up.getInclusiveMin() != 1 || up.getInclusiveMax() != 1
                    || !"UPWARDS".equals(String.valueOf(dir.getVerticalDirection()))) return false;
        }
        return true;
    }

    static Set<String> offspring(String id) {
        return BALL.equals(id) ? Set.of(BALL) : FLAT.contains(id) ? FLAT : TIPS;
    }

    /** A spent cactus loses its farming component. A growing or marked root cannot be used as a disposable pad. */
    @Nullable
    static FieldMount bed(World world, Cell at, BlockType type, Direction front, RotationTuple turn) {
        long pos = BlockPos.offset(at.pos(), Direction.DOWN);
        var block = FieldWork.block(world, pos);
        if (block == null || block.isUnknown() || block == BlockType.EMPTY || Blocks.rotate(turn, 0, 1, 0).y != 1
                || !FieldMount.valid(world, at.pos(), type, turn)) return null;
        var pad = Cell.read(world, pos, block);
        if (pad.fluid() != null || Blocks.base(world, pad.x(), pad.y(), pad.z()) != pos
                || !FieldFixtures.noData(world, pad.x(), pad.y(), pad.z())
                || !FieldWork.grounded(world, pad.x(), pad.y(), pad.z(), block)
                    && (!CACTI.contains(type.getId()) || !CACTI.contains(block.getId()) && !"Plant_Cactus_3".equals(block.getId()))) return null;
        return new FieldMount(front, turn, List.of(pad));
    }

    /** Protect all possible initial placements, including neighboring soil under the height map.
     * Never let an elevated planter seed a distant surface below it or the next property. */
    @Nullable
    static FieldSeeds.Spread site(World world, FieldMachine machine, Cell at, BlockType seed, FieldMount mount) {
        String id = seed.getId();
        if (!FieldFixtures.nearby(world, at, machine.builder)) return null;
        var spaces = new ArrayList<Cell>();
        var pads = new ArrayList<>(mount.supports());
        spaces.add(at);
        if (CACTI.contains(id) && !BALL.equals(id)) {
            var up = BlockPos.offset(at.pos(), Direction.UP);
            if (!free(world, up)) return null;
            spaces.add(new Cell(up, BlockType.EMPTY));
        }
        if (BALL.equals(id) || FLAT.contains(id)) {
            int soil = AssetRegistry.getTagIndex("Type=Soil");
            if (soil == AssetRegistry.TAG_NOT_FOUND) return null;
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                int square = dx * dx + dz * dz;
                if (square == 0 || square > 5) continue;
                int x = at.x() + dx, z = at.z() + dz;
                var column = world.getChunkStore().getChunkReference(ChunkUtil.indexChunkFromBlock(x, z));
                if (column == null || !column.isValid()) return null;
                var heights = column.getStore().getComponent(column, HeightmapColumn.getComponentType());
                if (heights == null) return null;
                int top = heights.getHeight(x, z);
                if (top == Integer.MIN_VALUE) continue;
                var floor = Blocks.type(world, x, top, z);
                if (floor == null || floor.isUnknown()) return null;
                if (!floor.hasTag(soil)) continue;
                // Native directional growth will never overwrite an occupied cell, including the Placer.
                var target = Blocks.type(world, x, top + 1, z);
                if (target == null || target.isUnknown()) return null;
                if (target != BlockType.EMPTY) continue;
                long pos = BlockPos.pack(x, top + 1, z);
                var pad = Cell.read(world, BlockPos.pack(x, top, z), floor);
                if (top != at.y() - 1 || machine.framed() && !machine.area.containsColumn(pos)
                        || !free(world, pos) || pad.fluid() != null || !FieldFixtures.noData(world, x, top, z)
                        || !FieldWork.grounded(world, x, top, z, floor)) return null;
                spaces.add(new Cell(pos, BlockType.EMPTY));
                pads.add(pad);
            }
        }
        return new FieldSeeds.Spread(new FieldMount(mount.front(), mount.turn(), List.copyOf(pads)), List.copyOf(spaces));
    }

    private static boolean free(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return Blocks.type(world, x, y, z) == BlockType.EMPTY && Blocks.base(world, x, y, z) == pos
            && FieldFixtures.noData(world, x, y, z)
            && Fluids.fluid(world, x, y, z) == null && !BlockMotion.occupied(world, pos);
    }

    /** A permission listener may have moved a player or spawned a creature since the last spatial update. */
    static boolean clear(World world, Cell at, String id) {
        int radius = BALL.equals(id) || FLAT.contains(id) ? 3 : 1;
        var low = new Vector3d(at.x() - radius, at.y() - 1, at.z() - radius);
        var high = new Vector3d(at.x() + 1 + radius, at.y() + 3, at.z() + 1 + radius);
        var store = world.getEntityStore().getStore();
        boolean[] clear = {true};
        store.forEachChunk(Query.or(PlayerRef.getComponentType(), NPCComponent.getComponentType()), (chunk, buffer) -> {
            for (int i = 0; clear[0] && i < chunk.size(); i++) {
                if (Creatures.isIn(store, chunk.getReferenceTo(i), low, high)) clear[0] = false;
            }
        });
        return clear[0];
    }
}
