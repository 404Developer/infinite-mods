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

/** A straight approach on a loaded siding. No intermediate positions are ever saved as spacers. */
record TakeupPath(Car anchor, Car mate, List<Car> arrived, Direction toward, int distance,
                  LongSet vacated, LongSet swept) {
    @Nullable
    static TakeupPath plan(Train fixed, Car anchor, Train moving, Direction toward, int distance) {
        World world = moving.world();
        if (!world.isInThread() || fixed.world() != world || toward.dy != 0 || distance < 1
                || distance >= CartWorks.couplingRange(moving.gauge()) || fixed.gauge() != moving.gauge()) return null;
        Direction heading = moving.head().wagon().out;
        if (heading.axis() != toward.axis() || anchor.wagon().out != heading) return null;
        boolean forward = heading == toward;
        Car end = forward ? moving.head() : moving.last();
        var both = new ArrayList<>(moving.cars());
        both.addAll(fixed.cars());
        var participants = new Train(world, both);

        // Check the entire gap, even if the train is shorter than the distance it will travel.
        long previous = end.pos();
        var vacated = WagonClearance.own(moving);
        int gap = distance + CartWorks.pitch(anchor.wagon(), end.wagon()) - 1;
        for (int step = 1; step <= gap; step++) {
            long pos = offset(previous, toward);
            Rail rail = Railways.at(world, pos);
            if (rail == null || rail.gauge() != moving.gauge() || rail.occupied()
                    || !RollingCouplers.level(world, pos, rail) || held(world, pos, rail)
                    || !RailGrade.joins(world, previous, toward, pos)
                    || TrackPath.route(world, pos, rail, toward.opposite(), end.wagon().line) != toward
                    || TrackPath.reserved(world, pos, previous)
                    || RailSections.reserved(world, pos, rail, participants)) return null;
            if (step <= distance) vacated.add(pos);
            previous = pos;
        }
        if (offset(previous, toward) != anchor.pos() || !RailGrade.joins(world, previous, toward, anchor.pos())) return null;
        var arrived = new ArrayList<Car>(moving.cars().size());
        var swept = new LongOpenHashSet();
        for (var car : moving.cars()) {
            var wagon = car.wagon();
            if (car.rail().car != wagon || Railways.at(world, car.pos()) != car.rail()
                    || wagon.out != heading || !RollingCouplers.straight(world, car)
                    || held(world, car.pos(), car.rail()) || TrackPath.reserved(world, car.pos(), car.pos())) return null;
            if (wagon.buddy != 0 && moving.buddy(wagon) == null) return null;
            long pos = offset(car.pos(), distance * toward.dx, 0, distance * toward.dz);
            if (!vacated.remove(pos)) return null;
            Rail rail = Railways.at(world, pos);
            if (rail == null || rail.gauge() != moving.gauge()
                    || !wagon.spacer && !clear(moving, car, toward, distance, swept)) return null;
            arrived.add(new Car(pos, rail, wagon));
        }
        var own = WagonClearance.own(moving);
        if (!RailSpace.open(world, own, swept) || Railways.intersects(world, own, swept)) return null;
        return new TakeupPath(anchor, forward ? arrived.getFirst() : arrived.getLast(),
            List.copyOf(arrived), toward, distance, vacated, swept);
    }

    private static boolean held(World world, long pos, Rail rail) {
        return switch (rail.kind()) {
            case Rail.POWERED -> !Railways.on(world, pos, rail);
            case Rail.SIGNAL -> Railways.on(world, pos, rail);
            case Rail.STOP -> Railways.high(world, pos);
            default -> false;
        };
    }

    /** Every pivot moves by the same vector, including a shared deck and both of its trucks. */
    private static boolean clear(Train train, Car car, Direction toward, int distance, LongSet swept) {
        var wagon = car.wagon();
        var start = WagonPose.at(train.world(), car.pos(), wagon);
        var end = translate(start, toward, distance);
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
    static void move(World world, List<Car> from, List<Car> to) {
        for (var car : from) car.rail().car = null;
        for (var car : to) car.rail().car = car.wagon();
        for (var car : from) if (!car.rail().occupied()) car.save(world);
        for (var car : to) car.save(world);
    }
}
