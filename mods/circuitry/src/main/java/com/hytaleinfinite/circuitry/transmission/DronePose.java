package com.hytaleinfinite.circuitry.transmission;

import org.joml.Vector3d;

/** A moment on the paid flight clock. Holding or restoring that clock restores the entire pose. */
record DronePose(Vector3d pivot, double yaw, double spin) {
    private static final double DOOR_OPEN = .35;
    private static final double CLEAR = .95;
    private static final double TAKEOFF = 1.5;
    private static final double BAY = .45;
    private static final double HOVER = 4.10;
    static final double DECK = 1.25;

    static DronePose at(Vector3d start, double outbound, Vector3d end, double inbound, double time, double duration) {
        double near = Math.min(time, duration - time);
        double lift = ease((near - DOOR_OPEN) / (TAKEOFF - DOOR_OPEN));
        double travel = duration - 2 * TAKEOFF;
        double transit = cruise(time - TAKEOFF, travel);
        var at = new Vector3d(start).lerp(end, transit);
        // Step clear of the upper deck before changing altitude between stacked hangars.
        if (Math.abs(end.y - start.y) >= 5 && Math.abs(end.x - start.x) < 3 && Math.abs(end.z - start.z) < 3) {
            double step = Math.min(.45, travel / 4);
            double side = end.y > start.y ? start.x - end.x : end.x - start.x;
            at.x += (side < 0 ? -3 : 3) * ease((near - TAKEOFF) / step);
            transit = cruise(time - TAKEOFF - step, travel - 2 * step);
            at.y = start.y + (end.y - start.y) * transit;
        }
        // Stay directly above the hatch until clear of its towers. The bow peaks in midflight.
        double bow = Math.min(3.15, .06 * start.distance(end));
        at.y += BAY - DECK + (HOVER - BAY) * lift + 4 * bow * transit * (1 - transit);

        double course = start.x == end.x && start.z == end.z
            ? outbound : Math.atan2(end.x - start.x, end.z - start.z);
        double yaw = turn(outbound, course, cleared(time));
        yaw = turn(yaw, inbound, 1 - cleared(duration - time));
        return new DronePose(at, yaw, 7 * Math.PI * time);
    }

    /** Ease through the shortest heading change only once the entire airframe is above the towers. */
    private static double cleared(double seconds) {
        return ease((seconds - CLEAR) / (TAKEOFF - CLEAR));
    }

    private static double turn(double from, double to, double amount) {
        return from + Math.IEEEremainder(to - from, 2 * Math.PI) * amount;
    }

    /** Short acceleration and braking ramps with steady speed on the long middle of a route. */
    private static double cruise(double time, double duration) {
        if (time <= 0) {
            return 0;
        }
        if (time >= duration) {
            return 1;
        }
        double ramp = Math.min(.35, duration / 4);
        double near = Math.min(time, duration - time);
        double distance = near < ramp ? near * near / (2 * ramp) : near - ramp / 2;
        double t = distance / (duration - ramp);
        return time < duration / 2 ? t : 1 - t;
    }

    private static double ease(double t) {
        t = Math.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
