package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.ExtraInfo;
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
    private static int checks;

    private WagonPoseChecks() {}

    public static void main(String[] args) {
        for (var in : AXES) {
            for (var out : AXES) if (in != out) cell(in, out);
            for (int gauge : new int[]{Rail.COMPACT, Rail.STANDARD, Rail.WIDE}) {
                for (var out : AXES) if (in.axis() != out.axis()) rolling(in, out, 0, gauge);
                for (int grade = -1; grade <= 1; grade++) {
                    rolling(in, in.opposite(), grade, gauge);
                    wheels(in, grade, gauge);
                    for (int next = -1; next <= 1; next++) joint(in, grade, next, gauge);
                }
            }
        }
        for (int spacing : new int[]{1, 2, 7, 16, 127}) carriage(spacing);
        assembled();
        rotations();
        System.out.println("Wagon pose checks passed (" + checks + " assertions)");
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
        for (double radius : new double[]{.5, 2.5}) {
            // Measure speed just inside each joint in blocks per straight cell.
            double step = 1e-6;
            for (double sign : new double[]{-1, 1}) {
                var joint = WagonPose.arc(ORIGIN, in, out, radius, sign * .5);
                var inner = WagonPose.arc(ORIGIN, in, out, radius, sign * (.5 - step / (2 * radius)));
                double speed = point(joint).distance(point(inner)) / step;
                check(Math.abs(speed - 1) < 1e-5, "speed changes at a curve seam");
            }
        }
        var before = WagonPose.at(BlockPos.offset(ORIGIN, in.dx * 3, 0, in.dz * 3), in, in.opposite(), HALF);
        var after = WagonPose.at(BlockPos.offset(ORIGIN, out.dx * 3, 0, out.dz * 3), out.opposite(), out, -HALF);
        var previous = before;
        double rolled = 0;
        for (int cell = -2; cell <= 2; cell++) {
            for (double phase = -HALF; phase <= HALF; phase += .25) {
                double t = (cell + phase / (2 * HALF)) / 5;
                var pose = WagonPose.arc(ORIGIN, in, out, 2.5, t);
                if (phase == -HALF) check(previous.equals(pose), "broad bend entry " + cell);
                near(pose.y(), 87.5, "broad bend centre height");
                double u = .5 + t;
                double angle = u * Math.PI / 2 + (2 - Math.PI / 2) * u * (1 - u) * (1 - 2 * u);
                near(pose.turn(in.opposite()), outSign(in, out) * angle, "broad sweep");
                check(pose.equals(reverse(WagonPose.arc(ORIGIN, out, in, 2.5, -t))), "broad bend reversal");
                double roll = previous.rollTo(pose, Rail.STANDARD, false);
                near(reverse(pose).rollTo(reverse(previous), Rail.WIDE, false), roll, "same wheel travel on return");
                near(previous.rollTo(pose, Rail.STANDARD, true) * 13, roll * 7, "long axle turn on a sweep");
                rolled += roll * (7 / 32.0);
                near(rolled, 2.5 * angle, "wheel follows actual arc through all five cells");
                previous = pose;
            }
        }
        check(after.equals(previous), "broad bend exit");
    }

    private static int outSign(Direction in, Direction out) {
        return in.dx * out.dz - out.dx * in.dz;
    }

    /** Drive actual saved wheel phase, including a wrap, a speed change and an about-turn. */
    private static void rolling(Direction in, Direction out, int grade, int gauge) {
        rolling(in, out, grade, gauge, false);
        if (gauge != Rail.COMPACT) rolling(in, out, grade, gauge, true);
    }

    private static void rolling(Direction in, Direction out, int grade, int gauge, boolean extended) {
        var slow = new Wagon();
        slow.wheel = -.96 * Math.TAU;
        slow.extended = extended;
        slow.boost = 24;
        slow.enter(in, out, grade);
        double start = slow.wheel;
        var fast = slow.copy();
        var spacer = slow.copy();
        spacer.spacer = true;
        double length = in.axis() == out.axis() ? Math.hypot(1, grade) : Math.PI / 4;
        double radius = (extended ? 13 : gauge == Rail.COMPACT ? 4 : 7) / 32.0;
        for (int step = 0; step < 2 * HALF; step += 2) {
            fast.advance(null, ORIGIN, 2, gauge);
            slow.advance(null, ORIGIN, 1, gauge);
            slow.advance(null, ORIGIN, 1, gauge);
            spacer.advance(null, ORIGIN, 2, gauge);
            check(slow.phase == fast.phase && slow.phase == spacer.phase, "speed keeps every reserved cell in step");
            near(fast.wheel, slow.wheel, "boost preserves angular distance");
            near(spacer.wheel, start, "spacer never turns a wheel");
            if (fast.phase == 0) {
                near(Math.IEEEremainder(slow.wheel - start + length / (2 * radius), Math.TAU), 0, "half-cell roll");
                var back = slow.copy();
                var physical = WagonPose.physical(ORIGIN, back);
                back.reverse();
                check(WagonPose.physical(ORIGIN, back).equals(physical), "reversing keeps the chassis orientation");
                near(back.wheel, slow.wheel, "reversing keeps wheel phase");
                for (int i = 0; i < HALF; i += 2) back.advance(null, ORIGIN, 2, gauge);
                near(Math.IEEEremainder(back.wheel - start, Math.TAU), 0, "return trip unwinds the wheel angle");
            }
            if (Math.abs(slow.phase) == 2) {
                var saved = Wagon.CODEC.encode(slow, new ExtraInfo());
                slow = Wagon.CODEC.decode(saved, new ExtraInfo()).copy();
                check(slow.in == in && slow.out == out && slow.grade == grade && slow.phase == fast.phase,
                    "loading in mid-cell preserves both directions and progress");
                near(slow.wheel, fast.wheel, "loading in mid-cell preserves wheel phase");
                check(slow.extended == extended, "the first tick after loading uses the same radius");
            }
        }
        near(Math.IEEEremainder(slow.wheel - start + length / radius, Math.TAU), 0, "full-cell roll");
        check(fast.boost == 24 - HALF && slow.boost == 24 - 2 * HALF, "boost counts elapsed ticks");
        double finalAngle = fast.wheel;
        fast.enter(out.opposite(), out);
        near(fast.wheel, finalAngle, "track handoff keeps wheel phase");
    }

    private static void joint(Direction out, int grade, int next, int gauge) {
        int rise = Math.max(grade, 0) + Math.min(next, 0);
        long other = BlockPos.offset(ORIGIN, out.dx, rise, out.dz);
        var end = WagonPose.at(ORIGIN, out.opposite(), out, HALF, grade).onWheels(HALF, grade, next, gauge);
        var begin = WagonPose.at(other, out.opposite(), out, -HALF, next).onWheels(-HALF, next, grade, gauge);
        if (!end.equals(begin)) throw new AssertionError("joint " + grade + " to " + next + " " + end + " vs " + begin);
        boolean broad = gauge != Rail.COMPACT;
        double axle = (broad ? 8 : 6) / 32.0;
        double radius = (broad ? 7 : 4) / 32.0;
        double previous = end.center(0, -.25, 0, SOUTH).y;
        double highest = end.y(), lowest = end.y();
        var priorTick = end;
        for (int i = 0; i <= 96; i++) {
            double distance = i / 192.0;
            double phase = HALF * (1 - 2 * distance);
            var forward = WagonPose.at(ORIGIN, out.opposite(), out, phase, grade)
                .onWheels(phase, grade, next, gauge);
            var backward = WagonPose.at(ORIGIN, out, out.opposite(), -phase, -grade)
                .onWheels(-phase, -grade, -next, gauge);
            check(backward.equals(reverse(forward)), "reversing at a gradient transition");
            if (i % 16 == 0) {
                // Compare the displayed spin directly with the two physical axle displacements.
                double travel = 0;
                for (double offset : new double[]{-axle, axle}) {
                    var a = forward.center(0, radius - .375, offset, SOUTH);
                    var b = priorTick.center(0, radius - .375, offset, SOUTH);
                    travel += .5 * a.distance(b);
                }
                double roll = forward.rollTo(priorTick, gauge, false);
                near(roll, reverse(priorTick).rollTo(backward, gauge, false), "same wheel travel over reversed grade");
                near((roll - priorTick.pitch() + forward.pitch()) * radius, travel, "tilt compensated rolling");
                if (broad) {
                    double longRoll = forward.rollTo(priorTick, gauge, true);
                    near((longRoll - priorTick.pitch() + forward.pitch()) * 13 / 32, travel, "long axle on grade");
                } else near(forward.rollTo(priorTick, gauge, true), roll, "compact ignores stale long wheel state");
                if (broad && grade == -1 && next == 1) {
                    check(Math.abs(priorTick.pitch() - forward.pitch()) < Math.toRadians(24), "sudden pitch in dip");
                }
                priorTick = forward;
            }
            double frame = forward.center(0, -.25, 0, SOUTH).y;
            check((frame - previous) * (grade + next) <= EPS, "chassis bounces near a flat");
            previous = frame;
            // The compact pivot is higher than half its wheelbase. Its maximum excursion
            // while the rear wheel remains on level track is about one tenth of a texel.
            double excursion = broad ? 0 : Math.hypot(.25, axle) - (.25 + axle) / Math.sqrt(2);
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
                if (broad || grade != -1 || next != 1) near(gap, 0, "wheel floats over joint");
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

    private static void wheels(Direction out, int grade, int gauge) {
        double radius = (gauge == Rail.COMPACT ? 4 : 7) / 32.0;
        double spacing = (gauge == Rail.COMPACT ? 6 : 8) / 32.0;
        near(WagonPose.radius(gauge), radius, "rolling radius");
        for (double step = -HALF; step <= HALF; step += .25) {
            var rail = WagonPose.at(ORIGIN, out.opposite(), out, step, grade);
            double rise = grade == 0 ? 0 : .5 + grade * step / (2 * HALF);
            near(rail.y(), 87.5 + rise, "linear rise");
            var bogie = rail.onWheels(step, grade, grade, gauge);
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
        checks++;
        if (!(Math.abs(actual - expected) < EPS)) throw new AssertionError(why + " expected " + expected + ", got " + actual);
    }

    private static void check(boolean passed, String why) {
        checks++;
        if (!passed) throw new AssertionError(why);
    }
}
