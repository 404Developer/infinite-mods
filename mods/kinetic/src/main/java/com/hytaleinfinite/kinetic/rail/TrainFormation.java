package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.rail.Train.Car;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.rail.Train.frameLimit;
import static com.hytaleinfinite.kinetic.rail.Train.lengthLimit;

/** World-thread edits. Validate the entire route before publishing a single new occupant. */
final class TrainFormation {
    private TrainFormation() {}

    private static boolean editable(Train train, boolean parked) {
        int gauge = train.gauge();
        for (int i = 0; i < train.cars().size(); i++) {
            var car = train.cars().get(i);
            var wagon = car.wagon();
            if (wagon.derailed || wagon.phase != 0 || wagon.manual || (parked && !wagon.parked)
                || wagon.length != train.cars().size() || wagon.index != i
                || car.rail().gauge() != gauge || car.rail().car != wagon
                || Railways.at(train.world(), car.pos()) != car.rail()) return false;
        }
        return !RailDispatch.aboard(train);
    }

    /** Only the axle overhangs can occupy the rails between latched frames. */
    static boolean join(Train front, Train rear, boolean apply) {
        return join(front, rear, apply, CartWorks.pitch(front.last().wagon(), rear.head().wagon()) - 1);
    }

    /** Keep each intervening rail reserved until the long joint is cut. */
    static boolean joinCarts(Train front, Train rear) {
        return join(front, rear, true, CartWorks.cartCouplingRange() - 1);
    }

    /** A shared deck reserves the span between its pivots independently of any drawbar. */
    static boolean joinPivots(Train front, Train rear) {
        return join(front, rear, true, lengthLimit() - 2);
    }

    /** The tail of the front train and nose of the rear train must already point the same way. */
    private static boolean join(Train front, Train rear, boolean apply, int maxGaps) {
        World world = front.world();
        Car a = front.last(), b = rear.head();
        Wagon lead = front.head().wagon(), trail = b.wagon();
        int remaining = Math.min(maxGaps, lengthLimit() - front.cars().size() - rear.cars().size());
        if (world != rear.world() || remaining < 0 || front.count() + rear.count() > frameLimit()
            || front.gauge() != rear.gauge() || Train.same(lead, trail)
            || lead.schedule != null && trail.schedule != null
            || !RollingCouplers.straight(world, a) || !RollingCouplers.straight(world, b)
            || !editable(front, true) || !editable(rear, true)) return false;

        var back = a.wagon().in;
        var forward = back.opposite();
        if (a.wagon().out != forward || trail.out != forward || trail.in != back) return false;
        var cars = new ArrayList<>(front.cars());
        long previous = a.pos();
        while (true) {
            long pos = RailGrade.step(world, previous, back);
            Rail rail = Railways.at(world, pos);
            if (rail == null || rail.gauge() != front.gauge() || !RailGrade.joins(world, previous, back, pos)) return false;
            if (pos == b.pos()) break;
            if (remaining-- == 0 || rail.occupied() || !RollingCouplers.level(world, pos, rail)
                || CartWorks.cart(a.wagon()) && CartWorks.cart(trail) && TakeupPath.held(world, pos, rail)
                || TrackPath.at(world, pos).exit(rail, back, false) != forward
                || TrackPath.reserved(world, pos, previous)) return false;
            Wagon gap = new Wagon();
            gap.spacer = true;
            gap.in = back;
            gap.out = forward;
            cars.add(new Car(pos, rail, gap));
            previous = pos;
        }
        if (cars.size() - front.cars().size() < CartWorks.pitch(a.wagon(), trail) - 1) return false;
        cars.addAll(rear.cars());
        // Section reservations exclude the two trains being joined, but never a third train.
        if (cars.size() > front.cars().size() + rear.cars().size()) {
            var proposed = new Train(world, cars);
            for (int i = front.cars().size(); i < cars.size() - rear.cars().size(); i++) {
                var gap = cars.get(i);
                if (RailSections.reserved(world, gap.pos(), gap.rail(), proposed)) return false;
            }
        }
        if (apply) park(world, cars, lead.schedule != null ? lead.schedule : trail.schedule, lead.line, "");
        return true;
    }

    /** The paid item determines how many track cells this end needs. Check the whole extension
     * both before and after payment, without ever publishing a partial reservation. */
    static boolean append(Train train, long pos, Rail rail, Wagon wagon, boolean ahead, boolean apply) {
        World world = train.world();
        Car end = ahead ? train.head() : train.last();
        int distance = CartWorks.pitch(end.wagon(), wagon);
        var socket = ahead ? end.wagon().out : end.wagon().in;
        if (train.count() >= frameLimit() || train.cars().size() + distance > lengthLimit() || rail.occupied()
            || rail.gauge() != train.gauge() || Railways.at(world, pos) != rail || !editable(train, true)
            || wagon.spacer || ItemStack.isEmpty(wagon.frame) || wagon.link != 0 || wagon.buddy != 0
            || wagon.schedule != null || (ahead ? wagon.in : wagon.out) != socket.opposite()
            || !WagonClearance.fits(world, pos, rail, wagon, end.pos())) return false;
        if (distance > 1 && (!RollingCouplers.straight(world, end)
            || !RollingCouplers.straight(world, new Car(pos, rail, wagon)))) return false;
        var cars = new ArrayList<>(train.cars());
        long previous = end.pos();
        for (int i = 1; i <= distance; i++) {
            long next = RailGrade.step(world, previous, socket);
            Rail track = Railways.at(world, next);
            if (track == null || track.occupied() || !RailGrade.joins(world, previous, socket, next)
                || TrackPath.reserved(world, next, previous) || RailSections.reserved(world, next, track, train)) return false;
            Wagon occupant = wagon;
            if (i == distance) {
                if (next != pos) return false;
            } else {
                if (!RollingCouplers.level(world, next, track)
                    || TrackPath.route(world, next, track, socket.opposite(), wagon.line) != socket) return false;
                occupant = new Wagon();
                occupant.spacer = true;
                occupant.in = end.wagon().in;
                occupant.out = end.wagon().out;
            }
            cars.add(ahead ? 0 : cars.size(), new Car(next, track, occupant));
            previous = next;
        }
        if (apply) park(world, cars, train.head().wagon().schedule, train.head().wagon().line, "");
        return true;
    }

    /** Separate behind a real frame, or take the bare frame itself and park each remaining side. */
    static boolean cut(Train train, long pos, boolean remove, boolean apply) {
        Car selected = train.car(pos);
        if (selected == null || selected.wagon().spacer || !editable(train, !remove)) return false;
        var wagon = selected.wagon();
        if (remove && (wagon.cargo != null || wagon.chest != null && wagon.chest.filled()
            || !wagon.mail.isEmpty() || wagon.body != null || wagon.fitting != null || wagon.buddy != 0)) return false;
        int after = wagon.index + 1, before = remove ? wagon.index : after;
        if (!remove && after == train.cars().size()) return false;
        for (var car : train.cars()) {
            var w = car.wagon();
            // Two pivots supporting one body are inseparable until the blocks have been returned.
            int mate = w.index + w.buddy;
            if ((w.index < before && mate >= before) || (w.index >= after && mate < after)) return false;
        }
        if (!apply) return true;
        if (remove) {
            selected.rail().car = null;
            selected.save(train.world());
        }
        divide(train, before, after);
        return true;
    }

    /** Both pivots have just returned their shared deck. Keep only an independent drawbar. */
    static void unpair(Train train, Car a, Car b) {
        boolean keep = (CartWorks.cart(a.wagon()) && CartWorks.cart(b.wagon())
                || Math.abs(a.wagon().index - b.wagon().index) == CartWorks.pitch(a.wagon(), b.wagon()))
            && TrainLinks.visible(a.wagon(), b.wagon());
        a.wagon().clearBuddy();
        b.wagon().clearBuddy();
        if (keep) {
            a.save(train.world());
            b.save(train.world());
        } else {
            // Cut in travel order, even when the rear bogie owned the deck or the train reversed.
            int cut = Math.min(a.wagon().index, b.wagon().index) + 1;
            divide(train, cut, cut);
        }
    }

    private static void divide(Train train, int before, int after) {
        var lead = train.head().wagon();
        var orders = lead.schedule;
        park(train.world(), train.cars().subList(0, before), orders, lead.line, "");
        park(train.world(), train.cars().subList(after, train.cars().size()), before == 0 ? orders : null, lead.line, "");
    }

    static void recover(World world, List<Car> cars) {
        var first = cars.getFirst().wagon();
        park(world, cars, first.schedule, first.line, "Coupling lost · F to resume");
    }

    /** A cut through a long drawbar discards only empty track reservations. Never mint a frame. */
    private static void park(World world, List<Car> cars, @Nullable RailSchedule schedule, int line, String status) {
        int start = 0, end = cars.size();
        while (start < end && cars.get(start).wagon().spacer) start++;
        while (end > start && cars.get(end - 1).wagon().spacer) end--;
        // The first named frame sets the identity on a join. Each half retains it on a cut.
        String name = cars.subList(start, end).stream().filter(c -> !c.wagon().spacer)
            .map(c -> c.wagon().trainName).filter(s -> !s.isEmpty()).findFirst().orElse("");
        long key = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        for (int i = 0; i < cars.size(); i++) {
            var car = cars.get(i);
            if (i < start || i >= end) {
                car.rail().car = null;
                continue;
            }
            var wagon = car.wagon();
            int mate = i + wagon.buddy;
            if (wagon.spacer || wagon.buddy == 0 || mate < start || mate >= end
                || cars.get(mate).wagon().spacer || cars.get(mate).wagon().buddy != -wagon.buddy) {
                wagon.clearBuddy();
            }
            wagon.order(key, i - start, end - start);
            wagon.parked = true;
            wagon.manual = false;
            wagon.phase = wagon.boost = wagon.retry = 0;
            wagon.drive.stop();
            wagon.nextExit = null;
            wagon.reservation = wagon.pendingRoute = null;
            wagon.line = line;
            wagon.trainName = name;
            wagon.schedule = i == start ? schedule : null;
            wagon.dwell = Wagon.ARRIVING;
            wagon.status = status;
            car.rail().car = wagon;
        }
        for (var car : cars) car.save(world);
    }

    /** Save only a reversible formation edit. Inventory and partially restored bodies stay with their owners. */
    static Runnable snapshot(Train... trains) {
        var saved = new IdentityHashMap<Wagon, Wagon>();
        for (Train train : trains) {
            for (Car car : train.cars()) {
                Wagon wagon = car.wagon();
                var state = wagon.copy();
                state.schedule = wagon.schedule;
                state.status = wagon.status;
                state.retry = wagon.retry;
                saved.put(wagon, state);
            }
        }
        return () -> {
            var added = new LinkedHashSet<Car>();
            for (Train old : trains) {
                for (Car car : old.cars()) if (car.rail().car != car.wagon()) return;
                Train current = Train.find(old.world(), old.head().pos(), old.head().rail());
                if (current == null) return;
                for (Car car : current.cars()) {
                    if (saved.containsKey(car.wagon())) continue;
                    if (!car.wagon().spacer) return;
                    added.add(car);
                }
            }
            for (Car car : added) {
                car.rail().car = null;
                car.save(trains[0].world());
            }
            saved.forEach(TrainFormation::restore);
            for (var train : trains) train.save();
        };
    }

    private static void restore(Wagon wagon, Wagon state) {
        if (wagon.reversed != state.reversed) wagon.reverse();
        wagon.cartSpeed = state.cartSpeed;
        wagon.buddy = state.buddy;
        wagon.bodyCoupled = state.bodyCoupled;
        wagon.index = state.index;
        wagon.length = state.length;
        wagon.link = state.link;
        wagon.line = state.line;
        wagon.trainName = state.trainName;
        wagon.schedule = state.schedule;
        wagon.dwell = state.dwell;
        wagon.boost = state.boost;
        wagon.fuel = state.fuel;
        wagon.nextExit = state.nextExit;
        wagon.previousEntry = state.previousEntry;
        wagon.reservation = state.reservation;
        wagon.pendingRoute = null;
        wagon.drive.stop();
        wagon.retry = state.retry;
        wagon.status = state.status;
    }
}
