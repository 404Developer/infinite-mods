package com.hytaleinfinite.kinetic.elevator;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.joml.Vector3d;

/** Unit face boundaries in world coordinates. Each stroke is one stationary, crossed pair of ribbons. */
final class GlueLines {
    private static final Direction[] AXES = {Direction.EAST, Direction.UP, Direction.SOUTH};
    private static final double LIFT = 1.0 / 64;
    static final int MAX_STROKES = 768;

    record Stroke(int axis, int length, double x, double y, double z) {
        double distanceSquared(Vector3d eye) {
            return eye.distanceSquared(x, y, z);
        }
    }

    private GlueLines() {}

    /** A join crosses a shared face. Trace its exposed rim, never the bounding box of a sparse group. */
    static List<Stroke> joints(List<Bonds.Face> faces, Vector3d eye) {
        if (faces.isEmpty()) return List.of();
        var planes = new LongOpenHashSet[]{new LongOpenHashSet(), new LongOpenHashSet(), new LongOpenHashSet()};
        for (var face : faces) {
            long a = face.a(), b = face.b();
            int normal = BlockPos.x(a) != BlockPos.x(b) ? 0 : BlockPos.y(a) != BlockPos.y(b) ? 1 : 2;
            planes[normal].add(b);
        }
        var lines = new ArrayList<Stroke>();
        for (int normal = 0; normal < 3; normal++) {
            var plane = planes[normal];
            for (var it = plane.iterator(); it.hasNext();) {
                long cell = it.nextLong();
                for (var side : Direction.ALL) {
                    if (side.axis() == normal || plane.contains(BlockPos.offset(cell, side))) continue;
                    // Omit interior edges and emit each uninterrupted straight run from its low end only.
                    int axis = 3 - normal - side.axis();
                    Direction along = AXES[axis];
                    if (rim(plane, BlockPos.offset(cell, along.opposite()), side)) continue;
                    int length = 1;
                    for (long next = BlockPos.offset(cell, along); rim(plane, next, side); next = BlockPos.offset(next, along)) {
                        length++;
                    }
                    var start = corner(cell);
                    int s = side.axis();
                    start.setComponent(s, start.get(s) + (side.sign() > 0 ? 1 + LIFT : -LIFT));
                    run(lines, start, axis, length);
                }
            }
        }
        if (lines.size() <= MAX_STROKES) return lines;
        // Pathological fields of tiny, separate bonds must not flood a single player's connection.
        lines.sort(Comparator.comparingDouble((Stroke line) -> line.distanceSquared(eye))
            .thenComparingDouble(Stroke::x).thenComparingDouble(Stroke::y).thenComparingDouble(Stroke::z)
            .thenComparingInt(Stroke::axis));
        return lines.subList(0, MAX_STROKES);
    }

    private static boolean rim(LongOpenHashSet plane, long cell, Direction side) {
        return plane.contains(cell) && !plane.contains(BlockPos.offset(cell, side));
    }

    /** Clip the twelve edges of a proposed selection to visible unit segments, even for a long carriage. */
    static List<Stroke> selection(long a, long b, Vector3d eye) {
        var low = corner(a).min(corner(b));
        var high = corner(a).max(corner(b)).add(1, 1, 1);
        var lines = new ArrayList<Stroke>();
        for (int axis = 0; axis < 3; axis++) {
            int u = (axis + 1) % 3, v = (axis + 2) % 3;
            for (int corner = 0; corner < 4; corner++) {
                var start = new Vector3d(low);
                start.setComponent(u, (corner & 1) == 0 ? low.get(u) - LIFT : high.get(u) + LIFT);
                start.setComponent(v, (corner & 2) == 0 ? low.get(v) - LIFT : high.get(v) + LIFT);
                double du = eye.get(u) - start.get(u), dv = eye.get(v) - start.get(v);
                double span = Bonds.VIEW_RANGE * Bonds.VIEW_RANGE - du * du - dv * dv;
                if (span < 0) continue;
                double reach = Math.sqrt(span);
                double first = Math.max(low.get(axis), Math.ceil(eye.get(axis) - reach - .5));
                double last = Math.min(high.get(axis), Math.floor(eye.get(axis) + reach + .5));
                start.setComponent(axis, first);
                run(lines, start, axis, (int) (last - first));
            }
        }
        return lines;
    }

    private static Vector3d corner(long pos) {
        return new Vector3d(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private static void run(List<Stroke> lines, Vector3d start, int axis, int length) {
        while (length > 0) {
            int n = length >= 16 ? 16 : length >= 4 ? 4 : 1;
            double next = start.get(axis) + n;
            start.setComponent(axis, next - n * .5);
            lines.add(new Stroke(axis, n, start.x, start.y, start.z));
            start.setComponent(axis, next);
            length -= n;
        }
    }
}
