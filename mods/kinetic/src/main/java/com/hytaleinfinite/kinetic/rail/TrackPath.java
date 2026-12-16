package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;

/** Track ends are always in world space. A trailing move can enter either fork of a switch. */
record TrackPath(Direction front, Direction right) {
    static TrackPath at(World world, long pos) {
        var rotation = Blocks.rotation(world, x(pos), y(pos), z(pos));
        return new TrackPath(Direction.of(Blocks.rotate(rotation, 0, 0, -1)),
            Direction.of(Blocks.rotate(rotation, 1, 0, 0)));
    }

    @Nullable
    Direction exit(Rail rail, Direction from, boolean divert) {
        if (front == null || right == null || front.dy != 0 || right.dy != 0) return null;
        if (rail.kind() == CURVE) return from == front ? right : from == right ? front : null;
        if (from == front || rail.kind() == SWITCH && from == right) return front.opposite();
        if (from != front.opposite()) return null;
        return rail.kind() == SWITCH && divert ? right : front;
    }

    @Nullable
    static Direction route(World world, long pos, Rail rail, Direction from, int line) {
        boolean divert = rail.kind() == SWITCH && (rail.line() == line || Railways.on(world, pos, rail));
        return at(world, pos).exit(rail, from, divert);
    }

    /** Entry face matters on a trailing switch. The same rail can lead to two different places. */
    private record Entry(long pos, Direction from) {}
    private record Step(Entry entry, Direction exit, int distance, Step previous) {}

    record Plan(Map<Entry, Direction> exits, long destination) {
        @Nullable Direction exit(long pos, Direction from) { return exits.get(new Entry(pos, from)); }

        boolean reaches(World world, String station) {
            Rail stop = Railways.at(world, destination);
            return stop != null && stop.kind() == STOP && station.equalsIgnoreCase(stop.name);
        }
    }

    /** Shortest path over loaded, joined rails only. A powered turnout has an operator override. */
    @Nullable
    static Plan plan(World world, long origin, Direction travel, String station) {
        var open = new ArrayDeque<Step>();
        var seen = new HashSet<Entry>();
        open.add(new Step(null, travel, 0, null));
        while (!open.isEmpty() && seen.size() < 384) {
            Step previous = open.remove();
            if (previous.distance >= 128) continue;
            long pos = offset(previous.entry == null ? origin : previous.entry.pos, previous.exit);
            Direction from = previous.exit.opposite();
            var entry = new Entry(pos, from);
            if (!seen.add(entry)) continue;
            Rail rail = Railways.at(world, pos);
            if (rail == null) continue;
            var path = at(world, pos);
            boolean facing = rail.kind() == SWITCH && from.opposite() == path.front;
            boolean locked = facing && Railways.high(world, pos);
            Direction exit = path.exit(rail, from, locked);
            if (exit == null) continue;
            Step step = new Step(entry, exit, previous.distance + 1, previous);
            if (rail.kind() == STOP && station.equalsIgnoreCase(rail.name)) {
                Map<Entry, Direction> exits = new HashMap<>();
                for (Step s = step; s.entry != null; s = s.previous) exits.put(s.entry, s.exit);
                return new Plan(exits, pos);
            }
            open.add(step);
            if (facing && !locked) open.add(new Step(entry, path.right, step.distance, previous));
        }
        return null;
    }

    @Nullable
    static Direction route(Train train, long pos, Rail rail, Direction from) {
        World world = train.world();
        Wagon car = train.head().wagon();
        var order = car.schedule;
        if (order == null || RailRiders.driven(train)) return route(world, pos, rail, from, car.line);
        // A save can straddle a joint. Recover the intended turnout before completing the crossing.
        if (order.plan == null && order.next() != null && car.phase > 0) {
            order.plan = plan(world, train.head().pos(), car.out, order.next().station());
        }
        if (order.plan == null) return null;
        Direction to = order.plan.exit(pos, from);
        var path = at(world, pos);
        if (to != null && (to == path.exit(rail, from, true) || to == path.exit(rail, from, false))) return to;
        order.plan = null;
        return null;
    }

    /** Treat a turnout as one physical block, including the unused branch. */
    boolean touches(Rail rail, Direction side) {
        return front != null && front.dy == 0 && side.dy == 0 && (side == front || (rail.kind() != CURVE && side == front.opposite())
            || ((rail.kind() == CURVE || rail.kind() == SWITCH) && side == right));
    }

    static boolean connects(World world, long pos, Direction face) {
        long next = offset(pos, face);
        Rail rail = Railways.at(world, next);
        return rail != null && at(world, next).exit(rail, face.opposite(), false) != null;
    }

    /** A car already rolling over the joint has priority, including after a save. */
    static boolean reserved(World world, long pos, long origin) {
        for (Direction side : Direction.ALL) {
            if (side.dy != 0) continue;
            long other = offset(pos, side);
            if (other == origin) continue;
            Rail rail = Railways.at(world, other);
            if (rail != null && rail.car != null && rail.car.phase > 0 && rail.car.out == side.opposite()) {
                return true;
            }
        }
        return false;
    }
}
