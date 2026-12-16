package com.hytaleinfinite.kinetic.elevator;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Surface edges in world coordinates. Each stroke is a stationary crossed pair of ribbons. */
final class GlueLines {
    private static final Direction[] AXES = {Direction.EAST, Direction.UP, Direction.SOUTH};
    // Both ends of each ribbon extend .04 blocks past the unit grid to meet at the raised corners.
    static final double LIFT = 1.0 / 32;
    static final int MAX_STROKES = 768;

    record Stroke(int axis, int length, double x, double y, double z, boolean perimeter) {
        double distanceSquared(Vector3d eye) {
            return eye.distanceSquared(x, y, z);
        }

        Stroke unit(int i) {
            if (length == 1) return this;
            double d = i + .5 - length * .5;
            return new Stroke(axis, 1, axis == 0 ? x + d : x, axis == 1 ? y + d : y, axis == 2 ? z + d : z, perimeter);
        }
    }

    private GlueLines() {}

    /** A face records a positive-axis bond. Its two endpoints contribute to the outside surface. */
    static List<Stroke> joints(List<Bonds.Face> faces, Vector3d eye) {
        if (faces.isEmpty()) return List.of();
        var links = new Long2ByteOpenHashMap(faces.size());
        for (var face : faces) {
            long a = face.a(), b = face.b();
            int axis = BlockPos.x(a) != BlockPos.x(b) ? 0 : BlockPos.y(a) != BlockPos.y(b) ? 1 : 2;
            Direction side = AXES[axis];
            links.put(a, (byte) (links.get(a) | 1 << side.ordinal()));
            links.put(b, (byte) (links.get(b) | 1 << side.opposite().ordinal()));
        }
        return surface(links.keySet(), links, eye);
    }

    /** Before the second click there are no joins to display, only the proposed outline. */
    static List<Stroke> selection(LongSet cells, Vector3d eye) {
        return surface(cells, null, eye);
    }

    private enum Edge {
        CORNER(1), NOTCH(-1), DIVIDE(0), JOIN(0);

        final int shift;
        Edge(int shift) { this.shift = shift; }
    }

    private static List<Stroke> surface(LongSet cells, @Nullable Long2ByteOpenHashMap links, Vector3d eye) {
        var out = new Strokes(eye);
        for (var it = cells.iterator(); it.hasNext();) {
            long cell = it.nextLong();
            // Dense builds have many interior blocks. A known bond already rules out exposure.
            int mask = links == null ? 0 : links.get(cell);
            for (var face : Direction.ALL) {
                if ((mask & 1 << face.ordinal()) != 0 || cells.contains(BlockPos.offset(cell, face))) continue;
                for (var side : Direction.ALL) {
                    if (face.axis() == side.axis() || face.axis() > side.axis() && side.sign() < 0) continue;
                    Edge edge = edge(cells, links, cell, face, side);
                    if (edge == null) continue;
                    int axis = 3 - face.axis() - side.axis();
                    Direction along = AXES[axis];
                    // Only the lowest cell owns a straight run of edges with this exact profile.
                    if (edgeAt(cells, links, BlockPos.offset(cell, along.opposite()), face, side) == edge) continue;
                    int length = 1;
                    for (long p = BlockPos.offset(cell, along); edgeAt(cells, links, p, face, side) == edge;
                            p = BlockPos.offset(p, along)) length++;
                    var start = corner(cell);
                    shift(start, face, LIFT);
                    shift(start, side, edge.shift * LIFT);
                    if (links == null) out.clipped(start, axis, length);
                    else out.run(start, axis, length, edge != Edge.JOIN);
                }
            }
        }
        return out.result();
    }

    @Nullable
    private static Edge edgeAt(LongSet cells, @Nullable Long2ByteOpenHashMap links, long cell,
                               Direction face, Direction side) {
        if (!cells.contains(cell) || cells.contains(BlockPos.offset(cell, face))) return null;
        return edge(cells, links, cell, face, side);
    }

    /** Inspect the other two cells at this edge of an exposed face. A step up and a step down
     * both need a bright rim. Two coplanar faces share a fine line only if actually bonded. */
    @Nullable
    private static Edge edge(LongSet cells, @Nullable Long2ByteOpenHashMap links, long cell,
                             Direction face, Direction side) {
        long adjacent = BlockPos.offset(cell, side);
        boolean raised = cells.contains(BlockPos.offset(adjacent, face));
        if (!raised && cells.contains(adjacent)) {
            if (side.sign() < 0 || links == null) return null;
            return (links.get(cell) & 1 << side.ordinal()) != 0 ? Edge.JOIN : Edge.DIVIDE;
        }
        // Two perpendicular faces meet here. Emit once, shifted into the open quadrant.
        // A diagonal contact has two such quadrants and each touching block owns one.
        if (face.axis() > side.axis()) return null;
        return raised ? Edge.NOTCH : Edge.CORNER;
    }

    private static void shift(Vector3d start, Direction side, double lift) {
        int axis = side.axis();
        start.setComponent(axis, start.get(axis) + (side.sign() > 0 ? 1 + lift : -lift));
    }

    /** A filled cuboid needs only its twelve outside edges. */
    static List<Stroke> selection(long a, long b, Vector3d eye) {
        var low = corner(a).min(corner(b));
        var high = corner(a).max(corner(b)).add(1, 1, 1);
        var out = new Strokes(eye);
        for (int axis = 0; axis < 3; axis++) {
            int u = (axis + 1) % 3, v = (axis + 2) % 3;
            for (int corner = 0; corner < 4; corner++) {
                var start = new Vector3d(low);
                start.setComponent(u, (corner & 1) == 0 ? low.get(u) - LIFT : high.get(u) + LIFT);
                start.setComponent(v, (corner & 2) == 0 ? low.get(v) - LIFT : high.get(v) + LIFT);
                out.clipped(start, axis, (int) (high.get(axis) - low.get(axis)));
            }
        }
        return out.result();
    }

    /** Give the gold preview priority without hiding the rest of a long green edge. */
    static List<Stroke> uncovered(List<Stroke> saved, List<Stroke> pending, Vector3d eye) {
        if (pending.isEmpty() || saved.isEmpty()) return saved;
        var covered = new HashSet<Stroke>();
        for (var line : pending) {
            for (int i = 0; i < line.length; i++) covered.add(line.unit(i));
        }
        var out = new Strokes(eye);
        for (var line : saved) {
            if (!line.perimeter) {
                out.add(line);
                continue;
            }
            int first = 0;
            for (int i = 0; i <= line.length; i++) {
                if (i < line.length && !covered.contains(line.unit(i))) continue;
                if (first == 0 && i == line.length) out.add(line);
                else if (first < i) {
                    var start = new Vector3d(line.x, line.y, line.z);
                    start.setComponent(line.axis, start.get(line.axis) - line.length * .5 + first);
                    out.run(start, line.axis, i - first, true);
                }
                first = i + 1;
            }
        }
        return out.result();
    }

    private static Vector3d corner(long pos) {
        return new Vector3d(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** Keep memory and network traffic bounded in fields of many small assemblies. */
    private static final class Strokes {
        private final Vector3d eye;
        private final List<Stroke> lines = new ArrayList<>();
        private PriorityQueue<Stroke> closest;

        Strokes(Vector3d eye) {
            this.eye = eye;
        }

        void add(Stroke line) {
            if (lines.size() < MAX_STROKES) {
                lines.add(line);
                return;
            }
            if (closest == null) {
                // Discard distant, thin joins before losing any part of a silhouette.
                var worstFirst = Comparator.comparing(Stroke::perimeter)
                    .thenComparingDouble(s -> -s.distanceSquared(eye))
                    .thenComparingDouble(Stroke::x).thenComparingDouble(Stroke::y).thenComparingDouble(Stroke::z)
                    .thenComparingInt(Stroke::axis).thenComparingInt(Stroke::length);
                closest = new PriorityQueue<>(MAX_STROKES, worstFirst);
                closest.addAll(lines);
            }
            if (closest.comparator().compare(line, closest.peek()) > 0) {
                closest.poll();
                closest.add(line);
            }
        }

        List<Stroke> result() {
            return closest == null ? lines : new ArrayList<>(closest);
        }

        /** Clip by unit midpoints, leaving full-length runs wherever the preview is in view. */
        void clipped(Vector3d start, int axis, int length) {
            int u = (axis + 1) % 3, v = (axis + 2) % 3;
            double du = eye.get(u) - start.get(u), dv = eye.get(v) - start.get(v);
            double span = Bonds.VIEW_RANGE * Bonds.VIEW_RANGE - du * du - dv * dv;
            if (span < 0) return;
            double reach = Math.sqrt(span);
            double first = Math.max(start.get(axis), Math.ceil(eye.get(axis) - reach - .5));
            double last = Math.min(start.get(axis) + length, Math.floor(eye.get(axis) + reach + .5));
            start.setComponent(axis, first);
            run(start, axis, (int) (last - first), true);
        }

        void run(Vector3d start, int axis, int length, boolean perimeter) {
            while (length > 0) {
                int n = length >= 16 ? 16 : length >= 4 ? 4 : 1;
                double next = start.get(axis) + n;
                start.setComponent(axis, next - n * .5);
                add(new Stroke(axis, n, start.x, start.y, start.z, perimeter));
                start.setComponent(axis, next);
                length -= n;
            }
        }
    }
}
