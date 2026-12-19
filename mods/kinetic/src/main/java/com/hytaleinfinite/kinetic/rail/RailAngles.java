package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Encode a 45 degree offset from a rail socket in two bits. The socket is still its routing key.
 * A diagonal joint has to agree on both the key and the actual neighbour, in both directions. */
final class RailAngles {
    static final int CROSS = 1 << 12;
    private RailAngles() {}

    static int sockets(@Nullable FlexSpan span) { return span == null ? 0 : span.sockets(); }

    static int forSide(Direction side, int dx, int dz) {
        if (side.dy != 0 || dx * side.dx + dz * side.dz != 1 || Math.abs(dx) > 1 || Math.abs(dz) > 1)
            throw new IllegalArgumentException("Direction is outside this rail socket");
        int turn = side.dx * dz - side.dz * dx;
        return (turn == 0 ? 0 : turn > 0 ? 1 : 2) << (2 * side.ordinal());
    }

    static int turn(int sockets, Direction side) {
        int value = (sockets >>> (2 * side.ordinal())) & 3;
        return value == 2 ? -1 : value;
    }

    static int dx(int sockets, Direction side) { return side.dx - side.dz * turn(sockets, side); }
    static int dz(int sockets, Direction side) { return side.dz + side.dx * turn(sockets, side); }

    static boolean valid(int sockets, Direction in, Direction out) {
        if (sockets == 0) return true;
        if ((sockets & ~0x1ff0) != 0 || in == null || out == null || in.dy != 0 || out.dy != 0
                || turn(sockets, in) == 0 && turn(sockets, out) == 0) return false;
        boolean cross = (sockets & CROSS) != 0;
        for (var side : TrackRoute.SIDES) {
            int turn = turn(sockets, side);
            if (turn == 3 || !cross && side != in && side != out && turn != 0) return false;
            if (cross && (turn != turn(sockets, side.opposite()) || turn != 0 && turn != turn(sockets, in))) return false;
        }
        return cross ? in == out.opposite() : dx(sockets, in) != dx(sockets, out) || dz(sockets, in) != dz(sockets, out);
    }

    static boolean fits(long pos, int sockets, Direction in, Direction out, double[] points) {
        return fits(pos, sockets, in, points, 0) && fits(pos, sockets, out, points, 9);
    }

    private static boolean fits(long pos, int sockets, Direction side, double[] p, int i) {
        return p[i] == BlockPos.x(pos) + .5 + .5 * dx(sockets, side)
            && p[i + 1] == BlockPos.y(pos) + .5 && p[i + 2] == BlockPos.z(pos) + .5 + .5 * dz(sockets, side);
    }

    static int layout(@Nullable FlexSpan span) {
        if (span == null || !span.crossing()) return 0;
        int east = turn(span.sockets(), Direction.EAST), north = turn(span.sockets(), Direction.NORTH);
        return east != 0 && north != 0 ? 5 : east > 0 ? 1 : east < 0 ? 2 : north > 0 ? 3 : 4;
    }

    @Nullable static FlexSpan crossing(long pos, int mode) {
        if (mode == 0) return null;
        Direction main = mode <= 2 ? Direction.EAST : Direction.NORTH;
        int rotation = mode == 2 || mode == 4 ? -1 : 1;
        int sockets = CROSS;
        for (var side : TrackRoute.SIDES) {
            if (mode != 5 && side.axis() != main.axis()) continue;
            sockets |= forSide(side, side.dx - rotation * side.dz, side.dz + rotation * side.dx);
        }
        return span(pos, main.opposite(), main, sockets);
    }

    static boolean curves(Rail rail, Direction in, Direction out) {
        if (rail.layered()) {
            var path = rail.flex().path(0, in, out);
            return in != out.opposite() || path.tangent(0, in).dot(path.tangent(1, in)) < .99999;
        }
        if (!AngledTrack.angled(rail)) return rail.flex() != null || in != out.opposite();
        int sockets = rail.flex().sockets();
        return dx(sockets, in) != -dx(sockets, out) || dz(sockets, in) != -dz(sockets, out);
    }

    // Every angled shape is a rotation or reflection of one of these four paths.
    private static final double DIAGONAL = Math.sqrt(2);
    private static final double SHALLOW = arc(-1, 0, 1, 1);
    private static final double TIGHT = arc(-1, 0, -1, 1);
    private static final double QUARTER = arc(-1, 0, 0, 1);

    static double length(Rail rail, Direction in, Direction out) {
        if (!AngledTrack.angled(rail)) return 1;
        int sockets = rail.flex().sockets();
        int dot = dx(sockets, in) * dx(sockets, out) + dz(sockets, in) * dz(sockets, out);
        if (turn(sockets, in) == 0 ^ turn(sockets, out) == 0) return dot < 0 ? SHALLOW : TIGHT;
        return (turn(sockets, in) == 0 ? 1 : DIAGONAL) * (dot == 0 ? QUARTER : 1);
    }

    private static double arc(int x0, int z0, int x1, int z1) {
        double handle = x0 * x1 + z0 * z1 >= 0 ? .55 : 1.0 / 3;
        double distance = 0, x = x0 * .5, z = z0 * .5;
        for (int i = 1; i <= 64; i++) {
            double t = i / 64.0, u = 1 - t;
            double a = u * u * (u + 3 * handle * t) * .5;
            double b = t * t * (t + 3 * handle * u) * .5;
            double nx = a * x0 + b * x1, nz = a * z0 + b * z1;
            distance += Math.hypot(nx - x, nz - z);
            x = nx;
            z = nz;
        }
        return distance;
    }

    static FlexSpan span(long pos, Direction in, Direction out, int sockets) {
        var center = new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
        var first = new Vector3d(dx(sockets, in), 0, dz(sockets, in)).mul(.5);
        var last = new Vector3d(dx(sockets, out), 0, dz(sockets, out)).mul(.5);
        // A straight runs at uniform speed. Turn tangents meet the next straight exactly.
        double handle = first.dot(last) >= 0 ? .55 : 1.0 / 3;
        return new FlexSpan(in, out, new Vector3d(center).add(first), new Vector3d(center).fma(handle, first),
            new Vector3d(center).fma(handle, last), new Vector3d(center).add(last), sockets);
    }
}
