package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

/** Phase a train through its gates from front to rear. Departure keeps only the existing views
 * alive, never a second rail occupation or a second set of controls. All times are world-local. */
final class GateViews {
    private static final class Tail {
        final UUID trip;
        final Wagon frame;
        final int delay;
        long until;
        Tail(UUID trip, Wagon frame, int delay, long until) {
            this.trip = trip;
            this.frame = frame;
            this.delay = delay;
            this.until = until;
        }
    }

    private final Long2ObjectOpenHashMap<Tail> leaving = new Long2ObjectOpenHashMap<>();
    private final Map<Wagon, Long> appearing = new IdentityHashMap<>();
    private final Map<Wagon, Long> held = new IdentityHashMap<>();

    private static int delay(World world, Wagon w) {
        // Paired bogies share one rigid deck. Keep the two pivots on the same side of the gate.
        int index = Math.min(w.index, w.index + w.buddy);
        return Math.round(Math.max(0, index) * world.getTps() * Math.min(.18f, 1.5f / Math.max(1, w.length - 1)));
    }

    void leave(Train train, UUID trip) {
        var world = train.world();
        long timeout = world.getTick() + 10L * world.getTps();
        for (var car : train.cars()) {
            var wagon = car.wagon();
            if (!wagon.spacer && wagon.display != 0)
                leaving.put(car.pos(), new Tail(trip, wagon, delay(world, wagon), timeout));
        }
    }

    void delivered(World world, UUID trip) {
        for (var tail : leaving.values()) {
            if (tail.trip.equals(trip)) tail.until = world.getTick() + tail.delay + 1;
        }
    }

    void arrive(Train train) {
        var world = train.world();
        long now = world.getTick(), last = now;
        for (var car : train.cars()) {
            var wagon = car.wagon();
            int delay = delay(world, wagon);
            if (wagon.spacer || delay == 0) continue;
            appearing.put(wagon, now + delay);
            last = Math.max(last, now + delay);
        }
        if (last > now) held.put(train.head().wagon(), last);
    }

    boolean crossing(Wagon wagon) { return held.containsKey(wagon); }
    boolean hidden(Wagon wagon) { return wagon.fromGate && appearing.containsKey(wagon); }

    void refresh(World world) {
        long now = world.getTick();
        if (!appearing.isEmpty()) appearing.values().removeIf(end -> now >= end);
        if (!held.isEmpty()) held.values().removeIf(end -> now >= end);
        if (leaving.isEmpty()) return;
        leaving.long2ObjectEntrySet().removeIf(entry -> {
            var rail = Railways.at(world, entry.getLongKey());
            return now >= entry.getValue().until || rail == null || rail.occupied();
        });
    }

    boolean active() { return !leaving.isEmpty(); }

    long display(long pos) {
        var tail = leaving.get(pos);
        return tail == null ? 0 : tail.frame.display;
    }

    int count() { return leaving.size(); }

    void keep(World world, long[] active, Long2ObjectOpenHashMap<WagonBodyView> bodies) {
        int i = 0;
        for (var tail : leaving.values()) {
            var wagon = tail.frame;
            active[i++] = wagon.display;
            RailRiders.retain(world, wagon);
            var view = bodies.get(wagon.display);
            if (view != null) view.seen = true;
        }
    }
}
