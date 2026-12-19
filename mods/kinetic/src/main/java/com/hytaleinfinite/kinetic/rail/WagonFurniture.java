package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.meta.state.RespawnBlock;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.gadgets.Gadgets;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One paid block can occupy several cells. Filler cells take part in both clearance and landing. */
final class WagonFurniture {
    static final long[] SINGLE = {0};
    private static final long[] DOOR = {0, pack(0, 1, 0)};

    private WagonFurniture() {}

    /** Use the same supported furniture and bench saves on short moves as on long trips. */
    static void registerForMovement() {
        BlockType.getAssetMap().getAssetMap().forEach((id, type) -> {
            if ((id.startsWith("Furniture_") || id.startsWith("Bench_")) && !type.isState() && accepts(type)) {
                BlockMotion.registerFurniture(id, (world, pos) -> capture(world, pos, id));
            }
        });
    }

    @Nullable
    private static BlockMotion.Settings capture(World world, long pos, String id) {
        if (bench(id)) return RailBench.capture(world, pos, id);
        if (id.endsWith("_Bed")) {
            var bed = BlockEntities.get(RespawnBlock.getComponentType(), world, x(pos), y(pos), z(pos));
            if (bed == null || bed.getOwnerUUID() != null) return null;
        }
        // The exact native block state, including the open side of a door, moves with its footprint.
        return (target, cell) -> true;
    }

    static boolean tier(@Nullable BlockType type) {
        return type != null && type.isState() && type.getCurrentInteractionState() != null
            && type.getCurrentInteractionState().startsWith("Tier") && Blocks.withoutState(type).getId().startsWith("Bench_");
    }

    static boolean bench(String id) {
        if (id.contains("Bench_") && tier(BlockType.getAssetMap().getAsset(id))) return true;
        return RailBench.processing(id) || switch (id) {
            case "Bench_WorkBench", "Bench_Alchemy", "Bench_Arcane", "Bench_Armory", "Bench_Armour",
                "Bench_Builders", "Bench_Cooking", "Bench_Farming", "Bench_Furniture", "Bench_Loom",
                "Bench_Trough", "Bench_Weapon" -> true;
            default -> false;
        };
    }

    static boolean accepts(@Nullable BlockType type) {
        if (type == null || type.isState() && !tier(type) || type.getFarming() != null || type.getTickProcedure() != null
            || type.getDamageToEntities() > 0 || type.getExplosionConfig() != null) return false;
        String id = type.getId();
        if (bench(id)) return Blocks.withoutState(type).getBench() != null;
        if (!id.startsWith("Furniture_")) return false;
        if (id.endsWith("_Bed")) return type.getBeds() != null;
        if (CoachFittings.door(id)) return type.getBlockEntity() == null && type.getBlockForState("OpenDoorOut") != null;
        return type.getBlockEntity() == null && (id.endsWith("_Table") || id.endsWith("_Stool")
            || id.endsWith("_Chair") || id.endsWith("_Bench") || id.endsWith("_Desk")
            || id.endsWith("_Wardrobe") || id.endsWith("_Statue"));
    }

    @Nullable static String issue(World world, long pos, String id) {
        int x = x(pos), y = y(pos), z = z(pos);
        if (!Bonds.selectable(world, pos) || !BlockMotion.intact(world, pos) || Blocks.origin(world, x, y, z) != pos)
            return "Check the furniture and its mounting";
        if (id.endsWith("_Bed")) {
            var bed = BlockEntities.get(RespawnBlock.getComponentType(), world, x, y, z);
            if (bed == null || bed.getOwnerUUID() != null) return "Free the bed from its respawn point first";
        }
        if (bench(id)) {
            var table = BlockEntities.get(BenchBlock.getComponentType(), world, x, y, z);
            if (table == null || !table.getWindows().isEmpty()) return "Close the crafting bench first";
            if (RailBench.capture(world, pos, id) == null) return "Check the workbench, fuel and upgrades";
        }
        return null;
    }

    static long[] shape(String id, int rotation) {
        if (Gadgets.DOOR.equals(id)) return DOOR;
        if (!id.startsWith("Furniture_") && !id.contains("Bench_")
            || rotation < 0 || rotation >= RotationTuple.VALUES.length) return SINGLE;
        var type = BlockType.getAssetMap().getAsset(id);
        if (!accepts(type)) return SINGLE;
        return shape(type, rotation);
    }

    static long[] swing(String id, int rotation) {
        var block = BlockType.getAssetMap().getAsset(id);
        var open = block == null ? null : block.getBlockForState("OpenDoorOut");
        return open == null ? SINGLE : shape(open, rotation);
    }

    private static long[] shape(BlockType type, int rotation) {
        var bounds = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (bounds == null || !bounds.protrudesUnitBox()) return SINGLE;
        var cells = new LongArrayList();
        cells.add(0L);
        FillerBlockUtil.forEachFillerBlock(bounds.get(rotation), (x, y, z) -> {
            if ((x | y | z) != 0) cells.add(BlockPos.pack(x, y, z));
        });
        return cells.toLongArray();
    }
}
