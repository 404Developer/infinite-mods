package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.conveyor.ChainPlatform;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.PostOffice;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Every stopping service exchanges sealed mail independently of its regular load or unload job. */
final class RailMail {
    private RailMail() {}

    record Counter(long pos, String address, @Nullable Freight box, @Nullable ChainPlatform tray) {
        boolean deliver(World world, ItemStack parcel, boolean simulate) {
            return tray == null ? PostOffice.receive(world, pos, parcel, simulate) : tray.receive(parcel, simulate);
        }

        boolean waiting(World world, String filter) {
            if (box != null || tray != null) return collect(world, filter, true, true) != null;
            if (!PostOffice.of(world).outgoing(pos, filter)) return false;
            RailTickets.search(world, pos);
            return true;
        }

        @Nullable ItemStack collect(World world, String filter, boolean simulate, boolean fetch) {
            return tray != null ? tray.collect(filter, simulate)
                : box == null ? null : box.collectMail(world, pos, filter, simulate, fetch);
        }
    }

    static List<Counter> counters(World world, long stop) {
        var boxes = new ArrayList<Counter>(3);
        for (long point : RailPost.platforms(world, stop)) addCounters(world, point, boxes);
        return boxes;
    }

    private static void addCounters(World world, long stop, List<Counter> boxes) {
        for (var tray : ChainPlatform.at(world, stop)) boxes.add(new Counter(tray.position(), tray.address(), null, tray));
        var side = TrackPath.at(world, stop).right();
        if (side == null || side.dy != 0) return;
        for (var face : new Direction[]{side, side.opposite(), Direction.DOWN}) {
            long pos = offset(stop, face);
            if (boxes.stream().anyMatch(c -> c.pos == pos)) continue;
            var box = Freight.at(world, x(pos), y(pos), z(pos));
            if (box != null && box.kind() == Freight.POSTBOX && !box.powered()) {
                boxes.add(new Counter(pos, box.destination(), box, null));
            } else if (box == null) {
                var address = PostOffice.offlineAddress(world, pos);
                if (address != null) boxes.add(new Counter(pos, address, null, null));
            }
        }
    }

    /** The manifest is removed only on actual acceptance. Try exact local destinations before catch-alls. */
    private static boolean deliver(World world, List<Counter> counters, ItemStack parcel) {
        String address = Parcel.destination(parcel);
        for (int priority = 0; priority <= 2; priority++) {
            for (var counter : counters) {
                if (Parcel.rank(counter.address, address) == priority && counter.deliver(world, parcel, false)) return true;
            }
        }
        return false;
    }

    /** Keep inventories, manifests and stack metadata on the source thread during a gate search. */
    record Query(String fetch, Set<String> destinations) {
        boolean possible() { return !fetch.isEmpty() || !destinations.isEmpty(); }

        boolean matches(World world, long pos) {
            for (var counter : counters(world, pos)) {
                if (!fetch.isEmpty() && counter.waiting(world, fetch)) return true;
                for (String address : destinations) {
                    if (counter.tray == null ? PostOffice.canReceive(world, counter.pos, address)
                            : counter.tray.canReceive(address)) return true;
                }
            }
            return false;
        }
    }

    @Nullable static Query query(Train train, RailSchedule.Visit call) {
        if (!call.postal()) return null;
        if (call.action() == RailSchedule.Action.FETCH) return new Query(room(train) ? call.mail() : "", Set.of());
        var destinations = new HashSet<String>();
        for (var car : train.cars()) {
            var wagon = car.wagon();
            if (wagon.spacer) continue;
            destination(destinations, wagon.cargo);
            for (var parcel : wagon.mail) destination(destinations, parcel);
        }
        return new Query("", Set.copyOf(destinations));
    }

    private static void destination(Set<String> destinations, @Nullable ItemStack parcel) {
        if (!Parcel.box(parcel) || !parcel.isValid() || Parcel.contents(parcel).isEmpty()) return;
        var address = Parcel.destination(parcel);
        if (!address.isEmpty()) destinations.add(address);
    }

    private static boolean room(Train train) {
        return train.cars().stream().anyMatch(car -> !car.wagon().spacer && car.wagon().mail.size() < Freight.MAIL_SLOTS);
    }

    /** Mail jobs use the ordinary station-name filter, then check the actual mail, room and signal. */
    static boolean matches(Train train, long pos, Rail stop, RailSchedule.Visit call) {
        if (stop.kind() != Rail.STOP || !call.matches(stop.name)) return false;
        if (!call.postal()) return true;
        var boxes = counters(train.world(), pos);
        if (boxes.isEmpty()) return false;
        if (call.action() == RailSchedule.Action.FETCH) {
            return room(train) && boxes.stream().anyMatch(c -> c.waiting(train.world(), call.mail()));
        }
        for (var car : train.cars()) {
            var wagon = car.wagon();
            if (wagon.spacer) continue;
            if (Parcel.box(wagon.cargo) && accepts(train.world(), boxes, wagon.cargo)) return true;
            for (var parcel : wagon.mail) if (accepts(train.world(), boxes, parcel)) return true;
        }
        return false;
    }

    private static boolean accepts(World world, List<Counter> boxes, ItemStack parcel) {
        for (var counter : boxes) {
            if (!Parcel.matches(counter.address, Parcel.destination(parcel))) continue;
            if (counter.deliver(world, parcel, true)) return true;
        }
        return false;
    }

    static boolean awaitingOutbox(Train train, RailSchedule.Visit call) {
        if (call.action() != RailSchedule.Action.FETCH) return false;
        boolean loading = false;
        for (var counter : counters(train.world(), train.head().pos())) {
            if (!counter.waiting(train.world(), call.mail())) continue;
            if (counter.box != null || counter.tray != null) return false;
            loading = true;
        }
        return loading;
    }

    static boolean exchange(Train train) { return exchange(train, "*", false); }

    static boolean exchange(Train train, String filter, boolean fetch) {
        var world = train.world();
        var counters = counters(world, train.head().pos());
        if (counters.isEmpty()) return false;
        boolean moved = false;
        for (var car : train.cars()) {
            var wagon = car.wagon();
            if (wagon.spacer) continue;
            boolean changed = wagon.mail.removeIf(item -> deliver(world, counters, item));
            if (Parcel.box(wagon.cargo) && deliver(world, counters, wagon.cargo)) {
                wagon.cargo = null;
                changed = true;
            }
            for (var counter : counters) {
                while (wagon.mail.size() < Freight.MAIL_SLOTS) {
                    var box = counter.collect(world, filter, false, fetch);
                    if (box == null) break;
                    if (!deliver(world, counters, box)) wagon.mail.add(box);
                    changed = true;
                }
            }
            if (changed) {
                car.save(world);
                moved = true;
            }
        }
        return moved;
    }
}
