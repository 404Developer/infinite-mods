package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Comparator;
import java.util.PriorityQueue;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;

/** Track ends are always in world space. A trailing move can enter either fork of a switch. */
record TrackPath(Direction front, Direction right) {
    // Keep a finite search budget even for a fully loaded grid of four-way junctions.
    // A straight leg can span the maximum window of 512 whole chunk columns.
    static final int PLAN_LIMIT = 512 * com.hypixel.hytale.math.util.ChunkUtil.SIZE;
    private static final TrackPath[] ORIENTATIONS = orientations();

    /** All sections of a train reuse the same socket directions for a given rotation. */
    private static TrackPath[] orientations() {
        var paths = new TrackPath[RotationTuple.VALUES.length];
        for (RotationTuple rotation : RotationTuple.VALUES) {
            paths[rotation.index()] = new TrackPath(Direction.of(Blocks.rotate(rotation, 0, 0, -1)),
                Direction.of(Blocks.rotate(rotation, 1, 0, 0)));
        }
        return paths;
    }

    static TrackPath at(World world, long pos) {
        return ORIENTATIONS[Blocks.rotation(world, x(pos), y(pos), z(pos)).index()];
    }

    Direction entry(Rail rail) {
        return rail.layered() ? rail.flex().through(front) : rail.shape() == CURVE ? right : front.opposite();
    }

    Direction branch(Rail rail) {
        return rail.left() ? right.opposite() : right;
    }

    @Nullable
    Direction exit(Rail rail, Direction from, boolean divert) {
        Direction to = physicalExit(rail, from, divert);
        return to != null && rail.oneWay() && from != entry(rail) ? null : to;
    }

    /** Direction restrictions affect travel, never the saved geometry or the socket behind a car. */
    @Nullable Direction physicalExit(Rail rail, Direction from, boolean divert) {
        if (front == null || right == null || front.dy != 0 || right.dy != 0) return null;
        if (rail.layered()) return from.dy == 0 ? rail.flex().through(from) : null;
        if (rail.shape() == CROSSING) return from.dy == 0 ? from.opposite() : null;
        if (rail.shape() == CURVE) return from == front ? right : from == right ? front : null;
        if (from == front || rail.shape() == SWITCH && from == branch(rail)) return front.opposite();
        if (from != front.opposite()) return null;
        return rail.shape() == SWITCH && divert ? branch(rail) : front;
    }

    /** A junction allows two turns in addition to the normal through route. Never reverse in one cell. */
    boolean allows(Rail rail, Direction from, @Nullable Direction to) {
        if (to == null || to.dy != 0 || to == from) return false;
        return rail.junction() ? exit(rail, from, false) != null
            : to == exit(rail, from, false) || to == exit(rail, from, true);
    }

    private static Direction turn(Direction from, int steer) {
        return steer < 0 ? Direction.of(-from.dz, 0, from.dx) : Direction.of(from.dz, 0, -from.dx);
    }

    @Nullable
    static Direction route(World world, long pos, Rail rail, Direction from, int line) {
        boolean divert = rail.shape() == SWITCH && (rail.line() == line || Railways.on(world, pos, rail));
        return at(world, pos).exit(rail, from, divert);
    }

    /** Entry face matters on a trailing switch. The same rail can lead to two different places. */
    private record Entry(long pos, Direction from) {}
    private record Step(Entry entry, Direction exit, int distance, Step previous, int delay, boolean queued, int serial) {
        int cost() { return distance + delay; }
        Step turn(Direction direction, int sequence) {
            return new Step(entry, direction, distance, previous, delay, queued, sequence);
        }
    }

    // Estimated wait in equivalent clear rails. Charge one delay per queue, independent of
    // train length or the number of cells covered by one chain reservation. A held route
    // stays available as a fallback. Admission at the actual signal is always authoritative.
    private static Step approach(World world, @Nullable Train train, Entry entry, Rail rail, TrackPath path,
                                 Direction exit, Step previous, int serial) {
        boolean occupied = rail.occupied() && (train == null || !Train.same(train.head().wagon(), rail.car));
        boolean queued = occupied || RailSections.claimed(world, entry.pos, train);
        int delay = previous.delay;
        if (queued && !previous.queued) delay += occupied && rail.speed() == 0 ? 96 : 24;
        if (rail.kind() == SIGNAL && path.front == exit && Railways.on(world, entry.pos, rail)
                || rail.kind() == STOP && Railways.high(world, entry.pos)
                || rail.kind() == POWERED && !Railways.on(world, entry.pos, rail)
                || rail.controller() && ControllerRail.level(world, entry.pos) == 0) delay += 96;
        return new Step(entry, exit, previous.distance + 1, previous, delay, queued, serial);
    }

    private record Hop(Direction exit, int remaining) {}

    record Plan(Map<Entry, Hop> exits, long destination, int gauge, boolean busy, long origin, long[] route,
                @Nullable RailGates.End via, int onwardCost, int delay) {
        // First untraversed rail, even if a chunk that the train has yet to reach goes cold.
        int next(long pos, Direction from) {
            int left = remaining(pos, from);
            return left > 0 ? route.length - left + 1 : pos == origin ? 0 : -1;
        }

        int cost() { return exits.size() + delay + (busy ? PLAN_LIMIT : 0) + (via == null ? 0 : PLAN_LIMIT * 2 + onwardCost); }
        @Nullable Direction exit(long pos, Direction from) {
            var hop = exits.get(new Entry(pos, from));
            return hop == null ? null : hop.exit;
        }

        int remaining(long pos, Direction from) {
            var hop = exits.get(new Entry(pos, from));
            return hop == null ? -1 : hop.remaining;
        }

        boolean reaches(Train train, RailSchedule.Visit call) {
            var world = train.world();
            Rail stop = Railways.at(world, destination);
            if (stop == null && !Railways.loaded(world, destination)) RailTickets.search(world, destination);
            if (stop == null || stop.gauge() != gauge || stop.occupied()) return false;
            if (via == null) return RailMail.matches(train, destination, stop, call);
            var source = RailGates.end(world, destination, stop);
            return source != null && via.equals(RailGates.match(source).destination());
        }
    }

    /** Lowest-cost path over loaded, joined rails only. A powered turnout has an operator override. */
    record Search(@Nullable Plan plan, boolean loading) {}

    static Search plan(Train train, long origin, Direction travel, RailSchedule.Visit call) {
        return search(train.world(), train, origin, travel, call, null, null);
    }

    static Search onward(World world, long origin, Direction travel, RailSchedule.Visit call,
                         Map<RailGates.End, Integer> onward, @Nullable RailMail.Query mail) {
        return search(world, null, origin, travel, call, onward, mail);
    }

    private static Search search(World world, @Nullable Train train, long origin, Direction travel, RailSchedule.Visit call,
                                 @Nullable Map<RailGates.End, Integer> onward, @Nullable RailMail.Query mail) {
        boolean loading = false;
        // The sequence number preserves straight-before-turn ordering on equal-cost paths.
        var open = new PriorityQueue<Step>(Comparator.comparingInt(Step::cost).thenComparingInt(Step::serial));
        int serial = 0;
        var seen = new HashSet<Entry>();
        Plan waiting = null;
        open.add(new Step(null, travel, 0, null, 0, false, serial++));
        while (!open.isEmpty() && seen.size() < 4 * PLAN_LIMIT) {
            Step previous = open.remove();
            if (waiting != null && previous.cost() + 1 >= waiting.cost()) break;
            if (previous.distance >= PLAN_LIMIT) continue;
            long source = previous.entry == null ? origin : previous.entry.pos;
            long pos = RailGrade.step(world, source, previous.exit);
            if (!RailGrade.joins(world, source, previous.exit, pos)) {
                if (RailGrade.pending(world, source, previous.exit)) {
                    loading = true;
                    RailTickets.joint(world, source, pos);
                }
                continue;
            }
            Direction from = previous.exit.opposite();
            var entry = new Entry(pos, from);
            if (!seen.add(entry)) continue;
            Rail rail = Railways.at(world, pos);
            if (rail == null) continue;
            var path = at(world, pos);
            boolean facing = rail.shape() == SWITCH && from.opposite() == path.front;
            boolean locked = facing && Railways.high(world, pos);
            Direction exit = path.exit(rail, from, locked);
            if (exit == null) continue;
            Step step = approach(world, train, entry, rail, path, exit, previous, serial++);
            boolean awaitingPost = call.postal() && rail.kind() == STOP && call.matches(rail.name())
                && RailPost.pending(world, pos, rail);
            if (awaitingPost) loading = true;
            boolean local = !awaitingPost && (train != null ? RailMail.matches(train, pos, rail, call)
                : rail.kind() == STOP && call.matches(rail.name()) && (mail == null || mail.matches(world, pos)));
            if (!local && onward != null && rail.gate()) {
                var here = RailGates.end(world, pos, rail);
                var link = here == null ? null : RailGates.match(here);
                var there = link == null ? null : link.destination();
                if (here != null && there == null && GateTransit.wake(world, here, link) != null) loading = true;
                if (there != null) {
                    int cost = step.cost() + (rail.occupied() || reserved(world, pos, source) ? PLAN_LIMIT : 0);
                    onward.merge(there, cost, Math::min);
                }
                continue;
            }
            var routeGate = !local && train != null && rail.gate() ? GateTransit.route(train, pos, rail, call) : null;
            if (routeGate != null && routeGate.distance() == GateRoutes.LOADING) {
                // Do not skip a mail call while its receiving world is still checking the address.
                loading = true;
                continue;
            }
            if (local || routeGate != null) {
                Map<Entry, Hop> exits = new HashMap<>();
                long[] route = new long[step.distance];
                for (Step s = step; s.entry != null; s = s.previous) {
                    route[s.distance - 1] = s.entry.pos;
                    exits.put(s.entry, new Hop(s.exit, step.distance - s.distance + 1));
                }
                // Keep the shortest occupied platform as a fallback. A free namesake
                // beyond a different turnout takes priority in either direction.
                boolean busy = rail.occupied() || reserved(world, pos, source);
                Plan candidate = new Plan(exits, pos, rail.gauge(), busy, origin, route,
                    routeGate == null ? null : routeGate.end(), routeGate == null ? 0 : routeGate.distance(), step.delay);
                if (waiting == null || candidate.cost() < waiting.cost()) waiting = candidate;
                continue;
            }
            // The head always leaves this world at a gate. A local route cannot pass through it.
            if (rail.gate()) continue;
            open.add(step);
            if (rail.junction()) {
                open.add(step.turn(turn(from, -1), serial++));
                open.add(step.turn(turn(from, 1), serial++));
            } else if (facing && !locked) open.add(step.turn(path.branch(rail), serial++));
        }
        return new Search(waiting, loading);
    }

    @Nullable
    static Direction manual(Train train, long pos, Rail rail, Direction from) {
        return manual(train.world(), train.head().wagon(), pos, rail, from);
    }

    @Nullable
    static Direction manual(World world, Wagon lead, long pos, Rail rail, Direction from) {
        if (rail.shape() == SWITCH || rail.junction()) {
            TrackPath path = at(world, pos);
            if (rail.junction() || from == path.front.opposite()) {
                var claimed = lead.reservation;
                if (claimed != null && claimed.length > 1 && claimed[0] == pos) {
                    // A chain signal has already cleared this route. Hold its branch until the rear clears.
                    for (var exit : Direction.ALL) {
                        if (path.allows(rail, from, exit) && RailGrade.step(world, pos, exit) == claimed[1]) return exit;
                    }
                    return null;
                }
                int steer = RailRiders.of(world).keys.steer(lead);
                if (steer != 0 && rail.junction()) return turn(from, steer);
                if (steer != 0) return path.exit(rail, from, rail.left() == (steer < 0));
            }
        }
        return route(world, pos, rail, from, lead.line);
    }

    /** Inspect the route under an extended axle without planning, reserving or changing the points. */
    @Nullable
    static Direction axle(World world, long pos, Rail rail, Direction from, Wagon wagon, boolean ahead) {
        if (rail.shape() != SWITCH && !rail.junction()) return route(world, pos, rail, from, wagon.line);
        var path = at(world, pos);
        var other = rail.car;
        // Spacers retain the locked route just like cars. A passing train owns neither axle.
        if (Train.same(wagon, other) && other.index == wagon.index + (ahead ? -1 : 1)
            && from == (ahead ? other.in : other.out) && path.allows(rail, other.in, other.out)) {
            return ahead ? other.out : other.in;
        }
        if (ahead && wagon.index == 0) {
            if (wagon.phase > 0 && path.allows(rail, from, wagon.nextExit)) return wagon.nextExit;
            var plan = wagon.schedule == null ? null : wagon.schedule.plan;
            if (plan != null && plan.gauge() == rail.gauge(from)) {
                Direction exit = plan.exit(pos, from);
                if (path.allows(rail, from, exit)) return exit;
            }
            return manual(world, wagon, pos, rail, from);
        }
        if (!ahead && wagon.previousEntry != null && path.allows(rail, wagon.previousEntry, from)) {
            return wagon.previousEntry;
        }
        return route(world, pos, rail, from, wagon.line);
    }

    /** Follow locked wheels, timetable or steering without invalidating a route during look-ahead. */
    @Nullable
    static Direction preview(Train train, long pos, Rail rail, Direction from, boolean first) {
        var lead = train.head().wagon();
        if (first && lead.phase > 0 && lead.nextExit != null) {
            return at(train.world(), pos).allows(rail, from, lead.nextExit) ? lead.nextExit : null;
        }
        if (lead.schedule == null || RailRiders.driven(train)) return manual(train, pos, rail, from);
        var plan = lead.schedule.plan;
        if (plan == null || plan.gauge() != rail.gauge(from)) return null;
        Direction exit = plan.exit(pos, from);
        return at(train.world(), pos).allows(rail, from, exit) ? exit : null;
    }

    @Nullable
    static Direction route(Train train, long pos, Rail rail, Direction from) {
        World world = train.world();
        Wagon car = train.head().wagon();
        var order = car.schedule;
        // Recheck even a cached plan. A rebuilt approach may face the same way at another height.
        if (!RailGrade.joins(world, train.head().pos(), from.opposite(), pos)) {
            if (order != null) order.plan = null;
            return null;
        }
        // Once the train leaves the centre, this joint is reserved. A reload must not reset
        // the wheels to the previous centre while the remote timetable destination wakes up.
        if (car.phase > 0 && car.nextExit != null) {
            var joint = at(world, pos);
            return joint.allows(rail, from, car.nextExit) ? car.nextExit : null;
        }
        if (order == null || RailRiders.driven(train)) return manual(train, pos, rail, from);
        if (order.plan != null && order.plan.gauge() != rail.gauge(from)) order.plan = null;
        // A save can straddle a joint. Recover the intended turnout before completing the crossing.
        if (order.plan == null && order.next() != null && car.phase > 0) {
            order.plan = plan(train, train.head().pos(), car.out, order.next()).plan();
        }
        if (order.plan == null) return null;
        Direction to = order.plan.exit(pos, from);
        var path = at(world, pos);
        if (path.allows(rail, from, to)) return to;
        order.plan = null;
        return null;
    }

    /** Treat a turnout as one physical block, including the unused branch. */
    boolean touches(Rail rail, Direction side) {
        return front != null && right != null && front.dy == 0 && right.dy == 0 && side.dy == 0
            && (rail.shape() == CROSSING || side == front || (rail.shape() != CURVE && side == front.opposite())
            || ((rail.shape() == CURVE || rail.shape() == SWITCH) && side == branch(rail)));
    }

    static boolean connects(World world, long pos, Direction face) {
        return RailGrade.joins(world, pos, face, RailGrade.step(world, pos, face));
    }

    /** A car already rolling over the joint has priority, including after a save. */
    static boolean reserved(World world, long pos, long origin) {
        if (CouplerTakeup.reserved(world, pos)) return true;
        Rail target = Railways.at(world, pos);
        if (target == null) return false;
        var path = at(world, pos);
        for (Direction side : Direction.ALL) {
            if (!path.touches(target, side)) continue;
            long other = RailGrade.step(world, pos, side);
            if (other == origin) continue;
            Rail rail = Railways.at(world, other);
            if (rail != null && rail.car != null && rail.car.phase > 0 && rail.car.out == side.opposite()
                && RailGrade.joins(world, pos, side, other)) {
                return true;
            }
        }
        return false;
    }
}
