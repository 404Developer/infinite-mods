package com.hytaleinfinite.signals;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/**
 * Players and creatures caught by one stroke. They never hold it up, or the same circuit would run
 * differently with somebody standing in it.
 */
final class PistonCrowd {
    private static final double CONTACT = .01;
    private static final double GAP = .005;
    private static final Box CUBE = new Box(0, 0, 0, 1, 1, 1);

    private PistonCrowd() {}

    /** Call once the blocks have landed. The tip is the new head's cell, or no cell on a return. */
    static void push(World world, LongOpenHashSet filled, @Nullable Long tip, Direction travel) {
        var low = new Vector3d(Double.POSITIVE_INFINITY);
        var high = new Vector3d(Double.NEGATIVE_INFINITY);
        List<Box> solids = new ArrayList<>();
        for (long cell : filled) {
            low.min(new Vector3d(x(cell), y(cell), z(cell)));
            high.max(new Vector3d(x(cell) + 1, y(cell) + 1, z(cell) + 1));
            var boxes = tip != null && cell == tip ? new Box[] {CUBE} : Blocks.boxes(world, x(cell), y(cell), z(cell));
            for (var box : boxes) {
                solids.add(new Box(box).offset(x(cell), y(cell), z(cell)));
            }
        }
        // Take in the space behind, which the load has just swept through.
        low.min(new Vector3d(low).sub(travel.dx, travel.dy, travel.dz));
        high.max(new Vector3d(high).sub(travel.dx, travel.dy, travel.dz));
        var found = new LinkedHashSet<>(Creatures.touching(world, low, high));
        var store = world.getEntityStore().getStore();
        for (var player : world.getPlayerRefs()) {
            // The spatial index can be one update behind a player who has just been moved.
            var ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store && Creatures.isIn(store, ref, low, high)) {
                found.add(ref);
            }
        }
        for (var ref : found) {
            move(world, ref, solids, travel);
        }
    }

    private static void move(World world, Ref<EntityStore> ref, List<Box> solids, Direction travel) {
        var store = ref.getStore();
        var body = store.getComponent(ref, TransformComponent.getComponentType());
        var bounds = store.getComponent(ref, BoundingBox.getComponentType());
        if (body == null || bounds == null || !body.getPosition().isFinite()
                || store.getComponent(ref, DeathComponent.getComponentType()) != null
                || MountPlugin.getInstance() != null && store.getComponent(ref, MountedComponent.getComponentType()) != null) {
            return; // A rider goes with its mount.
        }
        var at = body.getPosition();
        var box = new Box(bounds.getBoundingBox()).offset(at.x, at.y, at.z);
        double out = 0;
        List<Box> struck = new ArrayList<>();
        for (var solid : solids) {
            var swept = new Box(solid);
            swept.min.sub(Math.max(0, travel.dx), Math.max(0, travel.dy), Math.max(0, travel.dz));
            swept.max.sub(Math.min(0, travel.dx), Math.min(0, travel.dy), Math.min(0, travel.dz));
            if (overlaps(box, swept)) {
                out = Math.max(out, distance(box, solid, travel));
                struck.add(solid);
            }
        }
        if (out <= CONTACT) {
            return;
        }
        Direction way = travel;
        out = Math.min(1, out);
        if (!free(world, box, travel, out)) {
            // Pinned against something. Come out at the nearest open side, or stay put.
            way = null;
            out = 1 + 2 * CONTACT;
            for (Direction side : PistonDrops.sides(travel)) {
                double far = 0;
                for (var solid : struck) {
                    far = Math.max(far, distance(box, solid, side));
                }
                if (far < out - CONTACT && free(world, box, side, far)) {
                    way = side;
                    out = far;
                }
            }
            if (way == null) {
                return;
            }
        }
        out += GAP;
        Creatures.put(world, ref, new Vector3d(at).add(way.dx * out, way.dy * out, way.dz * out));
    }

    private static boolean overlaps(Box a, Box b) {
        return a.max.x > b.min.x + CONTACT && a.min.x < b.max.x - CONTACT
            && a.max.y > b.min.y + CONTACT && a.min.y < b.max.y - CONTACT
            && a.max.z > b.min.z + CONTACT && a.min.z < b.max.z - CONTACT;
    }

    /** How far a body has to go one way before it is clear of a solid. */
    private static double distance(Box body, Box solid, Direction way) {
        int axis = way.axis();
        return way.sign() > 0 ? solid.max.get(axis) - body.min.get(axis) : body.max.get(axis) - solid.min.get(axis);
    }

    private static boolean free(World world, Box body, Direction way, double distance) {
        double far = distance + GAP;
        var box = new Box(body).offset(way.dx * far, way.dy * far, way.dz * far);
        for (int i = floor(box.min.x); i <= floor(box.max.x); i++) {
            for (int j = floor(box.min.y) - 1; j <= floor(box.max.y); j++) { // Fences stand taller than their cell.
                for (int k = floor(box.min.z); k <= floor(box.max.z); k++) {
                    if (Pistons.block(world, pack(i, j, k)) == null) {
                        return false;
                    }
                    for (var solid : Blocks.boxes(world, i, j, k)) {
                        if (overlaps(box, new Box(solid).offset(i, j, k))) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    private static int floor(double n) { return (int) Math.floor(n); }
}
