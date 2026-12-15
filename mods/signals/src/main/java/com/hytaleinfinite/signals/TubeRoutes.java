package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.Tube.Kind;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Shortest open paths, in a stable face order. Only the distributor favors its next branch over distance. */
final class TubeRoutes {
    private static final String DIRECTIONS = "DUNSWE";
    private static final int LIMIT = 500;
    // An adapter may forward a simulated insert right back into the same network.
    private static final ThreadLocal<Boolean> SEARCHING = new ThreadLocal<>();

    private TubeRoutes() {}

    static boolean valid(String route) {
        return route != null && route.length() <= LIMIT && route.chars().allMatch(c -> DIRECTIONS.indexOf(c) >= 0);
    }

    static Direction first(String path) {
        return Direction.ALL[DIRECTIONS.indexOf(path.charAt(0))];
    }

    static long base(World world, long pos) {
        return Blocks.base(world, x(pos), y(pos), z(pos));
    }

    @Nullable
    static ItemPort port(World world, long pos, Direction face) {
        var type = Blocks.type(world, x(pos), y(pos), z(pos));
        return type == null || Blocks.isClear(type) ? null : ItemLookup.find(world, x(pos), y(pos), z(pos), face);
    }

    /** Include both halves of a closed link when deciding which arm a wrench can pick up. */
    static boolean connects(World world, long pos, Tube tube, Direction face, boolean ignoreClosed) {
        long adjacent = offset(pos, face);
        Tube other = Tube.at(world, adjacent);
        if (other == null) {
            return port(world, adjacent, face.opposite()) != null;
        }
        if (!tube.joins(other)) {
            return false;
        }
        return other.junction() ? ignoreClosed || other.open(face.opposite())
            : other.output(world, adjacent).axis() == face.axis();
    }

    static int links(World world, long pos, Tube tube) {
        int links = 0;
        for (Direction d : Direction.ALL) {
            if (tube.open(d) && connects(world, pos, tube, d, false)) {
                links |= Tube.bit(d);
            }
        }
        return links;
    }

    /** Only read operations are available to the route planner. */
    interface Network {
        @Nullable Tube at(long pos);
        Direction output(long pos, Tube tube);
        boolean receives(long pos, Direction side, long source, ItemStack item);
    }

    private record Loaded(World world) implements Network {
        @Override public Tube at(long pos) { return Tube.at(world, pos); }
        @Override public Direction output(long pos, Tube tube) { return tube.output(world, pos); }

        @Override
        public boolean receives(long pos, Direction side, long source, ItemStack item) {
            ItemPort port = port(world, pos, side);
            return port != null && port.canInsert() && base(world, pos) != source && port.insert(item, true) > 0;
        }
    }

    /** Empty means no route. The caller commits nothing until it has received a complete path. */
    static String find(World world, long start, Tube tube, Direction entry, long source, ItemStack item) {
        if (SEARCHING.get() != null) {
            return "";
        }
        SEARCHING.set(true);
        try {
            return plan(new Loaded(world), start, tube, entry, source, item);
        } finally {
            SEARCHING.remove();
        }
    }

    static String plan(Network network, long start, Tube tube, Direction entry, long source, ItemStack item) {
        if (tube.kind != Kind.DISTRIBUTOR) {
            return search(network, start, tube, source, item, null);
        }
        for (int i = 0; i < Direction.ALL.length; i++) {
            Direction d = Direction.ALL[(tube.next(entry) + i) % Direction.ALL.length];
            if (d != entry && tube.open(d)) {
                String path = search(network, start, tube, source, item, d);
                if (!path.isEmpty()) {
                    return path;
                }
            }
        }
        return "";
    }

    private record Step(long pos, Tube tube, @Nullable Step parent, @Nullable Direction via) {
        String finish(Direction exit) {
            StringBuilder path = new StringBuilder().append(DIRECTIONS.charAt(exit.ordinal()));
            for (Step step = this; step.parent != null; step = step.parent) {
                path.append(DIRECTIONS.charAt(step.via.ordinal()));
            }
            return path.reverse().toString();
        }
    }

    private static String search(Network network, long start, Tube tube, long source, ItemStack item, @Nullable Direction branch) {
        LongOpenHashSet seen = new LongOpenHashSet();
        ArrayDeque<Step> queue = new ArrayDeque<>();
        queue.add(new Step(start, tube, null, null));
        seen.add(start);
        while (!queue.isEmpty()) {
            Step step = queue.removeFirst();
            Direction only = step.tube.junction() ? null : network.output(step.pos, step.tube);
            for (Direction d : Direction.ALL) {
                if (step.parent == null && branch != null && d != branch
                        || (only != null ? only != d : !step.tube.open(d))) {
                    continue;
                }
                long adjacent = offset(step.pos, d);
                if (adjacent == source || seen.contains(adjacent)) {
                    continue;
                }
                Tube next = network.at(adjacent);
                if (next != null && !next.store()) {
                    boolean inlet = next.junction() ? next.open(d.opposite()) : network.output(adjacent, next) == d;
                    if (seen.size() < LIMIT && step.tube.joins(next) && inlet && next.accepts(item)
                            && (next.cargo == null || next.entry == d.opposite() && !next.blocked)) {
                        seen.add(adjacent);
                        queue.addLast(new Step(adjacent, next, step, d));
                    }
                } else if (network.receives(adjacent, d.opposite(), source, item)) {
                    return step.finish(d);
                }
            }
        }
        return "";
    }

    /** Recheck the next joint even on a saved route. No item leaves its owner until the receiver takes it. */
    static boolean forward(World world, long pos, Tube tube, boolean simulate) {
        if (tube.route.isEmpty() || tube.cargo == null) {
            return false;
        }
        Direction exit = first(tube.route);
        if (!tube.outlet(world, pos, exit)) {
            return false;
        }
        long adjacent = offset(pos, exit);
        Direction inlet = exit.opposite();
        Tube next = Tube.at(world, adjacent);
        if (next != null && !next.store()) {
            if (!tube.joins(next) || !next.inlet(world, adjacent, inlet) || !next.accepts(tube.cargo)
                    || next.cargo != null && (!simulate || next.entry != inlet || next.blocked)) {
                return false;
            }
            if (!simulate) {
                next.receive(tube.cargo, tube.origin, inlet, tube.route.substring(1));
                Tubes.changed(world, adjacent);
            }
            return true;
        }
        ItemPort port = port(world, adjacent, inlet);
        return port != null && port.canInsert() && base(world, adjacent) != tube.origin
            && port.insert(tube.cargo, simulate) == 1;
    }
}
