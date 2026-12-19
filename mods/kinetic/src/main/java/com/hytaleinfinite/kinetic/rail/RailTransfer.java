package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.RailOrders.Result;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Per-world wrench selection. The original car keeps custody of everything until the last check. */
final class RailTransfer {
    private record Pick(long pos, WeakReference<Wagon> wagon, long until) {}
    private final Map<Ref<EntityStore>, Pick> picks = new WeakHashMap<>();

    @Nullable Result click(World world, Ref<EntityStore> actor, long pos, Rail rail, LongPredicate allowed) {
        long tick = world.getTick();
        var pick = picks.remove(actor);
        if (pick != null && tick > pick.until) pick = null;
        if (rail.occupied()) {
            if (!allowed.test(pos) || Railways.at(world, pos) != rail || rail.car == null) return BUSY;
            if (pick != null && pick.pos == pos && pick.wagon.get() == rail.car) return MOVE_CANCEL;
            if (rail.spacer() || stopped(world, pos) == null) return BUSY;
            picks.put(actor, new Pick(pos, new WeakReference<>(rail.car), tick + 60L * world.getTps()));
            return MOVE_SELECT;
        }
        if (pick == null) return null;
        int dx = x(pos) - x(pick.pos), dy = y(pos) - y(pick.pos), dz = z(pos) - z(pick.pos);
        if ((double) dx * dx + (double) dy * dy + (double) dz * dz > 24 * 24) {
            picks.put(actor, pick);
            return MOVE_RANGE;
        }
        Train train = stopped(world, pick.pos);
        if (train == null || train.car(pick.pos).wagon() != pick.wagon.get()) return BUSY;
        var heading = TrackPath.at(world, pos).front();
        var target = plan(train, pick.pos, pos, heading);
        if (target == null) {
            picks.put(actor, pick);
            return MOVE_BLOCKED;
        }
        // Ask protection about every frame and spacer. Callbacks may change either siding.
        for (var car : train.cars()) if (!allowed.test(car.pos())) return BUSY;
        for (var car : target.cars()) if (!allowed.test(car.pos())) return BUSY;
        if (!train.equals(stopped(world, pick.pos)) || TrackPath.at(world, pos).front() != heading) return BUSY;
        var checked = plan(train, pick.pos, pos, heading);
        if (checked == null) return MOVE_BLOCKED;
        for (int i = 0; i < target.cars().size(); i++) {
            if (target.cars().get(i).rail() != checked.cars().get(i).rail()) return MOVE_BLOCKED;
        }
        if (!TrainDoors.ready(train)) {
            picks.put(actor, pick);
            return MOVE_BLOCKED;
        }
        move(train, checked, heading);
        return MOVED;
    }

    @Nullable private static Train stopped(World world, long pos) {
        var rail = Railways.at(world, pos);
        if (rail == null || !rail.parked()) return null;
        var train = Train.find(world, pos, rail);
        if (train == null || CouplerTakeup.active(train) || RailRiders.driven(train) || RailDispatch.aboard(train)) return null;
        for (var car : train.cars()) {
            var w = car.wagon();
            if (!w.parked || w.phase != 0 || w.manual || w.body != null && w.body.standing != 0) return null;
        }
        return train;
    }

    @Nullable private static Train plan(Train train, long source, long target, @Nullable Direction heading) {
        return plan(train.world(), target, train.gauge(), heading, train.cars().indexOf(train.car(source)),
            train.cars().stream().map(Train.Car::wagon).toList(), train);
    }

    @Nullable static Train receive(World world, RailGates.End end, java.util.List<Wagon> cars) {
        var heading = TrackPath.at(world, end.pos()).front();
        if (heading == null || cars.isEmpty()) return null;
        if (end.exit() == 0) return plan(world, end.pos(), end.gauge(), heading, 0, cars, null);
        if (end.exit() < 0) heading = heading.opposite();
        // At the end of the line, emerge onto the approach with the last bogie on the portal.
        // A protected signal, platform, turnout or powered brake must never be skipped on arrival.
        var train = plan(world, end.pos(), end.gauge(), heading, cars.size() - 1, cars, null);
        if (train == null) return null;
        for (var car : train.cars()) {
            if (car.pos() != end.pos() && car.rail().kind() != Rail.STRAIGHT) return null;
        }
        return train;
    }

    @Nullable private static Train plan(World world, long target, int gauge, @Nullable Direction heading, int anchor,
                                        java.util.List<Wagon> payload, @Nullable Train train) {
        if (heading == null || heading.dy != 0 || anchor < 0) return null;
        var cars = new ArrayList<Train.Car>(payload.size());
        for (int i = 0; i < payload.size(); i++) {
            long pos = offset(target, (anchor - i) * heading.dx, 0, (anchor - i) * heading.dz);
            var rail = Railways.at(world, pos);
            if (train == null && rail == null && !Railways.loaded(world, pos)) RailTickets.approach(world, pos);
            if (rail == null || rail.wreck() || rail.occupied() || rail.gauge() != gauge || rail.flex() != null
                || rail.shape() == Rail.RAMP || rail.shape() == Rail.CURVE || rail.kind() == Rail.SWITCH
                || TrackPath.at(world, pos).exit(rail, heading.opposite(), false) != heading
                || TrackPath.reserved(world, pos, pos) || RailSections.reserved(world, pos, rail, train)) return null;
            var preview = train == null ? payload.get(i) : payload.get(i).copy();
            // The wagon codec sets the brake for a live manual order. A keyboard session
            // cannot survive the handoff. Automatic services stay free to depart.
            boolean brake = preview.parked;
            orient(preview, heading);
            if (train == null) preview.parked = brake;
            cars.add(new Train.Car(pos, rail, preview));
        }
        var projection = new Train(world, cars);
        return WagonClearance.placement(projection) ? projection : null;
    }

    private static void orient(Wagon w, Direction heading) {
        w.enter(heading.opposite(), heading);
        w.previousEntry = null;
        w.phase = 0;
        w.derailed = false;
        if (w.schedule != null) w.schedule.plan = null;
        w.parked = true;
        w.drive.stop();
        w.reservation = w.pendingRoute = null;
        w.assembly = "";
    }

    private static void move(Train train, Train target, Direction heading) {
        for (var car : train.cars()) car.rail().car = null;
        for (int i = 0; i < train.cars().size(); i++) {
            var w = train.cars().get(i).wagon();
            orient(w, heading);
            target.cars().get(i).rail().car = w;
        }
        train.save();
        target.save();
        for (var car : train.cars()) FallenFrame.clear(train.world(), car.pos(), car.rail());
        Railways.sound(train.world(), target.head().pos(), "Depart");
    }
}
