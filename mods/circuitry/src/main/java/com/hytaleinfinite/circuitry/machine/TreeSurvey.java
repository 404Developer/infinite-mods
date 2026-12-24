package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.NaturalTree;
import java.util.List;
import java.util.function.LongFunction;
import javax.annotation.Nullable;

/** Tree Cutter and hand tool survey. Saved cutter strokes are tied to the original discovery order. */
public record TreeSurvey(List<Long> wood, List<Long> foliage) {
    public static boolean trunk(String id) {
        return NaturalTree.trunk(id);
    }

    static boolean clayCore(long root, LongFunction<String> read) {
        return NaturalTree.clayCore(root, read);
    }

    @Nullable
    private static TreeSurvey from(@Nullable NaturalTree tree) {
        return tree == null ? null : new TreeSurvey(tree.wood(), tree.foliage());
    }

    @Nullable
    public static TreeSurvey scan(long root, long controller, LongFunction<String> read) {
        return from(NaturalTree.scan(root, controller, read));
    }

    /** A cutter can finish a crownless trunk only if it still matches the last paid stroke. */
    @Nullable
    public static TreeSurvey forCutter(long root, long controller, LongFunction<String> read, String saved) {
        return forCutter(root, controller, read, saved, null);
    }

    @Nullable
    static TreeSurvey forCutter(long root, long controller, LongFunction<String> read, String saved, @Nullable World world) {
        var tree = scan(root, controller, read);
        if (tree != null && !saved.isEmpty() && saved.equals(tree.remaining(0, read, world))) return tree;

        // Cutting away a foot can erase the evidence of a common root. Stripping the last
        // leaf can also make a crystal tree look like a bare outcrop with extra branches.
        // Only accept this second pass for the exact wood we previously saw, in order.
        if (!saved.isEmpty()) {
            var rest = from(NaturalTree.scan(root, controller, read, true));
            if (rest != null && saved.equals(rest.remaining(0, read, world))) return rest;
        }
        return tree != null && tree.wood.size() >= 2 && !tree.foliage.isEmpty()
            && (world == null || tree.naturalGrain(world)) ? tree : null;
    }

    private static int sideways(World world, long pos) {
        var rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return Blocks.rotate(rotation, 0, 1, 0).y == 0 ? rotation.index() + 1 : 0;
    }

    /** A lateral log can be part of a natural fork. Require a predominantly upright stand
     * and a substantial crown over it. Never accept posts joined by a beam and a token leaf. */
    public boolean naturalGrain(World world) {
        int upright = 0, horizontal = 0, top = BlockPos.y(wood.getFirst());
        for (long p : wood) {
            var type = Blocks.type(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p));
            if (type == null) return false;
            if (!trunk(type.getId())) continue;
            if (sideways(world, p) != 0) {
                horizontal++;
            } else {
                upright++;
                top = Math.max(top, BlockPos.y(p));
            }
        }
        if (horizontal == 0) return true;
        if (upright <= horizontal || upright < 4 || top - BlockPos.y(wood.getFirst()) < 3 || foliage.size() < 12) return false;
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (long p : foliage) {
            low = Math.min(low, BlockPos.y(p));
            high = Math.max(high, BlockPos.y(p));
        }
        return high - low >= 2;
    }

    /** Preserve the saved cut format. Wood is removed from the end of the discovery order. */
    public String remaining(int removed, LongFunction<String> read) {
        return remaining(removed, read, null);
    }

    String remaining(int removed, LongFunction<String> read, @Nullable World world) {
        int keep = wood.size() - removed;
        if (keep == 0) return "";
        long value = 1;
        for (int i = 0; i < keep; i++) {
            long pos = wood.get(i);
            String id = read.apply(pos);
            if (id == null) return "";
            value = 31 * (31 * value + pos) + id.hashCode();
            // Old saves contain upright timber only. Bind newly eligible boughs to their rotation.
            if (world != null && trunk(id)) {
                int turn = sideways(world, pos);
                if (turn != 0) value = 31 * value + turn;
            }
        }
        return Long.toHexString(value);
    }
}
