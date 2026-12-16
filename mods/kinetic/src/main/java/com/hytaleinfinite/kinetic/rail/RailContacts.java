package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.joml.Vector3d;

/** One car, one clearance check. No standing permission survives the next movement tick. */
final class RailContacts {
    private static final double SOLE = 1.0 / 16;
    private static final double FLUSH = 1e-7;
    private final Map<Ref<EntityStore>, Person> supported = new HashMap<>();
    private final List<Person> crossing = new ArrayList<>();
    private final WagonPose current;
    private final List<Box> boxes;

    RailContacts(Train train, Train.Car car) {
        var wagon = car.wagon();
        current = WagonPose.at(car.pos(), wagon.in, wagon.out, wagon.phase);
        // Body parts reach two cells sideways and four upwards. A bare chassis
        // only needs the next rail joint and enough height to test its deck.
        double reach = wagon.body == null ? 2 : 5;
        int y = BlockPos.y(car.pos());
        var low = new Vector3d(current.x() - reach, y, current.z() - reach);
        var high = new Vector3d(current.x() + reach, y + (wagon.body == null ? 2 : 6), current.z() + reach);
        var near = RailSpace.touching(train.world(), low, high);
        boxes = near.isEmpty() ? List.of() : RailPlatforms.localBoxes(wagon);
        for (var ref : near) {
            if (RailSpace.allowed(train, null, ref)) continue;
            var person = Person.at(ref);
            if (person.standing(current, boxes) && !sharesSeat(train, wagon, near, person)) {
                supported.put(ref, person);
            } else if (!boxes.isEmpty() && person.bottom < y + boxes.getFirst().max.y
                    && person.top > y + boxes.getFirst().min.y) {
                crossing.add(person);
            }
        }
    }

    // An occupied cushion drops to a footrest. A second person inside the
    // passenger cannot use the empty seat's cushion as a walking surface.
    private static boolean sharesSeat(Train train, Wagon wagon, Set<Ref<EntityStore>> near, Person person) {
        if (!RailRiders.occupied(train.world(), wagon)) return false;
        for (var rider : near) {
            if (RailRiders.occupant(train.world(), wagon, rider) && person.overlaps(Person.at(rider))) return true;
        }
        return false;
    }

    boolean empty() { return supported.isEmpty() && crossing.isEmpty(); }
    Set<Ref<EntityStore>> walkers() { return supported.keySet(); }

    /** Carried blocks already have a swept-cell check. The low underframe
     * shares a cell with track, so test its actual footprint against feet. */
    boolean sweep(LongSet cells, WagonPose a, WagonPose b, boolean rotating) {
        double margin = rotating ? .0022 : -FLUSH;
        for (var person : crossing) {
            if (person.intersects(boxes.getFirst(), a, b, margin)) return false;
        }
        for (var person : supported.values()) {
            // A walker's centre may overhang the outermost block on a bend.
            if (!person.headroom(cells, current, a, b, rotating ? .004 : -FLUSH)) return false;
        }
        return true;
    }

    /** World-aligned entity bounds. The platform boxes are in the car's travel axes. */
    record Person(double x, double z, double halfX, double halfZ, double bottom, double top) {
        static Person at(Ref<EntityStore> ref) {
            var store = ref.getStore();
            var p = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
            var bounds = store.getComponent(ref, BoundingBox.getComponentType());
            if (bounds == null) return new Person(p.x, p.z, 0, 0, p.y, p.y);
            var box = bounds.getBoundingBox();
            return new Person(p.x + (box.min.x + box.max.x) / 2, p.z + (box.min.z + box.max.z) / 2,
                (box.max.x - box.min.x) / 2, (box.max.z - box.min.z) / 2, p.y + box.min.y, p.y + box.max.y);
        }

        boolean overlaps(Person other) {
            return bottom < other.top && top > other.bottom && Math.abs(x - other.x) < halfX + other.halfX
                && Math.abs(z - other.z) < halfZ + other.halfZ;
        }

        boolean standing(WagonPose pose, List<Box> shapes) {
            double base = pose.y() - .5;
            boolean supported = false;
            for (var shape : shapes) {
                if (top <= base + shape.min.y || bottom > base + shape.max.y + SOLE) continue;
                if (!intersects(shape, pose, pose, -FLUSH)) continue;
                // Feet may settle a little into the floor. A side or a taller
                // block through the chest must still stop the car.
                if (bottom < base + shape.max.y - SOLE) return false;
                supported = true;
            }
            return supported;
        }

        /** Separate on world X/Z and both axes of the starting pose. The bend
         * margin covers the curved journey between the two endpoint boxes. */
        boolean intersects(Box shape, WagonPose a, WagonPose b, double margin) {
            double cx = (shape.min.x + shape.max.x) / 2, cz = (shape.min.z + shape.max.z) / 2;
            double w = (shape.max.x - shape.min.x) / 2, d = (shape.max.z - shape.min.z) / 2;
            double ax = x - a.x() - a.dz() * cx - a.dx() * cz, az = z - a.z() + a.dx() * cx - a.dz() * cz;
            double bx = x - b.x() - b.dz() * cx - b.dx() * cz, bz = z - b.z() + b.dx() * cx - b.dz() * cz;
            double ac = Math.abs(a.dz()), as = Math.abs(a.dx());
            double bc = Math.abs(b.dz()), bs = Math.abs(b.dx());
            if (apart(ax, bx, halfX + margin, ac * w + as * d, bc * w + bs * d)
                || apart(az, bz, halfZ + margin, as * w + ac * d, bs * w + bc * d)) return false;
            double cos = Math.abs(a.dx() * b.dx() + a.dz() * b.dz());
            double sin = Math.abs(a.dx() * b.dz() - a.dz() * b.dx());
            return !apart(ax * a.dz() - az * a.dx(), bx * a.dz() - bz * a.dx(),
                    halfX * ac + halfZ * as + margin, w, w * cos + d * sin)
                && !apart(ax * a.dx() + az * a.dz(), bx * a.dx() + bz * a.dz(),
                    halfX * as + halfZ * ac + margin, d, d * cos + w * sin);
        }

        private static boolean apart(double a, double b, double radius, double first, double last) {
            return a > radius + first && b > radius + last || a < -radius - first && b < -radius - last;
        }

        /** Sweep the walker with the floor, keeping native collision in charge of movement.
         * Check the occupied height too, even for a passenger on an otherwise empty frame. */
        boolean headroom(LongSet cells, WagonPose start, WagonPose a, WagonPose b, double margin) {
            if (halfX > 2 || halfZ > 2 || top - bottom > 6) return false;
            double right = (x - start.x()) * start.dz() - (z - start.z()) * start.dx();
            double front = (x - start.x()) * start.dx() + (z - start.z()) * start.dz();
            double ax = a.x() + right * a.dz() + front * a.dx(), az = a.z() - right * a.dx() + front * a.dz();
            double bx = b.x() + right * b.dz() + front * b.dx(), bz = b.z() - right * b.dx() + front * b.dz();
            int x0 = (int) Math.floor(Math.min(ax, bx) - halfX - margin);
            int x1 = (int) Math.floor(Math.max(ax, bx) + halfX + margin);
            int z0 = (int) Math.floor(Math.min(az, bz) - halfZ - margin);
            int z1 = (int) Math.floor(Math.max(az, bz) + halfZ + margin);
            int y0 = (int) Math.floor(Math.max(start.y() + .5, bottom));
            int y1 = (int) Math.floor(top - FLUSH);
            for (int i = x0; i <= x1; i++) {
                for (int j = z0; j <= z1; j++) {
                    for (int h = y0; h <= y1; h++) {
                        long cell = BlockPos.pack(i, h, j);
                        if (BlockPos.x(cell) != i || BlockPos.y(cell) != h || BlockPos.z(cell) != j) return false;
                        cells.add(cell);
                    }
                }
            }
            return true;
        }
    }
}
