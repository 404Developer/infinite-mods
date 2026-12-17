package com.hytaleinfinite.kinetic.instruments;

/** Ten one-second samples. Resetting one display never affects another on the same gate. */
final class ItemRate {
    private final long[] bins = new long[10];
    private long start = -1, last;
    private long count;

    void sample(long tick, int tps, long quantity) {
        if (start < 0) start = tick;
        long second = Math.max(0, tick - start) / Math.max(1, tps);
        if (second < last || second - last >= bins.length) {
            java.util.Arrays.fill(bins, 0);
            count = 0;
            last = second;
        }
        while (last < second) {
            int slot = (int) (++last % bins.length);
            count -= bins[slot];
            bins[slot] = 0;
        }
        bins[(int) (second % bins.length)] += quantity;
        count += quantity;
    }

    long average(int period) {
        return Math.round((double) count * period / Math.min(last + 1, bins.length));
    }

    ItemRate copy() {
        var other = new ItemRate();
        System.arraycopy(bins, 0, other.bins, 0, bins.length);
        other.start = start;
        other.last = last;
        other.count = count;
        return other;
    }
}
