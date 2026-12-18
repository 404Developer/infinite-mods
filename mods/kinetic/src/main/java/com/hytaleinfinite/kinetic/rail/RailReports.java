package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.NamePattern;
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

    private record Arrival(int seconds, String name, String destination, int platform) {
        String line() {
            String eta = seconds < 10 ? "NOW" : Math.ceilDiv(seconds, 60) + " MIN";
            return eta + " " + name + " > " + destination + " P" + platform;
        }

        boolean matches(String filter, String target) {
            return (filter.isBlank() || NamePattern.matches(filter, name))
                && (target.isBlank() || NamePattern.matches(target, destination));
        }
    }

    private record Arrivals(long until, Map<Long, List<Arrival>> rows) {}
    private static final Map<World, Arrivals> boards = Collections.synchronizedMap(new WeakHashMap<>());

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

    /** One pass over the active cars for all station displays, at most twice a second per world. */
    private static Arrivals index(World world) {
        Map<Long, List<Arrival>> arrivals = new HashMap<>();
        for (long at : Railways.cars(world)) {
            Rail rail = Railways.at(world, at);
            if (rail == null || rail.index() != 0 || rail.spacer()) continue;
            Wagon head = rail.car;
            RailSchedule order = head.schedule;
            if (order == null || order.next() == null) continue;
            long pos = at;
            int seconds = 0;
            if (rail.kind() != Rail.STOP || !order.next().matches(rail.name)
                    || order.next().postal() && head.dwell < 0) {
                if (head.parked || order.plan == null) continue;
                pos = order.plan.destination();
                long next = RailGrade.step(world, at, head.out);
                int distance = order.plan.remaining(next, head.out.opposite());
                if (distance < 1) continue;
                seconds = (int) Math.ceil(distance / Math.max(1.0, rail.speed()));
            }
            Rail stop = Railways.at(world, pos);
            if (stop == null || stop.kind() != Rail.STOP || stop.gauge() != rail.gauge()
                || !order.next().matches(stop.name)) continue;
            int following = order.index() + 1;
            if (following >= order.visits().size() && order.repeat()) following = 0;
            String destination = following < order.visits().size() ? order.visits().get(following).station() : stop.name;
            arrivals.computeIfAbsent(pos, key -> new ArrayList<>())
                .add(new Arrival(seconds, name(head), destination, stop.line()));
        }
        var byEta = Comparator.comparingInt(Arrival::seconds).thenComparing(Arrival::name);
        for (var rows : arrivals.values()) rows.sort(byEta);
        return new Arrivals(world.getTick() + Math.max(1, world.getTps() / 2), arrivals);
    }

    @Nullable
    public static Board arrivals(World world, long pos, String filter, String target) {
        pos = RailPost.target(world, pos);
        Rail stop = Railways.at(world, pos);
        if (stop == null || stop.kind() != Rail.STOP) return null;
        if (stop.name.isEmpty()) return new Board(0, "NAME STATION");
        var cache = boards.get(world);
        if (cache == null || cache.until <= world.getTick()) {
            cache = index(world);
            boards.put(world, cache);
        }
        var rows = cache.rows.getOrDefault(pos, List.of()).stream().filter(a -> a.matches(filter, target)).toList();
        return new Board(rows.size(), rows.isEmpty() ? "NO ARRIVALS"
            : rows.stream().limit(64).map(Arrival::line).collect(Collectors.joining("|")));
    }
}
