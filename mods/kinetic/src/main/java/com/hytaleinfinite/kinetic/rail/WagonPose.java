package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import org.joml.Vector3d;

/** Position along the rail and a unit tangent for travel or the physical front of the car. */
record WagonPose(double x, double y, double z, double dx, double dz) {
    static WagonPose physical(long pos, Wagon wagon) {
        return at(pos, wagon.in, wagon.out, wagon.phase).oriented(wagon);
    }

    /** Convert between route and chassis axes. Glued parts already account for reversal in their forward axis. */
    WagonPose oriented(Wagon wagon) {
        return wagon.reversed ? new WagonPose(x, y, z, -dx, -dz) : this;
    }

    static WagonPose at(long pos, Direction in, Direction out, double phase) {
        double x = BlockPos.x(pos) + .5, y = BlockPos.y(pos) + .5, z = BlockPos.z(pos) + .5;
        double t = (phase + Wagon.HALF) / (2.0 * Wagon.HALF);
        if (in.axis() == out.axis()) {
            return new WagonPose(x + (t - .5) * out.dx, y, z + (t - .5) * out.dz, out.dx, out.dz);
        }
        // A half-block radius puts the endpoints and their tangents on the rail joints.
        double sin = Math.sin(t * Math.PI / 2);
        // At a stopped bend both ends must produce exactly the same centre and diagonal when exchanged.
        double cos = t == .5 ? sin : t == 1 ? 0 : Math.cos(t * Math.PI / 2);
        return new WagonPose(x + ((1 - sin) * in.dx + (1 - cos) * out.dx) / 2, y,
            z + ((1 - sin) * in.dz + (1 - cos) * out.dz) / 2,
            sin * out.dx - cos * in.dx, sin * out.dz - cos * in.dz);
    }

    /** Positive yaw turns +X towards -Z. Reversing negates both vectors, keeping this turn. */
    double turn(Direction forward) {
        double sin = dx * forward.dz - dz * forward.dx;
        double cos = dx * forward.dx + dz * forward.dz;
        // Canonicalise signed zero so changing ends cannot switch a straight pose from +pi to -pi.
        return sin == 0 ? (cos < 0 ? Math.PI : 0) : Math.atan2(sin, cos);
    }

    /** Offsets are in the original world axes. Rotate about the same centre as the axles. */
    Vector3d center(int ox, int oy, int oz, Direction forward) {
        double cos = dx * forward.dx + dz * forward.dz;
        double sin = dx * forward.dz - dz * forward.dx;
        return new Vector3d(x + ox * cos + oz * sin, y + oy, z + oz * cos - ox * sin);
    }
}
