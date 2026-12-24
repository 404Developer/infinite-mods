package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.TreePlants;
import com.hytaleinfinite.kinetic.GroundMaterials;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/** Add dependent light fixtures and loose columns before their supports. Each tool still
 * checks every selected position against its own permissions, space and storage. */
public final class CutSupports {
    private CutSupports() {}

    public static boolean falling(BlockType type) {
        return (type.getFallingBlockSettings() != null || GroundMaterials.granular(type.getId()))
            && type.getBlockEntity() == null
            && type.getFarming() == null && type.getExplosionConfig() == null && type.getBench() == null;
    }

    public static long[] include(World world, long[] base, boolean columns, int limit) {
        var queue = new LongArrayList(base);
        var cutting = new LongOpenHashSet(base);
        for (int i = 0; i < queue.size(); i++) {
            long p = queue.getLong(i);
            var support = Blocks.type(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p));
            for (var face : BlockFace.VALUES) {
                var d = face.getDirection();
                long near = BlockPos.offset(p, -d.x(), -d.y(), -d.z());
                if (cutting.contains(near)) continue;
                int x = BlockPos.x(near), y = BlockPos.y(near), z = BlockPos.z(near);
                var other = Blocks.type(world, x, y, z);
                if (other == null || other.isUnknown() || other == BlockType.EMPTY) continue;
                // The canopy pass already assigned leaves to the nearest stem. Hytale allows
                // support from several faces, so a touching leaf need not fall with this tree.
                if (!columns && TreeFelling.leaves(other.getId())) continue;
                boolean column = columns && face == BlockFace.DOWN && falling(other);
                boolean fruit = !columns && face == BlockFace.DOWN && TreePlants.crystal(support)
                    && TreePlants.fruit(world, near, other);
                if (!column && !fruit) {
                    if (!other.hasSupport() || !BlockMotion.dependsOn(other, Blocks.rotation(world, x, y, z).index(),
                            face, support)) continue;
                    if (!BlockMotion.path(world, near) && !other.getId().startsWith("Plant_Vine")) continue;
                }
                if (Blocks.origin(world, x, y, z) != near || Blocks.spaces(world, x, y, z).length != 1) continue;
                if (queue.size() >= limit) return new long[0];
                cutting.add(near);
                queue.add(near);
            }
        }
        if (queue.size() == base.length) return base;
        var result = new long[queue.size()];
        int extra = queue.size() - base.length;
        for (int i = 0; i < extra; i++) result[i] = queue.getLong(queue.size() - 1 - i);
        System.arraycopy(base, 0, result, extra, base.length);
        return result;
    }
}
