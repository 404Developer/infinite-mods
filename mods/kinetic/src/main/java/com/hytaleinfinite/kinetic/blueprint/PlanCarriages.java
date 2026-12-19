package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.blueprint.BlueprintPlan.Cell;
import com.hytaleinfinite.kinetic.rail.RailDrawing;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.BitSet;
import java.util.HashSet;

/** A raised carriage occupies empty terrain above its rail. Materialize those cells in normal survey order. */
final class PlanCarriages {
    final Long2ObjectOpenHashMap<RailDrawing.Material> pending = new Long2ObjectOpenHashMap<>();
    private record Joint(long a, long b) {}
    private final HashSet<Joint> joints = new HashSet<>();

    private final java.util.function.LongPredicate inside;

    PlanCarriages(java.util.function.LongPredicate inside) { this.inside = inside; }

    boolean add(RailDrawing.Drawing drawing) {
        var parts = drawing.parts();
        for (var part : parts) {
            if (!inside.test(part.pos()) || pending.containsKey(part.pos())
                    || !BlueprintPlan.printable(part.item())) return false;
        }
        for (var part : parts) pending.put(part.pos(), part);
        var edges = drawing.bonds();
        for (int i = 0; i < edges.length; i += 2) {
            joints.add(new Joint(parts.get(edges[i]).pos(), parts.get(edges[i + 1]).pos()));
        }
        return true;
    }

    boolean linked(long a, long b) {
        return !joints.isEmpty() && (joints.contains(new Joint(a, b)) || joints.contains(new Joint(b, a)));
    }

    static String id(String note) {
        int split = note.indexOf('#');
        return split < 0 ? note : note.substring(0, split);
    }

    static int size(String note) {
        int split = note.indexOf('#');
        if (split < 0) return 0;
        String suffix = note.substring(split + 1);
        try {
            int count = Integer.parseInt(suffix);
            return RailDrawing.size(count) && suffix.equals(Integer.toString(count)) ? count : -1;
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    static void finish(World world, BlueprintPreview job, BitSet fresh) {
        LongOpenHashSet paid = null;
        var cells = job.layout.cells();
        for (int i = fresh.nextSetBit(0); i >= 0; i = fresh.nextSetBit(i + 1)) {
            Cell cell = cells.get(i);
            if (!cell.mount() || !RailDrawing.track(id(cell.settings()))) continue;
            int count = size(cell.settings());
            if (count <= 0) continue;
            if (paid == null) {
                paid = new LongOpenHashSet();
                for (int j = fresh.nextSetBit(0); j >= 0; j = fresh.nextSetBit(j + 1)) {
                    if (cells.get(j).mount()) continue;
                    var p = job.target(j);
                    paid.add(BlockPos.pack(p.x, p.y, p.z));
                }
            }
            var p = job.target(i);
            RailDrawing.raise(world, BlockPos.pack(p.x, p.y, p.z), count, paid);
        }
    }
}
