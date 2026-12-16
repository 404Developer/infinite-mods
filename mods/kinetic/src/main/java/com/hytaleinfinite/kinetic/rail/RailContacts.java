package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.WagonClearance.Frame;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One car, one clearance check. No standing permission survives the next movement tick. */
final class RailContacts {
    private static final double SOLE = 1.0 / 16;
    private static final double FLUSH = 1e-7;

    private RailContacts() {}

    /** One spatial query over the actual swept bounds, including overhanging walkers
     * and the chassis. A long coach can extend well past either of its wheel sets. */
    static boolean clear(Train train, Train.Car car, List<Frame> frames, LongSet cells) {
        var first = frames.getFirst();
        var low = new Vector3d(Double.POSITIVE_INFINITY);
        var high = new Vector3d(Double.NEGATIVE_INFINITY);
        for (var frame : frames) {
            var p = frame.chassis();
            include(low, high, p.x() - 2, p.y() - 2, p.z() - 2);
            include(low, high, p.x() + 2, p.y() + 2, p.z() + 2);
        }
        for (long cell : cells) include(low, high, x(cell) + .5, y(cell) + .5, z(cell) + .5);
        var near = RailSpace.touching(train.world(), low.sub(2, 1, 2), high.add(2, 4, 2));
        if (near.isEmpty()) return true;
        var wagon = car.wagon();
        var boxes = RailPlatforms.localBoxes(wagon, car.rail().gauge());
        if (boxes.isEmpty()) return false;
        var outside = new ArrayList<Person>();
        for (var ref : near) {
            if (RailSpace.allowed(train, null, ref)) continue;
            var person = Person.at(ref);
            var support = person.support(first, boxes);
            if (support == Support.NONE || sharesSeat(train, wagon, near, person)) {
                outside.add(person);
                continue;
            }
            // Only the floor beneath this person carries them. The paired truck
            // and the body can differ in both angle and elevation on the same tick.
            boolean deck = support == Support.BODY;
            var origin = deck ? first.body() : first.chassis();
            var a = origin;
            for (int j = 1; j < frames.size(); j++) {
                var b = deck ? frames.get(j).body() : frames.get(j).chassis();
                double turn = WagonClearance.bend(a, b);
                double margin = turn == 0 ? -FLUSH : turn * (2 + Math.hypot(person.x - origin.x(), person.z - origin.z()));
                if (!person.headroom(cells, origin, a, b, margin)) return false;
                a = b;
            }
        }
        // Reserve every walker's headroom before testing bystanders, independent of query order.
        for (var person : outside) {
            if (person.in(cells)) return false;
            for (int j = 1; j < frames.size(); j++) {
                var a = frames.get(j - 1).chassis();
                var b = frames.get(j).chassis();
                double turn = WagonClearance.bend(a, b);
                if (person.intersects(boxes.getFirst(), a, b, turn == 0 ? -FLUSH : 3 * turn)) return false;
            }
        }
        return true;
    }

    private static void include(Vector3d low, Vector3d high, double x, double y, double z) {
        low.x = Math.min(low.x, x);
        low.y = Math.min(low.y, y);
        low.z = Math.min(low.z, z);
        high.x = Math.max(high.x, x);
        high.y = Math.max(high.y, y);
        high.z = Math.max(high.z, z);
    }

    private static boolean sharesSeat(Train train, Wagon wagon, Set<Ref<EntityStore>> near, Person person) {
        if (!RailRiders.occupied(train.world(), wagon)) return false;
        for (var rider : near) {
            if (RailRiders.occupant(train.world(), wagon, rider) && person.overlaps(Person.at(rider))) return true;
        }
        return false;
    }

    /** An incoming load can also meet the underframe of a parked, otherwise empty wagon. */
    static boolean chassisIntersects(WagonPose pose, Wagon wagon, boolean wide, LongSet cells) {
        return chassisIntersects(pose, wagon, wide ? Rail.WIDE : Rail.COMPACT, cells);
    }

    static boolean chassisIntersects(WagonPose pose, Wagon wagon, int gauge, LongSet cells) {
        if (wagon.spacer) return false;
        var shape = RailPlatformShape.chassis(wagon, gauge);
        var hull = Hull.of(shape, pose);
        double rx = Math.abs(pose.dz()) * hull.w + Math.abs(pose.dx()) * hull.d;
        double rz = Math.abs(pose.dx()) * hull.w + Math.abs(pose.dz()) * hull.d;
        for (int x = (int) Math.floor(hull.x - rx + FLUSH); x < hull.x + rx - FLUSH; x++) {
            for (int z = (int) Math.floor(hull.z - rz + FLUSH); z < hull.z + rz - FLUSH; z++) {
                for (int y = (int) Math.floor(hull.bottom + FLUSH); y < hull.top - FLUSH; y++) {
                    if (cells.contains(pack(x, y, z))
                        && new Person(x + .5, z + .5, .5, .5, y, y + 1).intersects(shape, pose, pose, -FLUSH)) return true;
                }
            }
        }
        return false;
    }

    /** Standard and wide wheel sets extend into the two lanes beside the track. Test the
     * running height of each column, not the supporting terrain under a ramp. */
    static boolean gauge(LongSet cells, Box shape, WagonPose a, WagonPose b) {
        var from = Hull.of(shape, a);
        var to = Hull.of(shape, b);
        double turn = WagonClearance.bend(a, b);
        double margin = turn == 0 ? -FLUSH : 3 * turn;
        double reach = Math.max(Math.hypot(from.w, from.d), Math.hypot(to.w, to.d)) + margin;
        for (int x = (int) Math.floor(Math.min(from.x, to.x) - reach); x < Math.max(from.x, to.x) + reach; x++) {
            for (int z = (int) Math.floor(Math.min(from.z, to.z) - reach); z < Math.max(from.z, to.z) + reach; z++) {
                var column = new Person(x + .5, z + .5, .5, .5, 0, 0);
                if (!column.horizontal(from, to, a, b, margin)) continue;
                int first = column.level(a, from), last = column.level(b, to);
                long here = pack(x, first, z), there = pack(x, last, z);
                if (x(here) != x || z(here) != z || y(here) != first || y(there) != last) return false;
                cells.add(here);
                cells.add(there);
                // Loaded freight rises above the running cell. Never reserve the floor below
                // a grade, but keep the crate's headroom clear across the whole swept column.
                if (shape.max.y > 1) {
                    double top = Math.max(from.top, to.top) + (a.pitch() == b.pitch() ? -FLUSH : margin);
                    for (int y = Math.max(first, last) + 1; y < top; y++) {
                        long above = pack(x, y, z);
                        if (y(above) != y) return false;
                        cells.add(above);
                    }
                }
            }
        }
        return true;
    }

    /** Horizontal projection of a tilted travel-space box, and its vertical interval. */
    private record Hull(double x, double z, double w, double d, double bottom, double top) {
        static Hull of(Box shape, WagonPose pose) {
            double side = (shape.min.x + shape.max.x) / 2, along = (shape.min.z + shape.max.z) / 2;
            double h = (shape.min.y + shape.max.y - 1) / 2;
            var center = pose.center(side, h, along, Direction.SOUTH);
            double c = Math.cos(pose.pitch()), s = Math.abs(Math.sin(pose.pitch()));
            double length = (shape.max.z - shape.min.z) / 2, height = (shape.max.y - shape.min.y) / 2;
            double ry = s * length + c * height;
            return new Hull(center.x, center.z, (shape.max.x - shape.min.x) / 2, c * length + s * height,
                center.y - ry, center.y + ry);
        }
    }

    enum Support { NONE, CHASSIS, BODY }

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

        private int level(WagonPose pose, Hull hull) {
            double along = (x - pose.x()) * pose.dx() + (z - pose.z()) * pose.dz();
            return (int) Math.floor(Math.clamp(pose.y() + along * Math.tan(pose.pitch()),
                hull.bottom + FLUSH, hull.top - FLUSH));
        }

        boolean in(LongSet cells) {
            if (cells.isEmpty()) return false;
            if (halfX > 2 || halfZ > 2 || top - bottom > 6) {
                for (long pos : cells) {
                    if (Math.abs(x - (BlockPos.x(pos) + .5)) < halfX + .5 && Math.abs(z - (BlockPos.z(pos) + .5)) < halfZ + .5
                        && bottom < y(pos) + 1 && top > y(pos)) return true;
                }
                return false;
            }
            for (int i = (int) Math.floor(x - halfX); i < x + halfX; i++) {
                for (int j = (int) Math.floor(z - halfZ); j < z + halfZ; j++) {
                    for (int h = (int) Math.floor(bottom); h < top; h++) {
                        if (cells.contains(pack(i, h, j))) return true;
                    }
                }
            }
            return false;
        }

        Support support(Frame current, List<Box> shapes) {
            Support result = Support.NONE;
            for (int i = 0; i < shapes.size(); i++) {
                var shape = shapes.get(i);
                var pose = i == 0 ? current.chassis() : current.body();
                var hull = Hull.of(shape, pose);
                if (top <= hull.bottom || bottom > hull.top + SOLE || !horizontal(hull, hull, pose, pose, -FLUSH)) continue;
                double c = Math.cos(pose.pitch()), s = Math.sin(pose.pitch());
                if (c < FLUSH) return Support.NONE;
                double at = (x - pose.x()) * pose.dx() + (z - pose.z()) * pose.dz();
                double reach = halfX * Math.abs(pose.dx()) + halfZ * Math.abs(pose.dz());
                // A long inclined ceiling may extend below the walker's feet at
                // the far end while still leaving ample room above this point.
                double lower = shape.min.y - .5;
                double near = Math.clamp(at - Math.copySign(reach, s),
                    shape.min.z * c - lower * s, shape.max.z * c - lower * s);
                if (top <= pose.y() + (lower + s * near) / c + FLUSH) continue;
                // Intersect the sole with the tilted top plane. A wide floor
                // must support the low end as well as its highest corner.
                double h = shape.max.y - .5;
                double lo = shape.min.z * c - h * s, hi = shape.max.z * c - h * s;
                boolean over = at + reach > lo && at - reach < hi;
                double under = pose.y() + (h + s * Math.clamp(at, lo, hi)) / c;
                double upper = pose.y() + (h + s * Math.clamp(at + Math.copySign(reach, s), lo, hi)) / c;
                if (bottom > upper + SOLE) continue;
                if (!over || bottom < under - SOLE) return Support.NONE;
                result = i == 0 ? Support.CHASSIS : Support.BODY;
            }
            return result;
        }

        boolean intersects(Box shape, WagonPose a, WagonPose b, double margin) {
            var first = Hull.of(shape, a);
            var last = a == b ? first : Hull.of(shape, b);
            return top > Math.min(first.bottom, last.bottom) + FLUSH
                && bottom < Math.max(first.top, last.top) - FLUSH && horizontal(first, last, a, b, margin);
        }

        /** Separate on world X/Z and both axes of the starting pose. */
        private boolean horizontal(Hull start, Hull end, WagonPose a, WagonPose b, double margin) {
            double ax = x - start.x, az = z - start.z, bx = x - end.x, bz = z - end.z;
            double ac = Math.abs(a.dz()), as = Math.abs(a.dx());
            double bc = Math.abs(b.dz()), bs = Math.abs(b.dx());
            if (apart(ax, bx, halfX + margin, ac * start.w + as * start.d, bc * end.w + bs * end.d)
                || apart(az, bz, halfZ + margin, as * start.w + ac * start.d, bs * end.w + bc * end.d)) return false;
            double cos = Math.abs(a.dx() * b.dx() + a.dz() * b.dz());
            double sin = Math.abs(a.dx() * b.dz() - a.dz() * b.dx());
            return !apart(ax * a.dz() - az * a.dx(), bx * a.dz() - bz * a.dx(),
                    halfX * ac + halfZ * as + margin, start.w, end.w * cos + end.d * sin)
                && !apart(ax * a.dx() + az * a.dz(), bx * a.dx() + bz * a.dz(),
                    halfX * as + halfZ * ac + margin, start.d, end.d * cos + end.w * sin);
        }

        private static boolean apart(double a, double b, double radius, double first, double last) {
            return a > radius + first && b > radius + last || a < -radius - first && b < -radius - last;
        }

        /** Follow the same point of the moving floor, with the walker upright. */
        boolean headroom(LongSet cells, WagonPose start, WagonPose a, WagonPose b, double margin) {
            if (halfX > 2 || halfZ > 2 || top - bottom > 6) return false;
            double right = (x - start.x()) * start.dz() - (z - start.z()) * start.dx();
            double along = (x - start.x()) * start.dx() + (z - start.z()) * start.dz();
            double up = bottom - start.y(), c = Math.cos(start.pitch()), s = Math.sin(start.pitch());
            double h = up * c - along * s, front = along * c + up * s;
            var from = a.center(right, h, front, Direction.SOUTH);
            var to = b.center(right, h, front, Direction.SOUTH);
            double vertical = a.pitch() == b.pitch() ? -FLUSH : margin;
            double feet = Math.min(from.y, to.y);
            if (a.pitch() == 0 && b.pitch() == 0) feet = Math.max(a.y() + .5, feet);
            return WagonClearance.volume(cells, Math.min(from.x, to.x) - halfX - margin, feet - vertical,
                Math.min(from.z, to.z) - halfZ - margin, Math.max(from.x, to.x) + halfX + margin,
                Math.max(from.y, to.y) + top - bottom + vertical, Math.max(from.z, to.z) + halfZ + margin);
        }
    }
}
