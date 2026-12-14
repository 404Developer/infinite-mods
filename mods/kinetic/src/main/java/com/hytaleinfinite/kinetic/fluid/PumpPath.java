package com.hytaleinfinite.kinetic.fluid;

import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import javax.annotation.Nullable;

/** Cached pipe paths contain coordinates only. Resolve every storage face again before moving fluid. */
record PumpPath(Direction front, List<Tap> back, List<Tap> ahead, int bypass) {
    static final int RANGE = 16;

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

    private record Tap(long pos, Direction face, Step line) {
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
                if (next == pump) {
                    continue;
                }
                if (!pipes.containsKey(next)) {
                    taps.add(new Tap(next, d.opposite(), here.distance == 0 ? null : here));
                } else if (here.distance + 1 < RANGE && (pipes.get(next) & FluidPipe.bit(d.opposite())) != 0) {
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

    void transfer(Ports ports, MechanicalPump pump, boolean reverse, int limit, Flow traffic) {
        if (bypass == FluidPipe.ALL) {
            pump.status = "Inlet and outlet joined";
            return;
        }
        List<End> sources = resolve(ports, reverse ? ahead : back, true);
        List<End> sinks = resolve(ports, reverse ? back : ahead, false);
        if (sources.isEmpty() || sinks.isEmpty()) {
            pump.status = sources.isEmpty() ? "No supply" : "No outlet";
            return;
        }
        if (sources.size() == 1 && sinks.size() == 1) {
            End from = sources.getFirst(), to = sinks.getFirst();
            String fluid = from.port.fluid();
            if (to.tap.accepts(fluid) && !from.base.equals(to.base)) {
                pump.moved = move(from, to, fluid, limit, traffic);
            }
            pump.fluid = fluid;
            pump.status = pump.moved > 0 ? "Pumping" : "No compatible outlet with space";
            return;
        }
        // Rotate the first choice to share a single odd millibucket and competing supply types.
        int first = pump.cursor++;
        Collections.rotate(sources, first);
        var tried = new HashSet<String>();
        for (End source : sources) {
            String fluid = source.port.fluid();
            if (!tried.add(fluid)) {
                continue;
            }
            var eligible = new ArrayList<End>();
            for (End sink : sinks) {
                if (sink.tap.accepts(fluid)) {
                    eligible.add(sink);
                }
            }
            Collections.rotate(eligible, first);
            int moved = divide(sources, eligible, fluid, limit, traffic);
            if (moved > 0) {
                pump.moved = moved;
                pump.fluid = fluid;
                pump.status = "Pumping";
                return;
            }
        }
        pump.status = "No compatible outlet with space";
    }

    private List<End> resolve(Ports ports, List<Tap> taps, boolean input) {
        List<End> ends = new ArrayList<>();
        for (Tap tap : taps) {
            Storage storage = ports.find(tap.pos, tap.face);
            if (storage == null) {
                continue;
            }
            FluidPort port = storage.port;
            if (input ? tap.supplies(port, bypass) : port.canInsert()) {
                ends.add(new End(storage.identity, port, tap));
            }
        }
        return ends;
    }

    /** A port is live for one transfer only. The allowance is measured by simulation before either side changes. */
    private record End(Object base, FluidPort port, Tap tap) {}
    private record Share(End end, int amount) {}

    private static int move(End from, End to, String fluid, int amount, Flow traffic) {
        int n = FluidLookup.move(from.port, to.port, amount);
        if (n > 0) {
            from.tap.count(traffic, fluid, n, true);
            to.tap.count(traffic, fluid, n, false);
        }
        return n;
    }

    private static int divide(List<End> sources, List<End> sinks, String fluid, int limit, Flow traffic) {
        var seen = new HashSet<Object>();
        List<Share> in = new ArrayList<>();
        List<Share> out = new ArrayList<>();
        int supply = 0, space = 0;
        for (End end : sources) {
            if (fluid.equals(end.port.fluid()) && !seen.contains(end.base)) {
                int n = end.port.extract(fluid, Math.min(limit, end.port.amount()), true);
                if (n > 0) {
                    seen.add(end.base);
                    in.add(new Share(end, n));
                    supply += n;
                }
            }
        }
        for (End end : sinks) {
            if (seen.contains(end.base)) {
                continue;
            }
            int n = end.port.insert(fluid, limit, true);
            if (n > 0) {
                seen.add(end.base);
                out.add(new Share(end, n));
                space += n;
            }
        }
        int budget = Math.min(limit, Math.min(supply, space));
        if (budget == 0) {
            return 0;
        }
        allocate(in, budget);
        allocate(out, budget);
        int moved = 0;
        int i = 0, j = 0;
        while (i < in.size() && j < out.size()) {
            Share source = in.get(i), sink = out.get(j);
            int take = Math.min(source.amount, sink.amount);
            if (take > 0) {
                moved += move(source.end, sink.end, fluid, take, traffic);
            }
            if (source.amount == take) {
                i++;
            } else {
                in.set(i, new Share(source.end, source.amount - take));
            }
            if (sink.amount == take) {
                j++;
            } else {
                out.set(j, new Share(sink.end, sink.amount - take));
            }
        }
        return moved;
    }

    /** Redistribute unused shares without losing the rotating priority when only one unit remains. */
    private static void allocate(List<Share> ends, int budget) {
        int active = ends.size();
        int[] assigned = new int[active];
        while (budget > 0 && active > 0) {
            int each = Math.max(1, budget / active);
            for (int i = 0; i < ends.size() && budget > 0; i++) {
                int room = ends.get(i).amount - assigned[i];
                if (room > 0) {
                    int amount = Math.min(room, Math.min(each, budget));
                    assigned[i] += amount;
                    budget -= amount;
                    if (amount == room) {
                        active--;
                    }
                }
            }
        }
        for (int i = 0; i < ends.size(); i++) {
            ends.set(i, new Share(ends.get(i).end, assigned[i]));
        }
    }
}
