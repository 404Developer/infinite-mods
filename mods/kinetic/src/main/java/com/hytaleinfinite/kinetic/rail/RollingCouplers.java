package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.RailOrders.Result;
import com.hytaleinfinite.kinetic.rail.Train.Car;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.CartWorks.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** Explicit coupling on a level siding. A train moving through the yard can never pick up a frame. */
final class RollingCouplers {
    private RollingCouplers() {}

    /** Even a straight proxy block can carry a curved segment or a transition into a bend. */
    static boolean level(World world, long pos, Rail rail) {
        return rail.shape() != Rail.CURVE && rail.shape() != Rail.RAMP && rail.flex() == null
            && !RailBends.curved(world, pos);
    }

    static boolean straight(World world, Car car) {
        Wagon w = car.wagon();
        return w.grade == 0 && w.in == w.out.opposite() && w.out.dy == 0
            && level(world, car.pos(), car.rail());
    }

    /** A held extension must leave room for every overhanging deck in the train. */
    static boolean canExtend(Train train, long target) {
        Rail rail = at(train.world(), target);
        if (rail == null || rail.gauge() != train.gauge() || train.count() >= Train.frameLimit()
                || train.cars().size() >= Train.lengthLimit() || !stopped(train) || occupied(train)
                || !complete(train)) return false;
        LongSet cells = footprint(train);
        return cells != null && !cells.contains(target) && !cells.contains(offset(target, Direction.UP));
    }

    /** The deck already holds the pivots together. Change only the optional drawbar. */
    static Result toggleBody(Train train, Wagon pivot) {
        if (!stopped(train) || occupied(train)) return Result.BUSY;
        Car mate = train.buddy(pivot);
        if (mate == null || (pivot.body == null) == (mate.wagon().body == null) || !complete(train)) {
            return Result.BODY;
        }
        // A cart deck needs its original drawbar. A long bogie span is held by the deck alone.
        if (cart(pivot) || Math.abs(pivot.index - mate.wagon().index) != pitch(pivot, mate.wagon())) return Result.BODY;
        boolean attach = !TrainLinks.visible(pivot, mate.wagon());
        pivot.bodyCoupled = mate.wagon().bodyCoupled = attach;
        var selected = train.cars().get(pivot.index);
        selected.save(train.world());
        mate.save(train.world());
        sound(train.world(), selected.pos(), "Couple");
        return attach ? Result.COUPLED : Result.UNLINKED;
    }

    /** Use an exposed end. For a single car prefer the nearer neighbour, then the rear at a tie. */
    static Result couple(Train train, long pos) {
        var end = train.car(pos);
        if (end == null || !straight(train.world(), end) || end.wagon().spacer) return Result.NO_ROOM;
        var rear = train.last().pos() == pos ? seek(train, end, end.wagon().in) : null;
        var front = train.head().pos() == pos ? seek(train, end, end.wagon().out) : null;
        var target = rear == null || front != null && front.distance < rear.distance ? front : rear;
        if (target == null) return Result.NO_ROOM;
        if (target.rail == null) return Result.BUSY;
        Train other = Train.find(train.world(), target.pos, target.rail);
        if (other == null) return Result.BUSY;
        var mate = other.car(target.pos);
        if (mate == null || !straight(train.world(), mate)) return Result.NO_ROOM;
        return join(train, end, other, mate, false);
    }

    private record Neighbour(long pos, int distance, @Nullable Rail rail) {}

    /** A long bogie occupies a rail on each side of its pivot. Drawbars on carts keep their own range. */
    private static int endDistance(int centres, Wagon a, Wagon b) {
        return centres - (pitch(a, b) - 1);
    }

    private static boolean inReach(int gauge, int centres, Wagon a, Wagon b) {
        if (cart(a) && cart(b)) return centres <= cartCouplingRange();
        return endDistance(centres, a, b) <= couplingRange(gauge);
    }

    @Nullable
    private static Neighbour seek(Train train, Car end, Direction direction) {
        var world = train.world();
        long previous = end.pos();
        int reach = couplingRange(train.gauge());
        // Search through the last possible end cell to the pivot of a potential long mate.
        if (end.rail().broad()) reach += end.wagon().extended ? 2 : 1;
        if (cart(end.wagon())) reach = Math.max(reach, cartCouplingRange());
        for (int d = 1; d <= reach; d++) {
            long next = offset(previous, direction);
            Rail rail = at(world, next);
            if (rail == null) return Railways.endOfLine(world, next) ? null : new Neighbour(next, d, null);
            if (rail.gauge() != train.gauge() || !level(world, next, rail)
                    || !RailGrade.joins(world, previous, direction, next)
                    || TrackPath.at(world, next).exit(rail, direction.opposite(), false) != direction
                    || rail.spacer() || train.contains(next)) return null;
            if (rail.occupied()) {
                if (!inReach(train.gauge(), d, end.wagon(), rail.car)) return null;
                return new Neighbour(next, endDistance(d, end.wagon(), rail.car), rail);
            }
            if (TrackPath.reserved(world, next, previous)) return new Neighbour(next, d, null);
            previous = next;
        }
        return null;
    }

    /** Signed distance toward the travel tail, or zero if the two frames do not line up. */
    static int spacing(Car anchor, Car mate) {
        var back = anchor.wagon().in;
        int n = (x(mate.pos()) - x(anchor.pos())) * back.dx + (z(mate.pos()) - z(anchor.pos())) * back.dz;
        return offset(anchor.pos(), n * back.dx, 0, n * back.dz) == mate.pos() ? n : 0;
    }

    /** A paired carriage must stand over a straight run of reserved cells between its pivots. */
    static boolean aligned(Train train, Car pivot, Car mate) {
        int a = pivot.wagon().index, b = mate.wagon().index;
        if (a == b || b - a != spacing(pivot, mate)) return false;
        for (int i = Math.min(a, b); i <= Math.max(a, b); i++) {
            Car car = train.cars().get(i);
            if (!straight(train.world(), car) || car.wagon().out != pivot.wagon().out
                    || car.rail().gauge() != pivot.rail().gauge()
                    || (i != a && i != b && !car.wagon().spacer)) return false;
        }
        return true;
    }

    /** The glued structure fixes both pivot positions. Never pull one out from under its deck. */
    static Result joinPivots(Train train, Car anchor, Train other, Car mate) {
        return join(train, anchor, other, mate, true);
    }

    /** The selected train stays fixed. Restore the other train completely if the joint cannot latch. */
    private static Result join(Train train, Car anchor, Train other, Car mate, boolean sharedDeck) {
        if (!stopped(train) || !stopped(other) || occupied(train) || occupied(other)) return Result.BUSY;
        int n = spacing(anchor, mate);
        int distance = Math.abs(n);
        boolean drawbar = !sharedDeck && cart(anchor.wagon()) && cart(mate.wagon());
        if (!sharedDeck && !inReach(train.gauge(), distance, anchor.wagon(), mate.wagon())) return Result.NO_ROOM;
        int centres = pitch(anchor.wagon(), mate.wagon());
        if (distance < centres) return Result.NO_ROOM;
        // Workshop carts keep their two actual centres. Only ordinary rolling stock reels in.
        int travel = sharedDeck || drawbar ? 0 : distance - centres;
        if (n == 0 || !straight(train.world(), anchor) || !straight(train.world(), mate)
                || anchor.rail().gauge() != mate.rail().gauge()
                || anchor.wagon().out.axis() != mate.wagon().out.axis()
                || (n > 0 ? train.last() : train.head()).pos() != anchor.pos()
                || train.contains(mate.pos()) || !complete(other)) return Result.BLOCKED_WORKS;
        int gaps = distance - travel - 1;
        if (train.count() + other.count() > Train.frameLimit()
                || train.cars().size() + other.cars().size() + gaps > Train.lengthLimit()) return Result.FULL;
        if (TrackPath.reserved(train.world(), anchor.pos(), mate.pos())
                || TrackPath.reserved(train.world(), mate.pos(), anchor.pos())) return Result.BUSY;
        boolean reverse = anchor.wagon().out != mate.wagon().out;
        boolean otherHead = (n > 0) != reverse;
        if ((otherHead ? other.head() : other.last()).pos() != mate.pos()) return Result.BLOCKED_WORKS;
        if (train.head().wagon().schedule != null && other.head().wagon().schedule != null
                || overlaps(train, other)) return Result.BLOCKED_WORKS;

        Runnable undo = reverse ? Train.snapshot(other) : null;
        Runnable undoPull = null;
        boolean joined = false;
        try {
            if (reverse) {
                other.reverse();
                other = Train.find(train.world(), mate.pos(), mate.rail());
                if (other == null) return Result.BUSY;
            }
            if (travel > 0) {
                Direction toward = n > 0 ? anchor.wagon().out : anchor.wagon().in;
                undoPull = CouplerTakeup.pull(train, anchor, other, toward, travel);
                if (undoPull == null) return Result.BLOCKED_WORKS;
                long target = offset(anchor.pos(), -toward.dx * centres, 0, -toward.dz * centres);
                other = Train.find(train.world(), target, at(train.world(), target));
                if (other == null || other.car(target).wagon() != mate.wagon() || overlaps(train, other)) {
                    return Result.BLOCKED_WORKS;
                }
            }
            Train front = n > 0 ? train : other;
            Train rear = n > 0 ? other : train;
            joined = sharedDeck ? TrainFormation.joinPivots(front, rear)
                : drawbar ? TrainFormation.joinCarts(front, rear) : Train.join(front, rear);
            return joined ? Result.COUPLED : Result.BLOCKED_WORKS;
        } finally {
            if (!joined) {
                if (undoPull != null) undoPull.run();
                if (undo != null) undo.run();
            }
        }
    }

    private static boolean overlaps(Train train, Train other) {
        LongSet a = footprint(train), b = footprint(other);
        return a == null || b == null || !java.util.Collections.disjoint(a, b);
    }

    /** Include bare mounting points so a projecting deck cannot swallow another frame. */
    @Nullable
    private static LongSet footprint(Train train) {
        LongSet cells = new LongOpenHashSet();
        for (var car : train.cars()) {
            if (car.wagon().spacer) continue;
            cells.add(offset(car.pos(), Direction.UP));
            var body = car.wagon().body;
            if (body == null) continue;
            // A deck part can be projected exactly onto block cells only when both pivots line up.
            if (!straight(train.world(), car)) return null;
            if (car.wagon().buddy != 0) {
                var mate = train.buddy(car.wagon());
                if (mate == null || !aligned(train, car, mate)) return null;
            }
            int turns = body.turns(car.wagon().bodyFacing());
            for (var part : body.parts()) cells.add(part.at(car.pos(), turns));
        }
        return cells;
    }
}
