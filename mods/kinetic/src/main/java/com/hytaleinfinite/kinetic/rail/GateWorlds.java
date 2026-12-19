package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.WorldConfig;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.rail.RailGates.End;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.annotation.Nullable;
import org.bson.BsonDocument;
import org.bson.BsonInt64;
import org.bson.BsonString;
import org.bson.json.JsonMode;
import org.bson.json.JsonWriterSettings;

/** A previous pairing can wake its saved world. Only the live rail index can authorize travel. */
final class GateWorlds {
    private static final JsonWriterSettings JSON = JsonWriterSettings.builder().outputMode(JsonMode.EXTENDED).build();
    private record Peer(End end, String name) {}
    private final Map<Long, Peer> peers = new HashMap<>();
    private long revision = -1;

    void copyFrom(GateWorlds before) { peers.putAll(before.peers); }

    String[] save() {
        return peers.entrySet().stream().map(row -> new BsonDocument("At", new BsonInt64(row.getKey()))
            .append("World", new BsonString(row.getValue().name))
            .append("Other", GateTransit.address(row.getValue().end)).toJson(JSON)).toArray(String[]::new);
    }

    void read(String[] rows) {
        for (String row : rows) {
            var data = BsonDocument.parse(row);
            var peer = new Peer(GateTransit.address(data.getDocument("Other")), data.getString("World").getValue());
            peers.put(data.getInt64("At").getValue(), peer);
        }
    }

    void refresh(Map<Long, End> local) {
        long version = RailGates.revision();
        if (version == revision) return;
        revision = version;
        peers.keySet().retainAll(local.keySet());
        if (local.isEmpty()) return;
        var directory = RailGates.directory();
        for (var here : local.values()) {
            var pair = directory.get(here.channel());
            if (pair == null) continue;
            if (pair.size() == 1) {
                var before = peers.get(here.pos());
                if (before != null && (!matches(here, before.end) || RailGates.published(before.end.world())))
                    peers.remove(here.pos());
                continue;
            }
            var there = pair.getFirst().equals(here) ? pair.getLast() : pair.getFirst();
            var remote = Universe.get().getWorld(there.world());
            if (pair.size() == 2 && matches(here, there) && remote != null && persistent(remote.getWorldConfig()))
                peers.put(here.pos(), new Peer(there, remote.getName()));
            else peers.remove(here.pos());
        }
    }

    private static boolean matches(End here, End there) {
        return !here.world().equals(there.world()) && here.channel().equals(there.channel()) && here.gauge() == there.gauge();
    }

    private static boolean persistent(WorldConfig config) {
        return !config.isDeleteOnRemove() && !config.isDeleteOnUniverseStart();
    }

    @Nullable End sleeping(End here, boolean wake) {
        var peer = peers.get(here.pos());
        if (peer == null || !matches(here, peer.end) || !KineticSettings.current().wakeGateWorlds()
                || RailGates.published(peer.end.world())) return null;
        if (wake && Universe.get().getWorld(peer.end.world()) == null && !request(peer)) return null;
        return peer.end;
    }

    // One attempt per destination even when many route planners discover a sleeping network together.
    private static final Map<UUID, CompletableFuture<Boolean>> loading = new HashMap<>();
    private static final Map<UUID, Long> retry = new HashMap<>();

    private static synchronized boolean request(Peer peer) {
        UUID id = peer.end.world();
        if (loading.containsKey(id)) return true;
        long now = System.nanoTime();
        retry.values().removeIf(at -> now - at >= 0);
        if (retry.containsKey(id) || loading.size() >= 4 || HytaleServer.get().isShuttingDown()) return false;
        var future = CompletableFuture.completedFuture(peer).thenComposeAsync(GateWorlds::open);
        loading.put(id, future);
        future.whenComplete((ok, error) -> {
            synchronized (GateWorlds.class) {
                loading.remove(id);
                if (!Boolean.TRUE.equals(ok)) retry.put(id, System.nanoTime() + TimeUnit.SECONDS.toNanos(30));
            }
        });
        return true;
    }

    private static CompletableFuture<Boolean> open(Peer peer) {
        // The directory name came from a live World. A station name never becomes a path.
        var universe = Universe.get();
        String name = peer.name;
        UUID id = peer.end.world();
        var path = universe.validateWorldPath(name);
        if (!universe.getWorldsPath().equals(path.getParent()) || !universe.isWorldLoadable(name))
            return CompletableFuture.completedFuture(false);
        return universe.getWorldConfigProvider().load(path, name).thenCompose(config -> {
            if (!id.equals(config.getUuid()) || !persistent(config) || HytaleServer.get().isShuttingDown()
                    || !KineticSettings.current().wakeGateWorlds()) return CompletableFuture.completedFuture(false);
            if (universe.getWorld(name) != null) return CompletableFuture.completedFuture(universe.getWorld(id) != null);
            return universe.loadWorld(name).thenApply(world -> id.equals(world.getWorldConfig().getUuid()));
        });
    }
}
