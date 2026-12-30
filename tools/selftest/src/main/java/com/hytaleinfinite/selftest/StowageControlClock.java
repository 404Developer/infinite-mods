package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.tick.WorldTicks;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;

/** A second Void world with a single pinned, empty section. Only transfer clock readings between threads. */
final class StowageControlClock {
    private static final String NAME = "Stowage_Control";
    private final java.lang.management.ThreadMXBean timer = ManagementFactory.getThreadMXBean();
    private final long[] end = new long[1024], cpu = new long[end.length];
    private CompletableFuture<Boolean> setup;
    private int next;

    @SuppressWarnings("deprecation")
    void start(int x, int y, int z) {
        World control = Universe.get().getWorld(NAME);
        var loaded = control == null ? Universe.get().addWorld(NAME, "Void", null)
            : CompletableFuture.completedFuture(control);
        setup = loaded.thenCompose(w -> PeerWorld.prepare(w, x, y, z, () -> {
            WorldTicks.register(t -> { if (t == w) sample(); });
            return true;
        }));
    }

    private synchronized void sample() {
        int index = next++ % end.length;
        end[index] = System.nanoTime();
        cpu[index] = timer.isCurrentThreadCpuTimeSupported() && timer.isThreadCpuTimeEnabled()
            ? timer.getCurrentThreadCpuTime() : 0;
    }

    record Window(long[] frames, double cpuMillis) {}

    /** Only complete intervals inside the same wall-clock window as the measured world. */
    synchronized Window window(long from, long until) {
        if (!Boolean.TRUE.equals(setup.getNow(false))) throw new AssertionError("Empty control world is unavailable");
        long sum = 0;
        long[] sample = new long[end.length];
        int n = 0;
        for (int i = Math.max(1, next-end.length+1); i < next; i++) {
            int a = (i-1)%end.length, b = i%end.length;
            if (end[a] < from || end[b] > until) continue;
            sample[n++] = end[b]-end[a];
            sum += cpu[b]-cpu[a];
        }
        if (n < 2) throw new AssertionError("Control clock did not cover this window");
        return new Window(Arrays.copyOf(sample,n),sum/1e6/n);
    }
}
