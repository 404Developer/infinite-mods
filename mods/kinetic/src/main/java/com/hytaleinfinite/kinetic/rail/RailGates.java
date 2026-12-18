package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.universe.world.World;
import java.util.HashMap;
import java.util.Locale;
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

    record Channel(UUID owner, String name) {}
    record End(UUID world, long pos, int gauge, Channel channel) {}
    record Match(@Nullable End destination, String status) {}
    private static final Map<World, Map<Long, End>> GATES = new WeakHashMap<>();

    @Nullable static End end(World world, long pos, Rail rail) {
        if (rail.kind() != Rail.STOP || rail.gateOwner == null || rail.name().isBlank() || rail.wreck()) return null;
        var channel = new Channel(rail.gateOwner, rail.name().toLowerCase(Locale.ROOT));
        return new End(world.getWorldConfig().getUuid(), pos, rail.gauge(), channel);
    }

    static void index(World world, long pos, Rail rail) {
        var end = end(world, pos, rail);
        if (end == null) {
            remove(world, pos);
            return;
        }
        synchronized (GATES) {
            GATES.computeIfAbsent(world, ignored -> new HashMap<>()).put(pos, end);
        }
    }

    static void remove(World world, long pos) {
        synchronized (GATES) {
            var map = GATES.get(world);
            if (map != null && map.remove(pos) != null && map.isEmpty()) GATES.remove(world);
        }
    }

    static Match match(End source) {
        End other = null;
        boolean found = false;
        synchronized (GATES) {
            for (var map : GATES.values()) for (var candidate : map.values()) {
                if (!candidate.channel.equals(source.channel)) continue;
                if (source.equals(candidate)) {
                    found = true;
                    continue;
                }
                if (other != null) return new Match(null, "More than two gates share this name");
                other = candidate;
            }
        }
        if (!found || other == null) return new Match(null, "Waiting for a matching gate in another world");
        if (source.world.equals(other.world)) return new Match(null, "Both gates are in the same world");
        if (source.gauge != other.gauge) return new Match(null, "Gate track widths differ");
        return new Match(other, "Gate linked to another world");
    }

    public static String status(World world, long pos) {
        if (!world.isInThread()) return "Gate unavailable";
        if (GateTransit.busy(world, pos)) return "Train in transit";
        var rail = Railways.at(world, pos);
        var end = rail == null ? null : end(world, pos, rail);
        return end == null ? "Gate off" : match(end).status;
    }

    /** Called after the station page checks the player's actual timetable, range and live station. */
    public static boolean configure(World world, long pos, UUID player, boolean enabled) {
        if (!world.isInThread() || player == null || GateTransit.busy(world, pos)) return false;
        var rail = Railways.at(world, pos);
        if (rail == null || rail.kind() != Rail.STOP || rail.wreck()
            || rail.occupied() && RailDispatch.editable(world, pos) == null
            || rail.gateOwner != null && !rail.gateOwner.equals(player)
            || enabled && (rail.name.isBlank() || rail.flex() != null)) return false;
        rail.gateOwner = enabled ? player : null;
        if (!enabled) remove(world, pos);
        Railways.changed(world, pos, rail);
        return true;
    }
}
