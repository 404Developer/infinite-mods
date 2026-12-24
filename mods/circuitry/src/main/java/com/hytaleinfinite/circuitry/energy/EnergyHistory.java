package com.hytaleinfinite.circuitry.energy;

import java.util.Arrays;

/**
 * Completed seconds of real transfers, in memory while the machine is loaded. Keep the tick count
 * with each total so averaging several seconds still works when the world changes speed.
 */
public final class EnergyHistory {
    private static final int LIMIT = 30 * 60;
    private static final Sample EMPTY = new Sample(0, 0, 0, 0);

    /** Unlimited test loads can exceed the counter in one tick. Never wrap a meter below zero. */
    static long add(long left, long right) { return left + Math.min(right, Long.MAX_VALUE - left); }

    /** Keep the full magnitude until after division. Several unlimited ticks exceed a long. */
    public record Sample(long stored, double inputTotal, double outputTotal, int ticks) {
        public Sample(long stored, long received, long sent, int ticks) {
            this(stored, (double) received, (double) sent, ticks);
        }
        public long received() { return Math.round(inputTotal); }
        public long sent() { return Math.round(outputTotal); }
        public long incoming() { return average(inputTotal); }
        public long outgoing() { return average(outputTotal); }
        public long net() { return average(inputTotal - outputTotal); }
        private long average(double total) {
            return ticks == 0 ? 0 : Math.round(total / ticks);
        }
    }

    private Sample[] seconds;
    private int size, next, ticks;
    private double elapsed;
    private double received, sent;

    /** Short readings compare the same completed ticks on both sides, independently of the chart span. */
    public record Reading(long input, long output, int inserts, long averageIn, long averageOut,
                          long peakIn, long peakOut) {}
    private record Tick(int speed, long input, long output, int inserts) {}
    private Tick[] recent;
    private int first, count;
    private double duration;

    /** Tenths for the live labels. A transfer already made this tick can displace the oldest
     * completed tick. While starting up, treat the unseen part of the first second as idle. */
    float perTick(boolean incoming, long pendingIn, long pendingOut) {
        boolean live = pendingIn > 0 || pendingOut > 0;
        int speed = count == 0 ? 30 : recent[(first + count - 1) % recent.length].speed;
        double span = live ? 1.0 / speed : 0;
        double total = incoming ? pendingIn : pendingOut;
        int samples = live ? 1 : 0;
        for (int i = count - 1; i >= 0; i--) {
            Tick tick = recent[(first + i) % recent.length];
            double next = span + 1.0 / tick.speed;
            if (next > 1.000000001) break;
            span = next;
            samples++;
            total += incoming ? tick.input : tick.output;
        }
        if (size == 0) samples += (int) Math.round((1 - span) * speed);
        if (samples == 0) return 0;
        double average = total / samples;
        return average >= Long.MAX_VALUE / 10.0 ? (float) average : Math.round(10 * average) / 10f;
    }

    public Reading reading() {
        if (count == 0) return new Reading(0, 0, 0, 0, 0, 0, 0);
        double totalIn = 0, totalOut = 0;
        long peakIn = 0, peakOut = 0;
        Tick last = recent[first];
        for (int i = 0; i < count; i++) {
            last = recent[(first + i) % recent.length];
            totalIn += last.input;
            totalOut += last.output;
            peakIn = Math.max(peakIn, last.input);
            peakOut = Math.max(peakOut, last.output);
        }
        return new Reading(last.input, last.output, last.inserts, Math.round(totalIn / count),
            Math.round(totalOut / count), peakIn, peakOut);
    }

    private void recordTick(int speed, long input, long output, int inserts) {
        if (recent == null) recent = new Tick[Math.min(60, speed)];
        double step = 1.0 / speed;
        while (count > 0 && duration + step > 1.000000001) {
            duration -= 1.0 / recent[first].speed;
            first = (first + 1) % recent.length;
            count--;
        }
        if (count == recent.length) {
            // The world accelerated. Keep the part of the previous rate still inside one second.
            var larger = new Tick[recent.length * 2];
            for (int i = 0; i < count; i++) larger[i] = recent[(first + i) % recent.length];
            recent = larger;
            first = 0;
        }
        int index = (first + count) % recent.length;
        var last = recent[(index + recent.length - 1) % recent.length];
        recent[index] = last != null && last.speed == speed && last.input == input && last.output == output
            && last.inserts == inserts ? last : new Tick(speed, input, output, inserts);
        count++;
        duration += step;
    }

    public int size() { return size; }

    /** Close a tick after all ports have settled. Neither simulated moves nor internal line balancing count. */
    public void tick(int tps, long stored, long input, long output) {
        tick(tps, stored, input, output, input > 0 ? 1 : 0);
    }

    public void tick(int tps, long stored, long input, long output, int inserts) {
        int speed = Math.max(1, tps);
        recordTick(speed, input, output, inserts);
        received += input;
        sent += output;
        ticks++;
        elapsed += 1.0 / speed;
        if (elapsed < 1 - 1e-9) return;
        // Preserve sub-tick overshoot at a mid-second speed change. Each transfer appears in one sample.
        elapsed = Math.max(0, elapsed - 1);

        if (seconds == null) seconds = new Sample[30];
        if (size == seconds.length && size < LIMIT) {
            seconds = Arrays.copyOf(seconds, Math.min(LIMIT, size * 2));
            next = size;
        }
        Sample last = size == 0 ? null : at(0);
        seconds[next] = last != null && last.stored == stored && last.inputTotal == received
            && last.outputTotal == sent && last.ticks == ticks ? last : new Sample(stored, received, sent, ticks);
        next = (next + 1) % seconds.length;
        size = Math.min(LIMIT, size + 1);
        ticks = 0;
        received = sent = 0;
    }

    private Sample at(int age) {
        return seconds[Math.floorMod(next - 1 - age, seconds.length)];
    }

    /** Newest first. The reserve is a point reading at the end of the requested interval. */
    public Sample sample(int age, int width) {
        if (age < 0 || age >= size || width < 1) return EMPTY;
        Sample end = at(age);
        int count = Math.min(width, size - age);
        if (count == 1) return end;
        double input = 0, output = 0;
        int duration = 0;
        for (int i = 0; i < count; i++) {
            Sample s = at(age + i);
            input += s.inputTotal;
            output += s.outputTotal;
            duration += s.ticks;
        }
        return new Sample(end.stored, input, output, duration);
    }

    /** Private, stable view of the completed seconds. Recording continues while a viewer is paused. */
    public EnergyHistory snapshot() {
        EnergyHistory copy = new EnergyHistory();
        copy.seconds = seconds == null ? null : seconds.clone();
        copy.next = next;
        copy.size = size;
        copy.recent = recent == null ? null : recent.clone();
        copy.first = first;
        copy.count = count;
        copy.duration = duration;
        return copy;
    }
}
