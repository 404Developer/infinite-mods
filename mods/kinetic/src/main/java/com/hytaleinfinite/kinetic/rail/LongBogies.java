package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.Direction;
import org.joml.Vector3d;

/** A long bogie keeps both axles at their full spacing on every track and in every formation. */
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

    /** Sample a neighbouring rail at the same phase. The two samples define a rigid chord
     * through a bend. The chair and the coach continue to follow their own mounting pin. */
    private static Vector3d axle(World world, long pos, Wagon wagon, WagonPose center, boolean front) {
        boolean ahead = front != wagon.reversed;
        Direction next = ahead ? wagon.out : wagon.in;
        long cell = RailGrade.step(world, pos, next);
        Rail rail = Railways.at(world, cell);
        if (rail != null && RailGrade.joins(world, pos, next, cell)) {
            Direction from = next.opposite();
            Direction to = TrackPath.axle(world, cell, rail, from, wagon, ahead);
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
