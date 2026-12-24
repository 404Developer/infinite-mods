package com.hytaleinfinite.circuitry.energy;

/** Process and fuel ratings are per twentieth of a second. Connections still have a budget per server tick. */
public final class PowerClock {
    private PowerClock() {}

    /** Fraction of a twentieth of a second. A tick-rate change must never rescale past work. */
    public static final class Steps {
        private double phase;

        public double phase() { return phase; }
        public void restore(double value) { phase = value >= 0 && value < 1 ? value : 0; }

        public int advance(int tps) {
            double elapsed = phase + 20.0 / Math.max(1, tps);
            int steps = (int) Math.floor(elapsed + 1e-9);
            phase = Math.max(0, elapsed - steps);
            return steps;
        }
    }

    /** Use the exact tick length even when the caller received a single precision time step. */
    public static double duration(double seconds) {
        double rate = Math.rint(1 / seconds);
        if (rate > 0 && Math.abs(seconds * rate - 1) < 1e-6) seconds = 1 / rate;
        return seconds;
    }

    public static double units(long rating, double seconds) {
        return rating * 20.0 * duration(seconds);
    }

    /** Only bill the part of the tick that the current job actually uses. */
    public static double work(long rating, double seconds, double remaining, double speed) {
        return rating * 20.0 * Math.min(duration(seconds), Math.max(0, remaining) / speed);
    }

    /** Average per server tick for displays. Individual ticks can differ by one E. */
    public static float average(long rating, int tps) {
        return rating * 20f / Math.max(1, tps);
    }

    public static long whole(double amount) {
        return (long) Math.floor(amount + 1e-7);
    }

    public static double remainder(double amount) {
        return Double.isFinite(amount) ? Math.max(0, amount - whole(amount)) : 0;
    }
}
