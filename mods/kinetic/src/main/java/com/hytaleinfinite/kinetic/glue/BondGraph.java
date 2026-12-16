package com.hytaleinfinite.kinetic.glue;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.glue.Bonds.*;

/** One reciprocal face mask per bonded block. All edits run on the owning world's thread. */
final class BondGraph {
    /** Null denotes a sleeping section. Only actual air may form a hole inside a selection. */
    record Cell(String id, boolean selectable, boolean air) {
        static final Cell AIR = new Cell("", false, true);
        static final Cell INVALID_CELL = new Cell("", false);

        Cell(String id, boolean selectable) {
            this(id, selectable, false);
        }
    }

    interface View {
        @Nullable Cell read(long position, boolean editing);
    }

    private record Node(String id, int faces) {
        boolean points(Direction d) {
            return (faces & bit(d)) != 0;
        }
    }

    private record Edge(long a, long b) {
        static Edge of(long a, long b) {
            return a < b ? new Edge(a, b) : new Edge(b, a);
        }
    }

    private final Long2ObjectLinkedOpenHashMap<Node> nodes = new Long2ObjectLinkedOpenHashMap<>();

    private static int bit(Direction d) {
        return 1 << d.ordinal();
    }

    @Nullable
    private static Direction face(long a, long b) {
        return Direction.of(BlockPos.x(b) - BlockPos.x(a), BlockPos.y(b) - BlockPos.y(a), BlockPos.z(b) - BlockPos.z(a));
    }

    boolean has(long a, long b) {
        Node first = nodes.get(a);
        Node second = nodes.get(b);
        Direction d = face(a, b);
        return first != null && second != null && d != null && first.points(d) && second.points(d.opposite());
    }

    /** Broken blocks remove only incident edges. Other paths through the structure stay intact. */
    void forget(long pos) {
        Node node = nodes.remove(pos);
        if (node == null) return;
        for (Direction d : Direction.ALL) {
            if (!node.points(d)) continue;
            long next = BlockPos.offset(pos, d);
            Node other = nodes.get(next);
            if (other == null) continue;
            int remaining = other.faces & ~bit(d.opposite());
            if (remaining == 0) nodes.remove(next);
            else nodes.put(next, new Node(other.id, remaining));
        }
    }

    void rebind(View world, long pos) {
        Node node = nodes.get(pos);
        if (node == null) return;
        Cell cell = world.read(pos, false);
        if (cell == null) return;
        if (cell.id.isEmpty()) forget(pos);
        else nodes.put(pos, new Node(cell.id, node.faces));
    }

    /** Keep unloaded members in the result so movers can refuse an incomplete load. */
    private boolean intact(View world, long pos) {
        Node node = nodes.get(pos);
        if (node == null) return false;
        Cell cell = world.read(pos, false);
        if (cell == null || node.id.equals(cell.id)) return true;
        forget(pos);
        return false;
    }

    /** Bounded background cleanup for edits that do not send player events. Reads also check immediately. */
    void sweep(View world) {
        int count = Math.min(64, nodes.size());
        for (int i = 0; i < count && !nodes.isEmpty(); i++) {
            long pos = nodes.firstLongKey();
            nodes.getAndMoveToLast(pos);
            intact(world, pos);
        }
    }

    boolean linked(View world, long a, long b) {
        return has(a, b) && intact(world, a) && intact(world, b);
    }

    long[] group(View world, long start) {
        if (!intact(world, start)) return new long[] {start};
        var found = new LongOpenHashSet();
        var queue = new LongArrayList();
        queue.add(start);
        found.add(start);
        for (int i = 0; i < queue.size(); i++) {
            long pos = queue.getLong(i);
            Node node = nodes.get(pos);
            if (node == null) continue;
            for (Direction d : Direction.ALL) {
                if (!node.points(d)) continue;
                long next = BlockPos.offset(pos, d);
                if (found.add(next) && intact(world, next)) queue.add(next);
            }
        }
        return queue.toLongArray();
    }

    int release(View world, long start) {
        long[] members = group(world, start);
        if (members.length == 1) return 0;
        int faces = 0;
        for (long pos : members) {
            Cell cell = world.read(pos, true);
            if (cell == null) return UNLOADED;
            if (!cell.selectable) return INVALID;
            faces += Integer.bitCount(nodes.get(pos).faces);
        }
        for (long pos : members) nodes.remove(pos);
        return faces / 2;
    }

    int join(View world, long first, long second) {
        int x0 = BlockPos.x(first), y0 = BlockPos.y(first), z0 = BlockPos.z(first);
        int x1 = BlockPos.x(second), y1 = BlockPos.y(second), z1 = BlockPos.z(second);
        if (Math.abs(x1 - x0) >= MAX_SIDE || Math.abs(y1 - y0) >= MAX_SIDE || Math.abs(z1 - z0) >= MAX_SIDE) {
            return TOO_LARGE;
        }

        Map<Long, String> cells = new HashMap<>();
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) {
            for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) {
                for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) {
                    long pos = BlockPos.pack(x, y, z);
                    Cell cell = world.read(pos, true);
                    if (cell == null) return UNLOADED;
                    if (cell.air) continue;
                    if (!cell.selectable) return INVALID;
                    cells.put(pos, cell.id);
                    if (cells.size() > MAX_BLOCKS) return TOO_LARGE;
                }
            }
        }
        if (!cells.containsKey(first) || !cells.containsKey(second)) return INVALID;

        // Walk the selection itself. Previously glued blocks outside it cannot bridge an air gap.
        var seen = new LongOpenHashSet();
        var queue = new LongArrayList();
        Set<Edge> edges = new HashSet<>();
        queue.add(first);
        seen.add(first);
        for (int i = 0; i < queue.size(); i++) {
            long pos = queue.getLong(i);
            for (Direction d : Direction.ALL) {
                long next = BlockPos.offset(pos, d);
                if (!cells.containsKey(next)) continue;
                if (seen.add(next)) queue.add(next);
                if (d.sign() > 0) edges.add(Edge.of(pos, next));
            }
        }
        return seen.size() == cells.size() ? connect(world, cells, edges) : DISCONNECTED;
    }

    /** Check every existing branch before merging, including those outside the selected box. */
    private int connect(View world, Map<Long, String> cells, Set<Edge> edges) {
        if (edges.isEmpty()) return 0;
        var seen = new LongOpenHashSet();
        for (long root : cells.keySet()) {
            if (seen.contains(root)) continue;
            for (long pos : group(world, root)) {
                seen.add(pos);
                if (seen.size() > MAX_BLOCKS) return TOO_LARGE;
                if (cells.containsKey(pos)) continue;
                Cell cell = world.read(pos, true);
                if (cell == null) return UNLOADED;
                if (!cell.selectable) return INVALID;
            }
        }
        int added = 0;
        for (Edge edge : edges) {
            if (has(edge.a, edge.b)) continue;
            add(edge, cells.get(edge.a), cells.get(edge.b));
            added++;
        }
        return added;
    }

    private void add(Edge edge, String first, String second) {
        Direction d = face(edge.a, edge.b);
        if (d == null) return;
        set(edge.a, first, d);
        set(edge.b, second, d.opposite());
    }

    private void set(long pos, String id, Direction face) {
        Node node = nodes.get(pos);
        nodes.put(pos, new Node(id, bit(face) | (node == null ? 0 : node.faces)));
    }

    /** Store the actual faces of a vehicle as pairs of part indexes. Never infer extra glue on landing. */
    int[] capture(View world, long[] positions) {
        if (positions == null || positions.length > MAX_BLOCKS) return new int[0];
        Map<Long, Integer> index = new HashMap<>();
        for (int i = 0; i < positions.length; i++) {
            if (index.put(positions[i], i) != null) return new int[0];
            intact(world, positions[i]);
        }
        var result = new IntArrayList();
        for (int i = 0; i < positions.length; i++) {
            long a = positions[i];
            for (Direction d : Direction.ALL) {
                long b = BlockPos.offset(a, d);
                Integer j = index.get(b);
                if (j != null && i < j && has(a, b)) {
                    result.add(i);
                    result.add(j.intValue());
                }
            }
        }
        return result.toIntArray();
    }

    int restore(View world, long[] positions, int[] pairs) {
        if (positions == null || pairs == null || pairs.length % 2 != 0) return INVALID;
        if (positions.length > MAX_BLOCKS) return TOO_LARGE;
        if (pairs.length > positions.length * Direction.ALL.length) return INVALID;
        Map<Long, String> cells = new HashMap<>();
        for (long pos : positions) {
            Cell cell = world.read(pos, true);
            if (cell == null) return UNLOADED;
            if (!cell.selectable || cells.put(pos, cell.id) != null) return INVALID;
        }
        Set<Edge> edges = new HashSet<>();
        for (int i = 0; i < pairs.length; i += 2) {
            int a = pairs[i], b = pairs[i + 1];
            if (a < 0 || a >= positions.length || b < 0 || b >= positions.length) return INVALID;
            Edge edge = Edge.of(positions[a], positions[b]);
            if (face(edge.a, edge.b) == null || !edges.add(edge)) return INVALID;
        }
        return connect(world, cells, edges);
    }

    /** Read the original graph before changing a single face, including for permutations and swaps. */
    void relocate(View world, long[] from, long[] to) {
        if (nodes.isEmpty() || from == null || to == null || from.length != to.length) return;
        Map<Long, Long> moves = new HashMap<>();
        var targets = new LongOpenHashSet();
        for (int i = 0; i < from.length; i++) {
            if (moves.put(from[i], to[i]) != null || !targets.add(to[i])) return;
        }
        Map<Long, String> ids = new HashMap<>();
        Set<Edge> remapped = new HashSet<>();
        for (int i = 0; i < from.length; i++) {
            long src = from[i], dst = to[i];
            Node node = nodes.get(src);
            if (node == null || src == dst) continue;
            Cell landing = world.read(dst, false);
            if (landing == null || landing.id.isEmpty()) return;
            ids.put(dst, landing.id);
            for (Direction d : Direction.ALL) {
                if (!node.points(d)) continue;
                long other = BlockPos.offset(src, d);
                // An old occupant overwritten by this move cannot pass its faces to the new block.
                if (targets.contains(other) && !moves.containsKey(other)) continue;
                long end = moves.getOrDefault(other, other);
                if (face(dst, end) == null) continue;
                if (other == end) ids.put(end, nodes.get(other).id);
                remapped.add(Edge.of(dst, end));
            }
        }
        for (int i = 0; i < from.length; i++) {
            if (from[i] != to[i]) {
                forget(from[i]);
                forget(to[i]);
            }
        }
        for (Edge edge : remapped) add(edge, ids.get(edge.a), ids.get(edge.b));
    }

    /** Stable base IDs survive asset index changes. A bit is persisted at each end of a bond. */
    String[] save() {
        long[] positions = nodes.keySet().toLongArray();
        Arrays.sort(positions);
        String[] rows = new String[positions.length];
        for (int i = 0; i < positions.length; i++) {
            Node node = nodes.get(positions[i]);
            rows[i] = positions[i] + "," + node.faces + "," + node.id;
        }
        return rows;
    }

    void load(String[] rows) {
        nodes.clear();
        if (rows == null) return;
        var duplicates = new LongOpenHashSet();
        for (String row : rows) {
            if (row == null) continue;
            String[] fields = row.split(",", 3);
            if (fields.length != 3 || fields[2].isBlank()) continue;
            try {
                long pos = Long.parseLong(fields[0]);
                int faces = Integer.parseInt(fields[1]);
                if (BlockPos.y(pos) < 0 || faces < 1 || faces >= 1 << Direction.ALL.length) continue;
                if (nodes.put(pos, new Node(fields[2], faces)) != null) duplicates.add(pos);
            } catch (NumberFormatException ignored) {
                // Only the affected block loses glue.
            }
        }
        for (long pos : duplicates) nodes.remove(pos);
        // A torn or invalid save can only remove faces. Never synthesize a missing reverse face.
        for (long pos : nodes.keySet().toLongArray()) {
            Node node = nodes.get(pos);
            int faces = 0;
            for (Direction d : Direction.ALL) {
                if (node.points(d) && has(pos, BlockPos.offset(pos, d))) faces |= bit(d);
            }
            if (faces == 0) nodes.remove(pos);
            else if (faces != node.faces) nodes.put(pos, new Node(node.id, faces));
        }
        var seen = new LongOpenHashSet();
        for (long pos : nodes.keySet().toLongArray()) {
            if (seen.contains(pos)) continue;
            long[] component = group((p, edit) -> null, pos);
            seen.addAll(LongArrayList.wrap(component));
            if (component.length > MAX_BLOCKS) {
                for (long member : component) nodes.remove(member);
            }
        }
    }

    void copyFrom(BondGraph source) {
        nodes.putAll(source.nodes);
    }
}
