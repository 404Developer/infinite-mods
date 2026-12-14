package com.hytaleinfinite.kinetic.fluid;

import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import javax.annotation.Nullable;

/** Cached pipe paths contain coordinates only. Resolve every storage face again before moving fluid. */
record PumpPath(Direction front, List<Tap> back, List<Tap> ahead, boolean bypass) {
    static final int RANGE = 16;

    record Storage(Object identity, FluidPort port) {}

    @FunctionalInterface
    interface Ports {
        @Nullable Storage find(long pos, Direction face);
    }

    private record Step(long pos, Step parent, int distance) {}

    private record Tap(long pos, Direction face, Step line) {
        void count(Long2IntOpenHashMap traffic, int moved) {
            for (Step step = line; step != null; step = step.parent) {
                traffic.addTo(step.pos, moved);
            }
        }
    }

    static PumpPath trace(long pos, Direction front, Long2IntMap pipes) {
        var rear = new LongOpenHashSet();
        var forward = new LongOpenHashSet();
        var back = search(pos, front.opposite(), pipes, rear);
        var ahead = search(pos, front, pipes, forward);
        return new PumpPath(front, back, ahead, !Collections.disjoint(rear, forward));
    }

    /** Breadth first so a loop cannot inflate a tank's share or hide its shorter route. */
    private static List<Tap> search(long pump, Direction start, Long2IntMap pipes, LongOpenHashSet seen) {
        List<Tap> taps = new ArrayList<>();
        var queue = new ArrayDeque<Step>();
        queue.add(new Step(pump, null, 0));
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
                } else if (here.distance + 1 < RANGE && (pipes.get(next) & FluidPipe.bit(d.opposite())) != 0
                        && seen.add(next)) {
                    queue.add(new Step(next, here.distance == 0 ? null : here, here.distance + 1));
                }
            }
        }
        return taps;
    }

    void transfer(Ports ports, MechanicalPump pump, boolean reverse, int limit, Long2IntOpenHashMap traffic) {
        if (bypass) {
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
            if (!from.base.equals(to.base)) {
                pump.moved = move(from, to, limit, traffic);
            }
            pump.fluid = fluid;
            pump.status = pump.moved > 0 ? "Pumping" : "No compatible outlet with space";
            return;
        }
        // Rotate the first choice to share a single odd millibucket and competing supply types.
        Collections.rotate(sources, pump.cursor);
        Collections.rotate(sinks, pump.cursor++);
        var tried = new HashSet<String>();
        for (End source : sources) {
            String fluid = source.port.fluid();
            if (!tried.add(fluid)) {
                continue;
            }
            int moved = divide(sources, sinks, fluid, limit, traffic);
            if (moved > 0) {
                pump.moved = moved;
                pump.fluid = fluid;
                pump.status = "Pumping";
                return;
            }
        }
        pump.status = "No compatible outlet with space";
    }

    private static List<End> resolve(Ports ports, List<Tap> taps, boolean input) {
        List<End> ends = new ArrayList<>();
        for (Tap tap : taps) {
            Storage storage = ports.find(tap.pos, tap.face);
            if (storage == null) {
                continue;
            }
            FluidPort port = storage.port;
            if (input ? port.canExtract() && port.amount() > 0 : port.canInsert()) {
                ends.add(new End(storage.identity, port, tap));
            }
        }
        return ends;
    }

    /** A port is live for one transfer only. The allowance is measured by simulation before either side changes. */
    private record End(Object base, FluidPort port, Tap tap) {}
    private record Share(End end, int amount) {}

    private static int move(End from, End to, int amount, Long2IntOpenHashMap traffic) {
        int n = FluidLookup.move(from.port, to.port, amount);
        if (n > 0) {
            from.tap.count(traffic, n);
            to.tap.count(traffic, n);
        }
        return n;
    }

    private static int divide(List<End> sources, List<End> sinks, String fluid, int limit, Long2IntOpenHashMap traffic) {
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
                moved += move(source.end, sink.end, take, traffic);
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
