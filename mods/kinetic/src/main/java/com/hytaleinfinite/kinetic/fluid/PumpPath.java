package com.hytaleinfinite.kinetic.fluid;

import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** Cached pipe paths contain coordinates only. Resolve every storage face again before moving fluid. */
record PumpPath(Direction front, List<Tap> back, List<Tap> ahead, int bypass) {
    record Storage(Object identity, FluidPort port) {}

    @FunctionalInterface
    interface Ports {
        @Nullable Storage find(long pos, Direction face);
    }

    @FunctionalInterface
    interface Flow {
        void passed(long pos, String fluid, Direction direction, int amount);
    }

    private record Step(long pos, Step parent, int distance, int allowed, Direction fromPump) {}

    record Tap(long pos, Direction face, Step line) {
        int allowed() {
            return line == null ? FluidPipe.ALL : line.allowed;
        }

        boolean accepts(String fluid) {
            return (allowed() & FluidPipe.kind(fluid)) != 0;
        }

        boolean supplies(FluidPort port, int bypass) {
            int available = allowed() & ~bypass;
            return port.canExtract() && port.amount() > 0
                && (available == FluidPipe.ALL || (available & FluidPipe.kind(port.fluid())) != 0);
        }

        boolean clear(PumpPressure pressure, String fluid, boolean inlet) {
            for (Step step = line; step != null; step = step.parent) {
                if (!pressure.clear(step.pos, fluid, inlet ? step.fromPump.opposite() : step.fromPump)) return false;
            }
            return true;
        }

        void count(Flow traffic, String fluid, int moved, boolean inlet) {
            for (Step step = line; step != null; step = step.parent) {
                traffic.passed(step.pos, fluid, inlet ? step.fromPump.opposite() : step.fromPump, moved);
            }
        }
    }

    static PumpPath trace(long pos, Direction front, Long2IntMap pipes, Long2IntMap filters) {
        var rear = new Long2IntOpenHashMap();
        var forward = new Long2IntOpenHashMap();
        var back = search(pos, front.opposite(), pipes, filters, rear);
        var ahead = search(pos, front, pipes, filters, forward);
        // Joining the two ends through a water filter only short-circuits water.
        int bypass = 0;
        for (long pipe : rear.keySet()) {
            bypass |= rear.get(pipe) & forward.get(pipe);
        }
        return new PumpPath(front, back, ahead, bypass);
    }

    /** Visit each joint once per liquid. A longer open path may admit what a short filtered path rejected. */
    private static List<Tap> search(long pump, Direction start, Long2IntMap pipes, Long2IntMap filters, Long2IntMap seen) {
        int range = KineticSettings.current().pumpRange();
        List<Tap> taps = new ArrayList<>();
        var queue = new ArrayDeque<Step>();
        queue.add(new Step(pump, null, 0, FluidPipe.ALL, start));
        while (!queue.isEmpty()) {
            Step here = queue.remove();
            int mask = here.distance == 0 ? FluidPipe.bit(start) : pipes.get(here.pos);
            for (Direction d : Direction.ALL) {
                if ((mask & FluidPipe.bit(d)) == 0) {
                    continue;
                }
                long next = BlockPos.offset(here.pos, d);
                if (next == pump || BlockPos.x(next) != BlockPos.x(here.pos) + d.dx
                        || BlockPos.z(next) != BlockPos.z(here.pos) + d.dz
                        || BlockPos.y(next) != BlockPos.y(here.pos) + d.dy) {
                    continue;
                }
                if (!pipes.containsKey(next)) {
                    taps.add(new Tap(next, d.opposite(), here.distance == 0 ? null : here));
                } else if (here.distance + 1 < range && (pipes.get(next) & FluidPipe.bit(d.opposite())) != 0) {
                    int previous = seen.get(next);
                    int allowed = here.allowed & filters.getOrDefault(next, FluidPipe.ALL) & ~previous;
                    if (allowed != 0) {
                        seen.put(next, previous | allowed);
                        queue.add(new Step(next, here.distance == 0 ? null : here, here.distance + 1, allowed, d));
                    }
                }
            }
        }
        return taps;
    }
}
