package com.hytaleinfinite.kinetic.conveyor;

import com.hytaleinfinite.kinetic.conveyor.ChainLine.Wheel;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;
import javax.annotation.Nullable;

/** Routes for one tick. Prefer a name, then a pattern, then a catch-all. Within one
 * priority choose a ready station, then the shortest powered route in world units. */
final class ChainRoutes {
    private record Request(Wheel line, String destination, boolean loose) {}
    private final Map<Request, Map<Wheel, Way>> routes = new HashMap<>();

    record Way(Wheel from, int exit, ChainStop stop, int rank, boolean full, double distance) {}
    private static final Comparator<Way> BEST = Comparator.comparingInt(Way::rank)
        .thenComparing(Way::full).thenComparingDouble(Way::distance)
        .thenComparingLong(w -> w.stop.tray().pos()).thenComparingLong(w -> w.from.at.pos());

    void clear() { routes.clear(); }

    @Nullable
    Way to(Wheel w, String address, boolean loose) {
        if (w.node.rpm == 0) return null;
        var key = new Request(w.line.getFirst(), address, loose);
        if (routes.size() >= 128 && !routes.containsKey(key)) routes.clear();
        var way = routes.computeIfAbsent(key, k -> paths(w, address, loose)).get(w);
        // A busy literal destination must not silently divert a shipment to a catch-all.
        return way == null || way.full || !way.stop.tray().node().readyToReceive() ? null : way;
    }

    private static Map<Wheel, Way> paths(Wheel origin, String address, boolean loose) {
        var exits = new HashMap<Wheel, Way>();
        var next = new PriorityQueue<>(BEST);
        for (Wheel w : origin.line) {
            for (var stop : w.stops) {
                int side = stop.sideAt(w);
                if (side >= 0 && !w.out(side)) continue;
                int priority = stop.rank(address, loose);
                if (priority >= 0) next.add(new Way(w, side, stop, priority, !stop.tray().node().readyToReceive(),
                    stop.distanceAt(w)));
            }
        }
        while (!next.isEmpty()) {
            var way = next.remove();
            Wheel current = way.from;
            if (exits.putIfAbsent(current, way) != null) continue;
            for (int i = 0; i < 4; i++) {
                Wheel from = current.peers[i];
                if (from == null || exits.containsKey(from)) continue;
                int back = from.node.paired(current.node.links[i]);
                if (back >= 0 && from.out(back)) next.add(new Way(from, back, way.stop, way.rank, way.full,
                    way.distance + current.node.length(i)));
            }
        }
        return exits;
    }

    record Launch(Wheel owner, int side, double along, double distance) {}

    /** A station on a span may launch onto either strand. Look ahead from both wheel ends
     * and take a direct route when the destination is another point on this same span. */
    @Nullable
    Launch launch(ChainStop start, String address, boolean loose) {
        var home = start.home();
        var a = to(home, address, loose);
        if (start.side() < 0) {
            return a != null && a.stop != start && home.node.room() ? new Launch(home, -1, 0, a.distance) : null;
        }
        var peer = home.peers[start.side()];
        var b = to(peer, address, loose);
        Launch outbound = toward(start, home, peer, b);
        Launch inbound = toward(start, peer, home, a);
        if (outbound == null) return inbound;
        if (inbound == null) return outbound;
        if (a.rank != b.rank) return a.rank < b.rank ? inbound : outbound;
        return outbound.distance <= inbound.distance ? outbound : inbound;
    }

    @Nullable
    private static Launch toward(ChainStop start, Wheel from, Wheel to, @Nullable Way next) {
        if (next == null || next.stop == start || !from.node.room()) return null;
        int side = start.sideAt(from);
        double along = start.distanceAt(from);
        double distance = start.distanceAt(to) + next.distance;
        if (next.exit == start.sideAt(to)) {
            if (next.stop.sideAt(from) != side) return null; // This route would double back.
            distance = next.stop.distanceAt(from) - along;
            if (distance < 0) return null;
        }
        for (var hook : from.node.hooks) {
            if (hook.exit == side && Math.abs(hook.distance - along) < ChainLine.SPACING) return null;
        }
        return new Launch(from, side, along, distance);
    }
}
