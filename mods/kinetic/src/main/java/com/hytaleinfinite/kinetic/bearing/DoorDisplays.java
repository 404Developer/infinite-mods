package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.instruments.BellTravel;
import com.hytaleinfinite.kinetic.mobile.MovingFire;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MovingContacts;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import com.hytaleinfinite.kinetic.glue.MovingHull;
import java.util.List;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** World-thread views of swinging doors. The bearing alone owns the mask and the real blocks. */
public final class DoorDisplays {
    private record View(BlockProp[] parts, MovingHull hull) {
        View(int size) {
            this(new BlockProp[size], new MovingHull());
            Arrays.setAll(parts, i -> new BlockProp());
        }

        void remove(World world) {
            for (var part : parts) part.remove(world);
            hull.remove(world);
        }
    }

    private static final Map<World, Long2ObjectOpenHashMap<View>> WORLDS =
        Collections.synchronizedMap(new WeakHashMap<>());

    private DoorDisplays() {}

    /** Signed quarter turns from source. Only a complete frame may cover the original blocks. */
    public static boolean show(World world, long pivot, long[] cells, String[] ids, int[] rotations, double turns) {
        return show(world, pivot, cells, ids, rotations, turns, Direction.UP, Map.of());
    }

    static boolean show(World world, long pivot, long[] cells, String[] ids, int[] rotations, double turns, Direction axis,
                        Map<Long, Long> platforms) {
        if (cells.length == 0 || cells.length > BearingLoad.MAX || ids.length != cells.length
                || rotations.length != cells.length || !Double.isFinite(turns) || Math.abs(turns) > 1) {
            clear(world, pivot);
            return false;
        }
        var doors = WORLDS.computeIfAbsent(world, ignored -> new Long2ObjectOpenHashMap<>());
        var view = doors.get(pivot);
        if (view == null || view.parts.length != cells.length) {
            if (view != null) view.remove(world);
            view = new View(cells.length);
            doors.put(pivot, view);
        }
        var parts = view.parts;
        String[] shown = ids;

        double radians = turns * Math.PI / 2;
        var rotation = new Quaterniond().rotationAxis(radians, axis.dx, axis.dy, axis.dz);
        var origin = new Vector3d(BlockPos.x(pivot) + .5, BlockPos.y(pivot) + .5, BlockPos.z(pivot) + .5);
        boolean complete = false;
        try {
            for (int i = 0; i < parts.length; i++) {
                long cell = cells[i];
                if (Blocks.origin(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell)) != cell) {
                    parts[i].remove(world);
                    continue;
                }
                long axle = platforms.isEmpty() ? cell : platforms.getOrDefault(cell, cell);
                var center = new Vector3d(BlockPos.x(axle) + .5, BlockPos.y(axle) + .5, BlockPos.z(axle) + .5);
                center.sub(origin).rotate(rotation).add(origin);
                if (axle != cell) center.add(BlockPos.x(cell) - BlockPos.x(axle), BlockPos.y(cell) - BlockPos.y(axle),
                    BlockPos.z(cell) - BlockPos.z(axle));
                RailRiders.carried(world, ids[i], cell, center, axle == cell ? radians * axis.dy : 0);
                MovingFire.show(world, ids[i], cell, center);
                if (Instruments.isBell(ids[i])) BellTravel.show(world, cell, center);
                if (LinearMotion.CONTACT.equals(ids[i])) MovingContacts.show(world, cell, center, axle == cell ? rotation : new Quaterniond());
                var current = Blocks.type(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell));
                String display = current != null && ids[i] != null && ids[i].equals(Blocks.withoutState(current).getId())
                    ? current.getId() : ids[i];
                if (display != null && !display.equals(ids[i])) {
                    if (shown == ids) shown = ids.clone();
                    shown[i] = display;
                }
                if (display == null || !parts[i].move(world, display, rotations[i], center, axle == cell ? radians : 0, axis)) {
                    return false;
                }
            }
            complete = view.hull.show(world, pivot, cells, shown, rotations, origin, rotation, platforms,
                    i -> parts[i].live(world));
            if (!complete) return false;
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
        var view = doors.remove(pivot);
        if (doors.isEmpty()) WORLDS.remove(world);
        if (view == null) return;
        if (world.getEntityStore().getStore().isProcessing()) {
            // Capture only the detached props. A new swing at the same pivot owns different ones.
            world.execute(() -> view.remove(world));
        } else {
            view.remove(world);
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
                entry.getValue().remove(world);
                it.remove();
            }
        }
        if (doors.isEmpty()) WORLDS.remove(world);
    }

    public static List<Ref<EntityStore>> contacts(World world, long pivot) {
        var doors = WORLDS.get(world);
        var view = doors == null ? null : doors.get(pivot);
        return view == null ? List.of() : view.hull.entities(world);
    }

    /** Live props in this door only. A parked door has none. */
    public static int count(World world, long pivot) {
        var doors = WORLDS.get(world);
        var view = doors == null ? null : doors.get(pivot);
        var parts = view == null ? null : view.parts;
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
        var view = doors == null ? null : doors.get(pivot);
        var parts = view == null ? null : view.parts;
        return parts == null || index < 0 || index >= parts.length ? null : parts[index].live(world);
    }
}
