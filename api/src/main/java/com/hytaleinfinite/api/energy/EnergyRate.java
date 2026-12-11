package com.hytaleinfinite.api.energy;

import java.util.Arrays;

/** How much energy goes by each tick, over the last second. */
public final class EnergyRate {
    private static final int TICKS = 30;

    /** How much went by in each of the last few ticks. */
    private final long[] moved = new long[TICKS];
    private long latest;

    /** Counts energy that goes by on this tick. */
    public void add(long tick, long amount) {
        forget(tick);
        moved[(int) (tick % TICKS)] += amount;
    }

    /** Energy going by each tick, over the second up to this one, to a tenth. */
    public float perTick(long tick) {
        forget(tick);
        long total = 0;
        for (long amount : moved) {
            total += amount;
        }
        return Math.round(10.0 * total / TICKS) / 10f;
    }

    /** Forgets what went by more than a second ago. */
    private void forget(long tick) {
        if (tick - latest >= TICKS) {
            Arrays.fill(moved, 0);
        } else {
            for (long t = latest + 1; t <= tick; t++) {
                moved[(int) (t % TICKS)] = 0;
            }
        }
        latest = tick;
    }
}
