package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;

/** The train itself reserves the section. A saved crossing cannot lose a separate lock on reload. */
final class RailSections {
    private static final Map<World, RailSections> NETWORKS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final int LIMIT = 128;
    private final LongLinkedOpenHashSet signals = new LongLinkedOpenHashSet();
    private final LongSet stations = new LongOpenHashSet();

    enum Aspect {
        STOPPED(Blocks.DEFAULT_STATE, "Red · Section occupied"),
        HELD(Blocks.DEFAULT_STATE, "Red · Held by switch or power"),
        UNKNOWN(Blocks.DEFAULT_STATE, "Red · Check route, loaded track and signal spacing"),
        APPROACH("Approach", "Amber · Approach the next stop or signal"),
        CLEAR("Clear", "Green · Section clear");

        final String state;
        final String description;
        Aspect(String state, String description) { this.state = state; this.description = description; }
    }

    static void index(World world, long pos, Rail rail) {
        if (rail.kind() != SIGNAL && rail.kind() != STOP) return;
        var network = NETWORKS.computeIfAbsent(world, ignored -> new RailSections());
        if (rail.kind() == SIGNAL) network.signals.add(pos);
        else network.stations.add(pos);
    }

    static void remove(World world, long pos) {
        var network = NETWORKS.get(world);
        if (network == null) return;
        network.signals.remove(pos);
        network.stations.remove(pos);
    }

    /** Lamp updates have a budget. Admission always reads the live track on the world's thread. */
    static void refresh(World world, LongSet dirty) {
        var network = NETWORKS.get(world);
        if (network == null || world.getTick() % 4 != 0) return;
        int count = Math.min(16, network.signals.size());
        for (int i = 0; i < count; i++) {
            long next = network.signals.removeFirstLong();
            network.signals.add(next);
            dirty.add(next);
        }
    }

    static List<String> nearby(World world, long pos) {
        var network = NETWORKS.get(world);
        if (network == null) return List.of();
        var names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (long other : network.stations) {
            if (y(pos) != y(other) || Math.abs(x(pos) - x(other)) + Math.abs(z(pos) - z(other)) > LIMIT) continue;
            Rail rail = Railways.at(world, other);
            if (rail != null && rail.kind() == STOP && !RailSchedule.clean(rail.name).isEmpty()) names.add(rail.name);
        }
        return List.copyOf(names);
    }

    private static boolean boundary(Rail rail) { return rail.kind() == SIGNAL || rail.kind() == STOP; }

    private static boolean other(@Nullable Train own, long pos) {
        return own == null || own.head().pos() != pos && (own.tail() == null || own.tail().pos() != pos);
    }

    private static boolean anySignals(World world) {
        RailSections network = NETWORKS.get(world);
        return network != null && !network.signals.isEmpty();
    }

    /** Do not let manual placement bypass a reservation. A waiting train may queue on the post. */
    static boolean reserved(World world, long pos, Rail rail, @Nullable Train train) {
        if (boundary(rail) || !anySignals(world)) return false;
        Aspect aspect = scan(world, pos, train, false, pos);
        return aspect == Aspect.STOPPED || aspect == Aspect.UNKNOWN;
    }

    static Aspect lamp(World world, long pos, Rail rail) {
        if (Railways.on(world, pos, rail)) return Aspect.HELD;
        Direction front = TrackPath.at(world, pos).front();
        if (front == null || front.dy != 0) return Aspect.UNKNOWN;
        long first = offset(pos, front);
        Rail next = Railways.at(world, first);
        if (next == null || !TrackPath.at(world, first).touches(next, front.opposite())) return Aspect.UNKNOWN;
        if (rail.car != null && rail.car.phase > 0 && rail.car.out == front) return Aspect.STOPPED;
        return scan(world, first, null, true, pos);
    }

    static Aspect admit(Train train, long target) {
        Rail origin = train.head().rail();
        if (!boundary(origin)) return Aspect.CLEAR;
        boolean signal = origin.kind() == SIGNAL;
        if (!signal && !anySignals(train.world())) return Aspect.CLEAR;
        if (signal && train.head().wagon().out == TrackPath.at(train.world(), train.head().pos()).front()
            && Railways.on(train.world(), train.head().pos(), origin)) return Aspect.HELD;
        return scan(train.world(), target, train, signal, train.head().pos());
    }

    /**
     * Flood the contiguous section on both sides of a turnout, stopping at posts and stations.
     * The first train moving off a boundary claims the whole section even before its centre crosses
     * the joint. The tail keeps the claim until the last car has cleared. No stale lease to expire.
     */
    private static Aspect scan(World world, long first, @Nullable Train own, boolean protectedSection, long origin) {
        var seen = new LongOpenHashSet();
        var queue = new LongArrayFIFOQueue();
        queue.enqueue(first);
        seen.add(first);
        boolean occupied = false, caution = false, unknown = false;
        while (!queue.isEmpty()) {
            long pos = queue.dequeueLong();
            Rail rail = Railways.at(world, pos);
            if (rail == null) return Aspect.UNKNOWN;
            if (other(own, pos) && rail.occupied()) occupied = true;
            if (boundary(rail)) return occupied ? Aspect.STOPPED : Aspect.APPROACH;
            TrackPath path = TrackPath.at(world, pos);
            for (Direction side : Direction.ALL) {
                if (!path.touches(rail, side)) continue;
                long neighbour = offset(pos, side);
                if (neighbour == origin || seen.contains(neighbour)) continue;
                Rail next = Railways.at(world, neighbour);
                if (next == null) {
                    if (!Railways.loaded(world, neighbour) || !Railways.endOfLine(world, neighbour)) unknown = true;
                    else caution = true;
                    continue;
                }
                if (!TrackPath.at(world, neighbour).touches(next, side.opposite())) continue;
                if (boundary(next)) {
                    if (next.kind() == SIGNAL) protectedSection = true;
                    if (next.kind() == STOP || Railways.on(world, neighbour, next) || next.occupied()) caution = true;
                    if (other(own, neighbour) && next.car != null && next.car.phase > 0
                        && next.car.out == side.opposite()) occupied = true;
                    continue;
                }
                if (seen.size() == LIMIT) {
                    unknown = true;
                    continue;
                }
                seen.add(neighbour);
                queue.enqueue(neighbour);
            }
            if (protectedSection && occupied) return Aspect.STOPPED;
        }
        if (!protectedSection) return Aspect.CLEAR;
        if (occupied) return Aspect.STOPPED;
        if (unknown) return Aspect.UNKNOWN;
        return caution ? Aspect.APPROACH : Aspect.CLEAR;
    }
}
