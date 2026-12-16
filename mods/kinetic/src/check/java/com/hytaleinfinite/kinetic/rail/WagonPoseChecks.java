package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.Wagon.HALF;

/** Standalone geometry checks. Run with Kinetic, Infinite API and the server API on the classpath. */
public final class WagonPoseChecks {
    private static final List<Direction> AXES = List.of(NORTH, SOUTH, EAST, WEST);
    private static final long ORIGIN = BlockPos.pack(-36, 87, 19);
    private static final double EPS = 1e-10;

    private WagonPoseChecks() {}

    public static void main(String[] args) {
        for (var in : AXES) {
            for (var out : AXES) if (in != out) cell(in, out);
            for (boolean wide : new boolean[]{false, true}) {
                for (int grade = -1; grade <= 1; grade++) {
                    wheels(in, grade, wide);
                    for (int next = -1; next <= 1; next++) joint(in, grade, next, wide);
                }
            }
        }
        for (int spacing : new int[]{1, 2, 7, 16, 127}) carriage(spacing);
        assembled();
        rotations();
        System.out.println("Wagon pose checks passed");
    }

    private static void cell(Direction in, Direction out) {
        if (in.axis() != out.axis()) broad(in, out);
        var enter = WagonPose.at(ORIGIN, in, out, -HALF);
        var leave = WagonPose.at(ORIGIN, in, out, HALF);
        near(point(enter), new Vector3d(-35.5 + .5 * in.dx, 87.5, 19.5 + .5 * in.dz), "entry");
        near(point(leave), new Vector3d(-35.5 + .5 * out.dx, 87.5, 19.5 + .5 * out.dz), "exit");
        near(enter.turn(in.opposite()), 0, "entry tangent");
        near(leave.turn(out), 0, "exit tangent");
        for (double phase = -HALF; phase <= HALF; phase += .25) {
            var p = WagonPose.at(ORIGIN, in, out, phase);
            near(Math.hypot(p.dx(), p.dz()), 1, "unit tangent");
            if (in.axis() != out.axis()) {
                double cx = -35.5 + .5 * (in.dx + out.dx), cz = 19.5 + .5 * (in.dz + out.dz);
                near(Math.hypot(cx - p.x(), cz - p.z()), .5, "corner radius");
                near((cx - p.x()) * p.dx() + (cz - p.z()) * p.dz(), 0, "corner tangent");
            }
            var back = WagonPose.at(ORIGIN, out, in, -phase);
            check(back.equals(reverse(p)), "exact reversal through " + in + " to " + out + " at " + phase);
        }
    }

    private static void broad(Direction in, Direction out) {
        var before = WagonPose.at(BlockPos.offset(ORIGIN, in.dx * 3, 0, in.dz * 3), in, in.opposite(), HALF);
        var after = WagonPose.at(BlockPos.offset(ORIGIN, out.dx * 3, 0, out.dz * 3), out.opposite(), out, -HALF);
        var previous = before;
        for (int cell = -2; cell <= 2; cell++) {
            for (double phase = -HALF; phase <= HALF; phase += .25) {
                double t = (cell + phase / (2 * HALF)) / 5;
                var pose = WagonPose.arc(ORIGIN, in, out, 2.5, t);
                if (phase == -HALF) check(previous.equals(pose), "broad bend entry " + cell);
                near(pose.y(), 87.5, "broad bend centre height");
                near(pose.turn(in.opposite()), (.5 + t) * outSign(in, out) * Math.PI / 2, "broad sweep");
                check(pose.equals(reverse(WagonPose.arc(ORIGIN, out, in, 2.5, -t))), "broad bend reversal");
                previous = pose;
            }
        }
        check(after.equals(previous), "broad bend exit");
    }

    private static int outSign(Direction in, Direction out) {
        return in.dx * out.dz - out.dx * in.dz;
    }

    private static void joint(Direction out, int grade, int next, boolean wide) {
        int rise = Math.max(grade, 0) + Math.min(next, 0);
        long other = BlockPos.offset(ORIGIN, out.dx, rise, out.dz);
        var end = WagonPose.at(ORIGIN, out.opposite(), out, HALF, grade).onWheels(HALF, grade, next, wide);
        var begin = WagonPose.at(other, out.opposite(), out, -HALF, next).onWheels(-HALF, next, grade, wide);
        if (!end.equals(begin)) throw new AssertionError("joint " + grade + " to " + next + " " + end + " vs " + begin);
        double axle = (wide ? 8 : 6) / 32.0;
        double radius = (wide ? 7 : 4) / 32.0;
        double previous = end.center(0, -.25, 0, SOUTH).y;
        double highest = end.y(), lowest = end.y();
        for (int i = 0; i <= 96; i++) {
            double distance = i / 192.0;
            double phase = HALF * (1 - 2 * distance);
            var forward = WagonPose.at(ORIGIN, out.opposite(), out, phase, grade)
                .onWheels(phase, grade, next, wide);
            var backward = WagonPose.at(ORIGIN, out, out.opposite(), -phase, -grade)
                .onWheels(-phase, -grade, -next, wide);
            check(backward.equals(reverse(forward)), "reversing at a gradient transition");
            double frame = forward.center(0, -.25, 0, SOUTH).y;
            check((frame - previous) * (grade + next) <= EPS, "chassis bounces near a flat");
            previous = frame;
            // The compact pivot is higher than half its wheelbase. Its maximum excursion
            // while the rear wheel remains on level track is about one tenth of a texel.
            double excursion = wide ? 0 : Math.hypot(.25, axle) - (.25 + axle) / Math.sqrt(2);
            if (grade + next < 0) check(highest - forward.y() <= excursion + EPS, "pivot drops on climb");
            if (grade + next > 0) check(forward.y() - lowest <= excursion + EPS, "pivot rises on descent");
            highest = Math.max(highest, forward.y());
            lowest = Math.min(lowest, forward.y());
            double closest = Double.POSITIVE_INFINITY;
            for (double wheel : new double[]{-axle, axle}) {
                var p = forward.center(0, .125 + radius - .5, wheel, SOUTH);
                double x = (p.x - end.x()) * out.dx + (p.z - end.z()) * out.dz;
                double y = p.y - (87.125 + Math.max(0, grade));
                double gap = Math.min(ray(x, y, grade, true), ray(x, y, next, false)) - radius;
                check(gap >= -EPS, "axle penetrates the running surface");
                if (wide || grade != -1 || next != 1) near(gap, 0, "wheel floats over joint");
                else check(gap < 4.6 / 32, "compact valley wheel clears its support by too much");
                closest = Math.min(gap, closest);
            }
            near(closest, 0, "at least one axle carries the chassis");
        }
    }

    private static double ray(double x, double y, int slope, boolean left) {
        double projection = (x + y * slope) / (1 + slope * slope);
        double t = left ? Math.min(projection, 0) : Math.max(projection, 0);
        return Math.hypot(x - t, y - t * slope);
    }

    private static void wheels(Direction out, int grade, boolean wide) {
        double radius = (wide ? 7 : 4) / 32.0;
        double spacing = (wide ? 8 : 6) / 32.0;
        for (double step = -HALF; step <= HALF; step += .25) {
            var rail = WagonPose.at(ORIGIN, out.opposite(), out, step, grade);
            double rise = grade == 0 ? 0 : .5 + grade * step / (2 * HALF);
            near(rail.y(), 87.5 + rise, "linear rise");
            var bogie = rail.onWheels(step, grade, grade, wide);
            for (double axle : new double[]{-spacing, spacing}) {
                var wheel = bogie.center(0, .125 + radius - .5, axle, SOUTH);
                double ahead = (wheel.x - rail.x()) * out.dx + (wheel.z - rail.z()) * out.dz;
                double surface = 87 + rise + .125 + grade * ahead;
                near((wheel.y - surface) / Math.hypot(1, grade), radius, "wheel tangent to running surface");
            }
        }
    }

    /** Head moves east, turns north, then climbs a two-cell hill. */
    private static WagonPose path(double t) {
        int cell = (int) Math.floor(t + .5);
        int grade = cell == 1 || cell == 2 ? 1 : 0;
        double phase = (t - cell) * (2 * HALF);
        int adjacent = cell + (phase < 0 ? -1 : 1);
        int neighbor = adjacent == 1 || adjacent == 2 ? 1 : 0;
        long pos = BlockPos.pack(Math.min(0, cell), 87 + Math.clamp(cell - 1, 0, 2), -Math.max(0, cell));
        return WagonPose.at(pos, cell <= 0 ? WEST : SOUTH, cell < 0 ? EAST : NORTH, phase, grade)
            .onWheels(phase, grade, neighbor, true);
    }

    private static void carriage(int spacing) {
        for (double t = -1; t <= spacing + 4; t += .125) {
            var primary = path(t);
            var mate = path(t - spacing);
            var pose = WagonPose.body(primary, mate, spacing);
            var fromMate = WagonPose.body(mate, primary, -spacing);
            var backwards = WagonPose.body(reverse(primary), reverse(mate), -spacing);
            check(backwards.equals(reverse(pose)), "pair reversal at " + t + " spacing " + spacing);
            near(pose.center(0, 0, -spacing * .5, SOUTH), point(primary).lerp(point(mate), .5), "pivot midpoint");
            near(pose.center(0, 0, -spacing, SOUTH), point(fromMate), "either pivot may own the body");
            var axis = point(primary).sub(point(mate)).normalize();
            near(pose.center(0, 0, 1, SOUTH).sub(point(pose)), axis, "three-dimensional chord");
            for (var dir : AXES) {
                var p = pose.center(2, 3, -7, dir);
                near(p, backwards.center(2, 3, -7, dir.opposite()), "reversal keeps parts fixed");
                near(p.distance(point(pose)), Math.sqrt(62), "rigid offset");
                near(pose.turn(dir), backwards.turn(dir.opposite()), "stable part yaw");
            }
        }
        var flat = path(-1);
        check(WagonPose.body(flat, null, spacing) == flat && WagonPose.body(flat, flat, 0) == flat,
            "single bogie follows its own tangent");
        check(WagonPose.body(flat, flat, spacing) == flat, "coincident pivots are finite");
    }

    /** A real Wagon reversal must preserve every part of this 4 by 4 by 128 layout. */
    private static void assembled() {
        var parts = new ArrayList<WagonBody.Part>();
        int[] bonds = new int[2 * (2048 - 1)];
        for (int i = 0; i < 2048; i++) {
            int x = i % 4, y = i / 4 % 4;
            parts.add(new WagonBody.Part(x, y + 1, -i / 16, "Rock_Stone", RotationTuple.NONE_INDEX, ItemStack.EMPTY));
            if (i == 0) continue;
            bonds[2 * i - 2] = i;
            bonds[2 * i - 1] = i - (x > 0 ? 1 : y > 0 ? 4 : 16);
        }
        var car = new Wagon();
        car.body = new WagonBody(SOUTH, parts, bonds, 0);
        check(car.body.complete(), "full connected carriage");
        car.order(1, 0, 128);
        car.buddy = 127;
        car.grade = 1;
        var physical = WagonPose.physical(ORIGIN, car);
        var mate = new WagonPose(physical.x() - 27, physical.y() - 3, physical.z() + 100, 1, 0);
        var forward = car.body.forward();
        var pose = WagonPose.body(physical, mate, car.buddy);
        car.reverse();
        check(physical.equals(WagonPose.physical(ORIGIN, car)), "grade reversal keeps physical bogie still");
        var back = WagonPose.body(physical.oriented(car), reverse(mate), car.buddy);
        for (var part : car.body.parts()) {
            var old = pose.center(part.dx(), part.dy(), part.dz(), forward);
            var now = back.center(part.dx(), part.dy(), part.dz(), car.body.forward());
            check(old.equals(now), "full carriage part moves on reversal");
        }
    }

    /** Independently rotate the three local basis vectors before applying the carriage transform. */
    private static void rotations() {
        for (double slope : new double[]{0, .25, -.5, 1, -1}) {
            var pose = new WagonPose(4.5, 1, -8, .6, -.8, Math.atan(slope));
            for (var forward : AXES) {
                var reversed = reverse(pose);
                check(pose.rotation(forward).equals(reversed.rotation(forward.opposite())),
                    "reversing preserves the exact platform rotation");
                for (var axis : List.of(EAST, UP, SOUTH)) {
                    var vector = new Vector3d(axis.dx, axis.dy, axis.dz);
                    basis(pose, forward, vector, vector, pose.rotation(forward));
                    for (var part : RotationTuple.VALUES) {
                        check(pose.rotation(forward, part).equals(reversed.rotation(forward.opposite(), part)),
                            "reversing preserves the exact part rotation");
                        var local = new Vector3d(vector).rotateZ(part.roll().getRadians())
                            .rotateX(part.pitch().getRadians()).rotateY(part.yaw().getRadians());
                        basis(pose, forward, vector, local, pose.rotation(forward, part));
                    }
                }
            }
        }
    }

    private static void basis(WagonPose pose, Direction forward, Vector3d axis, Vector3d local, Rotation3f turn) {
        var expected = pose.center(local.x, local.y, local.z, forward).sub(point(pose));
        var actual = new Vector3d(axis).rotateZ(turn.roll()).rotateX(turn.pitch()).rotateY(turn.yaw());
        check(expected.distance(actual) < 1e-6, "part rotation " + expected + " vs " + actual);
    }

    private static Vector3d point(WagonPose p) { return new Vector3d(p.x(), p.y(), p.z()); }

    private static WagonPose reverse(WagonPose p) {
        return new WagonPose(p.x(), p.y(), p.z(), -p.dx(), -p.dz(), -p.pitch());
    }

    private static void near(Vector3d actual, Vector3d expected, String why) {
        near(actual.distance(expected), 0, why);
    }

    private static void near(double actual, double expected, String why) {
        if (!(Math.abs(actual - expected) < EPS)) throw new AssertionError(why + " expected " + expected + ", got " + actual);
    }

    private static void check(boolean passed, String why) {
        if (!passed) throw new AssertionError(why);
    }
}
