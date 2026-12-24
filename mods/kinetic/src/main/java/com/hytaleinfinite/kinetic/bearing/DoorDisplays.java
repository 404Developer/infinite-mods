package com.hytaleinfinite.kinetic.bearing;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.kinetic.instruments.BellTravel;
import com.hytaleinfinite.kinetic.mobile.MovingFire;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MovingContacts;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import com.hytaleinfinite.kinetic.glue.MovingHull;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import java.util.List;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** World-thread views of swinging doors. The bearing alone owns the mask and the real blocks. */
public final class DoorDisplays {
    private static final class View {
        final MovingHull hull = new MovingHull();
        final ParkedBlocks covers = new ParkedBlocks();
        BlockProp[] parts = new BlockProp[0];
        long[] cells = new long[0];
        boolean parked;
        long checkAt;

        // Selection order can change when a one-shot program picks up the same blocks again.
        // A display belongs to the block in its last committed cell, independent of that order.
        void select(World world, long[] selected) {
            if (Arrays.equals(cells, selected)) return;
            var old = new Long2ObjectOpenHashMap<BlockProp>(cells.length);
            for (int i = 0; i < cells.length; i++) old.put(cells[i], parts[i]);
            cells = selected.clone();
            parts = new BlockProp[cells.length];
            for (int i = 0; i < cells.length; i++) {
                var prior = old.remove(cells[i]);
                parts[i] = prior == null ? new BlockProp() : prior;
            }
            for (var spare : old.values()) spare.remove(world);
        }

        void rest(World world, LongOpenHashSet claimed) {
            if (!parked) hull.remove(world);
            for (int i = 0; i < cells.length; i++) {
                long cell = cells[i];
                var part = parts[i];
                // Adjacent spindles can reach the same block. Only one may display it.
                if (claimed.contains(cell) || GantryDisplays.mounted(world, cell) || !covers.park(world, cell, part)) {
                    part.remove(world);
                } else {
                    claimed.add(cell);
                }
            }
            covers.finish(world);
            parked = true;
        }

        void remove(World world) {
            covers.remove(world);
            for (var part : parts) part.remove(world);
            hull.remove(world);
        }
    }

    private static final WorldCache<Long2ObjectOpenHashMap<View>> WORLDS = new WorldCache<>();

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
        var view = doors.computeIfAbsent(pivot, ignored -> new View());
        if (view.parked) {
            view.covers.remove(world);
            view.parked = false;
        }
        view.select(world, cells);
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

    static void landed(World world, long pivot, long[] from, long[] to) {
        var doors = WORLDS.get(world);
        var view = doors == null ? null : doors.get(pivot);
        if (view != null && Arrays.equals(view.cells, from)) view.cells = to.clone();
    }

    private static boolean radial(World world, long hub) {
        var type = Blocks.type(world, BlockPos.x(hub), BlockPos.y(hub), BlockPos.z(hub));
        return type != null && Bearings.CHASSIS.equals(Blocks.withoutState(type).getId()) && ParkedBlocks.nearby(world, hub);
    }

    /** Releasing the bearing by hand can interrupt an arc between two whole-cell poses. */
    @SuppressWarnings("deprecation") // The hull must come out outside the entity processing pass.
    static void stop(World world, long pivot) {
        var doors = WORLDS.get(world);
        var view = doors == null ? null : doors.get(pivot);
        if (view == null || view.parked) return;
        if (!radial(world, BlockPos.offset(pivot, BearingLoad.face(world, pivot)))) {
            clear(world, pivot);
        } else if (world.getEntityStore().getStore().isProcessing()) {
            world.execute(() -> {
                if (doors.get(pivot) == view && !view.parked) view.rest(world, new LongOpenHashSet());
            });
        } else {
            view.rest(world, new LongOpenHashSet());
        }
    }

    /** A radial assembly can wait for the next pulse without losing its models. The moving
     * hull and sweep reservation still end immediately. No passenger or tool runs at rest. */
    static void keep(World world, long[] activePivots, long[] bearings) {
        var doors = WORLDS.get(world);
        var active = new LongOpenHashSet(activePivots);
        var claimed = new LongOpenHashSet();
        if (doors != null) for (long pivot : activePivots) {
            var view = doors.get(pivot);
            if (view != null) for (long cell : view.cells) claimed.add(cell);
        }
        if (!world.getPlayerRefs().isEmpty()) for (long pivot : bearings) {
            if (active.contains(pivot)) continue;
            var bearing = Bearing.at(world, BlockPos.x(pivot), BlockPos.y(pivot), BlockPos.z(pivot));
            if (bearing == null || bearing.kind() != Bearing.Kind.MECHANICAL) continue;
            var axis = BearingLoad.face(world, pivot);
            long hub = BlockPos.offset(pivot, axis);
            if (!radial(world, hub)) continue;
            if (doors == null) doors = WORLDS.computeIfAbsent(world, ignored -> new Long2ObjectOpenHashMap<>());
            var view = doors.computeIfAbsent(pivot, ignored -> new View());
            if (!view.parked || world.getTick() >= view.checkAt) {
                var cells = bearing.restingCells(world, pivot, axis);
                // Even a blocked selection can keep the hub in place.
                view.select(world, cells == null ? new long[]{hub} : cells);
                view.checkAt = world.getTick() + Math.max(1, world.getTps() / 3);
            }
            view.rest(world, claimed);
            active.add(pivot);
        }
        if (doors == null) return;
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

    /** Moving props only. At a landing the real blocks handle all interactions. */
    public static int count(World world, long pivot) {
        var doors = WORLDS.get(world);
        var view = doors == null ? null : doors.get(pivot);
        var parts = view == null || view.parked ? null : view.parts;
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
        var parts = view == null || view.parked ? null : view.parts;
        return parts == null || index < 0 || index >= parts.length ? null : parts[index].live(world);
    }
}
