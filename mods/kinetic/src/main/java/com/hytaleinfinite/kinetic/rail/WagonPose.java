package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;
import org.joml.Matrix3d;
import org.joml.Vector3d;

/** A block-centre pivot, horizontal unit tangent and elevation angle in the direction of that tangent. */
record WagonPose(double x, double y, double z, double dx, double dz, double pitch) {
    private static final double COMPACT_AXLE = 6 / 32.0;
    private static final double COMPACT_RADIUS = 4 / 32.0;
    // Standard and Wide differ across the track, but share a longitudinal wheel profile.
    private static final double BROAD_AXLE = 8 / 32.0;
    private static final double BROAD_RADIUS = 7 / 32.0;
    private static final double ABOVE_RAIL = .5 - 4 / 32.0;
    private static final double DIAGONAL = Math.sqrt(2);
    // Farthest wheel contact from the pivot, allowing for a tilted bogie and a 45 degree rail.
    private static final double FLAT_REACH = BROAD_AXLE + BROAD_RADIUS * (DIAGONAL - 1);
    private static final double RAMP_REACH = Math.hypot(BROAD_AXLE, ABOVE_RAIL - BROAD_RADIUS)
        + BROAD_RADIUS / DIAGONAL;

    WagonPose(double x, double y, double z, double dx, double dz) {
        this(x, y, z, dx, dz, 0);
    }

    WagonPose {
        // Negating a tangent on reversal must not make an unchanged pose compare different.
        if (dx == 0) dx = 0;
        if (dz == 0) dz = 0;
        if (pitch == 0) pitch = 0;
    }

    static WagonPose physical(long pos, Wagon wagon) {
        return at(null, pos, wagon).oriented(wagon);
    }

    static WagonPose physical(World world, long pos, Wagon wagon) {
        return at(world, pos, wagon).oriented(wagon);
    }

    /** Convert between travel and chassis axes. Glued parts already reverse their forward axis. */
    WagonPose oriented(Wagon wagon) {
        return wagon.reversed ? new WagonPose(x, y, z, -dx, -dz, -pitch) : this;
    }

    static WagonPose at(@Nullable World world, long pos, Wagon wagon) {
        var pose = at(world, pos, wagon.in, wagon.out, wagon.phase, wagon.grade);
        return world == null ? pose : CouplerTakeup.pose(world, pos, wagon, pose);
    }

    /** Both the live wheels and clearance samples follow the same route through a joint. */
    static WagonPose at(@Nullable World world, long pos, Direction in, Direction out, double phase, int grade) {
        var path = RailBends.pose(world, pos, in, out, phase, grade);
        double distance = (Wagon.HALF - Math.abs(phase)) / (2 * Wagon.HALF);
        if (world != null && RailBends.flex(world, pos) != null) {
            // Flexible rails sit a fixed vertical distance below the path.
            // Keep the wheel tangency point a constant distance along its normal.
            double lift = ABOVE_RAIL * (1 / Math.cos(path.pitch) - 1);
            return lift == 0 ? path : new WagonPose(path.x, path.y + lift, path.z, path.dx, path.dz, path.pitch);
        }
        // A round wheel starts riding up a ramp before the axle reaches the joint.
        if (world != null && distance < (grade == 0 ? FLAT_REACH : RAMP_REACH)) {
            Direction side = phase < 0 ? in : out;
            long next = RailGrade.step(world, pos, side);
            // At the rear joint the train is travelling from the neighbour into this cell.
            int neighbor = RailGrade.grade(world, next, phase < 0 ? side.opposite() : side);
            if (neighbor != grade && RailBends.flex(world, next) == null && RailGrade.joins(world, pos, side, next)) {
                var rail = Railways.at(world, pos);
                if (rail != null) return path.onWheels(phase, grade, neighbor, rail.gauge());
            }
        }
        return path.onPlane(grade, 0);
    }

    /** A locked load moves horizontally with the axle but stays level and faces its assembly heading. */
    WagonPose deck(Wagon wagon) {
        if (wagon.turnMode != Wagon.LOCK || wagon.body == null) return this;
        var face = wagon.bodyFacing();
        return new WagonPose(x, y, z, face.dx, face.dz, 0);
    }

    static double radius(int gauge) {
        return gauge == Rail.COMPACT ? COMPACT_RADIUS : BROAD_RADIUS;
    }

    private static double axle(int gauge) {
        return gauge == Rail.COMPACT ? COMPACT_AXLE : BROAD_AXLE;
    }

    /** Rotation relative to the chassis. Both axle models share one angle, so take the mean
     * of their travel and compensate for the pitch applied to the whole frame at display time. */
    double rollTo(WagonPose next, int gauge, boolean extended) {
        double run = Math.hypot(next.x - x, next.z - z);
        double cross = dx * next.dz - dz * next.dx;
        if (cross != 0) {
            // Convert a horizontal chord back into arc length without wrapping at north.
            double half = .5 * Math.atan2(cross, dx * next.dx + dz * next.dz);
            run *= half / Math.sin(half);
        }
        // The long wheel rolls the same rail distance. Only its circumference changes,
        // never the correction for the rotation of the chassis.
        double radius = extended && gauge != Rail.COMPACT ? LongBogies.RADIUS : radius(gauge);
        if (pitch == next.pitch) return Math.hypot(run, next.y - y) / radius;
        double sin = Math.sin(next.pitch) - Math.sin(pitch);
        double cos = Math.cos(next.pitch) - Math.cos(pitch);
        double drop = ABOVE_RAIL - radius(gauge);
        double axle = axle(gauge);
        run += drop * sin;
        double rise = next.y - y - drop * cos;
        double front = Math.hypot(run + axle * cos, rise + axle * sin);
        double rear = Math.hypot(run - axle * cos, rise - axle * sin);
        return (front + rear) / (2 * radius) + (next.pitch - pitch);
    }

    WagonPose onWheels(double phase, int grade, int neighbor, boolean wide) {
        return onWheels(phase, grade, neighbor, wide ? Rail.WIDE : Rail.COMPACT);
    }

    /** Rolling contact against the two joined rail heads. Work towards the closest joint,
     * so reversing changes neither the height nor the physical wheel positions. */
    WagonPose onWheels(double phase, int grade, int neighbor, int gauge) {
        double distance = (Wagon.HALF - Math.abs(phase)) / (2 * Wagon.HALF);
        if (grade == neighbor || distance >= (grade == 0 ? FLAT_REACH : RAMP_REACH)) {
            return onPlane(grade, 0);
        }
        int sign = phase < 0 ? -1 : 1;
        int left = grade * sign, right = neighbor * sign;
        double axle = axle(gauge);
        double radius = radius(gauge);
        double drop = ABOVE_RAIL - radius;
        double lo = Math.min(left, right), hi = Math.max(left, right);
        // In a sharp V the short frame can balance at either inclination. Blend through
        // the bottom and support it on the higher contact instead of snapping between them.
        if (left == -1 && right == 1) {
            if (gauge != Rail.COMPACT) return valley(distance, sign);
            lo = hi = -Math.min(1, distance / axle);
        }
        if (left == -right && distance == 0) lo = hi = 0;
        // Find the inclination at which both wheel contacts require the same pivot height.
        double slope, front, back;
        do {
            slope = (lo + hi) * .5;
            double cos = 1 / Math.sqrt(1 + slope * slope), sin = slope * cos;
            double mid = drop * sin - distance;
            front = contact(mid + axle * cos, left, right, radius) + drop * cos - axle * sin;
            back = contact(mid - axle * cos, left, right, radius) + drop * cos + axle * sin;
            if (front > back) lo = slope;
            else hi = slope;
        } while (hi - lo > 1e-12);
        if (Math.abs(slope - left) < 1e-12) return onPlane(grade, 0);
        if (Math.abs(slope - right) < 1e-12) return onPlane(neighbor, (left - right) * distance);
        double height = y + left * distance - ABOVE_RAIL + Math.max(front, back);
        return new WagonPose(x, height, z, dx, dz, sign * Math.atan(slope));
    }

    /** In a tight dip, advance the axle midpoint smoothly through the V. Holding the high
     * pivot to a uniform speed here would swing the frame by 45 degrees in a single tick.
     * The offset blends to zero at the edge of the joint with the original rail speed. */
    private WagonPose valley(double distance, int sign) {
        double drop = ABOVE_RAIL - BROAD_RADIUS;
        double t = distance / RAMP_REACH;
        double mid = distance + drop / DIAGONAL * t * t * (3 - 2 * t);
        double sin = Math.min(1 / DIAGONAL, mid / BROAD_AXLE);
        double cos = Math.sqrt(1 - sin * sin);
        double shift = sign * (distance - mid + drop * sin);
        double height = BROAD_RADIUS * DIAGONAL + Math.max(mid, BROAD_AXLE * cos) + drop * cos;
        return new WagonPose(x + shift * dx, y - distance - ABOVE_RAIL + height, z + shift * dz,
            dx, dz, -sign * Math.asin(sin));
    }

    private WagonPose onPlane(int grade, double shift) {
        if (grade == 0 && shift == 0 && pitch == 0) return this;
        double lift = grade == 0 ? 0 : ABOVE_RAIL * (DIAGONAL - 1);
        return new WagonPose(x, y + shift + lift, z, dx, dz, Math.atan(grade));
    }

    /** Minimum wheel-centre height above the joint. A valley supports a wheel on the
     * higher of the two planes. At a crest the contact rolls around the shared endpoint. */
    private static double contact(double x, int left, int right, double radius) {
        double a = x * left + (left == 0 ? radius : radius * DIAGONAL);
        double b = x * right + (right == 0 ? radius : radius * DIAGONAL);
        if (left < right) return Math.max(a, b);
        if (x <= -left * radius / DIAGONAL) return a;
        if (x >= -right * radius / DIAGONAL) return b;
        return Math.sqrt(radius * radius - x * x);
    }

    static WagonPose at(long pos, Direction in, Direction out, double phase) {
        return at(pos, in, out, phase, 0);
    }

    /** Centre line of an ordinary cell. A ramp's root is always the lower end. */
    static WagonPose at(long pos, Direction in, Direction out, double phase, int grade) {
        double offset = phase / (2 * Wagon.HALF);
        if (in.axis() != out.axis()) return arc(pos, in, out, .5, offset);
        double x = BlockPos.x(pos) + .5, y = BlockPos.y(pos) + .5, z = BlockPos.z(pos) + .5;
        if (grade != 0) y += .5 + grade * offset;
        return new WagonPose(x + offset * out.dx, y, z + offset * out.dz, out.dx, out.dz, Math.atan(grade));
    }

    /** Quarter-circle around the inside corner. The two joints are at -.5 and +.5. */
    static WagonPose arc(long corner, Direction in, Direction out, double radius, double centered) {
        // The arc covers pi/4 as much ground per cell as a straight. Match its end speeds
        // with a symmetric cubic, keeping the midpoint, both joints and total time fixed.
        centered += (4 / Math.PI - 1) * centered * (2 * centered * centered - .5);
        // Complementary arcs from both joints make swapping ends exact, even at the diagonal.
        double sin = Math.sin((.5 + centered) * (Math.PI / 2));
        double cos = Math.sin((.5 - centered) * (Math.PI / 2));
        return new WagonPose(BlockPos.x(corner) + .5 + radius * ((1 - sin) * in.dx + (1 - cos) * out.dx),
            BlockPos.y(corner) + .5,
            BlockPos.z(corner) + .5 + radius * ((1 - sin) * in.dz + (1 - cos) * out.dz),
            sin * out.dx - cos * in.dx, sin * out.dz - cos * in.dz);
    }

    /** The local bogie remains available for a seat query while the train waits for chunks. */
    static WagonPose body(World world, long pos, Wagon wagon) {
        var pose = loadedBody(world, pos, wagon);
        return pose != null ? pose : at(world, pos, wagon);
    }

    /** A missing second pivot must not swing a displayed body onto the first bogie's tangent. */
    @Nullable
    static WagonPose loadedBody(World world, long pos, Wagon wagon) {
        if (wagon.buddy == 0) return at(world, pos, wagon).deck(wagon);
        var other = Train.buddy(world, pos, wagon);
        if (other == null) return null;
        return body(at(world, pos, wagon), at(world, other.pos(), other.wagon()), wagon.buddy);
    }

    /**
     * A carriage is rigid even though the distance between rail cells changes on bends and grades.
     * Keep the midpoint of its original mounting holes on the midpoint of the two moving pivots.
     * The signed offset points towards the travel tail, so changing ends flips the tangent only.
     */
    static WagonPose body(WagonPose primary, @Nullable WagonPose buddy, int offset) {
        if (buddy == null || offset == 0) return primary;
        double x = primary.x - buddy.x, y = primary.y - buddy.y, z = primary.z - buddy.z;
        double horizontal = Math.hypot(x, z);
        double length = Math.hypot(horizontal, y);
        if (length == 0) return primary;
        double sign = offset > 0 ? 1 : -1;
        double correction = .5 * (Math.abs((double) offset) / length - 1);
        return new WagonPose(primary.x + correction * x, primary.y + correction * y, primary.z + correction * z,
            horizontal == 0 ? primary.dx : sign * x / horizontal,
            horizontal == 0 ? primary.dz : sign * z / horizontal, Math.atan2(sign * y, horizontal));
    }

    /** Positive yaw turns +X towards -Z. Reversing negates both vectors, keeping this turn. */
    double turn(Direction forward) {
        double sin = dx * forward.dz - dz * forward.dx;
        double cos = dx * forward.dx + dz * forward.dz;
        // Canonicalise signed zero so changing ends cannot switch a straight pose from +pi to -pi.
        return sin == 0 ? (cos < 0 ? Math.PI : 0) : Math.atan2(sin, cos);
    }

    Vector3d center(int ox, int oy, int oz, Direction forward) {
        return center((double) ox, oy, oz, forward);
    }

    /** Rotate offsets in the original building axes. The lateral axis stays level on a grade. */
    Vector3d center(double ox, double oy, double oz, Direction forward) {
        double lateral = ox * forward.dz - oz * forward.dx;
        double along = ox * forward.dx + oz * forward.dz;
        if (pitch != 0) {
            double cos = Math.cos(pitch), sin = Math.sin(pitch);
            double level = along * cos - oy * sin;
            oy = along * sin + oy * cos;
            along = level;
        }
        return new Vector3d(x + along * dx + lateral * dz, y + oy, z + along * dz - lateral * dx);
    }

    // A signed zero otherwise makes an unchanged collider compare different after a reversal.
    private double tilt(int sign) {
        return sign == 0 || pitch == 0 ? 0 : sign * pitch;
    }

    /** Rotation matching center(), including parts originally built along X. */
    Rotation3f rotation(Direction forward) {
        return new Rotation3f((float) tilt(-forward.dz), (float) turn(forward), (float) tilt(forward.dx));
    }

    /** Turn the whole local block basis with the carriage. At a vertical local pitch only the
     * combined yaw and roll are defined, so keep that turn on yaw. */
    Rotation3f rotation(Direction forward, RotationTuple part) {
        double yaw = turn(forward);
        if (pitch == 0) {
            return new Rotation3f((float) part.pitch().getRadians(), (float) (yaw + part.yaw().getRadians()),
                (float) part.roll().getRadians());
        }
        var m = new Matrix3d().rotationYXZ(yaw, tilt(-forward.dz), tilt(forward.dx))
            .rotateYXZ(part.yaw().getRadians(), part.pitch().getRadians(), part.roll().getRadians());
        double horizontal = Math.hypot(m.m20, m.m22);
        boolean vertical = horizontal < 1e-7;
        return new Rotation3f((float) Math.atan2(-m.m21, horizontal),
            (float) (vertical ? Math.atan2(-m.m02, m.m00) : Math.atan2(m.m20, m.m22)),
            (float) (vertical ? 0 : Math.atan2(m.m01, m.m11)));
    }
}
