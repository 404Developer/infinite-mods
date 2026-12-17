package com.hytaleinfinite.kinetic.fluid;

import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** Cached pipe paths contain coordinates only. Resolve every storage face again before moving fluid. */
record PumpPath(Direction front, List<Tap> back, List<Tap> ahead, FluidSet bypass) {
    record Storage(Object identity, FluidPort port) {}

    @FunctionalInterface
    interface Ports {
        List<Storage> find(long pos, Direction face);
    }

    @FunctionalInterface
    interface Flow {
        void passed(long pos, String fluid, Direction direction, int amount);
    }

    private record Step(long pos, Step parent, int distance, FluidSet allowed, Direction fromPump) {}

    record Tap(long pos, Direction face, Step line) {
        long midpoint() {
            Step step = line;
            for (int back = (line.distance - 1) / 2; back > 0; back--) step = step.parent;
            return step.pos;
        }

        FluidSet allowed() {
            return line == null ? FluidSet.ALL : line.allowed;
        }

        boolean accepts(String fluid) {
            return allowed().allows(fluid);
        }

        boolean supplies(FluidPort port, FluidSet bypass) {
            return port.canExtract() && port.amount() > 0
                && accepts(port.fluid()) && !bypass.allows(port.fluid());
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

    static PumpPath trace(long pos, Direction front, Long2IntMap pipes, Long2ObjectMap<FluidSet> filters) {
        var rear = new Long2ObjectOpenHashMap<FluidSet>();
        var forward = new Long2ObjectOpenHashMap<FluidSet>();
        var back = search(pos, front.opposite(), pipes, filters, rear);
        var ahead = search(pos, front, pipes, filters, forward);
        // Joining the two ends through a water filter only short-circuits water.
        FluidSet bypass = FluidSet.NONE;
        for (long pipe : rear.keySet()) {
            bypass = bypass.union(rear.get(pipe).intersect(forward.getOrDefault(pipe, FluidSet.NONE)));
        }
        return new PumpPath(front, back, ahead, bypass);
    }

    /** Visit each joint once per liquid. A longer open path may admit what a short filtered path rejected. */
    private static List<Tap> search(long pump, Direction start, Long2IntMap pipes, Long2ObjectMap<FluidSet> filters, Long2ObjectMap<FluidSet> seen) {
        int range = KineticSettings.current().pumpRange();
        List<Tap> taps = new ArrayList<>();
        var queue = new ArrayDeque<Step>();
        queue.add(new Step(pump, null, 0, FluidSet.ALL, start));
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
                    var previous = seen.getOrDefault(next, FluidSet.NONE);
                    FluidSet allowed = here.allowed.intersect(filters.getOrDefault(next, FluidSet.ALL)).minus(previous);
                    if (!allowed.empty()) {
                        seen.put(next, previous.union(allowed));
                        queue.add(new Step(next, here.distance == 0 ? null : here, here.distance + 1, allowed, d));
                    }
                }
            }
        }
        return taps;
    }
}
