package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.RailOrders.Result;
import com.hytaleinfinite.kinetic.rail.Train.Car;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.CartWorks.*;
import static com.hytaleinfinite.kinetic.rail.RollingCouplers.*;

/** Identify a second paid pivot from the glued deck, then lift exactly once on the selected frame. */
final class CarriageAssembly {
    private CarriageAssembly() {}

    static int attach(World world, long pos, boolean release) {
        return attach(world, pos, release, null);
    }

    static int attach(World world, long pos, boolean release, WagonRecovery recovery) {
        if (!WagonAssembly.ready(world)) return -4;
        Rail rail = Railways.at(world, pos);
        if (rail == null || !rail.occupied() || rail.spacer()) return 0;
        Wagon car = rail.car;
        car.assembly = "";
        Train train = Train.find(world, pos, rail);
        Car selected = train == null ? null : train.car(pos);
        if (selected == null || !stopped(train) || !straight(world, selected)) {
            return refuse(car, -1, "Park on level straight track");
        }
        if (occupied(train)) return refuse(car, -4, "Let everyone step off first");
        if (release) return release(train, selected, recovery);
        if (car.buddy != 0 || car.body != null) return -5;
        if (car.fitting != null) return refuse(car, -4, "Remove the seat or driving stand first");
        if (!complete(train)) return refuse(car, -4, "Finish setting down the other build first");

        long[] sources = WagonAssembly.sources(world, pos);
        if (sources.length < 2 || sources.length > WagonBody.LIMIT) {
            // Let the block exchange explain missing glue, oversize groups and unloaded edges.
            return WagonAssembly.apply(world, pos, false);
        }
        Car mate = partner(world, selected, sources);
        if (!car.assembly.isEmpty()) return -4;
        if (mate == null) return WagonAssembly.apply(world, pos, false);
        return pair(train, selected, mate);
    }

    /** Discover all supports before trying a provisional joint or changing a deck. */
    static Car partner(World world, Car pivot, long[] sources) {
        var car = pivot.wagon();
        long pos = pivot.pos();
        Car mate = null;
        for (long block : sources) {
            if (y(block) != y(pos) + 1) continue;
            long below = offset(block, Direction.DOWN);
            if (below == pos) continue;
            Rail support = Railways.at(world, below);
            if (support == null) {
                if (!Railways.endOfLine(world, below)) {
                    car.assembly = "Waiting for track to load";
                    return null;
                }
                continue;
            }
            if (!support.occupied() || support.spacer()) continue;
            if (mate != null) {
                car.assembly = "Use at most two frames under one glued build";
                return null;
            }
            mate = new Car(below, support, support.car);
        }
        return mate;
    }

    private static boolean bogie(Car car) {
        return isBogie(car.wagon().frame.getItemId());
    }

    private static int pair(Train train, Car pivot, Car mate) {
        var world = train.world();
        var owner = pivot.wagon();
        var second = mate.wagon();
        boolean carts = cart(owner) && cart(second);
        if (carts) {
            if (!train.contains(mate.pos())) return refuse(owner, -4, "Couple the two carts before lifting their shared deck");
        } else if (!bogie(pivot) || !bogie(mate)) {
            return refuse(owner, -4, "Use two coupled carts or two train bogies for one shared deck");
        }
        if (second.buddy != 0 || second.fitting != null || second.body != null) {
            return refuse(owner, -4, "Clear the second frame first");
        }
        if (pivot.rail().gauge() != mate.rail().gauge()) {
            return refuse(owner, -4, "Use the same track gauge under both frames");
        }
        if (!straight(world, mate) || spacing(pivot, mate) == 0) {
            return refuse(owner, -4, "Align both frames on one level straight track");
        }

        Train other = train.contains(mate.pos()) ? train : Train.find(world, mate.pos(), mate.rail());
        if (other == null || !stopped(other) || occupied(other)) {
            return refuse(owner, -4, "Park both trains and let everyone step off");
        }

        // No frame or block goes through a hand slot. A failed exchange also undoes the provisional
        // reversal, schedule transfer and gap reservations. A retained partial body still needs its mate.
        boolean prelinked = train == other;
        Runnable rollback = prelinked ? null : Train.snapshot(train, other);
        try {
            if (!prelinked) {
                var result = joinPivots(train, pivot, other, mate);
                if (result != Result.COUPLED) {
                    return refuse(owner, -4, result == Result.FULL ? "Shorten the train before joining"
                        : "Leave clear straight track between two free ends");
                }
                train = Train.find(world, pivot.pos(), pivot.rail());
            }
            if (train == null || !aligned(train, pivot, mate)) {
                return refuse(owner, -4, "Leave only clear straight track between the frames");
            }
            owner.buddy = second.index - owner.index;
            second.buddy = -owner.buddy;
            // Keep a drawbar fitted before the lift. A new joint only supports the shared deck.
            owner.bodyCoupled = second.bodyCoupled = prelinked && (carts || Math.abs(owner.buddy) == pitch(owner, second));
            return WagonAssembly.apply(world, pivot.pos(), false);
        } finally {
            if (owner.body == null) {
                owner.clearBuddy();
                second.clearBuddy();
                if (rollback != null) rollback.run();
            } else {
                second.assembly = owner.assembly;
                pivot.save(world);
                mate.save(world);
            }
        }
    }

    /** Both links must be reciprocal. Use the original owner even when arriving cab-last. */
    private static int release(Train train, Car selected, WagonRecovery recovery) {
        var car = selected.wagon();
        if (car.buddy == 0) return WagonAssembly.apply(train.world(), selected.pos(), true, recovery);
        var mate = train.buddy(car);
        if (mate == null || !aligned(train, selected, mate)) {
            return refuse(car, -4, "Park the entire carriage on level straight track");
        }
        if ((car.body == null) == (mate.wagon().body == null)) {
            return refuse(car, -4, "Check the shared carriage body");
        }
        var owner = car.body != null ? selected : mate;
        int result = WagonAssembly.apply(train.world(), owner.pos(), true, recovery);
        car.assembly = mate.wagon().assembly = owner.wagon().assembly;
        if (result > 0) TrainFormation.unpair(train, selected, mate);
        return result;
    }

    private static int refuse(Wagon car, int result, String reason) {
        car.assembly = reason;
        return result;
    }
}
