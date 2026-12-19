package com.hytaleinfinite.kinetic.instruments;

import java.util.ArrayDeque;

/** A sliding ten-second window, including the current tick. Empty ticks need no storage. */
final class ItemRate {
    private record Sample(long tick, long quantity) {}

    private final ArrayDeque<Sample> deliveries = new ArrayDeque<>();
    private long start = -1, last, count;
    private int rate = 1;

    void sample(long tick, int tps, long quantity) {
        int current = Math.max(1, tps);
        if (start < 0 || tick < last || current != rate) {
            start = tick;
            rate = current;
            count = 0;
            deliveries.clear();
        }
        last = tick;
        while (!deliveries.isEmpty() && deliveries.getFirst().tick() <= tick - 10L * rate) {
            count -= deliveries.removeFirst().quantity();
        }
        if (quantity > 0) {
            deliveries.addLast(new Sample(tick, quantity));
            count += quantity;
        }
    }

    long average(int period) {
        // Wait a second before extrapolating short bursts. Once full, expire one tick at a time.
        long ticks = Math.clamp(last - start + 1, rate, 10L * rate);
        return Math.round((double) count * period * rate / ticks);
    }

    ItemRate copy() {
        var other = new ItemRate();
        other.deliveries.addAll(deliveries);
        other.start = start;
        other.last = last;
        other.rate = rate;
        other.count = count;
        return other;
    }
}
