package com.hytaleinfinite.signals;

import com.hypixel.hytale.builtin.weather.WeatherPlugin;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.Opacity;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.heightmap.HeightmapColumn;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import javax.annotation.Nullable;

/** Daylight as it reaches the collector, past a roof and through the weather. Lamps never count. */
public final class DaylightSensor {
    static final int FULL = 15;
    // Light 1 is the last that counts, so it has at most this far to come.
    private static final int REACH = FULL - 1;
    private static final int SPAN = 2 * REACH + 1;

    /** How much of the daylight the weather lets through. */
    public enum Sky {
        CLEAR(1, ""), RAIN(11 / 16., ", rain"), STORM(121 / 256., ", storm");

        final double share;
        final String label;

        Sky(double share, String label) {
            this.share = share;
            this.label = label;
        }

        /** Not every wet or stormy weather in the game is tagged as one, but its name or its particles tell. */
        public static Sky of(@Nullable Weather weather) {
            if (weather == null || weather.getId() == null) return CLEAR;
            String id = weather.getId();
            if (id.contains("Storm")) return STORM;
            var particle = weather.getParticle();
            String falling = particle == null || particle.systemId == null ? id : id + particle.systemId;
            return falling.contains("Rain") || falling.contains("Snow") ? RAIN : CLEAR;
        }
    }

    private DaylightSensor() {}

    static int time(World world) {
        var clock = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        return clock.getGameDateTime().toLocalTime().toSecondOfDay();
    }

    /** Each half of the sun's path is scaled to the world's own day and night lengths. */
    public static int strength(int secondOfDay, int light, Sky sky, boolean inverted) {
        int elapsed = Math.floorMod(secondOfDay - WorldTimeResource.SUNRISE_SECONDS, WorldTimeResource.SECONDS_PER_DAY);
        int day = WorldTimeResource.DAYTIME_SECONDS;
        double height = elapsed < day ? StrictMath.sin(Math.PI * elapsed / day)
            : -StrictMath.sin(Math.PI * (elapsed - day) / (WorldTimeResource.SECONDS_PER_DAY - day));
        // Even at midnight four levels of skylight remain. The change happens at twilight.
        int night = (int) Math.clamp(Math.round(5.5 - 22 * height), 0, 11);
        int dark = (int) (11 - (11 - night) * sky.share);
        if (inverted) {
            return FULL - Math.max(0, light - dark);
        }
        // Under a clear sky the collector reaches 15 at noon, 6 at the horizon and zero after twilight.
        double tilt = 1 - height;
        return (int) Math.round(Math.max(0, light - (dark - night)) * Math.clamp((15 - 9 * tilt * tilt) / 15, 0, 1));
    }

    static Sky sky(World world, int x, int y, int z) {
        var ref = WeatherPlugin.get() == null ? null : Blocks.sectionRef(world, x, y, z);
        var zones = ref == null ? null : ref.getStore().getComponent(ref, EnvironmentSection.getComponentType());
        if (zones == null) return Sky.CLEAR;
        int zone = zones.get(x & ChunkUtil.SIZE_MASK, y & ChunkUtil.SIZE_MASK, z & ChunkUtil.SIZE_MASK);
        var weather = world.getEntityStore().getStore().getResource(WeatherPlugin.get().getWeatherResourceType());
        return Sky.of(Weather.getAssetMap().getAsset(weather.getEffectiveWeatherIndex(zone)));
    }

    /**
     * Sky light by the game's own rule. It falls undimmed until a block that isn't clear, then loses one level a
     * block, and more through leaves. The game works its light out in the background, one section at a time, so
     * the same roof could read differently near a chunk corner or a moment later. This always gives one answer.
     *
     * @param known the last answer, which stands while a way to the sky may lead through unloaded terrain, or -1
     */
    static int light(World world, int x, int y, int z, int known) {
        var area = new Area(world, x, y, z);
        if (area.open(x, y, z)) return FULL;
        if (!area.near()) return 0;
        // Search outward from the sensor, nearest first. The first open cell is the brightest way in.
        var queue = new IntArrayList[REACH + 1];
        var seen = new boolean[SPAN * SPAN * SPAN];
        for (int i = 0; i <= REACH; i++) queue[i] = new IntArrayList();
        queue[0].add(index(REACH, REACH, REACH));
        for (int lost = 0; lost <= REACH; lost++) {
            for (int i = 0; i < queue[lost].size(); i++) {
                int at = queue[lost].getInt(i);
                if (seen[at]) continue;
                seen[at] = true;
                int dx = at / (SPAN * SPAN), dy = at / SPAN % SPAN, dz = at % SPAN;
                int cx = x + dx - REACH, cy = y + dy - REACH, cz = z + dz - REACH;
                if (area.open(cx, cy, cz)) return area.unloaded && known >= 0 ? known : FULL - lost;
                // Light on its way here pays to enter leaves, and pays again to leave them.
                int entry = lost == 0 || area.opacity(cx, cy, cz) != Opacity.Cutout ? 0 : 1;
                for (var d : Direction.ALL) {
                    var from = area.opacity(cx + d.dx, cy + d.dy, cz + d.dz);
                    int cost = lost + entry + (from == Opacity.Transparent ? 1 : 2);
                    if (from == Opacity.Solid || cost > REACH) continue;
                    int next = index(dx + d.dx, dy + d.dy, dz + d.dz);
                    if (!seen[next]) queue[cost].add(next);
                }
            }
        }
        return area.unloaded && known >= 0 ? known : 0;
    }

    private static int index(int dx, int dy, int dz) { return (dx * SPAN + dy) * SPAN + dz; }

    /** The terrain light could cross on its way. It meets at most two sections along each axis. */
    private static final class Area {
        final World world;
        final int x, y, z;
        final int cx, cy, cz;
        final BlockSection[] sections = new BlockSection[8];
        final HeightmapColumn[] columns = new HeightmapColumn[4];
        boolean unloaded;

        Area(World world, int x, int y, int z) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            cx = ChunkUtil.chunkCoordinate(x - REACH);
            cy = ChunkUtil.chunkCoordinate(y - REACH);
            cz = ChunkUtil.chunkCoordinate(z - REACH);
            var grid = world.getChunkStore();
            for (int i = 0; i < 8; i++) {
                int sx = cx + (i & 1), sz = cz + (i >> 1 & 1);
                sections[i] = Blocks.section(world, ChunkUtil.minBlock(sx), ChunkUtil.minBlock(cy + (i >> 2)), ChunkUtil.minBlock(sz));
                if (i < 4) columns[i] = grid.getChunkComponent(ChunkUtil.indexChunk(sx, sz), HeightmapColumn.getComponentType());
            }
        }

        /** Nothing but clear blocks here and all the way up. */
        boolean open(int bx, int by, int bz) {
            var column = columns[ChunkUtil.chunkCoordinate(bx) - cx | ChunkUtil.chunkCoordinate(bz) - cz << 1];
            return column != null && by >= column.getHeight(bx & ChunkUtil.SIZE_MASK, bz & ChunkUtil.SIZE_MASK)
                && opacity(bx, by, bz) == Opacity.Transparent;
        }

        /** Whether any column in reach is open low enough. A sensor deep underground needs no search. */
        boolean near() {
            for (int dx = -REACH; dx <= REACH; dx++) {
                int rest = REACH - Math.abs(dx);
                for (int dz = -rest; dz <= rest; dz++) {
                    int bx = x + dx, bz = z + dz;
                    var column = columns[ChunkUtil.chunkCoordinate(bx) - cx | ChunkUtil.chunkCoordinate(bz) - cz << 1];
                    if (column == null || column.getHeight(bx & ChunkUtil.SIZE_MASK, bz & ChunkUtil.SIZE_MASK)
                            <= y + rest - Math.abs(dz)) return true;
                }
            }
            return false;
        }

        Opacity opacity(int bx, int by, int bz) {
            if (by < ChunkUtil.MIN_Y || by >= ChunkUtil.HEIGHT) return Opacity.Solid;
            var section = sections[ChunkUtil.chunkCoordinate(bx) - cx | ChunkUtil.chunkCoordinate(bz) - cz << 1
                | ChunkUtil.chunkCoordinate(by) - cy << 2];
            if (section == null) {
                unloaded = true;
                return Opacity.Solid;
            }
            int id = section.get(bx, by, bz);
            var type = id == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(id);
            return type == null ? Opacity.Transparent : type.getOpacity();
        }
    }
}
