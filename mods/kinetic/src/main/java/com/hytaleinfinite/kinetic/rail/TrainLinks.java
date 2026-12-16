package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.rail.Train.Car;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

/** Follow only the locked rail joints, never the current switch setting or a nearby unrelated train. */
final class TrainLinks {
    private TrainLinks() {}

    /** A deck can hold two pivots together on its own. Other joints still need a drawbar. */
    static boolean visible(Wagon a, Wagon b) {
        if (a.spacer || b.spacer || a.index == b.index || !Train.same(a, b)) return false;
        int distance = b.index - a.index;
        return a.buddy != distance || b.buddy != -distance || a.bodyCoupled && b.bodyCoupled;
    }

    @Nullable
    static Train read(World world, long pos, Rail rail, boolean recover) {
        Wagon seed = rail.car;
        if (seed == null) return null;
        Car here = new Car(pos, rail, seed);
        if (seed.link == 0 || seed.index < 0 || seed.index >= seed.length || seed.length < 2
            || seed.length > Train.MAX_LENGTH) {
            if (!seed.spacer && seed.link == 0 && seed.length == 1 && seed.index == 0 && seed.buddy == 0) {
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

    /** Follow one loaded joint for stock and coupler displays even when a distant car is unloaded. */
    @Nullable
    static Car adjacent(World world, Car from, int delta) {
        var wagon = from.wagon();
        int index = wagon.index + delta;
        if ((delta != -1 && delta != 1) || wagon.link == 0 || from.rail().car != wagon
            || index < 0 || index >= wagon.length) return null;
        var side = delta < 0 ? wagon.out : wagon.in;
        long pos = RailGrade.step(world, from.pos(), side);
        var rail = Railways.at(world, pos);
        if (rail == null || rail.car == null) return null;
        var other = rail.car;
        var next = new Car(pos, rail, other);
        if (!Train.same(from, next) || other.length != wagon.length || other.index != index
            || other.phase != wagon.phase || (delta < 0 ? other.in : other.out) != side.opposite()
            || !RailGrade.joins(world, from.pos(), side, pos)) return null;
        return next;
    }
}
