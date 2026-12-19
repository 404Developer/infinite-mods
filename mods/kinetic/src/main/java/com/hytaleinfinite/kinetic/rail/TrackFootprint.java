package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.TrackBeds.Bed;
import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleFunction;
import java.util.function.LongPredicate;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;

/** World-space strips between consecutive sleeper ends. Touching a neighbour at an edge is legal. */
final class TrackFootprint {
    private static final double EPS = 1e-7;
    private static final double HEIGHT = 4 / 32.0;
    private final List<Strip> strips = new ArrayList<>();
    private final double width;

    private TrackFootprint(int gauge) {
        width = halfWidth(gauge);
    }

    static double halfWidth(int gauge) {
        return switch (gauge) {
            case COMPACT -> 11 / 32.0;
            case STANDARD -> 32 / 32.0;
            case WIDE -> 44 / 32.0;
            default -> throw new IllegalArgumentException("Unknown track gauge");
        };
    }

    static TrackFootprint single(Bed bed) {
        var shape = new TrackFootprint(bed.gauge());
        if (bed.span() != null) {
            shape.ribbon(8, t -> bed.span().sample(t), shape.width, -shape.width);
            if (bed.span().crossing()) {
                var other = bed.span().other(bed.pos());
                double width = halfWidth(bed.span().otherGauge(bed.gauge()));
                shape.ribbon(8, t -> other.sample(t), width, -width);
            }
        } else {
            if (bed.kind() != CURVE) shape.straight(bed);
            if (bed.kind() == CROSSING) {
                shape.straight(new Bed(bed.pos(), bed.gauge(), STRAIGHT, bed.right(), bed.front().opposite(), null));
            }
            if (bed.kind() == CURVE || bed.kind() == SWITCH) {
                var from = bed.kind() == CURVE ? bed.front() : bed.front().opposite();
                // The tight inside edge ends at the pivot. The outside timbers run out to
                // radius 27, 48 or 60 texels. Broad turnouts have a plate on both approaches.
                int hand = bed.front().dx * bed.right().dz - bed.front().dz * bed.right().dx;
                double sign = bed.kind() == CURVE ? 1 : -hand;
                shape.ribbon(12, t -> WagonPose.arc(bed.pos(), from, bed.right(), .5, t - .5),
                    sign * shape.width, -sign * Math.min(shape.width, .5));
                if (bed.gauge() != COMPACT) {
                    shape.plate(bed, from);
                    if (bed.kind() == SWITCH) shape.plate(bed, bed.front());
                }
            }
        }
        return shape;
    }

    static TrackFootprint sweep(Bed corner, int index) {
        var shape = new TrackFootprint(corner.gauge());
        shape.ribbon(5, t -> WagonPose.arc(corner.pos(), corner.front(), corner.right(), 2.5,
            (index + t - .5) / 5), shape.width, -shape.width);
        return shape;
    }

    private void straight(Bed bed) {
        boolean ramp = bed.kind() == RAMP;
        ribbon(ramp ? 8 : 1, t -> {
            Direction d = bed.front();
            return new WagonPose(x(bed.pos()) + .5 + d.dx * (t - .5),
                y(bed.pos()) + .5 + (ramp ? t : 0),
                z(bed.pos()) + .5 + d.dz * (t - .5), d.dx, d.dz, 0);
        }, width, -width);
    }

    private void plate(Bed bed, Direction from) {
        var right = bed.right();
        var p = new Vector3d(x(bed.pos()) + .5 + .5 * (from.dx + right.dx),
            y(bed.pos()) + HEIGHT, z(bed.pos()) + .5 + .5 * (from.dz + right.dz));
        double size = (bed.gauge() == STANDARD ? 16 : 31) / 32.0;
        var a = new Vector3d(p).add(from.dx * size, 0, from.dz * size);
        var b = new Vector3d(p).add(right.dx * size, 0, right.dz * size);
        strips.add(new Strip(p, a, new Vector3d(a).add(right.dx * size, 0, right.dz * size), b));
    }

    private void ribbon(int cuts, DoubleFunction<WagonPose> path, double left, double right) {
        Vector3d a = null, b = null;
        for (int i = 0; i <= cuts; i++) {
            WagonPose pose = path.apply((double) i / cuts);
            var c = pose.center(left, HEIGHT - .5, 0, Direction.NORTH);
            var d = pose.center(right, HEIGHT - .5, 0, Direction.NORTH);
            if (i != 0) strips.add(new Strip(a, b, d, c));
            a = c;
            b = d;
        }
    }

    /** Include overhang into a bordering chunk, while allowing a rail to end on its seam. */
    boolean loaded(LongPredicate available) {
        for (var s : strips) {
            int x0 = (int) Math.floor(-s.max(-1, 0) + EPS), x1 = (int) Math.floor(s.max(1, 0) - EPS);
            int z0 = (int) Math.floor(-s.max(0, -1) + EPS), z1 = (int) Math.floor(s.max(0, 1) - EPS);
            int y0 = (int) Math.floor(Math.min(s.a.y, s.c.y)), y1 = (int) Math.floor(Math.max(s.a.y, s.c.y));
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    if (!available.test(pack(x, y0, z)) || y1 != y0 && !available.test(pack(x, y1, z))) return false;
                }
            }
        }
        return true;
    }

    boolean intersects(TrackFootprint other) {
        for (var a : strips) {
            for (var b : other.strips) {
                if (a.intersects(b)) return true;
            }
        }
        return false;
    }

    /** Project both quadrilaterals onto the normal of each edge. Flat stacked tracks stay independent. */
    private record Strip(Vector3d a, Vector3d b, Vector3d c, Vector3d d) {
        boolean intersects(Strip s) {
            return Math.min(a.y, c.y) < Math.max(s.a.y, s.c.y) + HEIGHT - EPS
                && Math.min(s.a.y, s.c.y) < Math.max(a.y, c.y) + HEIGHT - EPS
                && !separates(s) && !s.separates(this);
        }

        private boolean separates(Strip s) {
            return gap(s, a, b) || gap(s, b, c) || gap(s, c, d) || gap(s, d, a);
        }

        private boolean gap(Strip s, Vector3d start, Vector3d end) {
            double x = end.z - start.z, z = start.x - end.x;
            if (Math.abs(x) + Math.abs(z) < EPS) return false;
            return max(x, z) + s.max(-x, -z) <= EPS || max(-x, -z) + s.max(x, z) <= EPS;
        }

        private double max(double x, double z) {
            return Math.max(Math.max(a.x * x + a.z * z, b.x * x + b.z * z),
                Math.max(c.x * x + c.z * z, d.x * x + d.z * z));
        }
    }
}
