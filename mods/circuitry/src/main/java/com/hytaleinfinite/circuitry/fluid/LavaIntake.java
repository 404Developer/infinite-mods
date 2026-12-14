package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/** One pump's loaded source pool. Work from the far edge back to the intake. */
final class LavaIntake {
    private static final int SEARCH_LIMIT = 100_000;
    private static final int PER_STROKE = 384;
    private final LongArrayList cells = new LongArrayList();
    private final IntArrayList parent = new IntArrayList();
    private LongOpenHashSet seen = new LongOpenHashSet();
    private int cursor;

    LavaIntake(long start) {
        cells.add(start);
        parent.add(-1);
        seen.add(start);
    }

    boolean startsAt(long pos) {
        return !cells.isEmpty() && cells.getLong(0) == pos;
    }

    boolean searching() {
        return seen != null;
    }

    private static boolean source(World world, long pos) {
        int y = BlockPos.y(pos);
        if (y < 0) {
            return false;
        }
        int x = BlockPos.x(pos), z = BlockPos.z(pos);
        var fluid = Fluids.fluid(world, x, y, z);
        return fluid != null && "Lava_Source".equals(fluid.getId()) && Blocks.isClear(Blocks.type(world, x, y, z));
    }

    /** Breadth first, in a fixed face order. Large pools share the work across strokes. */
    boolean ready(World world) {
        if (seen == null) {
            return true;
        }
        int end = cursor + PER_STROKE;
        while (cursor < cells.size() && cells.size() < SEARCH_LIMIT) {
            if (cursor == end) {
                return false;
            }
            long pos = cells.getLong(cursor);
            for (Direction side : Direction.ALL) {
                long next = BlockPos.offset(pos, side);
                if (seen.add(next) && source(world, next)) {
                    cells.add(next);
                    parent.add(cursor);
                    if (cells.size() == SEARCH_LIMIT) {
                        break;
                    }
                }
            }
            cursor++;
        }
        seen = null;
        return true;
    }

    /** Recheck the route in case another pump, a player or an unloaded chunk cut it. */
    boolean drain(World world) {
        int last = cells.size() - 1;
        for (int i = last; i >= 0; i = parent.getInt(i)) {
            if (!source(world, cells.getLong(i))) {
                return false;
            }
        }
        long pos = cells.removeLong(last);
        return Fluids.set(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), null, 0)
            && !source(world, pos);
    }

    boolean empty() {
        return cells.isEmpty();
    }
}
