package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** One builder's temporary work area. Recheck every rail up to the station before gauging a casing. */
final class StationAssembly {
    private static final int PREVIEW_RADIUS = 48;
    private final long pos;
    private final Rail station;
    private final Direction front;
    private long until;
    private final Map<Long, Train.Car> placed = new HashMap<>();
    private long next;

    StationAssembly(World world, long pos, Rail station) {
        this.pos = pos;
        this.station = station;
        front = TrackPath.at(world, pos).front();
        until = world.getTick() + 90L * world.getTps();
    }

    private boolean here(World world, PlayerRef player) {
        var ref = player.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()
            || world.getTick() >= until || at(world, pos) != station || station.kind() != Rail.STOP
            || front == null || front.dy != 0 || TrackPath.at(world, pos).front() != front) return false;
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (body == null) return false;
        var p = body.getPosition();
        // Walk the marked line without having to stay within sight of the station.
        int reach = Train.lengthLimit() - 1;
        double dx = Math.max(0, Math.abs(p.x - x(pos) - .5) - reach * Math.abs(front.dx));
        double dz = Math.max(0, Math.abs(p.z - z(pos) - .5) - reach * Math.abs(front.dz));
        double dy = p.y - y(pos) - .5;
        return dx * dx + dy * dy + dz * dz <= PREVIEW_RADIUS * PREVIEW_RADIUS;
    }

    private List<Long> rails(World world) {
        var marked = new ArrayList<Long>();
        marked.add(pos);
        for (var side : List.of(front, front.opposite())) {
            long cell = pos;
            for (int i = 1; i < Train.lengthLimit(); i++) {
                cell = offset(cell, side);
                Rail rail = at(world, cell);
                if (rail == null || rail.kind() != Rail.STRAIGHT || rail.flex() != null || rail.gauge() != station.gauge()
                        || !TrackPath.at(world, cell).touches(rail, side)) break;
                marked.add(cell);
            }
        }
        return marked;
    }

    boolean includes(World world, PlayerRef player, long target) {
        return here(world, player) && rails(world).contains(target);
    }

    void remember(World world, PlayerRef player, long cell, Rail rail) {
        if (includes(world, player, cell) && rail.car != null) {
            placed.put(cell, new Train.Car(cell, rail, rail.car));
            until = world.getTick() + 90L * world.getTps();
        }
    }

    /** Only this builder's freshly gauged casings. A moved, replaced or already joined bogie is a new selection. */
    List<Train.Car> project(World world, PlayerRef player, long stop) {
        if (stop != pos || !here(world, player) || !placed.containsKey(pos)) return List.of();
        var cars = new ArrayList<Train.Car>();
        for (long cell : rails(world)) {
            var car = placed.get(cell);
            if (car == null) continue;
            var w = car.wagon();
            if (car.rail() != at(world, cell) || car.rail().car != w || w.length != 1 || w.buddy != 0
                    || w.body != null || w.fitting != null || w.schedule != null || w.derailed
                    || w.phase != 0 || !w.parked || w.manual) {
                placed.remove(cell);
                if (cell == pos) return List.of();
            } else cars.add(car);
        }
        return cars;
    }

    boolean tick(World world, PlayerRef player) {
        if (world.getTick() < next) return true;
        if (!here(world, player)) return false;
        next = world.getTick() + Math.max(1, world.getTps());
        var ref = player.getReference();
        var viewers = List.of(ref);
        var eye = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
        for (long cell : rails(world)) {
            if (eye.distanceSquared(x(cell) + .5, y(cell) + .5, z(cell) + .5) > PREVIEW_RADIUS * PREVIEW_RADIUS) continue;
            var rail = at(world, cell);
            boolean busy = rail.occupied() || TrackPath.reserved(world, cell, cell) || RailSections.claimed(world, cell, null);
            ParticleUtil.spawnParticleEffect(busy ? "Infinite_Outline_In_The_Way" : "Kinetic_Blueprint_Outline",
                new Vector3d(x(cell) + .5, y(cell) + .5, z(cell) + .5), viewers, ref.getStore());
        }
        return true;
    }
}
