package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.TrackRoute.Cell;
import com.hytaleinfinite.kinetic.rail.TrackRoute.End;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Fit a cubic between rail faces, then give each cardinal routing cell its own exact part of the curve. */
record FlexPlan(long from, long to, Direction first, Direction last, boolean reverse, boolean extend) {
    // A quarter of a circle has these tangent handles. Leave room inside the bend for the widest gauge.
    private static final double QUARTER = 4 * (Math.sqrt(2) - 1) / 3;
    private static final double MIN_RADIUS = 1.125;
    // Shorter or longer handles can move a turn off an otherwise necessary ramp cell.
    private static final double[] OFFSET_ARMS = {.4, .5, .6, .35};
    private static final double[] ELBOW_ARMS = {QUARTER, .48, .62};

    @Nullable
    static TrackRoute join(End start, End end, boolean extend, boolean sweeping) {
        int dx = x(end.pos()) - x(start.pos()), dz = z(end.pos()) - z(start.pos());
        int length = Math.abs(dx) + Math.abs(dz);
        if (length < 3 || length > TrackRoute.LIMIT || !straight(start) || !extend && !straight(end)) return null;
        boolean reverse = dx < 0 || dx == 0 && dz < 0;
        Direction first = start.sides().getFirst(), last;
        int along = dx * first.dx + dz * first.dz;
        if (Math.abs(along) == length) return null;
        if (along < 0) first = first.opposite();
        if (along == 0) {
            // Use the same side for a return even after a newly installed end is clicked first.
            if (start.sides().size() == 2) {
                if (end.sides().size() == 1) first = end.sides().getFirst();
                else if (first.sign() < 0) first = first.opposite();
            }
            last = first.opposite();
        } else if (extend) {
            // Keep a shallow offset parallel. Turn into a cross street when most of the run is sideways.
            Direction across = Direction.of(first.dx == 0 ? Integer.signum(dx) : 0, 0,
                first.dz == 0 ? Integer.signum(dz) : 0);
            boolean parallel = 2 * Math.abs(along) >= 3 * (length - Math.abs(along));
            last = parallel ? first : across;
        } else {
            last = end.sides().getFirst();
            if (dx * last.dx + dz * last.dz < 0) last = last.opposite();
        }
        if (!start.sides().contains(first) || !end.sides().contains(last.opposite())) return null;

        // Solve both orders from the same end, including ties where the line crosses a block corner.
        long a = reverse ? end.pos() : start.pos();
        long b = reverse ? start.pos() : end.pos();
        var plan = new FlexPlan(a, b, reverse ? last.opposite() : first, reverse ? first.opposite() : last,
            reverse, extend);
        if (!sweeping && y(a) == y(b) && last != first.opposite()) {
            var tight = plan.tight();
            if (tight != null) return tight;
        }
        return plan.raster();
    }

    /** Use the shortest drivable cubic between two straight approaches. Canonical order keeps
     * odd-length offsets identical when the same track is drawn from the other end. */
    @Nullable
    private TrackRoute tight() {
        int dx = x(to) - x(from), dz = z(to) - z(from);
        int startRun = dx * first.dx + dz * first.dz;
        int endRun = dx * last.dx + dz * last.dz;
        for (int size = 2; size <= Math.min(startRun, endRun); size++) {
            int before = first == last ? (startRun - size) / 2 : startRun - size;
            int after = endRun - size - (first == last ? before : 0);
            if (before + after == 0) break;
            long a = offset(from, before * first.dx, 0, before * first.dz);
            long b = offset(to, -after * last.dx, 0, -after * last.dz);
            var turn = new FlexPlan(a, b, first, last, reverse, false).raster();
            if (turn == null) continue;
            var cells = new ArrayList<Cell>(before + turn.cells().size() + after + 1);
            Direction head = reverse ? last.opposite() : first;
            Direction tail = reverse ? first.opposite() : last;
            long at = reverse ? to : from;
            for (int i = 0; i < (reverse ? after : before); i++) {
                at = offset(at, head);
                cells.add(new Cell(at, head.opposite(), head, null));
            }
            cells.addAll(turn.cells());
            at = reverse ? a : b;
            int length = (reverse ? before : after) + (extend ? 1 : 0);
            for (int i = 0; i < length; i++) {
                cells.add(new Cell(at, tail.opposite(), tail, null));
                at = offset(at, tail);
            }
            return new TrackRoute(cells, null, turn.spans());
        }
        return null;
    }

    /** Short easements at the two square joints leave a straight running line at exactly 45 degrees. */
    static TrackRoute diagonal(End start, End end, boolean extend) {
        long from = start.pos(), to = end.pos();
        int dx = x(to) - x(from), dz = z(to) - z(from), n = Math.abs(dx);
        if (n > TrackRoute.LIMIT / 2 || Math.abs(dz) > TrackRoute.LIMIT / 2)
            return new TrackRoute(java.util.List.of(), "far");
        if (n < 4 || Math.abs(dz) != n || y(from) != y(to) || !straight(start) || !extend && !straight(end))
            return new TrackRoute(java.util.List.of(), "diagonal");
        Direction first = start.sides().getFirst();
        if (dx * first.dx + dz * first.dz < 0) first = first.opposite();
        Direction last = Direction.of(Integer.signum(dx) - first.dx, 0, Integer.signum(dz) - first.dz);
        if (!start.sides().contains(first) || !end.sides().contains(last.opposite()))
            return new TrackRoute(java.util.List.of(), "diagonal");

        var a = new Vector3d(first.dx, 0, first.dz);
        var b = new Vector3d(last.dx, 0, last.dz);
        var tangent = new Vector3d(a).add(b).normalize();
        var origin = new Vector3d(x(from) + .5, y(from) + .5, z(from) + .5);
        var l = new Vector3d(a).mul(.5);
        var r = new Vector3d(dx, 0, dz).fma(-.5, b);
        double reach = Math.sqrt(2), inset = 2 - reach, h = 8.0 / 3 * Math.tan(Math.PI / 16);
        var p = new Vector3d(l).fma(reach, a).fma(inset, b);
        var q = new Vector3d(r).fma(-inset, a).fma(-reach, b);
        var enter = new Curve(l, new Vector3d(l).fma(h, a), new Vector3d(p).fma(-h, tangent), p);
        var leave = new Curve(q, new Vector3d(q).fma(h, tangent), new Vector3d(r).fma(-h, b), r);
        var line = new Curve(p, new Vector3d(p).lerp(q, 1.0 / 3), new Vector3d(p).lerp(q, 2.0 / 3), q);

        // The owner walks one face per step. The controls stay on the continuous line, including at cell corners.
        int count = 2 * n - 1;
        var cells = new ArrayList<Cell>(count + 1);
        var spans = new LinkedHashMap<Long, FlexSpan>();
        for (int i = 0; i < count; i++) {
            Curve curve = i < 2 ? enter : i >= count - 2 ? leave : line;
            int divisions = curve == line ? count - 4 : 2;
            int step = curve == line ? i - 2 : curve == enter ? i : i - (count - 2);
            double u = (double) step / divisions, v = (double) (step + 1) / divisions;
            int across = i / 2;
            int along = i + 1 - across;
            long pos = offset(from, first.dx * along + last.dx * across, 0, first.dz * along + last.dz * across);
            Direction entry = (i == 0 || i % 2 == 1 ? first : last).opposite();
            Direction exit = i % 2 == 0 && i < count - 1 ? first : last;
            cells.add(new Cell(pos, entry, exit, null));
            var left = curve.point(u).add(origin);
            var right = curve.point(v).add(origin);
            spans.put(pos, new FlexSpan(entry, exit, left, new Vector3d(left).fma(v - u, curve.handle(u)),
                new Vector3d(right).fma(u - v, curve.handle(v)), right));
        }
        if (extend) cells.add(new Cell(to, last.opposite(), last, null));
        return new TrackRoute(cells, null, spans);
    }

    /** Curves, switches and ramps keep their fixed socket geometry. */
    private static boolean straight(End end) {
        var sides = end.sides();
        return end.uphill() == null && !sides.isEmpty() && sides.getFirst().dy == 0
            && (sides.size() == 1 || sides.size() == 2 && sides.getLast() == sides.getFirst().opposite());
    }

    /** Coordinates relative to the first block centre keep rounding decisions independent of world position. */
    private record Curve(Vector3d start, Vector3d a, Vector3d b, Vector3d end) {
        Vector3d point(double t) {
            double u = 1 - t;
            return new Vector3d(start).mul(u * u * u).fma(3 * u * u * t, a).fma(3 * u * t * t, b)
                .fma(t * t * t, end);
        }

        // One third of the derivative is the tangent handle of the whole cubic.
        Vector3d handle(double t) {
            double u = 1 - t;
            return new Vector3d(a).sub(start).mul(u * u).fma(2 * u * t, new Vector3d(b).sub(a))
                .fma(t * t, new Vector3d(end).sub(b));
        }

        boolean fits() {
            Vector3d left = new Vector3d(start).fma(-2, a).add(b);
            Vector3d right = new Vector3d(a).fma(-2, b).add(end);
            for (int i = 0; i <= 64; i++) {
                double t = i / 64.0;
                Vector3d v = handle(t);
                Vector3d bend = new Vector3d(left).lerp(right, t);
                double speed = Math.hypot(v.x, v.z);
                if (speed < 1e-6 || Math.abs(v.y) > speed
                        || 2 * MIN_RADIUS * Math.abs(v.x * bend.z - v.z * bend.x) > 3 * speed * speed * speed) {
                    return false;
                }
            }
            return true;
        }
    }

    private static double elbow(double run, double other, double arm) {
        // Give the longer approach more of its own straight, avoiding a tight kink at the short end.
        return run * arm + Math.max(0, run - other) * .36;
    }

    private record Knot(double t, Vector3d point, Vector3d handle) {}

    /**
     * Along a monotone curve, horizontal distance in grid steps increases strictly from 0 to count.
     * Invert that scalar cubic. Each unit owns one cell even at exact diagonal crossings, with no
     * vanishingly short sections and no change to the underlying world-space curve.
     */
    private record Grid(int count, int reach, double arm, double tail) {
        double parameter(double distance) {
            // On a return the outward coordinate changes sign at the apex. Solve each half by symmetry.
            boolean returning = count != reach;
            if (returning && distance > count * .5) return 1 - parameter(count - distance);
            double low = 0, high = returning ? .5 : 1;
            double second = returning ? reach + tail : reach - tail;
            for (int i = 0; i < 36; i++) {
                double t = (low + high) * .5, u = 1 - t;
                double travelled = t * (3 * u * u * arm + t * (3 * u * second + t * reach));
                if (travelled < distance) low = t;
                else high = t;
            }
            return (low + high) * .5;
        }
    }

    @Nullable
    private TrackRoute raster() {
        int dx = x(to) - x(from), dz = z(to) - z(from), rise = y(to) - y(from);
        int distance = dx + Math.abs(dz);
        Vector3d start = new Vector3d(first.dx * .5, 0, first.dz * .5);
        Vector3d end = new Vector3d(dx - last.dx * .5, rise, dz - last.dz * .5);
        if (first == last.opposite()) {
            int depth = (distance + 1) / 2;
            int count = distance + 2 * depth - 1;
            if (count >= TrackRoute.LIMIT) return null;
            int outerX = x(from) + depth * first.dx, outerZ = z(from) + depth * first.dz;
            long far = pack(outerX, y(from), outerZ);
            if (x(far) != outerX || z(far) != outerZ) return null;
            // The middle of a symmetric cubic reaches three quarters of its handle length.
            double arm = (depth - .5) * 4 / 3;
            return fit(start, end, new Grid(count, distance, arm, arm));
        }
        double run = (end.x - start.x) * first.dx + (end.z - start.z) * first.dz;
        double tail = (end.x - start.x) * last.dx + (end.z - start.z) * last.dz;
        boolean offset = first == last;
        if (run < 1.5 || tail < 1.5) return null;
        for (double arm : offset ? OFFSET_ARMS : ELBOW_ARMS) {
            double a = offset ? run * arm : elbow(run, tail, arm);
            double b = offset ? a : elbow(tail, run, arm);
            TrackRoute route = fit(start, end, new Grid(distance - 1, distance - 1, a, b));
            if (route != null) return route;
        }
        return null;
    }

    @Nullable
    private TrackRoute fit(Vector3d start, Vector3d end, Grid grid) {
        int dx = x(to) - x(from), dz = z(to) - z(from), rise = y(to) - y(from);
        int count = grid.count;
        if (Math.abs(rise) > count) return null;
        var curve = new Curve(start, new Vector3d(start).add(first.dx * grid.arm, 0, first.dz * grid.arm),
            new Vector3d(end).sub(last.dx * grid.tail, 0, last.dz * grid.tail), end);
        if (!curve.fits()) return null;

        var cuts = new Knot[count + 1];
        var steps = new Direction[count + 1];
        int px = 0, pz = 0;
        for (int i = 0; i <= count; i++) {
            double t = i == 0 ? 0 : i == count ? 1 : grid.parameter(i);
            cuts[i] = new Knot(t, curve.point(t), curve.handle(t));
            // At mid-step the two distances sum to i + 1. Round once to avoid diagonal hops.
            int nx = dx, nz = dz;
            if (i < count) {
                var mid = curve.point(grid.parameter(i + .5));
                // Resolve a corner hit consistently, including the small error of the parameter search.
                int across = (int) Math.round(Math.abs(first.dx == 0 ? mid.x : mid.z) + 1e-8);
                int along = first == last.opposite() && 2 * i >= count
                    ? count - i - grid.reach + across : i + 1 - across;
                nx = first.dx == 0 ? across * Integer.signum(dx) : along * first.dx;
                nz = first.dz == 0 ? across * Integer.signum(dz) : along * first.dz;
            }
            steps[i] = Direction.of(nx - px, 0, nz - pz);
            if (steps[i] == null) return null;
            px = nx;
            pz = nz;
        }
        if (steps[0] != first || steps[count] != last) return null;
        int[] height = grades(cuts, steps, rise);
        if (height == null) return null;
        return route(cuts, steps, height);
    }

    private TrackRoute route(Knot[] cuts, Direction[] steps, int[] height) {
        int count = cuts.length - 1;
        var cells = new ArrayList<Cell>(count + (extend ? 1 : 0));
        var spans = new LinkedHashMap<Long, FlexSpan>();
        Vector3d origin = new Vector3d(x(from) + .5, y(from) + .5, z(from) + .5);
        int px = x(reverse ? to : from);
        int pz = z(reverse ? to : from);
        for (int k = 0; k < count; k++) {
            int i = reverse ? count - 1 - k : k;
            Direction entry = reverse ? steps[i + 1] : steps[i].opposite();
            Direction exit = reverse ? steps[i].opposite() : steps[i + 1];
            px -= entry.dx;
            pz -= entry.dz;
            int bottom = y(from) + Math.min(height[i], height[i + 1]);
            long pos = pack(px, bottom, pz);
            Direction uphill = height[i] == height[i + 1] ? null
                : height[i] < height[i + 1] ? steps[i] : steps[i].opposite();
            cells.add(new Cell(pos, entry, exit, uphill));
            // Scaling the derivative handles by the subinterval preserves the exact cubic in either order.
            Knot left = cuts[reverse ? i + 1 : i], right = cuts[reverse ? i : i + 1];
            double dt = right.t - left.t;
            var p = new Vector3d(left.point).add(origin);
            var q = new Vector3d(right.point).add(origin);
            spans.put(pos, new FlexSpan(entry, exit, p, new Vector3d(p).fma(dt, left.handle),
                new Vector3d(q).fma(-dt, right.handle), q));
        }
        if (extend) {
            Direction finish = reverse ? first.opposite() : last;
            cells.add(new Cell(reverse ? from : to, finish.opposite(), finish, null));
        }
        return new TrackRoute(cells, null, spans);
    }

    /** Choose the legal ramp cells nearest the continuous grade. A turn can never change joint height. */
    @Nullable
    private static int[] grades(Knot[] cuts, Direction[] steps, int rise) {
        int[] heights = new int[cuts.length];
        if (rise == 0) return heights;
        int levels = Math.abs(rise);
        boolean[][] climb = new boolean[cuts.length][levels + 1];
        double[] error = new double[levels + 1];
        Arrays.fill(error, Double.POSITIVE_INFINITY);
        error[0] = 0;
        // Work backwards through the heights so each cost still refers to the preceding joint.
        // The choice at each joint can stay flat or step up once, with a bounded offset from the rail.
        for (int i = 1; i < cuts.length; i++) {
            boolean straight = steps[i - 1] == steps[i];
            double ideal = Math.abs(cuts[i].point.y);
            for (int h = levels; h >= 0; h--) {
                if (straight && h > 0 && error[h - 1] < error[h]) {
                    error[h] = error[h - 1];
                    climb[i][h] = true;
                }
                double off = h - ideal;
                error[h] = Math.abs(off) > .75 ? Double.POSITIVE_INFINITY : error[h] + off * off;
            }
        }
        if (!Double.isFinite(error[levels])) return null;
        for (int i = heights.length - 1; i > 0; i--) {
            heights[i] = Integer.signum(rise) * levels;
            if (climb[i][levels]) levels--;
        }
        return heights;
    }
}
