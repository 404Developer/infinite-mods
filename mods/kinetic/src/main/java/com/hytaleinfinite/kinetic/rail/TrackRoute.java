package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Join two horizontal rail mouths. Heights belong to the joints, not the centres of the blocks. */
record TrackRoute(List<Cell> cells, @Nullable String problem) {
    static final int LIMIT = 128;
    static final List<Direction> SIDES = List.of(NORTH, EAST, SOUTH, WEST);

    record End(long pos, List<Direction> sides, @Nullable Direction uphill) {
        int height(Direction side) { return y(pos) + (uphill == side ? 1 : 0); }
    }

    record Cell(long pos, Direction entry, Direction exit, @Nullable Direction uphill) {
        boolean curve() { return entry.axis() != exit.axis(); }
        int kind() { return uphill != null ? Rail.RAMP : curve() ? Rail.CURVE : Rail.STRAIGHT; }

        Direction front() {
            if (uphill != null) return uphill;
            if (!curve()) return exit;
            // The two sockets of a curve are its local north and east edges.
            return -entry.dz == exit.dx && entry.dx == exit.dz ? entry : exit;
        }
    }

    private static TrackRoute refused(String reason) { return new TrackRoute(List.of(), reason); }

    /** Pick the shortest joining shape, then the fewest bends. The same shape drives the preview and build. */
    static TrackRoute plan(End start, End end, boolean extend) {
        int dx = x(end.pos) - x(start.pos), dz = z(end.pos) - z(start.pos);
        if (dx == 0 && dz == 0) return refused("align");
        if (Math.abs(dx) + Math.abs(dz) > LIMIT) return refused("far");
        int score = Integer.MAX_VALUE;
        TrackRoute best = refused("align");
        for (Direction first : start.sides) {
            for (Direction incoming : end.sides) {
                var steps = path(dx, dz, first, incoming.opposite());
                if (steps.isEmpty()) continue;
                if (steps.size() > LIMIT) {
                    if (score == Integer.MAX_VALUE) best = refused("far");
                    continue;
                }
                int turns = 0;
                for (int i = 1; i < steps.size(); i++) if (steps.get(i) != steps.get(i - 1)) turns++;
                int rank = steps.size() * 4 + turns;
                if (rank > score || rank == score && best.problem == null) continue;
                int level = start.height(first);
                int rise = end.height(incoming) - level;
                int flats = steps.size() - 1 - turns;
                score = rank;
                if (Math.abs(rise) > flats) {
                    best = refused("steep");
                    continue;
                }
                List<Cell> cells = new ArrayList<>();
                int px = x(start.pos), pz = z(start.pos);
                for (int i = 0; i < steps.size(); i++) {
                    Direction travel = steps.get(i);
                    px += travel.dx;
                    pz += travel.dz;
                    boolean last = i + 1 == steps.size();
                    if (last && !extend) break;
                    Direction exit = last ? travel : steps.get(i + 1);
                    Direction uphill = null;
                    // Climb early and descend late to clear the ground. Bends and the new end stay level.
                    if (!last && travel == exit) {
                        flats--;
                        if (rise > 0) {
                            uphill = travel;
                            rise--;
                        } else if (rise < -flats) {
                            uphill = travel.opposite();
                            rise++;
                            level--;
                        }
                    }
                    long pos = pack(px, level, pz);
                    if (x(pos) != px || y(pos) != level || z(pos) != pz) return refused("far");
                    cells.add(new Cell(pos, travel.opposite(), exit, uphill));
                    if (uphill == travel) level++;
                }
                best = new TrackRoute(List.copyOf(cells), null);
            }
        }
        return best;
    }

    /** Straight, elbow, offset pair or return. A sideways join leaves the first rail facing along its axis. */
    private static List<Direction> path(int dx, int dz, Direction first, Direction last) {
        int along = dx * first.dx + dz * first.dz;
        int across = first.dx == 0 ? dx : dz;
        Direction side = first.dx == 0 ? (dx > 0 ? EAST : WEST) : (dz > 0 ? SOUTH : NORTH);
        List<Direction> steps = new ArrayList<>();
        if (last == first) {
            if (across == 0 && along > 0) return Collections.nCopies(along, first);
            if (across == 0 || along < 2) return List.of();
            run(steps, first, along / 2);
            run(steps, side, Math.abs(across));
            run(steps, first, along - along / 2);
        } else if (last == first.opposite()) {
            if (across == 0) return List.of();
            run(steps, first, 2 + Math.max(0, along));
            run(steps, side, Math.abs(across));
            run(steps, last, 2 + Math.max(0, -along));
        } else if (along > 0 && across != 0 && last == side) {
            run(steps, first, along);
            run(steps, last, Math.abs(across));
        } else if (along == 0 && Math.abs(across) >= 2 && last == side) {
            run(steps, first, 2);
            run(steps, side, Math.abs(across) / 2);
            run(steps, first.opposite(), 2);
            run(steps, side, Math.abs(across) - Math.abs(across) / 2);
        } else if (along >= 2 && across == 0) {
            run(steps, first, along / 2);
            run(steps, last.opposite(), 2);
            run(steps, first, along - along / 2);
            run(steps, last, 2);
        }
        return steps;
    }

    private static void run(List<Direction> steps, Direction direction, int count) {
        steps.addAll(Collections.nCopies(count, direction));
    }
}
