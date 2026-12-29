package com.hytaleinfinite.kinetic.glue;

import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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

    private static final int BOX_SHIFT = 4;
    private static final Direction[] POSITIVE = {Direction.EAST, Direction.UP, Direction.SOUTH};
    private final Long2ObjectLinkedOpenHashMap<Node> nodes = new Long2ObjectLinkedOpenHashMap<>();
    // Only positions are indexed. A viewer checks nearby 16³ boxes regardless of world size.
    private final Long2ObjectOpenHashMap<LongOpenHashSet> boxes = new Long2ObjectOpenHashMap<>();

    private static long box(long pos) {
        return BlockPos.pack(BlockPos.x(pos) >> BOX_SHIFT, BlockPos.y(pos) >> BOX_SHIFT, BlockPos.z(pos) >> BOX_SHIFT);
    }

    private void index(long pos) {
        boxes.computeIfAbsent(box(pos), ignored -> new LongOpenHashSet()).add(pos);
    }

    private void put(long pos, Node node) {
        if (nodes.put(pos, node) == null) index(pos);
    }

    @Nullable
    private Node remove(long pos) {
        Node old = nodes.remove(pos);
        if (old != null) {
            long key = box(pos);
            var bucket = boxes.get(key);
            bucket.remove(pos);
            if (bucket.isEmpty()) boxes.remove(key);
        }
        return old;
    }

    /** A read-only query. A sleeping endpoint hides that face without severing the original bond. */
    List<Face> nearby(View world, double x, double y, double z, int radius) {
        if (radius <= 0 || boxes.isEmpty() || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                || Math.abs(x) > (1 << 25) + VIEW_RANGE || Math.abs(z) > (1 << 25) + VIEW_RANGE
                || Math.abs(y) > (1 << 11) + VIEW_RANGE) return List.of();
        int r = Math.min(radius, VIEW_RANGE);
        var result = new ArrayList<Face>();
        var visibility = new Long2ByteOpenHashMap();
        // At the near boundary the owning block can begin one full cell before the face.
        int minX = ((int) Math.floor(x - r) - 1) >> BOX_SHIFT, maxX = (int) Math.floor(x + r) >> BOX_SHIFT;
        int minY = ((int) Math.floor(y - r) - 1) >> BOX_SHIFT, maxY = (int) Math.floor(y + r) >> BOX_SHIFT;
        int minZ = ((int) Math.floor(z - r) - 1) >> BOX_SHIFT, maxZ = (int) Math.floor(z + r) >> BOX_SHIFT;
        for (int bx = minX; bx <= maxX; bx++) {
            for (int bz = minZ; bz <= maxZ; bz++) {
                for (int by = minY; by <= maxY; by++) {
                    var bucket = boxes.get(BlockPos.pack(bx, by, bz));
                    if (bucket == null) continue;
                    for (long a : bucket) {
                        Node node = nodes.get(a);
                        for (Direction d : POSITIVE) {
                            if (!node.points(d)) continue;
                            double dx = BlockPos.x(a) + .5 + d.dx * .5 - x;
                            double dy = BlockPos.y(a) + .5 + d.dy * .5 - y;
                            double dz = BlockPos.z(a) + .5 + d.dz * .5 - z;
                            if (dx * dx + dy * dy + dz * dz > r * r) continue;
                            long b = BlockPos.offset(a, d);
                            if (visible(world, a, visibility) && visible(world, b, visibility)) result.add(new Face(a, b));
                        }
                    }
                }
            }
        }
        return result;
    }

    private boolean visible(View world, long pos, Long2ByteOpenHashMap cache) {
        byte known = cache.get(pos);
        if (known != 0) return known > 0;
        Node node = nodes.get(pos);
        Cell cell = world.read(pos, false);
        boolean match = node != null && cell != null && node.id.equals(cell.id);
        cache.put(pos, (byte) (match ? 1 : -1));
        return match;
    }

    private static int bit(Direction d) {
        return 1 << d.ordinal();
    }

    @Nullable
    private static Direction face(long a, long b) {
        return Direction.of(BlockPos.x(b) - BlockPos.x(a), BlockPos.y(b) - BlockPos.y(a), BlockPos.z(b) - BlockPos.z(a));
    }

    /** A read-only safety check. Leave stale face cleanup to the regular sweep. */
    boolean intersects(BlockMotion.LoadArea area) {
        return nodes.keySet().longStream().anyMatch(area);
    }

    boolean attached(long pos) {
        return nodes.containsKey(pos);
    }

    boolean has(long a, long b) {
        Node first = nodes.get(a);
        Node second = nodes.get(b);
        Direction d = face(a, b);
        return first != null && second != null && d != null && first.points(d) && second.points(d.opposite());
    }

    /** Broken blocks remove only incident edges. Other paths through the structure stay intact. */
    void forget(long pos) {
        Node node = remove(pos);
        if (node == null) return;
        for (Direction d : Direction.ALL) {
            if (!node.points(d)) continue;
            long next = BlockPos.offset(pos, d);
            Node other = nodes.get(next);
            if (other == null) continue;
            int remaining = other.faces & ~bit(d.opposite());
            if (remaining == 0) remove(next);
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
        for (long pos : members) remove(pos);
        return faces / 2;
    }

    /** Verify every captured face, including the absence of any new outside link, before removing any. */
    int release(View world, long[] positions, int[] pairs) {
        if (positions == null || positions.length < 2) return INVALID;
        if (positions.length > MAX_BLOCKS) return TOO_LARGE;
        var masks = manifest(positions, pairs);
        if (masks == null) return INVALID;
        for (long pos : positions) {
            Node node = nodes.get(pos);
            if (node == null || node.faces != masks.get(pos)) return INVALID;
            Cell cell = world.read(pos, true);
            if (cell == null) return UNLOADED;
            if (!cell.selectable || !node.id.equals(cell.id)) return INVALID;
        }
        for (long pos : positions) remove(pos);
        return pairs.length / 2;
    }

    int join(View world, long first, long second) {
        int x0 = BlockPos.x(first), y0 = BlockPos.y(first), z0 = BlockPos.z(first);
        int x1 = BlockPos.x(second), y1 = BlockPos.y(second), z1 = BlockPos.z(second);
        int width = Math.abs(x1 - x0) + 1, height = Math.abs(y1 - y0) + 1, depth = Math.abs(z1 - z0) + 1;
        if (width > MAX_SIDE || height > MAX_SIDE || depth > MAX_SIDE || width * height * depth > MAX_VOLUME) {
            return TOO_LARGE;
        }

        var cells = new Long2ObjectOpenHashMap<String>(Math.min(MAX_BLOCKS, width * height * depth));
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
        if (cells.size() == 1) return 0;

        // Walk the selection itself. Previously glued blocks outside it cannot bridge an air gap.
        var masks = new Long2IntOpenHashMap(cells.size());
        var queue = new LongArrayList(cells.size());
        queue.add(first);
        masks.put(first, 0);
        for (int i = 0; i < queue.size(); i++) {
            long pos = queue.getLong(i);
            int mask = 0;
            for (Direction d : Direction.ALL) {
                long next = BlockPos.offset(pos, d);
                if (!cells.containsKey(next)) continue;
                mask |= bit(d);
                if (!masks.containsKey(next)) {
                    masks.put(next, 0);
                    queue.add(next);
                }
            }
            masks.put(pos, mask);
        }
        return masks.size() == cells.size() ? connect(world, cells, masks) : DISCONNECTED;
    }

    /** Check every existing branch before merging, including those outside the selected box. */
    private int connect(View world, Long2ObjectOpenHashMap<String> cells, Long2IntOpenHashMap masks) {
        var seen = new LongOpenHashSet(cells.size());
        for (long root : cells.keySet()) {
            if (!seen.add(root)) continue;
            if (seen.size() > MAX_BLOCKS) return TOO_LARGE;
            if (!nodes.containsKey(root)) continue;
            for (long pos : group(world, root)) {
                if (!seen.add(pos)) continue;
                if (seen.size() > MAX_BLOCKS) return TOO_LARGE;
                if (cells.containsKey(pos)) continue;
                Cell cell = world.read(pos, true);
                if (cell == null) return UNLOADED;
                if (!cell.selectable) return INVALID;
            }
        }
        // Each mask is already reciprocal. Apply one update per block, even inside a solid carriage.
        int added = 0;
        for (long pos : masks.keySet()) {
            Node node = nodes.get(pos);
            int current = node == null ? 0 : node.faces;
            int extra = masks.get(pos) & ~current;
            if (extra == 0) continue;
            added += Integer.bitCount(extra);
            put(pos, new Node(cells.get(pos), current | extra));
        }
        return added / 2;
    }

    private void add(Edge edge, String first, String second) {
        Direction d = face(edge.a, edge.b);
        if (d == null) return;
        set(edge.a, first, d);
        set(edge.b, second, d.opposite());
    }

    private void set(long pos, String id, Direction face) {
        Node node = nodes.get(pos);
        put(pos, new Node(id, bit(face) | (node == null ? 0 : node.faces)));
    }

    /** Store the actual faces of a vehicle as pairs of part indexes. Never infer extra glue on landing. */
    int[] capture(View world, long[] positions) {
        if (positions == null || positions.length > MAX_BLOCKS) return new int[0];
        var index = new Long2IntOpenHashMap(positions.length);
        index.defaultReturnValue(-1);
        for (int i = 0; i < positions.length; i++) {
            long pos = positions[i];
            if (index.put(pos, i) != -1) return new int[0];
            Node node = nodes.get(pos);
            Cell cell = world.read(pos, false);
            if (cell == null || node == null || !node.id.equals(cell.id)) return new int[0];
        }
        var result = new IntArrayList(positions.length * 2);
        for (int i = 0; i < positions.length; i++) {
            long a = positions[i];
            Node node = nodes.get(a);
            for (Direction d : Direction.ALL) {
                if (!node.points(d)) continue;
                int j = index.get(BlockPos.offset(a, d));
                if (i < j) {
                    result.add(i);
                    result.add(j);
                }
            }
        }
        return result.toIntArray();
    }

    int restore(View world, long[] positions, int[] pairs) {
        if (positions == null) return INVALID;
        if (positions.length > MAX_BLOCKS) return TOO_LARGE;
        var masks = manifest(positions, pairs);
        if (masks == null) return INVALID;
        var cells = new Long2ObjectOpenHashMap<String>(positions.length);
        for (long pos : positions) {
            Cell cell = world.read(pos, true);
            if (cell == null) return UNLOADED;
            if (!cell.selectable) return INVALID;
            cells.put(pos, cell.id);
        }
        return pairs.length == 0 ? 0 : connect(world, cells, masks);
    }

    /** Validate before touching the world. Adjacent index pairs must describe unique physical faces. */
    @Nullable
    private static Long2IntOpenHashMap manifest(long[] positions, int[] pairs) {
        if (pairs == null || pairs.length % 2 != 0 || pairs.length > positions.length * Direction.ALL.length) return null;
        var masks = new Long2IntOpenHashMap(positions.length);
        for (long pos : positions) {
            if (masks.containsKey(pos)) return null;
            masks.put(pos, 0);
        }
        for (int i = 0; i < pairs.length; i += 2) {
            int a = pairs[i], b = pairs[i + 1];
            if (a < 0 || a >= positions.length || b < 0 || b >= positions.length) return null;
            Direction d = face(positions[a], positions[b]);
            if (d == null || (masks.get(positions[a]) & bit(d)) != 0) return null;
            masks.put(positions[a], masks.get(positions[a]) | bit(d));
            masks.put(positions[b], masks.get(positions[b]) | bit(d.opposite()));
        }
        return masks;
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
        boxes.clear();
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
        for (long pos : nodes.keySet()) index(pos);
    }

    void copyFrom(BondGraph source) {
        if (source == this) return;
        nodes.clear();
        boxes.clear();
        nodes.putAll(source.nodes);
        for (long pos : nodes.keySet()) index(pos);
    }
}
