package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;
import static com.hytaleinfinite.kinetic.rail.Wagon.*;

/** A loaded train in travel order. Each rail cell owns exactly one frame or reserved gap. */
record Train(World world, List<Car> cars) {
    // Reading, moving and splitting an existing train always allow the full saved range.
    static final int MAX_LENGTH = KineticSettings.MAX_TRAIN_LENGTH;

    static int lengthLimit() { return KineticSettings.current().maxTrainLength(); }
    static int frameLimit() { return KineticSettings.current().maxTrainBogies(); }
    static final String NO_SUPPLY = "Waiting for a supply";
    static final String UNLOADED = "Waiting for track to load";

    Train {
        cars = List.copyOf(cars);
    }

    record Car(long pos, Rail rail, Wagon wagon) {
        void save(World world) { changed(world, pos, rail); }
    }

    Car head() { return cars.getFirst(); }
    int gauge() { return head().rail.gauge(); }
    Car last() { return cars.getLast(); }
    @Nullable Car tail() { return cars.size() > 1 ? last() : null; }

    int count() {
        int count = 0;
        for (var car : cars) if (!car.wagon.spacer) count++;
        return count;
    }

    @Nullable
    Car car(long pos) {
        for (var car : cars) if (car.pos == pos) return car;
        return null;
    }

    boolean contains(long pos) { return car(pos) != null; }

    @Nullable
    Car previous(long pos) {
        Car previous = null;
        for (var car : cars) {
            if (car.pos == pos) return previous;
            if (!car.wagon.spacer) previous = car;
        }
        return null;
    }

    @Nullable
    Car buddy(Wagon wagon) {
        int i = wagon.index + wagon.buddy;
        if (wagon.buddy == 0 || i < 0 || i >= cars.size() || wagon.index < 0 || wagon.index >= cars.size()
            || cars.get(wagon.index).wagon != wagon) return null;
        Car mate = cars.get(i);
        return mate.rail.gauge() == cars.get(wagon.index).rail.gauge()
            && !mate.wagon.spacer && mate.wagon.buddy == -wagon.buddy ? mate : null;
    }

    @Nullable
    static Car buddy(World world, long pos, Wagon wagon) {
        return TrainLinks.buddy(world, pos, wagon);
    }

    static boolean same(@Nullable Wagon a, @Nullable Wagon b) {
        return a != null && b != null && (a == b || a.link != 0 && Math.abs(a.link) == Math.abs(b.link));
    }

    /** A saved train identifier never joins cars on incompatible rails, even after a track replacement. */
    static boolean same(Car a, Car b) {
        return a.rail.gauge() == b.rail.gauge() && same(a.wagon, b.wagon);
    }

    @Nullable
    static Train find(World world, long pos, @Nullable Rail rail) {
        return rail == null ? null : TrainLinks.read(world, pos, rail, false);
    }

    static void tick(World world, long pos, Rail rail) {
        if (rail.car == null || rail.car.lastTick == world.getTick()) return;
        Train train = TrainLinks.read(world, pos, rail, true);
        if (train == null) return;
        // Stamp the whole train before crossing a joint. Traffic may visit the destination later this tick.
        for (var car : train.cars) {
            car.wagon.lastTick = world.getTick();
            var cargo = car.wagon.workshop;
            if (cargo != null && cargo.advance(world, car.pos, car.wagon.body)) car.save(world);
        }
        Wagon lead = train.head().wagon;
        if (!lead.derailed) lead.effects.song.tick(train);
        if (lead.derailed) {
            train.status("Derailed · Use a wrench to recover the train");
            return;
        }
        if (CouplerTakeup.active(train)) {
            lead.drive.stop();
            return;
        }
        String crossing = GateTransit.waiting(train);
        if (crossing != null) {
            lead.drive.stop();
            train.status(crossing);
            return;
        }
        lead.drive.start(train);
        // Even a slow service with less than one movement unit this tick still keeps platform time.
        // A train waiting for its conductor must report zero speed even between fractional steps.
        int kind = train.head().rail.kind();
        boolean atStop = lead.phase == 0 && (kind == STOP || kind == SIGNAL || kind == POWERED || train.head().rail.controller()
            || lead.schedule != null && lead.schedule.requiresConductor());
        while (lead.drive.remaining() > 0 || atStop) {
            atStop = false;
            train = train.travel();
            if (train == null) {
                lead.drive.stop();
                break;
            }
        }
    }

    static boolean canJoin(Train front, Train rear) { return TrainFormation.join(front, rear, false); }
    static boolean join(Train front, Train rear) { return TrainFormation.join(front, rear, true); }
    static Runnable snapshot(Train... trains) { return TrainFormation.snapshot(trains); }
    boolean split(long pos) { return TrainFormation.cut(this, pos, false, true); }
    boolean canRemove(long pos) { return TrainFormation.cut(this, pos, true, false); }
    boolean remove(long pos) { return TrainFormation.cut(this, pos, true, true); }

    void save() {
        for (var car : cars) car.save(world);
    }

    void brake(boolean parked) {
        for (var car : cars) {
            car.wagon.parked = parked;
            if (parked) {
                car.wagon.cartSpeed = 0;
                car.wagon.drive.stop();
                car.wagon.reservation = null;
                car.wagon.pendingRoute = null;
            }
            car.wagon.assembly = "";
            car.wagon.status = "";
        }
        save();
    }

    void line(int line) {
        for (var car : cars) car.wagon.line = line;
        head().wagon.dwell = ARRIVING;
        save();
    }

    /** All pivots stay where they are. Call find again before using travel order. */
    void reverse() {
        var orders = head().wagon.schedule;
        head().wagon.schedule = null;
        for (var car : cars) car.wagon.reverse();
        last().wagon.schedule = orders;
        if (orders != null) {
            orders.gateway = null;
            last().wagon.dwell = ARRIVING;
        }
        save();
    }

    private void status(String text) {
        var schedule = head().wagon.schedule;
        if (schedule != null) schedule.status(this, text);
        for (var car : cars) car.wagon.status = text;
    }

    /** The wheelsets keep their receipts and contents even during recovery after a collision. */
    void derail() {
        for (var car : cars) {
            var w = car.wagon;
            w.phase = w.boost = w.retry = 0;
            w.nextExit = null;
            w.derailed = true;
            w.lastTick = world.getTick();
            if (w.schedule != null) w.schedule.plan = null;
        }
        RailRiders.of(world).emergency(this);
        status("Derailed · Use a wrench to recover the train");
    }

    void restore() {
        for (var car : cars) car.wagon.derailed = false;
        brake(true);
    }

    /** Stop before a sheltered platform or signal and during ordinary yard work. A live
     * head-on run on an unprotected line can knock both trains off the track. */
    private boolean collision(long target, Rail next) {
        var lead = head();
        if (!com.hytaleinfinite.kinetic.KineticSettings.current().trainCrashes() || next.spacer()
            || next.derailed() || RailSections.boundary(lead.rail) || RailSections.boundary(next)
            || contains(target) || lead.wagon.parked) return false;
        var other = find(world, target, next);
        if (other == null || CouplerTakeup.active(other)) return false;
        var front = other.head().wagon;
        boolean opposing = !front.parked && other.head().pos == target && front.out == lead.wagon.out.opposite();
        double closing = lead.wagon.drive.speed() + (opposing ? front.drive.speed() : 0);
        if (closing <= 5) return false;
        derail();
        other.derail();
        RailEffects.crash(this, other, target);
        return true;
    }

    private void halt(String text) {
        if (head().wagon.phase > 0) {
            // A broken joint must release its reservation without transferring any inventory.
            for (var car : cars) {
                car.wagon.phase = 0;
                car.wagon.nextExit = null;
            }
            save();
        }
        status(text);
    }

    /** One checked half-cell at most. A joint transfers ownership before another step may run. */
    @Nullable
    private Train travel() {
        Car head = head();
        Wagon w = head.wagon;
        if (!RailRiders.ready(this)) return null;
        if (w.phase < 0) {
            if (!clear(null)) return null;
            roll(Math.min(-w.phase, pace()));
            save();
            return this;
        }
        if (w.phase == 0) {
            if (w.parked) {
                for (var car : cars) if (UNLOADED.equals(car.wagon.status)) car.wagon.status = "";
                TrainDoors.stopped(this);
                return null;
            }
            if (head.rail.kind() == ASSEMBLER && CartWorks.arrive(this)) return null;
            if (head.rail.kind() == STOP && RailRiders.of(world).keys.dock(this)) {
                w.effects.song.arrive(this);
                TrainDoors.stopped(this);
                return null;
            }
            if (head.rail.kind() == STOP && RailPost.pending(world, head.pos, head.rail)) {
                status(UNLOADED);
                return null;
            }
            if (head.rail.kind() == STOP) RailDispatch.assign(this);
            if (head.rail.kind() == STOP && high(world, head.pos)) {
                if (!RailRiders.driven(this)) RailDispatch.pulse(this);
                status("Held by signal");
                TrainDoors.stopped(this);
                return null;
            }
            if (!RailRiders.driven(this)) {
                if (w.schedule != null) {
                    String wait = RailDispatch.service(this);
                    if (wait != null) {
                        status(wait);
                        TrainDoors.stopped(this);
                        return null;
                    }
                } else if (head.rail.kind() == STOP && !head.rail.gate() && head.rail.line() == w.line && !serve()) {
                    TrainDoors.stopped(this);
                    return null;
                }
            }
            if (!TrainDoors.ready(this)) {
                status("Closing doors · Keep the doorway clear");
                return null;
            }
            if (GateTransit.crossing(this)) {
                status(GateTransit.depart(this));
                return null;
            }
            if (head.rail.controller()) {
                if (ControllerRail.level(world, head.pos) == 0) {
                    status("Controller brake · Apply a signal");
                    return null;
                }
                if (ControllerRail.arrow(world, head.pos, head.rail) != w.out) {
                    if (RailRiders.driven(this)) status("Controller · Follow the arrows");
                    else reverse();
                    return null;
                }
            }
            if (head.rail.kind() == POWERED && !on(world, head.pos, head.rail)) {
                status("Brake · Apply a signal or use F");
                return null;
            }
            if (w.drive.remaining() == 0) {
                // At a red signal, fractional ticks cannot build up velocity or claim an exit route.
                if (head.rail.kind() == SIGNAL) {
                    var wait = RailDispatch.blocked(this, RailSections.forecast(this, head.pos, head.rail, w.out));
                    if (wait != null) {
                        halt(wait);
                        return null;
                    }
                }
                return this;
            }
        }

        long target = RailGrade.step(world, head.pos, w.out);
        if (!loaded(world, target)) {
            status(UNLOADED);
            return null;
        }
        Rail next = at(world, target);
        if (next == null) {
            if (RailGrade.pending(world, head.pos, w.out)) {
                status(UNLOADED);
                return null;
            }
            // A committed joint was present at departure. A recently torn-up approach is also
            // different from a legitimate terminus, even if the last car is still centred.
            if (w.phase > 0 || head.rail.kind() != STOP && broken(world, target)) {
                derail();
                return null;
            }
            Car tail = tail();
            if (w.phase == 0 && !RailRiders.driven(this) && head.rail.kind() == STOP && endOfLine(world, target)
                && TrackPath.connects(world, head.pos, w.in)) {
                if (tail != null && !TrackPath.connects(world, tail.pos, tail.wagon.in)) {
                    halt(RailGrade.pending(world, tail.pos, tail.wagon.in) ? UNLOADED : "Extend the track past the last car");
                    return null;
                }
                reverse();
                if (tail != null) sound(world, head.pos, "Depart");
            } else {
                halt("End of track · Add rail or reverse");
            }
            return null;
        }
        if (next.gauge(w.out.opposite()) != gauge()) {
            halt("Track gauge changes · Use matching rails");
            return null;
        }
        if (next.oneWay() && TrackPath.at(world, target).entry(next) != w.out.opposite()) {
            halt(RailSections.Aspect.WRONG_WAY.description);
            return null;
        }
        Direction from = w.out.opposite();
        Direction to = TrackPath.route(this, target, next, from);
        if (to == null) {
            halt("Rail ends do not meet");
            return null;
        }
        if (next.occupied() && collision(target, next)) return null;
        if (next.occupied() || TrackPath.reserved(world, target, head.pos)) {
            halt("Track occupied");
            return null;
        }
        if (w.phase == 0) {
            String wait = RailDispatch.blocked(this, RailSections.admit(this, target));
            if (wait != null) {
                halt(wait);
                return null;
            }
        }
        if (!clear(to)) return null;
        if (w.phase == 0) {
            RailSections.commit(this);
            if (w.schedule != null) {
                var plan = w.schedule.plan;
                w.schedule.gateway = next.gate() && plan != null && plan.destination() == target
                    && !RailRiders.driven(this) ? plan.via() : null;
            }
            TrainWorkshop.depart(this);
            // A car may have been placed and loaded directly on the detector.
            if (head.rail.kind() == Rail.DETECTOR) RailReports.enter(world, head.pos, head.rail, w);
            if (head.rail.kind() == POWERED) {
                for (var car : cars) car.wagon.boost = BOOST;
            }
            if (head.rail.kind() == STOP && head.rail.line() == w.line) sound(world, head.pos, "Depart");
        }
        w.nextExit = to;
        roll(Math.min(HALF - w.phase, pace()));
        if (w.phase == HALF) {
            // Assign from the tail so each follower inherits its predecessor's locked switch and grade.
            int grade = RailGrade.grade(world, target, to);
            last().rail.car = null;
            for (int i = cars.size() - 1; i > 0; i--) {
                Car previous = cars.get(i - 1);
                Wagon follower = cars.get(i).wagon;
                follower.enter(previous.wagon.in, previous.wagon.out, previous.wagon.grade);
                previous.rail.car = follower;
            }
            w.enter(from, to, grade);
            w.drive.enter(next, from, to);
            w.arrive(target);
            next.car = w;
            if (next.kind() == Rail.DETECTOR) RailReports.enter(world, target, next, w);
            changed(world, target, next);
            save();
            // The list of car positions just changed. Rebuild it before checking the next sweep.
            return w.drive.remaining() == 0 ? this : TrainLinks.read(world, target, next, false);
        }
        save();
        return this;
    }

    int fuel() {
        int sum = 0;
        for (var car : cars) if (!car.wagon.spacer) sum += car.wagon.fuel;
        return sum;
    }

    int pace() {
        return Math.max(1, head().wagon.drive.remaining());
    }

    private boolean clear(@Nullable Direction nextExit) {
        // Recheck cutting heads at the current pose, including after a change in the path mid-step.
        if (!TrainWorkshop.ready(this, nextExit)) return false;
        var clearance = WagonClearance.inspect(this, nextExit, null);
        if (clearance == WagonClearance.Result.CLEAR) return true;
        status(clearance.message);
        return false;
    }

    private void roll(int amount) {
        int reserve = fuel();
        if (head().wagon.phase == 0 && reserve == 0) {
            FurnaceCart.stoke(this);
            reserve = fuel();
        }
        head().wagon.effects.advance(amount, head().wagon.boost > 0 || reserve > 0);
        if (head().wagon.schedule != null) head().wagon.schedule.moving();
        head().wagon.drive.spend(amount);
        head().wagon.drive.coast(head().wagon, amount);
        int cost = reserve == 0 ? 0 : head().wagon.drive.fuelCost(amount, world.getTick(), Math.max(1, world.getTps()));
        for (var car : cars) {
            if (cost > 0 && !car.wagon.spacer && car.wagon.fuel > 0) {
                int used = Math.min(cost, car.wagon.fuel);
                car.wagon.fuel -= used;
                cost -= used;
            }
            car.wagon.status = "";
            car.wagon.advance(world, car.pos, amount, car.rail.gauge());
        }
    }

    private boolean serve() {
        Car head = head();
        Wagon lead = head.wagon;
        if (lead.dwell == SERVED) return true;
        if (lead.dwell == ARRIVING) {
            lead.dwell = 0;
            for (var car : cars) car.wagon.boost = 0;
            save();
            lead.effects.song.arrive(this);
        }
        if (lead.dwell > 0) {
            if (RailMail.due(this, lead.dwell == 1)) RailMail.exchange(this);
            status("");
            if (--lead.dwell == 0) lead.dwell = SERVED;
            head.save(world);
            return lead.dwell == SERVED;
        }
        if (lead.retry > 0) {
            lead.retry--;
            return false;
        }
        boolean posted = RailMail.exchange(this);
        boolean loaded = RailService.transfer(this, head.rail.mode()) > 0;
        if (head.rail.mode() == loaded && (loaded || !posted)) {
            lead.retry = 7;
            status(loaded ? "Output blocked · Make room beside or below the stop" : NO_SUPPLY);
            return false;
        }
        lead.dwell = head.rail.dwell();
        status("");
        head.save(world);
        return false;
    }
}
