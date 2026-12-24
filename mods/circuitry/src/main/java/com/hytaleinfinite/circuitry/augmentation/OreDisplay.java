package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.mining.OreOutline;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import org.joml.Vector3d;

/** Read each loaded section once. Merge contiguous ore into wireframes visible only to this wearer. */
final class OreDisplay {
    private OreDisplay() {}

    static void scan(World world, PlayerRef player, Vector3d eye) {
        if (!eye.isFinite()) return;
        int x = (int) Math.floor(eye.x), y = (int) Math.floor(eye.y), z = (int) Math.floor(eye.z);
        var ores = new IntOpenHashSet();
        for (int sx = x - 16; sx <= x + 16;) {
            int right = Math.min(x + 16, ChunkUtil.maxBlock(ChunkUtil.chunkCoordinate(sx)));
            for (int sy = Math.max(y - 16, 0); sy <= y + 16;) {
                int top = Math.min(y + 16, ChunkUtil.maxBlock(ChunkUtil.chunkCoordinate(sy)));
                for (int sz = z - 16; sz <= z + 16;) {
                    int far = Math.min(z + 16, ChunkUtil.maxBlock(ChunkUtil.chunkCoordinate(sz)));
                    var section = Blocks.section(world, sx, sy, sz);
                    if (section != null && !section.isSolidAir()) {
                        ores.clear();
                        for (var it = section.values().iterator(); it.hasNext();) {
                            int id = it.nextInt();
                            var block = BlockType.getAssetMap().getAsset(id);
                            if (block != null && ore(block.getId())) ores.add(id);
                        }
                        for (int by = sy; !ores.isEmpty() && by <= top; by++) {
                            for (int bz = sz; bz <= far; bz++) {
                                for (int bx = sx; bx <= right; bx++) {
                                    int id = section.get(bx, by, bz);
                                    if (!ores.contains(id)) continue;
                                    int start = bx;
                                    while (bx < right && section.get(bx + 1, by, bz) == id) bx++;
                                    OreOutline.draw(player, eye, start, bx, by, bz, .58f);
                                }
                            }
                        }
                    }
                    sz = far + 1;
                }
                sy = top + 1;
            }
            sx = right + 1;
        }
    }

    static boolean ore(String id) {
        return EquipmentWork.naturalOre(id) || id.startsWith("Circuitry_Resource_Node_")
            || id.startsWith("Kinetic_Ore_") || id.startsWith("Circuitry_Seam_");
    }
}
