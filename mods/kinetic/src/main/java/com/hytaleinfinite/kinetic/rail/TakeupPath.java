package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.Train.Car;
import com.hytaleinfinite.kinetic.rail.WagonClearance.Frame;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.offset;

/** A one-cell translation on a level siding. Both travel orientations use the same clearance tests. */
record TakeupPath(Car anchor, Car mate, Car released, List<Car> arrived, Direction toward, LongSet swept) {
    @Nullable
    static TakeupPath plan(Train moving, Direction toward) {
        World world = moving.world();
        if (!world.isInThread() || toward.dy != 0 || !ready(moving)) return null;
        Direction heading = moving.head().wagon().out;
        if (heading.axis() != toward.axis()) return null;
        boolean forward = heading == toward;
        Car end = forward ? moving.head() : moving.last();
        Car released = forward ? moving.last() : moving.head();
        int distance = CartWorks.couplingRange(moving.gauge()) + 1;
        long anchor = offset(end.pos(), distance * toward.dx, 0, distance * toward.dz);
        Train fixed = Train.find(world, anchor, Railways.at(world, anchor));
        if (fixed == null || !ready(fixed) || fixed.gauge() != moving.gauge()
                || Train.same(fixed.head(), moving.head())) return null;
        var socket = forward ? fixed.last() : fixed.head();
        if (socket.pos() != anchor || socket.wagon().out != heading || !RollingCouplers.straight(world, socket)) {
            return null;
        }

        var arrived = new ArrayList<Car>(moving.cars().size());
        var swept = new LongOpenHashSet();
        for (int i = 0; i < moving.cars().size(); i++) {
            var car = moving.cars().get(i);
            var wagon = car.wagon();
            if (car.rail().car != wagon || Railways.at(world, car.pos()) != car.rail()
                    || wagon.out != heading || !RollingCouplers.straight(world, car) || held(world, car)) return null;
            long pos = offset(car.pos(), toward);
            Rail rail = Railways.at(world, pos);
            if (rail == null || !RollingCouplers.level(world, pos, rail)
                    || !RailGrade.joins(world, car.pos(), toward, pos)
                    || TrackPath.reserved(world, pos, car.pos())) return null;
            if (car == end) {
                if (rail.occupied() || TrackPath.route(world, pos, rail, toward.opposite(), wagon.line) != toward
                        || reserved(moving, fixed, pos, rail)) return null;
            } else {
                // Every follower inherits exactly its neighbour's rail, in either travel order.
                var preceding = moving.cars().get(forward ? i - 1 : i + 1);
                if (preceding.pos() != pos || preceding.rail() != rail) return null;
            }
            if (wagon.buddy != 0 && moving.buddy(wagon) == null) return null;
            if (!wagon.spacer && !clear(moving, car, toward, swept)) return null;
            arrived.add(new Car(pos, rail, wagon));
        }
        var own = WagonClearance.own(moving);
        if (!RailSpace.open(world, own, swept) || Railways.intersects(world, own, swept)) return null;
        return new TakeupPath(socket, forward ? arrived.getFirst() : arrived.getLast(), released,
            List.copyOf(arrived), toward, swept);
    }

    private static boolean ready(Train train) {
        return CartWorks.stopped(train) && !CartWorks.occupied(train) && CartWorks.complete(train);
    }

    private static boolean held(World world, Car car) {
        return switch (car.rail().kind()) {
            case Rail.POWERED -> !Railways.on(world, car.pos(), car.rail());
            case Rail.SIGNAL -> Railways.on(world, car.pos(), car.rail());
            case Rail.STOP -> Railways.high(world, car.pos());
            default -> false;
        };
    }

    /** The entering cell becomes a real frame, so the normal new-spacer checks will skip it. */
    private static boolean reserved(Train moving, Train fixed, long pos, Rail rail) {
        var both = new ArrayList<>(moving.cars());
        both.addAll(fixed.cars());
        return RailSections.reserved(moving.world(), pos, rail, new Train(moving.world(), both));
    }

    /** Every pivot moves by the same vector, including a shared deck and both of its trucks. */
    private static boolean clear(Train train, Car car, Direction toward, LongSet swept) {
        var wagon = car.wagon();
        var start = WagonPose.at(train.world(), car.pos(), wagon);
        var end = translate(start, toward, 1);
        var cells = new LongOpenHashSet();
        var body = RailRiders.withSeats(train.world(), wagon);
        if (body != null) {
            int count = wagon.body == null ? 1 : wagon.body.parts().size();
            if (body.standing != 0 || !WagonClearance.sweep(cells, body, count, start, end)) return false;
        }
        var frames = List.of(new Frame(start, start), new Frame(end, end));
        if (!RailContacts.clear(train, car, frames, cells)
                || !RailContacts.gauge(cells, RailPlatformShape.chassis(wagon, train.gauge()), start, end)) return false;
        swept.addAll(cells);
        return true;
    }

    static WagonPose translate(WagonPose base, Direction toward, double distance) {
        return new WagonPose(base.x() + toward.dx * distance, base.y(), base.z() + toward.dz * distance,
            base.dx(), base.dz(), base.pitch());
    }

    /** Move the actual wagon references, including existing spacers. Publish only the finished row. */
    static void move(World world, Car empty, List<Car> occupied) {
        empty.rail().car = null;
        for (var car : occupied) car.rail().car = car.wagon();
        empty.save(world);
        for (var car : occupied) car.save(world);
    }
}
