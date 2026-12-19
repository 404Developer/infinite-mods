package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.Arrays;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * One immutable cubic section of a train route. The sockets are the cardinal edges used by
 * traffic. The curve is in world space and owns the actual position and heading of the wheels.
 */
public final class FlexSpan {
    private final Direction in;
    private final Direction out;
    private final double[] points;
    private final int sockets;

    public FlexSpan(Direction in, Direction out, Vector3dc start, Vector3dc a, Vector3dc b, Vector3dc end) {
        this(in, out, start, a, b, end, 0);
    }

    FlexSpan(Direction in, Direction out, Vector3dc start, Vector3dc a, Vector3dc b, Vector3dc end, int sockets) {
        this(in, out, new double[] {
            start.x(), start.y(), start.z(), a.x(), a.y(), a.z(),
            b.x(), b.y(), b.z(), end.x(), end.y(), end.z()
        }, sockets);
        if (!valid(in, out, points)) throw new IllegalArgumentException("Invalid rail curve");
    }

    private FlexSpan(Direction in, Direction out, double[] points, int sockets) {
        this.sockets = sockets;
        this.in = in;
        this.out = out;
        this.points = points;
    }

    int sockets() { return sockets; }
    public boolean angled() { return sockets != 0; }
    public boolean crossing() { return (sockets & RailAngles.CROSS) != 0; }
    /** Select the alternate bed or a steered junction route without changing the saved centreline. */
    FlexSpan path(long pos, Direction entry, Direction exit) {
        if (!crossing() || entry == in && exit == out || entry == out && exit == in) return this;
        return RailAngles.span(pos, entry, exit, sockets);
    }

    FlexSpan other(long pos) {
        Direction side = Direction.of(-in.dz, 0, in.dx);
        return path(pos, side, side.opposite());
    }

    public Direction in() { return in; }
    public Direction out() { return out; }

    /** Keep a malformed or transplanted save from placing a train far away from its owning rail. */
    boolean near(long owner) {
        double x = BlockPos.x(owner) + .5, y = BlockPos.y(owner) + .5, z = BlockPos.z(owner) + .5;
        // A ramp can meet a socket one block above its owner. Allow the extra fractional
        // offset between the smooth grade and its supporting steps on both sides of a joint.
        for (int i = 0; i < 12; i += 3) {
            if (Math.abs(points[i] - x) > 2 || Math.abs(points[i + 1] - y) > 2
                    || Math.abs(points[i + 2] - z) > 2) return false;
        }
        return drivable(points) && (!angled() || RailAngles.valid(sockets, in, out) && RailAngles.fits(owner, sockets, in, out, points));
    }

    private static boolean valid(Direction in, Direction out, double[] p) {
        if (in == null || out == null || in.dy != 0 || out.dy != 0 || in == out) return false;
        for (double value : p) if (!Double.isFinite(value)) return false;
        return Math.hypot(p[9] - p[0], p[11] - p[2]) > 1e-8;
    }

    /** A proposed curve can be sampled for planning before it is accepted for a rail. */
    private static boolean drivable(double[] p) {
        double x = p[9] - p[0], z = p[11] - p[2];
        double length = Math.hypot(x, z);
        if (length > 2) return false;
        // Each control edge goes forward along the chord. Bounding its vertical component
        // bounds every weighted derivative, even when loading malformed or outdated data.
        for (int i = 0; i < 9; i += 3) {
            double forward = (p[i + 3] - p[i]) * x + (p[i + 5] - p[i + 2]) * z;
            if (forward < 0 || Math.abs(p[i + 4] - p[i + 1]) * length > 2 * forward) return false;
        }
        return true;
    }

    // Four XYZ controls followed by the entry and exit sockets. Preserve full precision at chunk edges.
    double[] encode() {
        var data = Arrays.copyOf(points, angled() ? 15 : 14);
        if (angled()) data[14] = sockets;
        data[12] = in.ordinal();
        data[13] = out.ordinal();
        return data;
    }

    @Nullable
    static FlexSpan decode(@Nullable double[] data) {
        if (data == null || data.length != 14 && data.length != 15) return null;
        int sockets = data.length == 15 ? (int) data[14] : 0;
        if (data.length == 15 && (sockets == 0 || data[14] != sockets)) return null;
        int i = (int) data[12], j = (int) data[13];
        if (i != data[12] || j != data[13] || i < 0 || i >= Direction.ALL.length
                || j < 0 || j >= Direction.ALL.length) return null;
        Direction in = Direction.ALL[i], out = Direction.ALL[j];
        var points = Arrays.copyOf(data, 12);
        return valid(in, out, points) && drivable(points) && RailAngles.valid(sockets, in, out)
            ? new FlexSpan(in, out, points, sockets) : null;
    }

    /** A sample follows the same cubic for rails, preview, collision checks and movement. */
    public WagonPose sample(double t) {
        return sample(t, in);
    }

    /** Travel time runs from the indicated entry toward the other socket, in either direction. */
    public WagonPose sample(double t, Direction entry) {
        boolean reverse = backwards(entry);
        return pose(reverse ? 1 - t : t, reverse);
    }

    private boolean backwards(Direction entry) {
        if (entry != in && entry != out) throw new IllegalArgumentException("Not a socket of this rail");
        return entry == out;
    }

    /** Evaluate equal and opposite phases at exactly the same parameter. */
    WagonPose travel(Direction entry, double phase) {
        boolean reverse = entry == out;
        double distance = phase / (2.0 * Wagon.HALF);
        return pose(reverse ? .5 - distance : .5 + distance, reverse);
    }

    private WagonPose pose(double at, boolean reverse) {
        double t = Math.clamp(at, 0, 1);
        double u = 1 - t;
        double dx = slope(0, t, u), dy = slope(1, t, u), dz = slope(2, t, u);
        double horizontal = Math.hypot(dx, dz);
        if (horizontal < 1e-10) {
            // A repeated endpoint handle still has the heading of the next distinct point.
            int a = t == 1 ? 3 : 0;
            int b = t == 0 ? 6 : 9;
            dx = points[b] - points[a];
            dy = points[b + 1] - points[a + 1];
            dz = points[b + 2] - points[a + 2];
            horizontal = Math.hypot(dx, dz);
            if (horizontal < 1e-10) {
                dx = points[9] - points[0];
                dy = points[10] - points[1];
                dz = points[11] - points[2];
                horizontal = Math.hypot(dx, dz);
            }
        }
        double sign = reverse ? -1 : 1;
        return new WagonPose(position(0, t, u), position(1, t, u), position(2, t, u),
            sign * dx / horizontal, sign * dz / horizontal, sign * Math.atan2(dy, horizontal));
    }

    private double position(int i, double t, double u) {
        // Work relative to the first point to retain precision at large world coordinates.
        if (t == 1) return points[i + 9];
        double start = points[i];
        return start + t * (3 * u * u * (points[i + 3] - start)
            + 3 * u * t * (points[i + 6] - start) + t * t * (points[i + 9] - start));
    }

    /** The derivative divided by three, since only the direction is needed. */
    private double slope(int i, double t, double u) {
        return u * u * (points[i + 3] - points[i])
            + 2 * t * u * (points[i + 6] - points[i + 3]) + t * t * (points[i + 9] - points[i + 6]);
    }

    public Vector3d point(double t) { return point(t, in); }

    public Vector3d point(double t, Direction entry) {
        double at = Math.clamp(backwards(entry) ? 1 - t : t, 0, 1);
        double u = 1 - at;
        return new Vector3d(position(0, at, u), position(1, at, u), position(2, at, u));
    }

    public Vector3d tangent(double t) { return tangent(t, in); }

    public Vector3d tangent(double t, Direction entry) {
        boolean reverse = backwards(entry);
        double at = Math.clamp(reverse ? 1 - t : t, 0, 1);
        double u = 1 - at;
        var v = new Vector3d(slope(0, at, u), slope(1, at, u), slope(2, at, u));
        if (v.lengthSquared() > 1e-20) return v.normalize(reverse ? -1 : 1);
        var p = pose(at, reverse);
        double cos = Math.cos(p.pitch());
        return v.set(p.dx() * cos, Math.sin(p.pitch()), p.dz() * cos);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof FlexSpan span && span.in == in && span.out == out
            && sockets == span.sockets && Arrays.equals(points, span.points);
    }

    @Override
    public int hashCode() {
        return (31 * in.ordinal() + out.ordinal()) * 31 + Arrays.hashCode(points) + 961 * sockets;
    }
}
