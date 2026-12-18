package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.world.BlockPos;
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
        if (service && !head.rail().controller()) {
            target = approach(train, target, yard, acceleration, rate);
        } else if (target > yard) {
            double braking = (target * target - yard * yard) / (2 * DECELERATION);
            int check = APPROACH + (int) Math.ceil(braking + target / rate);
            int track = straight(train, check);
            if (track < check) {
                double runway = Math.max(0, track - APPROACH - target / rate);
                target = Math.min(target, Math.sqrt(yard * yard + 2 * DECELERATION * runway));
            }
        }
        velocity = target;
        fraction += velocity * (2 * Wagon.HALF) / rate;
        remaining = (int) (fraction + 1e-9);
        fraction = Math.max(0, fraction - remaining);
    }

    /** Limit by the distance to the centre of a platform, or to the joint of a low-speed feature.
     * Fraction is in twelfths, including the portion not yet sent to the movement solver. */
    private double approach(Train train, double target, double yard, double acceleration, int rate) {
        var head = train.head();
        var wagon = head.wagon();
        int steps = 2 * Wagon.HALF;
        double progress = (wagon.phase + fraction) / steps;
        double perTick = acceleration / rate;
        double braking = (target + perTick) * (target + perTick) / (2 * acceleration);
        if (head.rail().kind() == STOP && wagon.phase < 0) {
            return Math.min(target, stoppingSpeed(-progress, acceleration, perTick));
        }
        // Never search farther than the loaded route. Signals and joint checks still apply on every step.
        int limit = Math.min(TrackPath.PLAN_LIMIT, Math.max(1, (int) Math.ceil(braking + progress + .5)));
        int straight = straight(train, limit);
        if (straight == limit) return target;
        long next = BlockPos.offset(head.pos(), (straight + 1) * wagon.out.dx, 0, (straight + 1) * wagon.out.dz);
        Rail end = at(train.world(), next);
        if (end != null && end.kind() == STOP && end.gauge() == train.gauge() && !end.occupied()
                && TrackPath.at(train.world(), next).touches(end, wagon.out.opposite())) {
            double speed = stoppingSpeed(straight + 1 - progress, acceleration, perTick);
            return Math.min(target, speed);
        }
        double distance = Math.max(0, straight + .5 - progress);
        double safe = Math.sqrt(yard * yard + 2 * acceleration * distance);
        return Math.min(target, Math.max(yard, safe - perTick * .5));
    }

    private static double stoppingSpeed(double distance, double acceleration, double perTick) {
        double end = Math.sqrt(Math.max(0, 2 * acceleration * distance)) - perTick * .5;
        // Ensure the last fractional twelfth can always reach its centre.
        return Math.max(perTick, end);
    }

    /** A conservative braking distance. Approaches to points, curves, grades and detectors stay slow. */
    private static int straight(Train train, int limit) {
        var head = train.head();
        var world = train.world();
        var forward = head.wagon().out;
        // An articulated train leaves a bend only once the last wheels are clear.
        // Accelerating when just the nose is on straight rail snaps the trailing frames around the corner.
        for (var car : train.cars()) {
            if (car.rail().flex() != null || car.wagon().grade != 0
                    || car.wagon().in != car.wagon().out.opposite()) return 0;
        }
        long pos = head.pos();
        for (int i = 0; i < limit; i++) {
            pos = BlockPos.offset(pos, forward);
            Rail next = at(world, pos);
            if (next == null || next.occupied() || next.gauge() != train.gauge() || next.flex() != null
                    || next.kind() != STRAIGHT && next.kind() != CONTROLLER && (next.kind() != POWERED || !on(world, pos, next))
                    || TrackPath.at(world, pos).exit(next, forward.opposite(), false) != forward) return i;
        }
        return limit;
    }
}
