package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.rail.Train.Car;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

/** Follow only the locked rail joints, never the current switch setting or a nearby unrelated train. */
final class TrainLinks {
    private TrainLinks() {}

    @Nullable
    static Train read(World world, long pos, Rail rail, boolean recover) {
        Wagon seed = rail.car;
        if (seed == null) return null;
        Car here = new Car(pos, rail, seed);
        if (seed.link == 0 || seed.index < 0 || seed.index >= seed.length || seed.length < 2
            || seed.length > Train.MAX_LENGTH) {
            if (!seed.spacer && seed.link == 0 && seed.length == 1 && seed.index == 0) {
                return new Train(world, List.of(here));
            }
            if (recover) repair(world, List.of(here), false);
            return null;
        }
        Car[] route = new Car[seed.length];
        int first = seed.index, last = seed.index;
        route[first] = here;
        while (first > 0) {
            Car car = adjacent(world, route[first], -1);
            if (car == null) break;
            route[--first] = car;
        }
        while (last + 1 < route.length) {
            Car car = adjacent(world, route[last], 1);
            if (car == null) break;
            route[++last] = car;
        }

        if (first == 0 && last + 1 == route.length && !route[first].wagon().spacer && !route[last].wagon().spacer) {
            return new Train(world, Arrays.asList(route));
        }
        if (recover) {
            boolean waiting = first > 0 && RailGrade.pending(world, route[first].pos(), route[first].wagon().out)
                || last + 1 < route.length && RailGrade.pending(world, route[last].pos(), route[last].wagon().in);
            repair(world, Arrays.asList(route).subList(first, last + 1), waiting);
        }
        return null;
    }

    /** A missing chunk is reversible. Only sever a joint after both sides are known to be loaded. */
    private static void repair(World world, List<Car> segment, boolean waiting) {
        for (Car car : segment) {
            car.wagon().lastTick = world.getTick();
            if (waiting) car.wagon().status = Train.UNLOADED;
        }
        if (!waiting) TrainFormation.recover(world, segment);
    }

    @Nullable
    static Car buddy(World world, long pos, Wagon wagon) {
        int distance = wagon.buddy;
        if (distance == 0 || wagon.index + distance < 0 || wagon.index + distance >= wagon.length) return null;
        Rail rail = Railways.at(world, pos);
        if (rail == null || rail.car != wagon) return null;
        Car mate = new Car(pos, rail, wagon);
        for (int i = 0; i < Math.abs(distance); i++) {
            mate = adjacent(world, mate, Integer.signum(distance));
            if (mate == null) return null;
        }
        return !mate.wagon().spacer && mate.wagon().buddy == -distance ? mate : null;
    }

    @Nullable
    private static Car adjacent(World world, Car from, int delta) {
        var wagon = from.wagon();
        var side = delta < 0 ? wagon.out : wagon.in;
        long pos = RailGrade.step(world, from.pos(), side);
        var rail = Railways.at(world, pos);
        if (rail == null || rail.wide() != from.rail().wide()) return null;
        var other = rail.car;
        if (!Train.same(wagon, other) || other.length != wagon.length || other.index != wagon.index + delta
            || other.phase != wagon.phase || (delta < 0 ? other.in : other.out) != side.opposite()
            || !RailGrade.joins(world, from.pos(), side, pos)) return null;
        return new Car(pos, rail, other);
    }
}
