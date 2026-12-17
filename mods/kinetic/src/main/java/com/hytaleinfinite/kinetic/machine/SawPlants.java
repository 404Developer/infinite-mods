package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import javax.annotation.Nullable;

/** Additional crops for a horizontal blade. Leave every stalk below the blade for regrowth. */
public final class SawPlants {
    private static final String MUSHROOM = "Plant_Crop_Mushroom_Block_";
    private static final long[] NONE = {};

    private SawPlants() {}

    public static boolean pumpkin(@Nullable BlockType type) {
        if (type == null || !type.isState() || type.getGathering() == null || !type.getGathering().isHarvestable()) return false;
        String id = Blocks.withoutState(type).getId();
        return id.equals("Plant_Crop_Pumpkin_Block") || id.equals("Plant_Crop_Pumpkin_Block_Eternal");
    }

    public static boolean accepts(@Nullable BlockType type) {
        if (type == null || type.isUnknown()) return false;
        String id = Blocks.withoutState(type).getId();
        return family(id) != null || id.startsWith(MUSHROOM) && (id.endsWith("_Trunk") || id.endsWith("_Trunk_Full"))
            || pumpkin(type);
    }

    @Nullable
    private static String family(String id) {
        if (id.startsWith("Plant_Cactus_")) return "Cactus";
        if (id.equals("Wood_Bamboo_Trunk") || id.equals("Wood_Bamboo_Trunk_Full")) return "Bamboo";
        if (id.startsWith("Plant_Reeds_")) return "Reeds";
        if (id.startsWith("Plant_Seaweed_")) return "Seaweed";
        return null;
    }

    public static boolean underwater(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!Fluids.isWater(Fluids.fluid(world, x, y, z))) return false;
        var type = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (type == null) return false;
        String id = type.getId();
        return id.startsWith("Plant_Seaweed_") || id.startsWith("Plant_Reeds_");
    }

    private static BlockType at(World world, long p) {
        return Blocks.type(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p));
    }

    static long[] plan(World world, long base) {
        var root = at(world, base);
        if (!accepts(root)) return NONE;
        if (pumpkin(root)) return new long[]{base};
        String id = Blocks.withoutState(root).getId();
        if (id.startsWith(MUSHROOM)) return mushroom(world, base, id.substring(0, id.indexOf("_Trunk")));
        String plant = family(id);
        // A tall reed has a filler above it. One real cut takes both spaces.
        if ("Reeds".equals(plant)) return new long[]{base};
        int limit = KineticSettings.current().treeLimit();
        int height = 0;
        for (;; height++) {
            long p = BlockPos.offset(base, 0, height, 0);
            var part = Blocks.withoutState(at(world, p));
            if (part == null || part.isUnknown()) return NONE;
            if (!plant.equals(family(part.getId()))
                || Blocks.origin(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)) != p) break;
            if (height >= limit) return NONE;
        }
        long[] parts = new long[height];
        for (int i = 0; i < height; i++) parts[i] = BlockPos.offset(base, 0, height - 1 - i, 0);
        return parts;
    }

    /** A cap can overhang its stem. Never search back down from a cap into an adjacent stalk. */
    private static long[] mushroom(World world, long base, String kind) {
        int limit = KineticSettings.current().treeLimit();
        var cells = new ArrayList<Long>();
        var seen = new HashSet<Long>();
        cells.add(base);
        seen.add(base);
        for (int i = 0; i < cells.size(); i++) {
            long p = cells.get(i);
            boolean cap = kind.equals(Blocks.withoutState(at(world, p)).getId());
            for (var side : Direction.ALL) {
                if (side == Direction.DOWN) continue;
                long next = BlockPos.offset(p, side);
                if (seen.contains(next)) continue;
                var other = Blocks.withoutState(at(world, next));
                if (other == null || other.isUnknown()) return NONE;
                String id = other.getId();
                if (!id.equals(kind) && (cap || !id.equals(kind + "_Trunk") && !id.equals(kind + "_Trunk_Full")
                    && !id.equals(kind + "_Branch"))) continue;
                if (cells.size() >= limit) return NONE;
                seen.add(next);
                cells.add(next);
            }
        }
        cells.sort(Comparator.<Long>comparingInt(BlockPos::y).reversed());
        cells.remove(Long.valueOf(base));
        cells.add(base);
        return cells.stream().mapToLong(Long::longValue).toArray();
    }
}
