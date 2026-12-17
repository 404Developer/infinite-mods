package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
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
    private static final int NO_SIGNAL = -1;
    // One refresh budget across all gauges, but a post only enables section checks on its own gauge.
    private final Long2IntLinkedOpenHashMap signals = new Long2IntLinkedOpenHashMap();
    private final int[] signalCounts = new int[Railways.TRACKS.size()];
    private final LongSet stations = new LongOpenHashSet();

    private RailSections() {
        signals.defaultReturnValue(NO_SIGNAL);
    }

    private void setSignalGauge(long pos, int gauge) {
        int previous = gauge == NO_SIGNAL ? signals.remove(pos) : signals.put(pos, gauge);
        if (previous == gauge) return;
        if (previous != NO_SIGNAL) signalCounts[previous]--;
        if (gauge != NO_SIGNAL) signalCounts[gauge]++;
    }

    enum Aspect {
        STOPPED(Blocks.DEFAULT_STATE, "Red · Wait for the train to clear"),
        HELD(Blocks.DEFAULT_STATE, "Red · Manual hold"),
        POWERED(Blocks.DEFAULT_STATE, "Red · Switch off power to release"),
        DISCONNECTED(Blocks.DEFAULT_STATE, "Red · Connect track of the same gauge ahead of the arrow"),
        UNKNOWN(Blocks.DEFAULT_STATE, "Red · Load the route or add a signal within 128 rails"),
        APPROACH("Approach", "Amber · Proceed toward a stop, signal or track end"),
        CLEAR("Clear", "Green · Proceed");

        final String state;
        final String description;
        Aspect(String state, String description) { this.state = state; this.description = description; }
    }

    static void index(World world, long pos, Rail rail) {
        if (rail.kind() != SIGNAL && rail.kind() != STOP) return;
        var network = NETWORKS.computeIfAbsent(world, ignored -> new RailSections());
        if (rail.kind() == SIGNAL) {
            network.stations.remove(pos);
            network.setSignalGauge(pos, rail.gauge());
        } else {
            network.setSignalGauge(pos, NO_SIGNAL);
            network.stations.add(pos);
        }
    }

    static void remove(World world, long pos) {
        var network = NETWORKS.get(world);
        if (network == null) return;
        network.setSignalGauge(pos, NO_SIGNAL);
        network.stations.remove(pos);
    }

    /** Lamp updates have a budget. Admission always reads the live track on the world's thread. */
    static void refresh(World world, LongSet dirty) {
        var network = NETWORKS.get(world);
        if (network == null || world.getTick() % 4 != 0) return;
        int count = Math.min(16, network.signals.size());
        for (int i = 0; i < count; i++) {
            long next = network.signals.firstLongKey();
            network.signals.getAndMoveToLast(next);
            dirty.add(next);
        }
    }

    /** A route can start at either end and climb one block per track cell. */
    static List<String> nearby(Train train) {
        World world = train.world();
        var network = NETWORKS.get(world);
        if (network == null) return List.of();
        var names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        int gauge = train.head().rail().gauge();
        for (long other : network.stations) {
            if (!inRange(train.head().pos(), other) && !inRange(train.last().pos(), other)) continue;
            Rail rail = Railways.at(world, other);
            if (rail != null && rail.kind() == STOP && rail.gauge() == gauge && !RailSchedule.clean(rail.name).isEmpty()) {
                names.add(rail.name);
            }
        }
        return List.copyOf(names);
    }

    private static boolean inRange(long pos, long station) {
        return Math.abs(y(pos) - y(station)) <= TrackPath.PLAN_LIMIT
            && Math.abs(x(pos) - x(station)) + Math.abs(z(pos) - z(station)) <= TrackPath.PLAN_LIMIT;
    }

    private static boolean boundary(Rail rail) { return rail.kind() == SIGNAL || rail.kind() == STOP; }

    private static boolean other(@Nullable Train own, long pos) {
        return own == null || !own.contains(pos);
    }

    private static boolean anySignals(World world, int gauge) {
        RailSections network = NETWORKS.get(world);
        return network != null && network.signalCounts[gauge] != 0;
    }

    /** Do not let manual placement bypass a reservation. A waiting train may queue on the post. */
    static boolean reserved(World world, long pos, Rail rail, @Nullable Train train) {
        if (boundary(rail) || !anySignals(world, rail.gauge())) return false;
        Aspect aspect = scan(world, pos, train, false, pos);
        return aspect == Aspect.STOPPED || aspect == Aspect.UNKNOWN;
    }

    static Aspect lamp(World world, long pos, Rail rail) {
        if (rail.mode) return Aspect.HELD;
        if (Railways.high(world, pos)) return Aspect.POWERED;
        Direction front = TrackPath.at(world, pos).front();
        if (front == null || front.dy != 0) return Aspect.DISCONNECTED;
        long first = RailGrade.step(world, pos, front);
        Rail next = Railways.at(world, first);
        if (next == null || !RailGrade.joins(world, pos, front, first)) {
            return RailGrade.pending(world, pos, front) ? Aspect.UNKNOWN : Aspect.DISCONNECTED;
        }
        if (next.occupied() || rail.car != null && (rail.car.phase > 0 || rail.car.out != front || rail.index() != 0)) {
            return Aspect.STOPPED;
        }
        // The driver waiting on the post sees the same permission as admission, including on a turnout.
        Train own = rail.occupied() ? Train.find(world, pos, rail) : null;
        if (rail.occupied() && own == null) return Aspect.UNKNOWN;
        Aspect aspect = scan(world, first, own, true, pos);
        if (own == null && aspect == Aspect.STOPPED && soleTrainOnLoop(world, pos, front)) return Aspect.CLEAR;
        return aspect;
    }

    /**
     * With one post on a closed oval the approach and departure are the same section. Show the
     * approaching train its own permission, just as admit does. Never exempt a branch, another
     * train, a missing partner or an open end. Placement and dispatch still use the full section.
     */
    private static boolean soleTrainOnLoop(World world, long post, Direction front) {
        Train only = null;
        Direction travel = front;
        long pos = post;
        for (int count = 0; count <= LIMIT; count++) {
            long next = RailGrade.step(world, pos, travel);
            Rail rail = Railways.at(world, next);
            if (rail == null || !RailGrade.joins(world, pos, travel, next)) return false;
            if (next == post) return travel == front && only != null;
            pos = next;
            if (boundary(rail) || rail.kind() == SWITCH || rail.kind() == CROSSING) return false;
            if (rail.occupied()) {
                if (only == null) only = Train.find(world, pos, rail);
                if (only == null || other(only, pos)) return false;
            }
            travel = TrackPath.at(world, pos).exit(rail, travel.opposite(), false);
            if (travel == null) return false;
        }
        return false;
    }

    static Aspect admit(Train train, long target) {
        Rail origin = train.head().rail();
        if (!boundary(origin)) return Aspect.CLEAR;
        Direction front = train.head().wagon().out;
        if (!RailGrade.joins(train.world(), train.head().pos(), front, target)) {
            return RailGrade.pending(train.world(), train.head().pos(), front) ? Aspect.UNKNOWN : Aspect.DISCONNECTED;
        }
        boolean signal = origin.kind() == SIGNAL;
        if (!signal && !anySignals(train.world(), origin.gauge())) return Aspect.CLEAR;
        if (signal && front == TrackPath.at(train.world(), train.head().pos()).front()) {
            if (origin.mode) return Aspect.HELD;
            if (Railways.high(train.world(), train.head().pos())) return Aspect.POWERED;
        }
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
            if (rail.occupied() && other(own, pos)) occupied = true;
            if (boundary(rail)) return occupied ? Aspect.STOPPED : Aspect.APPROACH;
            TrackPath path = TrackPath.at(world, pos);
            for (Direction side : Direction.ALL) {
                if (!path.touches(rail, side)) continue;
                long neighbour = RailGrade.step(world, pos, side);
                if (neighbour == origin || seen.contains(neighbour)) continue;
                Rail next = Railways.at(world, neighbour);
                if (next == null || !RailGrade.joins(world, pos, side, neighbour)) {
                    if (RailGrade.pending(world, pos, side)) {
                        if (own != null && !own.head().wagon().parked) RailTickets.search(world, neighbour);
                        unknown = true;
                    } else caution = true;
                    continue;
                }
                if (boundary(next)) {
                    if (next.kind() == SIGNAL) protectedSection = true;
                    if (next.kind() == STOP || Railways.on(world, neighbour, next) || next.occupied()) caution = true;
                    if (next.car != null && next.car.phase > 0 && next.car.out == side.opposite()
                        && other(own, neighbour)) occupied = true;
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
