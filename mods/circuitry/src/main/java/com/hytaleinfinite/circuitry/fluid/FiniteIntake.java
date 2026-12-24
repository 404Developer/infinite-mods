package com.hytaleinfinite.circuitry.fluid;

import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

/** Follow face-connected currents, but consume only still sources, farthest first. */
final class FiniteIntake {
    private static final int PER_STROKE = 384;
    private final LongArrayList cells = new LongArrayList();
    private final IntArrayList parent = new IntArrayList();
    private final IntArrayList sources = new IntArrayList();
    private final LongOpenHashSet connected = new LongOpenHashSet();
    private final String fluid;
    private final boolean oilSand;
    private int cursor;
    private boolean flowing;

    FiniteIntake(long start, PumpAccess access) {
        fluid = access.fluid();
        oilSand = access.oilSand();
        cells.add(start);
        parent.add(-1);
        connected.add(start);
    }

    boolean startsAt(long pos, PumpIntake tip) {
        return !cells.isEmpty() && cells.getLong(0) == pos && fluid.equals(tip.fluid())
            && oilSand == (tip.end() == PumpIntake.End.OIL);
    }

    boolean searching() { return cursor < cells.size(); }

    static boolean available(PumpAccess access, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (y < 0) return false;
        var block = Blocks.type(access.world(), x, y, z);
        if (block == null) return false;
        if (access.oilSand()) {
            if (!PumpIntake.OIL_SAND.equals(block.getId())) return false;
        } else {
            if (!Blocks.isClear(block)) return false;
            var liquid = Fluids.fluid(access.world(), x, y, z);
            if (liquid == null || !access.fluid().equals(WorldLiquids.liquid(liquid))) return false;
            if (!WorldLiquids.source(liquid) && ("Water".equals(access.fluid())
                    || !access.fluid().equals(liquid.getId()) || !WorldLiquids.hasSource(access.fluid()))) return false;
        }
        return access.permits(pos, block);
    }

    private boolean source(PumpAccess access, long pos) {
        return oilSand || WorldLiquids.source(Fluids.fluid(access.world(), BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
    }

    /** Bound work per stroke. The route retains currents, but they never enter the drain queue. */
    private void survey(PumpAccess access) {
        int budget = PER_STROKE;
        while (searching() && budget-- > 0) {
            long pos = cells.getLong(cursor);
            if (source(access, pos)) sources.add(cursor);
            else flowing = true;
            for (Direction side : Direction.ALL) {
                long next = BlockPos.offset(pos, side);
                if (!connected.contains(next) && available(access, next)) {
                    connected.add(next);
                    cells.add(next);
                    parent.add(cursor);
                }
            }
            cursor++;
        }
    }

    private boolean route(PumpAccess access, int last) {
        if (!source(access, cells.getLong(last))) return false;
        for (int i = last; i >= 0; i = parent.getInt(i)) {
            if (!available(access, cells.getLong(i))) return false;
        }
        return true;
    }

    /** Another pump, a claim or a chunk unload can sever a path while the tank is full. */
    boolean drain(PumpAccess access, long controller, FluidPump pump) {
        survey(access);
        if (searching()) return false;
        if (sources.isEmpty()) {
            pump.intake = null;
            return false;
        }
        int last = sources.getInt(sources.size() - 1);
        if (!route(access, last)) {
            pump.intake = null;
            return false;
        }
        long pos = cells.getLong(last);
        // A new branch may have loaded or been added since the survey. Do not cut its only link.
        for (Direction face : Direction.ALL) {
            long neighbour = BlockPos.offset(pos, face);
            if (!connected.contains(neighbour) && available(access, neighbour)) {
                pump.intake = null;
                return false;
            }
        }
        if (!access.consult(check -> {
            for (int i = last; i >= 0; i = parent.getInt(i)) {
                if (!check.test(cells.getLong(i))) return false;
            }
            return true;
        })) {
            pump.denied = true;
            return false;
        }
        // Native or policy listeners can change the route, the shaft or the controller.
        if (!route(access, last) || !access.current(controller, pump) || pump.intake != this) {
            pump.intake = null;
            return false;
        }
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        boolean success = oilSand ? Blocks.place(access.world(), x, y, z, "Soil_Sand", Direction.UP)
            : Fluids.set(access.world(), x, y, z, null, 0) && Fluids.fluid(access.world(), x, y, z) == null;
        if (success) {
            connected.remove(pos);
            sources.removeInt(sources.size() - 1);
        }
        // Recheck the far side of any currents before spending the final source.
        if (!success || sources.isEmpty() || flowing && sources.size() == 1) pump.intake = null;
        return success;
    }
}
