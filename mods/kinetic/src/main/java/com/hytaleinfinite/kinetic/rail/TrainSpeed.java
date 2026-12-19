package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;

import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** A distance budget for one server tick. Constraints are still checked at every joint and centre. */
final class TrainSpeed {
    static final double CART_LIMIT = 8;
    private static final double CART_STOP = .75;
    private static final double DECELERATION = 18;
    private static final int APPROACH = 5;
    private double velocity;
    private double fraction;
    private double length = 1;
    private double fuelFraction;
    private int remaining;
    private boolean burned;
    private boolean cart, coasting;
    private double slope;

    /** A formation made entirely of carts has no locomotive. A timetable or cab supplies its own drive. */
    private boolean freeCart(Train train) {
        int rise = 0, frames = 0;
        for (var member : train.cars()) {
            var w = member.wagon();
            if (w.spacer) continue;
            if (!CartWorks.cart(w)) return false;
            frames++;
            rise += w.grade;
        }
        if (frames == 0 || RailRiders.hasCab(train)) return false;
        slope = (double) rise / frames;
        return true;
    }

    /** Debit rolling resistance by actual distance. A blocked drill, red light or unloaded joint spends nothing. */
    void coast(Wagon wagon, int amount) {
        if (!cart) {
            wagon.cartSpeed = 0;
            return;
        }
        double speed = Math.min(CART_LIMIT, velocity);
        if (!coasting) {
            wagon.cartSpeed = speed;
            return;
        }
        // The wheels settle more quickly at walking pace. A grade acts on the entire coupled load.
        double drag = .055 + .3 * Math.max(0, speed - 2.5) + .65 * Math.max(0, 1.9 - speed);
        double distance = length * amount / (2 * Wagon.HALF);
        double square = speed * speed - 2 * (drag + 2 * slope) * distance;
        wagon.cartSpeed = Math.clamp(Math.sqrt(Math.max(0, square)), CART_STOP, CART_LIMIT);
    }

    double speed() { return velocity; }
    int remaining() { return remaining; }
    void spend(int amount) { remaining -= amount; }

    /** The wheel phase counts cells. Convert the unused distance when a fast train crosses a joint. */
    void enter(Rail rail, Direction in, Direction out) {
        double next = RailAngles.length(rail, in, out);
        if (next == length) return;
        double steps = (remaining + fraction) * length / next;
        remaining = (int) (steps + 1e-9);
        fraction = Math.max(0, steps - remaining);
        length = next;
    }

    /** A fast train can cross multiple joints in one tick. Debit moving time only once for the whole train. */
    int fuelCost(int amount, long tick, int rate) {
        var settings = KineticSettings.current();
        if (!settings.railTimedFuel()) {
            fuelFraction += amount * length;
            int cost = (int) fuelFraction;
            fuelFraction -= cost;
            return cost;
        }
        if (burned) return 0;
        burned = true;
        int i = Math.floorMod(tick, rate);
        int units = settings.boostedRailSpeed() * (2 * Wagon.HALF);
        return (i + 1) * units / rate - i * units / rate;
    }

    void stop() {
        remaining = 0;
        velocity = fraction = 0;
    }

    void start(Train train) {
        burned = false;
        int rate = Math.max(1, train.world().getTps());
        var head = train.head();
        var wagon = head.wagon();
        enter(head.rail(), wagon.in, wagon.out);
        boolean fueled = train.fuel() > 0;
        int throttle = RailRiders.speed(train, wagon.boost > 0 || fueled ? 2 : 1);
        double yard = throttle > 1 ? 5 : 2.5;
        var settings = KineticSettings.current();
        double top = throttle > 1 ? settings.boostedRailSpeed() : settings.railSpeed();
        int step = RailRiders.of(train.world()).keys.throttle(wagon);
        if (step > 0) {
            double ratio = step / 18.0;
            top = (fueled || wagon.boost > 0 ? settings.boostedRailSpeed() : settings.railSpeed()) * ratio;
            yard = 5 * ratio;
        } else if (RailRiders.driven(train)) top *= .75;
        else if (wagon.schedule != null && wagon.schedule.next() != null) top *= wagon.schedule.next().speed() / 100.0;
        yard = Math.min(yard, top);
        double acceleration = settings.trainAcceleration();
        // A manual brake can be applied mid-cell with a timetable still installed. Finish that
        // short roll at yard speed before parking, without trying to launch from rest every tick.
        boolean service = !wagon.parked && !RailRiders.driven(train)
            && (wagon.schedule != null || head.rail().automatic != null);
        if (wagon.parked || !service && wagon.phase == 0 && head.rail().kind() == ASSEMBLER) {
            velocity = 0;
        }
        // Shunting controls keep their direct yard response. Scheduled departures start from rest.
        double target = Math.min(top, Math.max(service ? 0 : yard, velocity + acceleration / rate));
        cart = !wagon.parked && !service && settings.cartCoasting() && !RailRiders.driven(train) && freeCart(train);
        coasting = cart && !fueled && wagon.boost == 0 && !head.rail().controller()
            && head.rail().kind() != POWERED && head.rail().kind() != ASSEMBLER;
        if (coasting) {
            // Use or placement gives a single push. Keep enough roll to centre the frame for pickup.
            if (wagon.cartSpeed > 0 && wagon.cartSpeed <= CART_STOP && wagon.phase == 0 && slope >= 0) {
                train.brake(true);
                return;
            }
            target = Math.min(top, wagon.cartSpeed > 0 ? wagon.cartSpeed : yard);
        }
        if (head.rail().controller()) {
            var level = ControllerRail.level(train.world(), head.pos());
            // Always finish the approach to the centre. Only a centred train can reverse safely.
            target = level == 0 && wagon.phase != 0 ? yard : top * level / 15.0;
        }
        boolean boosted = step > 0 ? fueled || wagon.boost > 0 : throttle > 1;
        double curve = boosted ? settings.boostedRailCurveSpeed() : settings.railCurveSpeed();
        boolean timed = service && !head.rail().controller();
        if (timed || target > Math.min(yard, curve)) {
            target = approach(train, target, yard, curve, timed ? acceleration : DECELERATION, rate, timed);
        }
        velocity = target;
        fraction += velocity * (2 * Wagon.HALF) / (rate * length);
        remaining = (int) (fraction + 1e-9);
        fraction = Math.max(0, fraction - remaining);
    }

    /** Follow the actual sockets so a platform just beyond a bend still has a continuous braking path.
     * A train must meet the turn limit at the entering joint and hold it until the last wheels leave. */
    private double approach(Train train, double target, double yard, double curve,
                            double brake, int rate, boolean timed) {
        var head = train.head();
        var wagon = head.wagon();
        double progress = (wagon.phase + fraction) / (2 * Wagon.HALF);
        double perTick = brake / rate;
        if (timed && wagon.phase < 0 && mustStop(train, head.pos(), head.rail(), wagon.out)) {
            return Math.min(target, stoppingSpeed(-progress * length, brake, perTick));
        }

        var world = train.world();
        Direction forward = wagon.out;
        long pos = head.pos();
        // A slow shunting move through a plain one-block elbow keeps its yard limit. A flowing
        // bend, a scheduled train or a train already up to running speed can use the curve limit.
        boolean shunting = !timed && velocity < curve * .5;
        double elbow = shunting ? Math.min(curve, yard) : curve;
        for (var car : train.cars()) {
            if (AngledTrack.angled(car.rail())) {
                if (RailAngles.curves(car.rail(), car.wagon().in, car.wagon().out)) target = Math.min(target, curve);
            } else if (car.wagon().grade != 0 || car.rail().flex() != null) target = Math.min(target, curve);
            else if (car.wagon().in != car.wagon().out.opposite()) target = Math.min(target, elbow);
        }
        double braking = timed ? (target + perTick) * (target + perTick) / (2 * brake) + progress + .5
            : APPROACH + Math.max(0, target * target - Math.min(yard, curve) * Math.min(yard, curve)) / (2 * brake)
                + target / rate;
        int limit = Math.clamp((int) Math.ceil(braking), 1, TrackPath.PLAN_LIMIT);
        double edge = (.5 - progress) * length;
        for (int i = 0; i < limit; i++) {
            long previous = pos;
            pos = RailGrade.step(world, previous, forward);
            Rail next = at(world, pos);
            boolean available = next != null && !next.occupied() && next.gauge(forward.opposite()) == train.gauge()
                && RailGrade.joins(world, previous, forward, pos) && !RailSections.claimed(world, pos, train);
            Direction exit = available ? TrackPath.preview(train, pos, next, forward.opposite(), i == 0) : null;
            double span = exit == null ? 1 : RailAngles.length(next, forward.opposite(), exit);
            if (exit != null && mustStop(train, pos, next, exit)) {
                if (timed) return Math.min(target, stoppingSpeed(edge + .5 * span, brake, perTick));
                exit = null;
            }
            double distance = Math.max(0, edge);
            edge += span;
            if (exit == null) {
                // Keep a shunting buffer at a hold, missing joint or occupied track.
                if (!timed) distance = Math.max(0, i - APPROACH - target / rate);
                double safe = Math.sqrt(yard * yard + 2 * brake * distance);
                return Math.min(target, timed ? Math.max(yard, safe - perTick * .5) : safe);
            }
            if (shunting && exit != forward && next.flex() == null) {
                double runway = Math.max(0, i - APPROACH - target / rate);
                target = Math.min(target, Math.sqrt(elbow * elbow + 2 * brake * runway));
            } else if (target > curve && (RailAngles.curves(next, forward.opposite(), exit) || next.shape() == RAMP)) {
                double runway = Math.max(0, distance - target / rate);
                target = Math.min(target, Math.sqrt(curve * curve + 2 * brake * runway));
            }
            forward = exit;
        }
        return target;
    }

    private static boolean mustStop(Train train, long pos, Rail rail, Direction exit) {
        if (rail.kind() == POWERED) return !on(train.world(), pos, rail);
        if (rail.kind() == ASSEMBLER) return true;
        if (rail.controller()) return ControllerRail.level(train.world(), pos) == 0
            || ControllerRail.arrow(train.world(), pos, rail) != exit;
        if (!RailSections.boundary(rail)) return false;
        if (rail.kind() == STOP) {
            if (rail.gate() || RailPost.pending(train.world(), pos, rail) || high(train.world(), pos)) return true;
            var lead = train.head().wagon();
            var order = lead.schedule;
            if (RailRiders.driven(train)) {
                if (RailRiders.of(train.world()).keys.stopping(lead, pos)) return true;
            } else if (order == null) {
                if (rail.automatic != null || rail.line() == lead.line) return true;
            } else if (order.plan != null ? order.plan.destination() == pos
                : order.next() != null && RailMail.matches(train, pos, rail, order.next())) return true;
        }
        return !RailSections.clearAhead(train, pos, rail, exit);
    }

    private static double stoppingSpeed(double distance, double acceleration, double perTick) {
        double end = Math.sqrt(Math.max(0, 2 * acceleration * distance)) - perTick * .5;
        // Ensure the last fractional twelfth can always reach its centre.
        return Math.max(perTick, end);
    }
}
