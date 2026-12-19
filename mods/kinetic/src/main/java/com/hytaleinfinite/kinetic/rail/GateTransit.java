package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.kinetic.rail.RailGates.Channel;
import com.hytaleinfinite.kinetic.rail.RailGates.End;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonInt64;
import org.bson.BsonString;
import org.bson.json.JsonMode;
import org.bson.json.JsonWriterSettings;

/**
 * Hand a whole consist to a different world. No world waits for another world or shares
 * a live wagon. The destination previews once, then checks again before accepting delivery.
 * Only an accepted receipt releases the saved outbox. A missed reply retries the same ID.
 */
public final class GateTransit implements Resource<ChunkStore> {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    private static final JsonWriterSettings JSON = JsonWriterSettings.builder().outputMode(JsonMode.EXTENDED).build();
    private static final int MAX_PENDING = 32;
    private static final int MAX_SIZE = 4 * 1024 * 1024;
    private static final String WAIT = "Checking the other gate";
    private static final String BLOCKED = "Clear the receiving track";
    private static final String OFFLINE = "Waiting for the receiving world";
    private static ResourceType<ChunkStore, GateTransit> type;
    public static final BuilderCodec<GateTransit> CODEC = BuilderCodec.builder(GateTransit.class, GateTransit::new)
        .append(new KeyedCodec<>("Pending", Codec.STRING_ARRAY), GateTransit::read, GateTransit::write)
        .documentation("Departed trains pending acknowledgement from the receiving world.").add()
        .append(new KeyedCodec<>("Received", Codec.STRING_ARRAY),
            (q, ids) -> { for (String id : ids) q.received.add(UUID.fromString(id)); },
            q -> q.received.stream().map(UUID::toString).toArray(String[]::new))
        .documentation("Delivery receipts for trains already on this world's rails.").add()
        .append(new KeyedCodec<>("LastInbound", Codec.STRING_ARRAY), (q, rows) -> {
            for (String row : rows) {
                var data = BsonDocument.parse(row);
                var origin = new Origin(UUID.fromString(data.getString("Source").getValue()), data.getInt64("At").getValue());
                q.inbound.put(origin, UUID.fromString(data.getString("Id").getValue()));
            }
        }, q -> q.inbound.entrySet().stream().map(entry -> entry.getKey().write(entry.getValue())).toArray(String[]::new))
        .documentation("Most recent receipt per departure gate, including gates whose world is offline.").add()
        .append(new KeyedCodec<>("LinkedWorlds", Codec.STRING_ARRAY),
            (q, rows) -> q.worlds.read(rows), q -> q.worlds.save())
        .documentation("Saved gate partners used to reopen an unloaded world before checking the live route.").add()
        .append(new KeyedCodec<>("Gates", Codec.STRING_ARRAY), (q, rows) -> {
            for (String row : rows) {
                End gate = address(BsonDocument.parse(row));
                q.gates.put(gate.pos(), gate);
            }
        }, q -> q.gates.values().stream().map(end -> address(end).toJson(JSON)).toArray(String[]::new))
        .documentation("Named gate addresses. Every visit rechecks the station and its owner.").add().build();

    private final Map<Long, End> gates = new HashMap<>();
    private final GateWorlds worlds = new GateWorlds();
    private boolean published;

    private final Map<Long, Delivery> pending = new LinkedHashMap<>();
    private final Map<Origin, UUID> inbound = new HashMap<>();
    private final LinkedHashSet<UUID> received = new LinkedHashSet<>();
    private final GateViews views = new GateViews();
    private final Map<Wagon, GatePassengers.Arrival> boarding = new java.util.IdentityHashMap<>();
    private final Map<Long, Check> checks = new HashMap<>();
    private final Map<Destination, Probe> paths = new HashMap<>();

    private record Destination(End end, int length, String station, @Nullable RailMail.Query mail) {}
    private record Probe(CompletableFuture<Integer> distance, long expires) {}
    record Route(End end, int distance) {}

    /** Find a destination beyond a gate. Nothing mutable, including the timetable,
     * cargo and rail map, is read off its own world thread. Recheck at actual departure. */
    @Nullable static Route route(Train train, long pos, Rail rail, RailSchedule.Visit call) {
        if (!rail.gate()) return null;
        World world = train.world();
        var source = RailGates.end(world, pos, rail);
        if (source == null) return null;
        var link = RailGates.match(source);
        var end = link.destination();
        if (end == null) {
            var sleeping = wake(world, source, link);
            return sleeping == null ? null : new Route(sleeping, GateRoutes.LOADING);
        }
        var remote = Universe.get().getWorld(end.world());
        if (remote == null || remote == world) return null;
        var paths = of(world).paths;
        int length = train.cars().size();
        var mail = RailMail.query(train, call);
        if (mail != null && !mail.possible()) return null;
        var key = new Destination(end, length, call.station(), mail);
        var probe = paths.get(key);
        if (probe == null) {
            if (paths.size() >= 64) return null;
            var result = GateRoutes.distance(end, length, call, mail);
            probe = new Probe(result, world.getTick() + 2L * world.getTps());
            paths.put(key, probe);
        }
        int distance = probe.distance.getNow(GateRoutes.LOADING);
        return distance == -1 ? null : new Route(end, distance);
    }

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerResource(GateTransit.class, "KineticRailTransit", CODEC);
    }

    private static GateTransit of(World world) { return world.getChunkStore().getStore().getResource(type); }
    static GateViews views(World world) { return of(world).views; }
    @Nullable static End wake(World world, End here, RailGates.Match link) {
        return "gate.waiting".equals(link.key()) ? of(world).worlds.sleeping(here, true) : null;
    }

    static boolean asleep(World world, End here) { return of(world).worlds.sleeping(here, false) != null; }

    static boolean busy(World world, long pos) { return of(world).pending.containsKey(pos); }

    static BsonDocument address(End target) {
        return new BsonDocument("World", new BsonString(target.world().toString()))
            .append("At", new BsonInt64(target.pos()))
            .append("Gauge", new BsonInt32(target.gauge()))
            .append("Exit", new BsonInt32(target.exit()))
            .append("Operator", new BsonString(target.channel().owner().toString()))
            .append("Name", new BsonString(target.channel().name()));
    }

    static End address(BsonDocument data) {
        var channel = new Channel(UUID.fromString(data.getString("Operator").getValue()), data.getString("Name").getValue());
        return new End(UUID.fromString(data.getString("World").getValue()), data.getInt64("At").getValue(),
            data.getInt32("Gauge").getValue(), channel, data.getInt32("Exit", new BsonInt32(0)).getValue());
    }

    // Each source gate can have at most one outstanding delivery. Traffic from other gates
    // must never evict its receipt, however long that source takes to come back online.
    private record Origin(UUID world, long pos) {
        String write(UUID id) {
            return new BsonDocument("Source", new BsonString(world.toString())).append("At", new BsonInt64(pos))
                .append("Id", new BsonString(id.toString())).toJson(JSON);
        }
    }

    private record Trip(UUID id, long origin, End target, String cars, @Nullable UUID source) {
        @Nullable Origin sender() { return source == null ? null : new Origin(source, origin); }

        String write() {
            var data = address(target);
            if (source != null) data.append("Source", new BsonString(source.toString()));
            return data.append("Id", new BsonString(id.toString()))
                .append("Origin", new BsonInt64(origin))
                .append("Cars", new BsonString(cars)).toJson(JSON);
        }

        static Trip read(String row) {
            var data = BsonDocument.parse(row);
            var target = address(data);
            return new Trip(UUID.fromString(data.getString("Id").getValue()), data.getInt64("Origin").getValue(), target,
                data.getString("Cars").getValue(), data.containsKey("Source") ? UUID.fromString(data.getString("Source").getValue()) : null);
        }
    }

    private static final class Delivery {
        final Trip trip;
        CompletableFuture<GatePassengers.Receipt> receipt;
        GatePassengers.Departure guests;
        long next;
        Delivery(Trip trip) { this.trip = trip; }
    }

    private void read(String[] rows) {
        for (String row : rows) {
            var trip = Trip.read(row);
            pending.put(trip.origin, new Delivery(trip));
        }
    }

    private String[] write() { return pending.values().stream().map(d -> d.trip.write()).toArray(String[]::new); }

    @Override public GateTransit clone() {
        var copy = new GateTransit();
        pending.forEach((pos, d) -> copy.pending.put(pos, new Delivery(d.trip)));
        copy.received.addAll(received);
        copy.inbound.putAll(inbound);
        copy.gates.putAll(gates);
        copy.worlds.copyFrom(worlds);
        return copy;
    }

    private record Check(Trip trip, List<GatePassengers.Rider> guests, CompletableFuture<Boolean> ready,
                         long retry, long expires) {}

    private static String encode(Train train) {
        var cars = new BsonArray();
        for (var car : train.cars()) cars.add(Wagon.CODEC.encode(car.wagon(), new ExtraInfo()));
        return new BsonDocument("Train", cars).toJson(JSON);
    }

    @Nullable private static List<Wagon> decode(String data) {
        if (data.length() > MAX_SIZE) return null;
        var values = BsonDocument.parse(data).getArray("Train");
        if (values.isEmpty() || values.size() > Train.MAX_LENGTH) return null;
        var cars = new ArrayList<Wagon>();
        for (var value : values) {
            var w = Wagon.CODEC.decode(value, new ExtraInfo());
            if (w == null || w.index != cars.size() || w.length != values.size() || w.derailed
                || w.phase != 0 || w.spacer && (w.index == 0 || w.index == w.length - 1)) return null;
            cars.add(w);
        }
        return cars;
    }

    static boolean crossing(Train train) {
        return train.head().rail().gate() && !train.head().wagon().fromGate;
    }

    static boolean arriving(Train train) {
        var head = train.head().wagon();
        if (!head.fromGate) return false;
        var queue = of(train.world());
        return queue.boarding.containsKey(head) || queue.views.crossing(head);
    }

    @Nullable static String waiting(Train train) {
        var head = train.head().wagon();
        if (!head.fromGate) return null;
        var queue = of(train.world());
        var wait = queue.boarding.get(head);
        if (wait != null) {
            if (wait.waiting(train)) return "Boarding at gate";
            queue.boarding.remove(head);
        }
        return queue.views.crossing(head) ? "Crossing gate" : null;
    }

    static String depart(Train train) {
        var head = train.head();
        var world = train.world();
        var source = RailGates.end(world, head.pos(), head.rail());
        if (source == null || !crossing(train)) return "Gate disabled";
        var guests = GatePassengers.riders(train);
        if (guests == null) return "Clear the seats before crossing";
        for (var car : train.cars()) {
            var w = car.wagon();
            if (w.phase != 0 || w.body != null && w.body.standing != 0) return "Clear the train before crossing";
        }
        var queue = of(world);
        if (queue.pending.containsKey(source.pos()) || queue.pending.size() >= MAX_PENDING) return "Gate in use";
        var link = RailGates.match(source);
        var target = link.destination();
        if (target == null) return wake(world, source, link) != null ? OFFLINE : link.status();
        var remote = Universe.get().getWorld(target.world());
        if (remote == null || remote == world) return OFFLINE;
        var order = head.wagon().schedule;
        if (order != null && order.gateway != null && !order.gateway.equals(target))
            return "Portal changed · Check the route";
        return queue.send(train, target, remote, guests);
    }

    private String send(Train train, End target, World remote, List<GatePassengers.Rider> guests) {
        var world = train.world();
        long from = train.head().pos();
        long now = world.getTick();
        var check = checks.get(from);
        if (check != null && check.trip.target.equals(target) && check.guests.equals(guests)) {
            if (!check.ready.isDone()) return WAIT;
            if (check.ready.getNow(false)) {
                checks.remove(from);
                // The source never locked the cargo while waiting for the reply.
                if (!check.trip.cars.equals(encode(train))) return "Train changed · Checking again";
                for (var car : train.cars()) if (Railways.at(world, car.pos()) != car.rail()
                        || car.rail().car != car.wagon()) return "Train changed";
                // Keep the dispatch in the saved outbox while the departure view clears.
                var delivery = new Delivery(check.trip);
                delivery.next = now + Math.max(3, world.getTps() / 4);
                if (!guests.isEmpty()) delivery.guests = new GatePassengers.Departure(train, guests);
                views.leave(train, check.trip.id);
                pending.put(from, delivery);
                for (var car : train.cars()) car.rail().car = null;
                train.save();
                Railways.sound(world, from, "Depart");
                return "";
            }
            if (now < check.retry) return BLOCKED;
        }
        var cars = encode(train);
        if (cars.length() > MAX_SIZE) return "Train data exceeds gate capacity";
        var trip = new Trip(UUID.randomUUID(), from, target, cars, world.getWorldConfig().getUuid());
        var order = train.head().wagon().schedule;
        var onward = order != null && order.gateway != null ? order.next() : null;
        int length = train.cars().size();
        var path = onward == null ? CompletableFuture.completedFuture(0)
            : GateRoutes.distance(target, length, onward, RailMail.query(train, onward));
        var ready = path.thenCompose(distance -> distance < 0 ? CompletableFuture.completedFuture(false)
            : ask(remote, () -> {
                var projection = preview(remote, trip);
                return projection != null && GatePassengers.prepare(projection, guests) != null;
            }, false));
        checks.put(from, new Check(trip, guests, ready,
            now + Math.max(5, world.getTps() / 2), now + 10L * world.getTps()));
        return WAIT;
    }

    static <T> CompletableFuture<T> ask(World target, Supplier<T> call, T unavailable) {
        try {
            return CompletableFuture.supplyAsync(call, target).orTimeout(10, TimeUnit.SECONDS)
                .exceptionally(error -> {
                    LOG.atWarning().withCause(error).log("Gate unavailable, will retry");
                    return unavailable;
                });
        } catch (RuntimeException stopped) {
            return CompletableFuture.completedFuture(unavailable);
        }
    }

    @Nullable private static Train preview(World world, Trip trip) {
        var end = trip.target;
        RailTickets.approach(world, end.pos());
        var rail = Railways.at(world, end.pos());
        if (rail == null || !end.equals(RailGates.end(world, end.pos(), rail)) || Railways.high(world, end.pos())) return null;
        var cars = decode(trip.cars);
        return cars == null ? null : RailTransfer.receive(world, end, cars);
    }

    @Nullable private static GatePassengers.Receipt receive(World world, Trip trip, List<GatePassengers.Rider> guests) {
        var queue = of(world);
        var sender = trip.sender();
        if (queue.received.contains(trip.id) || sender != null && trip.id.equals(queue.inbound.get(sender)))
            return GatePassengers.Receipt.EMPTY;
        var train = preview(world, trip);
        if (train == null) return null;
        var seating = GatePassengers.prepare(train, guests);
        if (seating == null) return null;
        for (var car : train.cars()) {
            var w = car.wagon();
            w.fromGate = true;
            w.dwell = Wagon.SERVED;
            w.lastTick = world.getTick();
            car.rail().car = w;
        }
        if (!seating.seats().isEmpty()) queue.boarding.put(train.head().wagon(), new GatePassengers.Arrival(world, seating));
        if (sender != null) queue.inbound.put(sender, trip.id);
        queue.views.arrive(train);
        queue.received.add(trip.id);
        while (queue.received.size() > 4096) queue.received.removeFirst();
        train.save();
        Railways.sound(world, trip.target.pos(), "Arrive");
        return seating;
    }

    static void tick(World world) {
        var queue = of(world);
        if (!queue.published) {
            RailGates.publish(world, queue.gates);
            queue.published = true;
        }
        queue.worlds.refresh(queue.gates);
        long tick = world.getTick();
        if (!queue.paths.isEmpty()) queue.paths.values().removeIf(p -> tick >= p.expires && p.distance.isDone());
        if (!queue.checks.isEmpty()) queue.checks.values().removeIf(check -> tick >= check.expires);
        if (!queue.boarding.isEmpty()) queue.boarding.values().removeIf(wait -> tick >= wait.deadline);
        if (queue.pending.isEmpty()) return;
        var deliveries = queue.pending.values().iterator();
        while (deliveries.hasNext()) {
            var delivery = deliveries.next();
            if (delivery.guests != null) delivery.guests.expire(world);
            if (delivery.receipt != null) {
                if (!delivery.receipt.isDone()) continue;
                var receipt = delivery.receipt.getNow(null);
                if (receipt != null) {
                    deliveries.remove();
                    queue.views.delivered(world, delivery.trip.id);
                    if (delivery.guests != null) delivery.guests.leave(world, delivery.trip.target.world(), receipt);
                    continue;
                }
                delivery.receipt = null;
            }
            if (tick < delivery.next) continue;
            delivery.next = tick + Math.max(1, world.getTps());
            var trip = delivery.trip;
            var remote = Universe.get().getWorld(trip.target.world());
            if (remote == null) {
                var here = queue.gates.get(trip.origin);
                if (here != null && trip.target.equals(queue.worlds.sleeping(here, false)))
                    queue.worlds.sleeping(here, true);
            } else if (remote != world) {
                List<GatePassengers.Rider> guests = delivery.guests == null ? List.of() : delivery.guests.waiting();
                delivery.receipt = ask(remote, () -> receive(remote, trip, guests), null);
            }
        }
    }
}
