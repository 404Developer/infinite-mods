package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.builtin.adventure.farming.config.stages.PrefabFarmingStageData;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.math.util.FastRandom;
import com.hypixel.hytale.math.util.HashUtil;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferCall;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import java.util.HashSet;
import java.util.List;
import org.joml.Vector3d;

/** Native growth chooses the same mature prefab and orientation on every attempt at a site.
 * Survey its actual cells before authorizing a pulse, including the canopy and buried roots. */
final class TreeSpace {
    private TreeSpace() {}

    /** Native growth can replace the original sapling and soil, including their components. */
    private static boolean ordinary(World world, Cell cell, ComponentType<ChunkStore, ?> type) {
        var ref = BlockModule.getBlockEntity(world, cell.x(), cell.y(), cell.z());
        if (ref == null) return type == TilledSoilBlock.getComponentType()
            && Blocks.withoutState(cell.block()).getBlockEntity() == null;
        if (!ref.isValid() || ref != cell.source()) return false;
        var data = ref.getStore().getArchetype(ref);
        return data.count() == 2 && data.contains(type) && data.contains(BlockModule.BlockStateInfo.getComponentType());
    }

    static boolean survey(World world, FieldMachine machine, Cell sapling, Cell bed, List<Cell> spaces) {
        if (!ordinary(world, sapling, FarmingBlock.getComponentType())
                || !ordinary(world, bed, TilledSoilBlock.getComponentType())) return false;
        int x = sapling.x(), y = sapling.y(), z = sapling.z();
        var plant = BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z);
        var farming = sapling.block().getFarming();
        if (plant == null || farming == null || farming.getStages() == null) return false;
        String name = plant.getCurrentStageSet();
        if (name == null || !farming.getStages().containsKey(name)) name = farming.getStartingStageSet();
        var steps = name == null ? null : farming.getStages().get(name);
        if (steps == null || steps.length < 2 || !(steps[steps.length - 1] instanceof PrefabFarmingStageData mature)
                || mature.getPrefabStages() == null) return false;
        var pick = mature.getPrefabStages().get(HashUtil.random(x, y, z, plant.getGeneration()));
        if (pick == null || pick.getResolvedPath() == null) return false;
        var shape = PrefabBufferUtil.getCached(pick.getResolvedPath());
        if (shape == null) return false;
        var yaw = Rotation.VALUES[HashUtil.randomInt(x, y, z, Rotation.VALUES.length)];
        var turn = PrefabRotation.fromRotation(yaw);
        // Collect candidates once for the crown. A newly teleported player can be missing
        // from the spatial index until the next tick, so include the live positions too.
        var low = new Vector3d(x + shape.getMinX(turn), y + shape.getMinY(), z + shape.getMinZ(turn));
        var high = new Vector3d(x + shape.getMaxX(turn) + 1, y + shape.getMaxY() + 1, z + shape.getMaxZ(turn) + 1);
        var near = new HashSet<>(Creatures.touching(world, low, high));
        var entities = world.getEntityStore().getStore();
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == entities && Creatures.isIn(entities, ref, low, high))
                near.add(ref);
        }
        if (BlockMotion.occupied(world, BlockPos.pack(x, y - 1, z))) return false;
        int soil = AssetRegistry.getTagIndex("Soil");
        // The head already checked the bed and the two cells directly above the seedling.
        return shape.compare((dx, dy, dz, id, rotation, data, call) -> {
            if (id == BlockType.EMPTY_ID || id == Integer.MIN_VALUE || dx == 0 && dz == 0 && dy >= -1 && dy <= 2) return true;
            int px = x + turn.getX(dx, dz), py = y + dy, pz = z + turn.getZ(dx, dz);
            if (py < 1 || spaces.size() >= 8192 || px < low.x || py < low.y || pz < low.z
                    || px >= high.x || py >= high.y || pz >= high.z) return false;
            var block = Blocks.type(world, px, py, pz);
            if (block == null || block.isUnknown()) return false;
            // Native roots leave buried non-soil obstacles untouched. A plain ceiling higher
            // than the head can still defeat a valid, paid attempt. Never run through a live fixture.
            if (dy < 0 && block.getMaterial() != BlockMaterial.Empty
                    && !(soil != AssetRegistry.TAG_NOT_FOUND && block.hasTag(soil))) return true;
            long pos = BlockPos.pack(px, py, pz);
            if (machine.framed() && !machine.area.containsColumn(pos) || Blocks.base(world, px, py, pz) != pos
                    || block.getBlockEntity() != null || BlockModule.getBlockEntity(world, px, py, pz) != null) return false;
            var cell = Cell.read(world, pos, block);
            if (cell.fluid() != null) return false;
            for (var ref : near) {
                if (Creatures.isIn(entities, ref, new Vector3d(px, py, pz), new Vector3d(px + 1, py + 1, pz + 1))) return false;
            }
            spaces.add(cell);
            return true;
        }, new PrefabBufferCall(new FastRandom(), turn));
    }
}
