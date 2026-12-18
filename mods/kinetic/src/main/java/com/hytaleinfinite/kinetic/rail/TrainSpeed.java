package com.hytaleinfinite.kinetic.rail;

import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.KineticSettings;

import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.Railways.*;

/** A distance budget for one server tick. Constraints are still checked at every joint and centre. */
final class TrainSpeed {
    private static final double ACCELERATION = 10; // blocks per second squared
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
        if (wagon.parked || wagon.phase == 0 && (head.rail().kind() == STOP || head.rail().kind() == ASSEMBLER)) {
            velocity = 0;
        }
        double target = Math.min(top, Math.max(yard, velocity + ACCELERATION / rate));
        if (head.rail().controller()) {
            var level = ControllerRail.level(train.world(), head.pos());
            // Always finish the approach to the centre. Only a centred train can reverse safely.
            target = level == 0 && wagon.phase != 0 ? yard : top * level / 15.0;
        }
        if (target > yard) {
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
