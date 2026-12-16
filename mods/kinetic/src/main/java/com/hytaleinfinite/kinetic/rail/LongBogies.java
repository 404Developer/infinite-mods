package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.Direction;
import org.joml.Vector3d;

/** Full-length trucks carry isolated frames and coaches built with clearance between pivots. */
final class LongBogies {
    static final double RADIUS = 13.0 / 32;
    private static final double AXLE_Y = RADIUS + 4.0 / 32 - .5;

    private record Gear(ItemStack frame, ItemStack wheel) {
        Gear(String gauge) {
            this(new ItemStack("Kinetic_" + gauge + "_Long_Bogie_Frame", 1),
                new ItemStack("Kinetic_" + gauge + "_Long_Bogie_Wheel", 1));
        }
    }

    private static final Gear STANDARD = new Gear("Standard");
    private static final Gear WIDE = new Gear("Wide");

    private LongBogies() {}

    static boolean fits(World world, long pos, Rail rail, Wagon wagon) {
        if (!rail.broad() || wagon.frame == null || !CartWorks.BOGIE.equals(wagon.frame.getItemId())) return false;
        var pivot = new Train.Car(pos, rail, wagon);
        return clear(world, pivot, -1) && clear(world, pivot, 1);
    }

    // A train reserves its empty cells. Never let two coupled trucks claim the same axle.
    private static boolean clear(World world, Train.Car pivot, int side) {
        var car = pivot;
        for (int i = 0; i < 2; i++) {
            int index = car.wagon().index + side;
            if (index < 0 || index >= car.wagon().length) {
                // Independent bogies can still be half a rail closer than their cell centres.
                // At three cells a new long chassis would snag the one we just left, or block
                // the approach to it. Keep one extra cell clear outside the formation only.
                var next = side < 0 ? car.wagon().out : car.wagon().in;
                return freeTrack(world, car.pos(), next, car.wagon().line, 3 - i);
            }
            car = TrainLinks.adjacent(world, car, side);
            if (car == null) return pivot.wagon().extended;
            if (!car.wagon().spacer) return false;
        }
        return true;
    }

    private static boolean freeTrack(World world, long pos, Direction exit, int line, int count) {
        for (int i = 0; i < count; i++) {
            long next = RailGrade.step(world, pos, exit);
            Rail rail = Railways.at(world, next);
            if (rail == null || !RailGrade.joins(world, pos, exit, next)) break;
            if (rail.car != null && !rail.car.spacer) return false;
            if (i + 1 == count) break;
            exit = TrackPath.route(world, next, rail, exit.opposite(), line);
            if (exit == null) break;
            pos = next;
        }
        return true;
    }

    /** Sample a neighbouring rail at the same phase. The two samples define a rigid chord
     * through a bend. The chair and the coach continue to follow their own mounting pin. */
    private static Vector3d axle(World world, long pos, Wagon wagon, WagonPose center, boolean front) {
        boolean ahead = front != wagon.reversed;
        Direction next = ahead ? wagon.out : wagon.in;
        long cell = RailGrade.step(world, pos, next);
        Rail rail = Railways.at(world, cell);
        if (rail != null && RailGrade.joins(world, pos, next, cell)) {
            Direction from = next.opposite();
            Direction to = TrackPath.route(world, cell, rail, from, wagon.line);
            if (to != null) {
                var at = WagonPose.at(world, cell, from, to, ahead ? wagon.phase : -wagon.phase,
                    RailGrade.grade(world, cell, to));
                return CouplerTakeup.pose(world, pos, wagon, at).center(0, AXLE_Y, 0, Direction.NORTH);
            }
        }
        return center.center(0, AXLE_Y, front ? -1 : 1, Direction.NORTH);
    }

    /** Adjacent cells span less than two blocks on a sweep. Move the rigid
     * axle chord inward so the inside and outside treads share the error. */
    private static void fitCurve(Vector3d middle, Vector3d axis, double length, WagonPose center, int gauge) {
        double nx = -axis.z / length, nz = axis.x / length;
        double sag = (middle.x - center.x()) * nx + (middle.z - center.z()) * nz;
        if (Math.abs(sag) < 1e-7) return;
        // Derive curvature from chord and sagitta, bounded at the five-cell bend.
        double k = Math.min(.4, 2 * Math.abs(sag) / (.25 * length * length + sag * sag));
        double halfGauge = (gauge == Rail.WIDE ? 31 : 22) / 32.0;
        double d = 1 - halfGauge * halfGauge * k * k;
        double inset = k / (d * (1 + Math.sqrt(1 - k * k / d)));
        double extra = Math.copySign(Math.max(0, inset - Math.abs(sag)), sag);
        middle.add(nx * extra, 0, nz * extra);
    }

    static ItemDisplays.Shown[] show(World world, long pos, Wagon wagon, WagonPose center, int gauge) {
        var gear = gauge == Rail.WIDE ? WIDE : STANDARD;
        var nose = axle(world, pos, wagon, center, true);
        var tail = axle(world, pos, wagon, center, false);
        var axis = new Vector3d(nose).sub(tail);
        var middle = new Vector3d(nose).lerp(tail, .5);
        double horizontal = Math.hypot(axis.x, axis.z);
        if (horizontal < 1e-6 || axis.x * center.dx() + axis.z * center.dz() <= 0) {
            axis.set(center.dx(), Math.tan(center.pitch()), center.dz());
            horizontal = 1;
            middle = center.center(0, AXLE_Y, 0, Direction.NORTH);
        }
        fitCurve(middle, axis, horizontal, center, gauge);
        double pitch = Math.atan2(axis.y, horizontal);
        var frame = new WagonPose(middle.x, middle.y, middle.z, axis.x / horizontal, axis.z / horizontal, pitch);
        var origin = frame.center(0, -.25 - AXLE_Y, 0, Direction.NORTH);
        float yaw = (float) frame.turn(Direction.NORTH);
        float spin = (float) (wagon.wheel + center.pitch());
        axis.normalize();
        return new ItemDisplays.Shown[]{
            new ItemDisplays.Shown(gear.frame, origin, yaw, (float) pitch, 2f),
            new ItemDisplays.Shown(gear.wheel, nose.set(middle).add(axis), yaw, spin, 2f),
            new ItemDisplays.Shown(gear.wheel, tail.set(middle).sub(axis), yaw, spin, 2f)
        };
    }
}
