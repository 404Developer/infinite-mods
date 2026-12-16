package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** World-thread views of swinging doors. The bearing alone owns the mask and the real blocks. */
public final class DoorDisplays {
    private static final Map<World, Long2ObjectOpenHashMap<BlockProp[]>> WORLDS =
        Collections.synchronizedMap(new WeakHashMap<>());

    private DoorDisplays() {}

    /** One rigid transform for the whole leaf, measured from the last committed pose every tick. */
    static final class Swing {
        private final int x, z;
        private final double sin, cos;
        final double yaw;

        Swing(long pivot, double turns) {
            x = BlockPos.x(pivot);
            z = BlockPos.z(pivot);
            yaw = turns * (Math.PI / 2);
            sin = Math.sin(yaw);
            cos = Math.abs(turns) == 1 ? 0 : Math.cos(yaw);
        }

        Vector3d center(long cell) {
            int dx = BlockPos.x(cell) - x;
            int dz = BlockPos.z(cell) - z;
            return new Vector3d(x + .5 + dx * cos + dz * sin, BlockPos.y(cell) + .5, z + .5 + dz * cos - dx * sin);
        }
    }

    /** Signed quarter turns from source. Only a complete frame may cover the original blocks. */
    public static boolean show(World world, long pivot, long[] cells, String[] ids, int[] rotations, double turns) {
        if (cells.length == 0 || cells.length > BearingLoad.MAX || ids.length != cells.length
                || rotations.length != cells.length || !Double.isFinite(turns) || Math.abs(turns) > 1) {
            clear(world, pivot);
            return false;
        }
        var doors = WORLDS.computeIfAbsent(world, ignored -> new Long2ObjectOpenHashMap<>());
        var parts = doors.get(pivot);
        if (parts == null || parts.length != cells.length) {
            if (parts != null) remove(world, parts);
            parts = new BlockProp[cells.length];
            Arrays.setAll(parts, i -> new BlockProp());
            doors.put(pivot, parts);
        }

        var swing = new Swing(pivot, turns);
        boolean complete = false;
        try {
            for (int i = 0; i < parts.length; i++) {
                if (ids[i] == null || !parts[i].move(world, ids[i], rotations[i], swing.center(cells[i]), swing.yaw)) {
                    return false;
                }
            }
            complete = true;
            return true;
        } finally {
            if (!complete) clear(world, pivot);
        }
    }

    /** A wrench or release interaction can interrupt a swing during entity processing. */
    @SuppressWarnings("deprecation") // Store.isProcessing guards structural edits during an interaction.
    public static void clear(World world, long pivot) {
        var doors = WORLDS.get(world);
        if (doors == null) return;
        var parts = doors.remove(pivot);
        if (doors.isEmpty()) WORLDS.remove(world);
        if (parts == null) return;
        if (world.getEntityStore().getStore().isProcessing()) {
            // Capture only the detached props. A new swing at the same pivot owns different ones.
            world.execute(() -> remove(world, parts));
        } else {
            remove(world, parts);
        }
    }

    /** At the end of the bearing tick, retire any views whose controller disappeared or unloaded. */
    public static void keep(World world, long[] activePivots) {
        var doors = WORLDS.get(world);
        if (doors == null) return;
        var active = new LongOpenHashSet(activePivots);
        var it = doors.long2ObjectEntrySet().fastIterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (!active.contains(entry.getLongKey())) {
                remove(world, entry.getValue());
                it.remove();
            }
        }
        if (doors.isEmpty()) WORLDS.remove(world);
    }

    private static void remove(World world, BlockProp[] parts) {
        for (var part : parts) part.remove(world);
    }

    /** Live props in this door only. A parked door has none. */
    public static int count(World world, long pivot) {
        var doors = WORLDS.get(world);
        var parts = doors == null ? null : doors.get(pivot);
        if (parts == null) return 0;
        int count = 0;
        for (var part : parts) {
            if (part.live(world) != null) count++;
        }
        return count;
    }

    /** The display for this index in the bearing's source array, even for a tile on the hinge. */
    @Nullable
    public static Ref<EntityStore> at(World world, long pivot, int index) {
        var doors = WORLDS.get(world);
        var parts = doors == null ? null : doors.get(pivot);
        return parts == null || index < 0 || index >= parts.length ? null : parts[index].live(world);
    }
}
