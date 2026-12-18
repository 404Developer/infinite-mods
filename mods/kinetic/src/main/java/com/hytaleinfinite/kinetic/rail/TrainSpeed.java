package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;

import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** A distance budget for one server tick. Constraints are still checked at every joint and centre. */
final class TrainSpeed {
    private static final double DECELERATION = 18;
    private static final int APPROACH = 5;
    private double velocity;
    private double fraction;
    private int remaining;

    double speed() { return velocity; }
    int remaining() { return remaining; }
    void spend(int amount) { remaining -= amount; }

    void stop() {
        remaining = 0;
        velocity = fraction = 0;
    }

    void start(Train train) {
        int rate = Math.max(1, train.world().getTps());
        var head = train.head();
        var wagon = head.wagon();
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
        if (wagon.parked || !service && wagon.phase == 0 && (head.rail().kind() == STOP || head.rail().kind() == ASSEMBLER)) {
            velocity = 0;
        }
        // Shunting controls keep their direct yard response. Scheduled departures start from rest.
        double target = Math.min(top, Math.max(service ? 0 : yard, velocity + acceleration / rate));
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
        fraction += velocity * (2 * Wagon.HALF) / rate;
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
        if (timed && head.rail().kind() == STOP && wagon.phase < 0) {
            return Math.min(target, stoppingSpeed(-progress, brake, perTick));
        }

        var world = train.world();
        Direction forward = wagon.out;
        long pos = head.pos();
        // A slow shunting move through a plain one-block elbow keeps its yard limit. A flowing
        // bend, a scheduled train or a train already up to running speed can use the curve limit.
        boolean shunting = !timed && velocity < curve * .5;
        double elbow = shunting ? Math.min(curve, yard) : curve;
        for (var car : train.cars()) {
            if (car.wagon().grade != 0) return Math.min(target, yard);
            if (car.rail().flex() != null || car.wagon().in != car.wagon().out.opposite()) {
                double cap = car.rail().shape() == SWITCH ? yard : car.rail().flex() != null ? curve : elbow;
                target = Math.min(target, cap);
            }
        }
        double braking = timed ? (target + perTick) * (target + perTick) / (2 * brake) + progress + .5
            : APPROACH + Math.max(0, target * target - Math.min(yard, curve) * Math.min(yard, curve)) / (2 * brake)
                + target / rate;
        int limit = Math.clamp((int) Math.ceil(braking), 1, TrackPath.PLAN_LIMIT);
        for (int i = 0; i < limit; i++) {
            pos = BlockPos.offset(pos, forward);
            Rail next = at(world, pos);
            boolean available = next != null && !next.occupied() && next.gauge() == train.gauge();
            if (available && timed && next.kind() == STOP && TrackPath.at(world, pos).touches(next, forward.opposite())) {
                return Math.min(target, stoppingSpeed(i + 1 - progress, brake, perTick));
            }
            Direction exit = null;
            if (available && (next.kind() == STRAIGHT || next.kind() == CURVE || next.kind() == CONTROLLER
                    || next.kind() == POWERED && on(world, pos, next))) {
                exit = TrackPath.at(world, pos).exit(next, forward.opposite(), false);
            }
            double distance = Math.max(0, i + .5 - progress);
            if (exit == null) {
                // Keep the shunting buffer at points, grades, signals, dead ends and occupied track.
                if (!timed) distance = Math.max(0, i - APPROACH - target / rate);
                double safe = Math.sqrt(yard * yard + 2 * brake * distance);
                return Math.min(target, timed ? Math.max(yard, safe - perTick * .5) : safe);
            }
            if (shunting && exit != forward && next.flex() == null) {
                double runway = Math.max(0, i - APPROACH - target / rate);
                target = Math.min(target, Math.sqrt(elbow * elbow + 2 * brake * runway));
            } else if (target > curve && (exit != forward || next.flex() != null)) {
                double runway = Math.max(0, distance - target / rate);
                target = Math.min(target, Math.sqrt(curve * curve + 2 * brake * runway));
            }
            forward = exit;
        }
        return target;
    }

    private static double stoppingSpeed(double distance, double acceleration, double perTick) {
        double end = Math.sqrt(Math.max(0, 2 * acceleration * distance)) - perTick * .5;
        // Ensure the last fractional twelfth can always reach its centre.
        return Math.max(perTick, end);
    }
}
