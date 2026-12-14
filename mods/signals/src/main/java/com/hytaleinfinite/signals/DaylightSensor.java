package com.hytaleinfinite.signals;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.Opacity;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hytaleinfinite.api.world.Blocks;

/** A clear-sky clock. Artificial light, local weather and client lighting never alter the reading. */
public final class DaylightSensor {
    private DaylightSensor() {}

    static int time(World world) {
        var clock = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        return clock.getGameDateTime().toLocalTime().toSecondOfDay();
    }

    /** Each half of the sun's path is scaled to the world's own day and night lengths. */
    public static int strength(int secondOfDay, boolean covered, boolean inverted) {
        if (covered) {
            return inverted ? 15 : 0;
        }
        int elapsed = Math.floorMod(secondOfDay - WorldTimeResource.SUNRISE_SECONDS, WorldTimeResource.SECONDS_PER_DAY);
        int day = WorldTimeResource.DAYTIME_SECONDS;
        double height = elapsed < day ? StrictMath.sin(Math.PI * elapsed / day)
            : -StrictMath.sin(Math.PI * (elapsed - day) / (WorldTimeResource.SECONDS_PER_DAY - day));
        if (inverted) {
            // Even at midnight four levels of skylight remain. The change happens at twilight.
            return Math.clamp(Math.round(5.5 - 22 * height), 0, 11);
        }
        // The collector reaches 15 at noon, 6 at the horizon and zero after twilight.
        double tilt = 1 - height;
        return Math.clamp(Math.round(15 - 9 * tilt * tilt), 0, 15);
    }

    /** Only the column directly overhead matters. Never request missing sections. */
    static boolean covered(World world, int x, int y, int z) {
        int here = ChunkUtil.chunkCoordinate(y);
        BlockSection own = Blocks.section(world, x, y, z);
        if (own == null || roof(own, x, z, y + 1, ChunkUtil.maxBlock(here))) {
            return true;
        }
        var grid = world.getChunkStore();
        var store = grid.getStore();
        for (var ref : grid.getLoadedSectionReferences(ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(z))) {
            if (ref == null || !ref.isValid()) {
                continue;
            }
            ChunkSection section = store.getComponent(ref, ChunkSection.getComponentType());
            if (section == null || section.getY() <= here) {
                continue;
            }
            BlockSection blocks = store.getComponent(ref, BlockSection.getComponentType());
            if (blocks != null && !blocks.isSolidAir() && roof(blocks, x, z,
                    ChunkUtil.minBlock(section.getY()), ChunkUtil.maxBlock(section.getY()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean roof(BlockSection section, int x, int z, int low, int high) {
        for (int h = low; h <= high; h++) {
            int id = section.get(x, h, z);
            if (id != BlockType.EMPTY_ID) {
                BlockType type = BlockType.getAssetMap().getAsset(id);
                if (type == null || type.getOpacity() == Opacity.Solid) {
                    return true;
                }
            }
        }
        return false;
    }
}
