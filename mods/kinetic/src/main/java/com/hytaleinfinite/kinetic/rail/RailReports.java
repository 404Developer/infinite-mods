package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.kinetic.NamePattern;
import com.hytaleinfinite.kinetic.freight.AddressPattern;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.stream.Collectors;
import javax.annotation.Nullable;

/** Read existing train orders and selected routes. Looking at a display never searches for a path. */
public final class RailReports {
    private RailReports() {}

    public record Board(int number, String lines) {}

    private record Arrival(Forecast call, String destination, String station, int platform) {
        String line(boolean group) {
            int seconds = call.seconds;
            String eta = seconds < 0 ? "?" : seconds < 10 ? "NOW"
                : seconds <= 45 ? Math.ceilDiv(seconds, 15) * 15 + " SEC" : Math.ceilDiv(seconds, 60) + " MIN";
            return eta + " " + call.name + " > " + destination + (group ? " / " + station : "")
                + " P" + (platform == 0 ? "?" : platform);
        }

        // Display panels store their filters in upper case. The train itself still selects
        // its stops with the saved route's full pattern and the server's case rule.
        boolean matches(String filter, String target) {
            return (filter.isBlank() || NamePattern.matches(filter, call.name))
                && (target.isBlank() || NamePattern.matches(target, destination));
        }
    }

    private record Forecast(int gauge, RailSchedule.Visit visit, int seconds, String name, String following) {
        Arrival at(Rail stop) {
            return new Arrival(this, following.isEmpty() ? stop.name : following, stop.name, stop.line());
        }
    }

    /** Index explicit routes separately. A selected platform must win over every other namesake. */
    private static final class Arrivals {
        private final long until;
        private final Map<Long, List<Forecast>> routed = new HashMap<>();
        private final Map<String, List<Forecast>> named = new java.util.TreeMap<>(AddressPattern.order());
        private final List<Forecast> wildcard = new ArrayList<>();
        private final Map<Long, List<Arrival>> rows = new HashMap<>();

        private final Map<String, List<Arrival>> groups = new HashMap<>();

        Arrivals(long until) { this.until = until; }

        void add(@Nullable Long station, Forecast call) {
            if (station != null) routed.computeIfAbsent(station, key -> new ArrayList<>()).add(call);
            else if (!AddressPattern.literal(call.visit.station())) wildcard.add(call);
            else named.computeIfAbsent(call.visit.station(), key -> new ArrayList<>()).add(call);
        }

        /** A forecast that can still choose among namesakes counts once on a combined display. */
        List<Arrival> group(World world, int gauge, String stations) {
            return groups.computeIfAbsent(gauge + "/" + stations, key -> {
                var matches = new java.util.IdentityHashMap<Forecast, Arrival>();
                for (long pos : Railways.stations(world)) {
                    Rail stop = Railways.at(world, pos);
                    if (stop == null || stop.kind() != Rail.STOP || stop.gauge() != gauge
                            || !NamePattern.matches(stations, stop.name)) continue;
                    for (var row : at(pos, stop)) {
                        matches.merge(row.call, row, (one, two) -> {
                            String pending = one.call.visit.station();
                            return new Arrival(one.call, one.call.following.isEmpty() ? pending : one.destination, pending, 0);
                        });
                    }
                }
                var sorted = new ArrayList<>(matches.values());
                sorted.sort(BY_TIME);
                return sorted;
            });
        }

        List<Arrival> at(long pos, Rail stop) {
            return rows.computeIfAbsent(pos, key -> {
                List<Arrival> result = new ArrayList<>();
                for (var group : List.of(routed.getOrDefault(pos, List.<Forecast>of()),
                        named.getOrDefault(stop.name, List.<Forecast>of()), wildcard)) {
                    for (var call : group) if (call.gauge == stop.gauge() && call.visit.matches(stop.name)) result.add(call.at(stop));
                }
                result.sort(BY_TIME);
                return result;
            });
        }
    }

    private static final Comparator<Arrival> BY_TIME = Comparator.comparingInt((Arrival a) ->
        a.call.seconds < 0 ? Integer.MAX_VALUE : a.call.seconds).thenComparing(a -> a.call.name)
        .thenComparing(Arrival::station).thenComparingInt(Arrival::platform).thenComparing(Arrival::destination);
    private static final Map<ChunkStore, Arrivals> boards = Collections.synchronizedMap(new WeakHashMap<>());

    static String name(Wagon head) {
        if (!head.trainName.isEmpty()) return head.trainName;
        if (head.schedule != null && !head.schedule.title().isEmpty()) return head.schedule.title();
        return "Line " + head.line;
    }

    static void enter(World world, long pos, Rail detector, Wagon head) {
        if (!detector.detects(world, pos)) return;
        detector.passingName = name(head);
        detector.passingUntil = world.getTick() + 20L * world.getTps();
    }

    @Nullable
    public static Board passing(World world, long pos) {
        pos = RailPost.target(world, pos);
        Rail detector = Railways.at(world, pos);
        if (detector == null || detector.kind() != Rail.DETECTOR) return null;
        boolean active = detector.detects(world, pos);
        if (active) {
            Train train = Train.find(world, pos, detector);
            if (train != null) {
                detector.passingName = name(train.head().wagon());
                detector.passingUntil = world.getTick() + 20L * world.getTps();
            }
        }
        if (world.getTick() >= detector.passingUntil) return new Board(0, "");
        return new Board(active ? 1 : 0, detector.passingName);
    }

    @Nullable
    public static Board status(World world, long pos) {
        pos = RailPost.target(world, pos);
        Rail rail = Railways.at(world, pos);
        if (rail == null) return null;
        Train train = rail.occupied() ? Train.find(world, pos, rail) : null;
        if (train == null) return new Board(0, "CLEAR");
        Wagon head = train.head().wagon();
        RailSchedule order = head.schedule;
        String state = head.status;
        if (state.isBlank()) {
            if (head.parked) state = "Parked";
            else if (order != null && order.remaining() > 0) {
                state = "Departs in " + Math.ceilDiv(order.remaining(), Math.max(1, world.getTps())) + "s";
            } else state = "Running";
        }
        String trip = "Line " + head.line;
        if (order != null && order.next() != null) {
            trip = (order.index() + 1) + "/" + order.visits().size() + " > " + order.next().station();
        }
        return new Board(1, name(head) + "|" + trip + "|" + state);
    }

    /** Build one circuit for all displays. Never start a route search just to answer a board. */
    private static Arrivals index(World world) {
        int rate = Math.max(1, world.getTps());
        var arrivals = new Arrivals(world.getTick() + Math.max(1, rate / 2));
        for (long at : Railways.cars(world)) {
            Rail rail = Railways.at(world, at);
            if (rail == null || rail.index() != 0 || rail.spacer()) continue;
            Wagon head = rail.car;
            RailSchedule order = head.schedule;
            if (order == null || order.next() == null) continue;
            var visit = order.next();
            boolean here = rail.kind() == Rail.STOP && head.dwell != Wagon.SERVED && visit.matches(rail.name)
                && (!visit.postal() || head.dwell >= 0);
            if (head.parked && !here) continue;
            Long selected = null;
            int seconds = order.estimate(world.getTick(), rate);
            if (here) {
                selected = at;
                seconds = 0;
            } else if (order.plan != null) {
                selected = order.plan.destination();
                if (seconds < 0) {
                    long next = RailGrade.step(world, at, head.out);
                    int distance = order.plan.remaining(next, head.out.opposite());
                    if (distance > 0) seconds = (int) Math.ceil(distance / Math.max(1.0, rail.speed()));
                }
            }
            int count = order.visits().size();
            int calls = order.repeat() ? count : count - order.index();
            String name = name(head);
            for (int offset = 0; offset < calls; offset++) {
                int row = (order.index() + offset) % count;
                var call = order.visits().get(row);
                String following = row + 1 < count || order.repeat() ? order.visits().get((row + 1) % count).station() : "";
                if (offset > 0) {
                    int leg = order.journeySeconds(row);
                    seconds = leg == 0 || seconds < 0 ? -1 : seconds + leg;
                }
                arrivals.add(offset == 0 ? selected : null, new Forecast(rail.gauge(), call, seconds, name, following));
                int dwell = offset == 0 && here && order.remaining() >= 0 ? order.remaining() : call.waitTicks(rate);
                if (seconds >= 0) seconds += Math.ceilDiv(dwell, rate);
            }
        }
        return arrivals;
    }

    @Nullable
    public static Board arrivals(World world, long pos, String filter, String target) {
        pos = RailPost.target(world, pos);
        Rail stop = Railways.at(world, pos);
        if (stop == null || stop.kind() != Rail.STOP) return null;
        if (stop.name.isEmpty()) return new Board(0, "NAME STATION");
        var cache = boards.get(world.getChunkStore());
        if (cache == null || cache.until <= world.getTick()) {
            cache = index(world);
            boards.put(world.getChunkStore(), cache);
        }
        int split = filter.indexOf('/');
        String trains = split < 0 ? filter : filter.substring(0, split).strip();
        String stations = split < 0 ? "" : filter.substring(split + 1).strip();
        var calls = stations.isEmpty() ? cache.at(pos, stop) : cache.group(world, stop.gauge(), stations);
        var rows = calls.stream().filter(a -> a.matches(trains, target)).toList();
        return new Board(rows.size(), rows.isEmpty() ? "NO ARRIVALS"
            : rows.stream().limit(64).map(a -> a.line(!stations.isEmpty())).collect(Collectors.joining("|")));
    }
}
