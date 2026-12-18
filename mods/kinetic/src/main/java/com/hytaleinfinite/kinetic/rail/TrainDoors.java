package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.gadgets.Gadgets;
import com.hytaleinfinite.kinetic.gadgets.WorkshopDoor;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Door animation and the corresponding collision aperture are transient. Reload always begins closed. */
final class TrainDoors {
    private final Long2ObjectOpenHashMap<Panel> panels = new Long2ObjectOpenHashMap<>();
    private final WagonBody body;

    private TrainDoors(WagonBody body) {
        this.body = body;
        for (var part : body.doors) panels.put(part.local(), new Panel());
    }

    static boolean panel(String id) { return Gadgets.DOOR.equals(id); }

    private static final class Panel {
        String state = "";
        long until;
        boolean passable() { return "Open".equals(state) || "Closing".equals(state); }

        void move(World world, long cell, boolean requested) {
            long now = world.getTick();
            int duration = Math.max(1, (world.getTps() * 2 + 4) / 5);
            if (!requested && !state.isEmpty() && (BlockMotion.occupied(world, cell)
                    || BlockMotion.occupied(world, offset(cell, Direction.UP)))) requested = true;
            if (requested) {
                if ("Closing".equals(state)) state = "Open";
                if (state.isEmpty()) {
                    state = "Opening";
                    until = now + duration;
                    WorkshopDoor.slide(world, cell, true);
                }
                if (now >= until) state = "Open";
            } else if (!state.isEmpty()) {
                if (!"Closing".equals(state)) {
                    state = "Closing";
                    until = now + duration + 3;
                    WorkshopDoor.slide(world, cell, false);
                }
                if (now >= until) state = "";
            }
        }
    }

    int openCount() {
        int count = 0;
        for (var p : panels.values()) if (p.passable()) count++;
        return count;
    }

    static boolean open(Wagon wagon, WagonBody.Part part) {
        if (wagon.doors == null || wagon.doors.body != wagon.body) return false;
        var panel = wagon.doors.panels.get(part.local());
        return panel != null && panel.passable();
    }

    static String model(Wagon wagon, WagonBody.Part part) {
        if (wagon.doors == null || wagon.doors.body != wagon.body) return part.id();
        var p = wagon.doors.panels.get(part.local());
        if (p == null || p.state.isEmpty()) return part.id();
        var state = BlockType.getAssetMap().getAsset(part.id()).getBlockForState(p.state);
        return state == null ? part.id() : state.getId();
    }

    static void stopped(Train train) {
        var stop = train.head();
        if (stop.rail().kind() != Rail.STOP || stop.wagon().phase != 0) return;
        Direction right = TrackPath.at(train.world(), stop.pos()).right();
        if (right == null || right.dy != 0) return;
        for (var car : train.cars()) {
            var wagon = car.wagon();
            if (wagon.body == null || wagon.body.standing != 0 || wagon.body.doors.isEmpty()) continue;
            if (wagon.doors == null || wagon.doors.body != wagon.body) wagon.doors = new TrainDoors(wagon.body);
            wagon.doors.update(train.world(), car, right, stop.rail().doorSide());
        }
    }

    static boolean ready(Train train) {
        boolean closed = true;
        for (var car : train.cars()) {
            var wagon = car.wagon();
            if (wagon.doors == null) continue;
            if (wagon.body == null || wagon.body.doors.isEmpty()
                || wagon.doors.update(train.world(), car, Direction.NORTH, 3)) wagon.doors = null;
            else closed = false;
        }
        return closed;
    }

    private boolean update(World world, Train.Car car, Direction right, int side) {
        var pose = WagonPose.loadedBody(world, car.pos(), car.wagon());
        if (pose == null) return false;
        boolean closed = true;
        for (var part : body.doors) {
            var at = pose.center(part.dx(), part.dy(), part.dz(), body.forward());
            long cell = pack((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z));
            double across = (at.x - pose.x()) * right.dx + (at.z - pose.z()) * right.dz;
            boolean request = side == 0 || side == 1 && across < -.25 || side == 2 && across > .25;
            var panel = panels.get(part.local());
            panel.move(world, cell, request);
            if (!panel.state.isEmpty()) closed = false;
            if (request) {
                if (across <= .25) WorkshopDoor.platform(world, offset(cell, right.opposite()));
                if (across >= -.25) WorkshopDoor.platform(world, offset(cell, right));
            }
        }
        return closed;
    }
}
