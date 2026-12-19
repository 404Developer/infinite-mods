package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.freight.AddressPattern;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

/**
 * A gate is an explicit pair of named train stops. The directory only holds immutable addresses.
 * No world looks at another world's rails, passengers or inventories.
 */
public final class RailGates {
    private RailGates() {}

    record Channel(UUID owner, String name) {
        Channel { name = AddressPattern.key(name); }
    }
    record End(UUID world, long pos, int gauge, Channel channel, int exit) {}
    record Match(@Nullable End destination, String key) {
        String status() { return KineticText.DEFAULT.ui(key); }
    }
    // World.equals compares directory names. A reopened world has its own store and its own index.
    private static final Map<ChunkStore, Map<Long, End>> GATES = new WeakHashMap<>();

    private static final java.util.Set<ChunkStore> PUBLISHED = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private static volatile long revision;

    static long revision() { return revision; }

    static boolean published(UUID id) {
        var world = Universe.get().getWorld(id);
        synchronized (GATES) { return world != null && PUBLISHED.contains(world.getChunkStore()); }
    }

    static Map<Channel, List<End>> directory() {
        var result = new HashMap<Channel, List<End>>();
        synchronized (GATES) {
            for (var entry : GATES.entrySet()) {
                var key = entry.getKey();
                var world = key == null ? null : key.getWorld();
                if (world == null || Universe.get().getWorld(world.getWorldConfig().getUuid()) != world) continue;
                for (var end : entry.getValue().values())
                    result.computeIfAbsent(end.channel(), ignored -> new ArrayList<>()).add(end);
            }
        }
        return result;
    }

    @Nullable static End end(World world, long pos, Rail rail) {
        if (rail.kind() != Rail.STOP || rail.gateOwner == null || rail.name().isBlank() || rail.wreck()) return null;
        var channel = new Channel(rail.gateOwner, rail.name());
        return new End(world.getWorldConfig().getUuid(), pos, rail.gauge(), channel, rail.gateExit);
    }

    /** Bind this world's saved addresses once, retaining stations already seen during startup. */
    static void publish(World world, Map<Long, End> saved) {
        synchronized (GATES) {
            saved.values().removeIf(end -> !end.world.equals(world.getWorldConfig().getUuid()));
            var early = GATES.put(world.getChunkStore(), saved);
            if (early != null) saved.putAll(early);
            PUBLISHED.add(world.getChunkStore());
            revision++;
        }
    }

    static void index(World world, long pos, Rail rail) {
        var end = end(world, pos, rail);
        if (end == null) {
            remove(world, pos);
            return;
        }
        synchronized (GATES) {
            if (!end.equals(GATES.computeIfAbsent(world.getChunkStore(), ignored -> new HashMap<>()).put(pos, end))) revision++;
        }
    }

    static void remove(World world, long pos) {
        synchronized (GATES) {
            var map = GATES.get(world.getChunkStore());
            if (map != null && map.remove(pos) != null) revision++;
        }
    }

    static Match match(End source) {
        End other = null;
        boolean found = false;
        synchronized (GATES) {
            for (var pair : GATES.entrySet()) {
                var key = pair.getKey();
                var world = key == null ? null : key.getWorld();
                if (world == null || Universe.get().getWorld(world.getWorldConfig().getUuid()) != world) continue;
                for (var candidate : pair.getValue().values()) {
                    if (!candidate.channel.equals(source.channel)) continue;
                    if (source.equals(candidate)) {
                        found = true;
                        continue;
                    }
                    if (other != null) return new Match(null, "gate.many");
                    other = candidate;
                }
            }
        }
        if (!found || other == null) return new Match(null, "gate.waiting");
        if (source.world.equals(other.world)) return new Match(null, "gate.same");
        if (source.gauge != other.gauge) return new Match(null, "gate.gauge");
        return new Match(other, source.exit != 0 ? "gate.terminal" : "gate.linked");
    }

    public static String status(World world, long pos) { return status(world, pos, KineticText.DEFAULT); }

    static String status(World world, long pos, KineticText labels) {
        if (!world.isInThread()) return labels.ui("gate.unavailable");
        if (GateTransit.busy(world, pos)) return labels.ui("gate.transit");
        var rail = Railways.at(world, pos);
        var end = rail == null ? null : end(world, pos, rail);
        if (end == null) return labels.ui("gate.off");
        var link = match(end);
        return labels.ui("gate.waiting".equals(link.key()) && GateTransit.asleep(world, end) ? "gate.asleep" : link.key());
    }

    /** Called after the station page checks the player's actual timetable, range and live station. */
    public static boolean configure(World world, long pos, UUID player, boolean enabled) {
        if (!world.isInThread() || player == null || GateTransit.busy(world, pos)) return false;
        var rail = Railways.at(world, pos);
        if (rail == null || rail.kind() != Rail.STOP || rail.wreck()
            || rail.occupied() && RailDispatch.editable(world, pos) == null
            || rail.gateOwner != null && !rail.gateOwner.equals(player)
            || enabled && (rail.name.isBlank() || rail.flex() != null && !rail.accepts(world, pos, rail.flex()))) return false;
        if (enabled && !rail.gate()) {
            // A stop at the end of the line is the portal plane. Pin the open side at link time so a
            // sleeping chunk or a later track change cannot flip the direction of a train in transit.
            var path = TrackPath.at(world, pos);
            var forward = path.front();
            if (forward == null || forward.dy != 0 || path.right() == null || path.right().dy != 0) return false;
            var back = path.entry(rail);
            if (RailGrade.pending(world, pos, forward) || RailGrade.pending(world, pos, back)) return false;
            rail.gateExit = Boolean.compare(TrackPath.connects(world, pos, forward), TrackPath.connects(world, pos, back));
        }
        rail.gateOwner = enabled ? player : null;
        if (!enabled) rail.gateExit = 0;
        if (!enabled) remove(world, pos);
        Railways.changed(world, pos, rail);
        return true;
    }
}
