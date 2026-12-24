package com.hytaleinfinite.circuitry.machine;

import com.hytaleinfinite.circuitry.energy.PowerClock;
import java.util.List;

/** The signed balance belongs to the drive. Its current fittings determine the limit and speed. */
public final class BurstDrive {
    private static final double SECONDS_PER_MODULE = 12;
    private static final double NORMAL_STEP = 1d / 20;
    private static final double ACCELERATED = 8;
    private static final double THROTTLED = 1 / 1.2;
    private double seconds;

    public double seconds() { return seconds; }

    public void restore(double saved) {
        seconds = Double.isFinite(saved) ? saved : 0;
    }

    /** Integrate one ordinary 50 ms step between acceleration and overuse, even at 30 or 60 TPS. */
    public double factor(int modules, double elapsed) {
        if (modules <= 0) return 1;
        if (seconds > 0 && seconds >= elapsed) return ACCELERATED;
        if (seconds <= -NORMAL_STEP) return THROTTLED;
        if (elapsed <= 0) return 1;
        double dt = PowerClock.duration(elapsed);
        double boost = Math.clamp(seconds, 0, dt);
        double ordinary = Math.clamp(seconds + NORMAL_STEP - boost, 0, dt - boost);
        return (boost * ACCELERATED + ordinary + (dt - boost - ordinary) * THROTTLED) / dt;
    }

    /** Charge after work so a fresh module never gives a free accelerated tick. */
    public boolean advance(int modules, boolean working, double elapsed) {
        double before = seconds;
        if (modules <= 0) {
            seconds = 0;
        } else {
            double capacity = SECONDS_PER_MODULE * modules;
            double dt = PowerClock.duration(elapsed);
            // Each working second spends two seconds of charge. Every second recovers one.
            // Even at the lower stop the last 1/20 s of recovery always applies.
            seconds = Math.clamp(Math.min(seconds, capacity) + (working ? -dt : dt), NORMAL_STEP - capacity, capacity);
            if (Math.abs(seconds) < 1e-9) seconds = 0;
        }
        return seconds != before;
    }

    public void inspect(List<String> lines) {
        if (seconds > 0) lines.add("Burst · 8× speed · " + (int) Math.ceil(seconds - 1e-9) + " s stored");
        if (seconds < 0) lines.add("Burst · 20% longer cycles · idle for " + (int) Math.ceil(-seconds - 1e-9) + " s to recover");
    }
}
