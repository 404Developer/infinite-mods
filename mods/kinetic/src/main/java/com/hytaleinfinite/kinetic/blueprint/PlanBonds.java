package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.ints.Int2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import javax.annotation.Nullable;

/** Only physical faces entirely inside the selection travel. Never infer glue from touching blocks. */
final class PlanBonds {
    private PlanBonds() {}

    record Face(int a, int b) {
        int packed() { return a << 16 | b; }
    }

    static List<Face> survey(World world, List<BlueprintPlan.Cell> cells, int x, int y, int z, PlanCarriages carriages) {
        var indices = new Long2IntOpenHashMap(cells.size());
        indices.defaultReturnValue(-1);
        var faces = new ArrayList<Face>();
        for (int i = 0; i < cells.size(); i++) {
            var cell = cells.get(i);
            if (cell.water()) continue;
            long pos = BlockPos.pack(x + cell.x(), y + cell.y(), z + cell.z());
            for (var side : List.of(Direction.WEST, Direction.DOWN, Direction.NORTH)) {
                long before = BlockPos.offset(pos, side);
                int other = indices.get(before);
                if (other >= 0 && (carriages.linked(before, pos) || Bonds.linked(world, before, pos))) faces.add(new Face(other, i));
            }
            indices.put(pos, i);
        }
        return List.copyOf(faces);
    }

    @Nullable
    static List<Face> decode(List<BlueprintPlan.Cell> cells, Integer[] values) {
        if (values.length > cells.size() * 3) return null;
        var seen = new HashSet<Integer>();
        var faces = new ArrayList<Face>(values.length);
        for (var encoded : values) {
            if (encoded == null || !seen.add(encoded)) return null;
            int a = encoded >>> 16, b = encoded & 65535;
            if (a >= b || b >= cells.size()) return null;
            var p = cells.get(a);
            var q = cells.get(b);
            if (p.water() || q.water()) return null;
            if (Math.abs(p.x() - q.x()) + Math.abs(p.y() - q.y()) + Math.abs(p.z() - q.z()) != 1) return null;
            faces.add(new Face(a, b));
        }
        return List.copyOf(faces);
    }

    static List<Face> repeat(List<Face> faces, int copies) {
        if (faces.isEmpty() || copies == 1) return faces;
        var result = new ArrayList<Face>(faces.size() * copies);
        for (var f : faces) for (int i = 0; i < copies; i++) {
            result.add(new Face(f.a * copies + i, f.b * copies + i));
        }
        return List.copyOf(result);
    }

    private static int root(int[] parent, int i) {
        while (parent[i] != i) {
            parent[i] = parent[parent[i]];
            i = parent[i];
        }
        return i;
    }

    /** Each group has its own movement limit. Finish with one atomic graph update per group. */
    static int restore(World world, BlueprintPreview job) {
        if (job.layout.faces().isEmpty()) return 0;
        int[] parent = new int[job.layout.cells().size()];
        for (int i = 0; i < parent.length; i++) parent[i] = i;
        var eligible = new ArrayList<Face>();
        var fresh = (java.util.BitSet) job.built.clone();
        for (int i = fresh.nextSetBit(0); i >= 0; i = fresh.nextSetBit(i + 1)) {
            var at = job.target(i);
            if (!BlueprintPlan.loaded(world, at.x, at.y, at.z) || !job.matches(world, i, at)) fresh.clear(i);
        }
        for (var f : job.layout.faces()) {
            if (!fresh.get(f.a) || !fresh.get(f.b)) continue;
            eligible.add(f);
            parent[root(parent, f.b)] = root(parent, f.a);
        }
        var groups = new HashMap<Integer, List<Face>>();
        for (var f : eligible) groups.computeIfAbsent(root(parent, f.a), ignored -> new ArrayList<>()).add(f);
        int added = 0;
        for (var faces : groups.values()) {
            var indices = new Int2IntLinkedOpenHashMap();
            indices.defaultReturnValue(-1);
            var pairs = new IntArrayList(2 * faces.size());
            for (var f : faces) {
                indices.putIfAbsent(f.a, indices.size());
                indices.putIfAbsent(f.b, indices.size());
                pairs.add(indices.get(f.a));
                pairs.add(indices.get(f.b));
            }
            long[] points = new long[indices.size()];
            for (int index : indices.keySet()) {
                var at = job.target(index);
                points[indices.get(index)] = BlockPos.pack(at.x, at.y, at.z);
            }
            added += Math.max(0, Bonds.restore(world, points, pairs.toIntArray()));
        }
        if (added > 0) PlanCarriages.finish(world, job, fresh);
        return added;
    }
}
