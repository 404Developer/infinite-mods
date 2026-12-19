package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.RailOrders.Result;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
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
        var target = plan(train, pick.pos, pos);
        if (target == null) {
            picks.put(actor, pick);
            return MOVE_BLOCKED;
        }
        // Ask protection about every frame and spacer. Callbacks may change either siding.
        for (var car : train.cars()) if (!allowed.test(car.pos())) return BUSY;
        for (var car : target.cars()) if (!allowed.test(car.pos())) return BUSY;
        if (!train.equals(stopped(world, pick.pos))) return BUSY;
        var checked = plan(train, pick.pos, pos);
        if (checked == null) return MOVE_BLOCKED;
        for (int i = 0; i < target.cars().size(); i++) {
            var before = target.cars().get(i);
            var after = checked.cars().get(i);
            if (before.rail() != after.rail() || before.pos() != after.pos() || before.wagon().in != after.wagon().in
                    || before.wagon().out != after.wagon().out || before.wagon().grade != after.wagon().grade) return MOVE_BLOCKED;
        }
        if (!TrainDoors.ready(train)) {
            picks.put(actor, pick);
            return MOVE_BLOCKED;
        }
        move(train, checked);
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

    @Nullable private static Train plan(Train train, long source, long target) {
        var layout = RailLanding.move(train.world(), target, train.gauge(), train.cars().size(),
            train.cars().indexOf(train.car(source)));
        return plan(train.world(), layout, train.cars().stream().map(Train.Car::wagon).toList(), train);
    }

    @Nullable static Train receive(World world, RailGates.End end, List<Wagon> cars) {
        return plan(world, RailLanding.gate(world, end, cars.size()), cars, null);
    }

    @Nullable private static Train plan(World world, RailLanding layout, List<Wagon> payload, @Nullable Train train) {
        if (layout.slots().isEmpty()) return null;
        var cars = new ArrayList<Train.Car>(payload.size());
        for (int i = 0; i < payload.size(); i++) {
            var slot = layout.slots().get(i);
            var rail = slot.rail();
            long pos = slot.pos();
            if (rail.occupied() || TrackPath.reserved(world, pos, pos)
                    || RailSections.reserved(world, pos, rail, train)) return null;
            var preview = train == null ? payload.get(i) : payload.get(i).copy();
            // The wagon codec sets the brake for a live manual order. A keyboard session
            // cannot survive the handoff. Automatic services stay free to depart.
            boolean brake = preview.parked;
            orient(preview, slot.in(), slot.out(), slot.grade());
            if (train == null) preview.parked = brake;
            cars.add(new Train.Car(pos, rail, preview));
        }
        var projection = new Train(world, cars);
        return WagonClearance.placement(projection) ? projection : null;
    }

    private static void orient(Wagon w, Direction in, Direction out, int grade) {
        w.enter(in, out, grade);
        w.previousEntry = null;
        w.phase = 0;
        w.derailed = false;
        if (w.schedule != null) {
            w.schedule.plan = null;
            w.schedule.gateway = null;
        }
        w.parked = true;
        w.drive.stop();
        w.reservation = w.pendingRoute = null;
        w.assembly = "";
    }

    private static void move(Train train, Train target) {
        for (var car : train.cars()) car.rail().car = null;
        for (int i = 0; i < train.cars().size(); i++) {
            var w = train.cars().get(i).wagon();
            var pose = target.cars().get(i).wagon();
            orient(w, pose.in, pose.out, pose.grade);
            target.cars().get(i).rail().car = w;
        }
        train.save();
        target.save();
        for (var car : train.cars()) FallenFrame.clear(train.world(), car.pos(), car.rail());
        Railways.sound(train.world(), target.head().pos(), "Depart");
    }
}
