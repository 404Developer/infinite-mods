package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.rail.RailGates.End;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;

/**
 * Search from one receiving gate to a named station. Each world inspects its own track and
 * returns just distances and immutable gate addresses. Run one leg at a time, never waiting
 * on another world. A second pair of gates can lead back to an isolated line in the first world.
 */
final class GateRoutes {
    static final int LOADING = -2;
    private static final int LIMIT = 64;
    private record Step(End end, int cost) {}
    private record Reach(int station, Map<End, Integer> exits) {}
    private static final Reach NONE = new Reach(-1, Map.of());
    private static final Reach COLD = new Reach(LOADING, Map.of());

    private final int length;
    private final RailSchedule.Visit call;
    private final RailMail.Query mail;
    private boolean loading;
    private final Map<End, Integer> distances = new HashMap<>();
    private final PriorityQueue<Step> pending = new PriorityQueue<>(Comparator.comparingInt(Step::cost));
    private int best = Integer.MAX_VALUE;

    private GateRoutes(int length, RailSchedule.Visit call, @Nullable RailMail.Query mail) {
        this.length = length;
        this.call = call;
        this.mail = mail;
    }

    static CompletableFuture<Integer> distance(End end, int length, RailSchedule.Visit call, @Nullable RailMail.Query mail) {
        if (call.postal() && (mail == null || !mail.possible())) return CompletableFuture.completedFuture(-1);
        var search = new GateRoutes(length, call, mail);
        search.add(end, 0);
        return search.next().exceptionally(failed -> -1);
    }

    private void add(End end, int cost) {
        // Limit distinct entrances, including cycles, independent of the number of loaded worlds.
        if (cost >= best || cost >= distances.getOrDefault(end, Integer.MAX_VALUE)
                || distances.size() >= LIMIT && !distances.containsKey(end)) return;
        distances.put(end, cost);
        pending.add(new Step(end, cost));
    }

    private CompletableFuture<Integer> next() {
        while (!pending.isEmpty()) {
            Step step = pending.remove();
            if (step.cost >= best) break;
            if (step.cost != distances.get(step.end)) continue;
            World remote = Universe.get().getWorld(step.end.world());
            if (remote == null) continue;
            return GateTransit.ask(remote, () -> inspect(remote, step.end), NONE).thenCompose(reach -> {
                int base = step.cost + length;
                if (reach.station == LOADING) loading = true;
                if (reach.station >= 0) best = Math.min(best, base + reach.station);
                for (var link : reach.exits.entrySet())
                    add(link.getKey(), base + 2 * TrackPath.PLAN_LIMIT + link.getValue());
                return next();
            });
        }
        return CompletableFuture.completedFuture(best != Integer.MAX_VALUE ? best : loading ? LOADING : -1);
    }

    private Reach inspect(World world, End end) {
        RailTickets.approach(world, end.pos());
        var landing = RailLanding.gate(world, end, length);
        if (landing.loading()) return COLD;
        if (landing.slots().isEmpty()) return NONE;
        var head = landing.slots().getFirst();
        Map<End, Integer> exits = new HashMap<>();
        var front = TrackPath.onward(world, head.pos(), head.out(), call, exits, mail);
        int cost = front.plan() == null ? -1 : front.plan().cost();
        boolean waiting = front.loading();
        // Dispatch can reverse a coupled train at the receiving gate. A terminal has only the
        // one pinned exit. Do not offer a reversal across the wrong face of a one-way signal.
        if (end.exit() == 0 && landing.slots().stream().noneMatch(slot -> slot.rail().oneWay())) {
            var rear = landing.slots().getLast();
            if (rear != head && rear.rail().kind() == Rail.STOP && call.matches(rear.rail().name())) {
                if (RailPost.pending(world, rear.pos(), rear.rail())) waiting = true;
                else if (mail == null || mail.matches(world, rear.pos())) cost = 0;
            }
            if (cost != 0) {
                var back = TrackPath.onward(world, rear.pos(), rear.in(), call, exits, mail);
                waiting |= back.loading();
                if (back.plan() != null && (cost < 0 || back.plan().cost() < cost)) cost = back.plan().cost();
            }
        }
        return new Reach(cost == -1 && waiting ? LOADING : cost, Map.copyOf(exits));
    }
}
