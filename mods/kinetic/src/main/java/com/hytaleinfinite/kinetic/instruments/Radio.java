package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.universe.world.World;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** One world-thread snapshot. No placed transmitter survives removal or a chunk unload. */
final class Radio {
    private static final int WIRELESS_RANGE = 256;
    private static final int DISPLAY_RANGE = 64;

    private record Button(UUID player, int channel) {}
    private record Pulse(long position, long until) {}
    private static final Map<World, Map<Button, Pulse>> PRESSES = Collections.synchronizedMap(new WeakHashMap<>());

    private record Transmission(long position, int level) {}
    record Message(long position, Reading reading, int line, String text, boolean letteringOnly) {}

    private final Map<Integer, List<Transmission>> power = new HashMap<>();
    private final Map<Integer, List<Message>> data = new HashMap<>();

    static void press(World world, long position, UUID player, int channel) {
        long until = world.getTick() + Math.max(1, (3L * world.getTps() + 1) / 2);
        PRESSES.computeIfAbsent(world, unused -> new HashMap<>())
            .put(new Button(player, channel), new Pulse(position, until));
    }

    static void expire(World world) {
        var held = PRESSES.get(world);
        if (held != null) {
            held.values().removeIf(pulse -> world.getTick() >= pulse.until);
            if (held.isEmpty()) {
                PRESSES.remove(world);
            }
        }
    }

    void remotes(World world) {
        var held = PRESSES.get(world);
        if (held != null) {
            held.forEach((button, pulse) -> send(pulse.position, button.channel, 15));
        }
    }

    void send(long from, int channel, int level) {
        if (level > 0) {
            power.computeIfAbsent(channel, unused -> new ArrayList<>()).add(new Transmission(from, level));
        }
    }

    int receive(long to, int channel) {
        int best = 0;
        var stations = power.get(channel);
        if (stations != null) {
            for (var station : stations) {
                if (station.level > best && distance(to, station.position) < WIRELESS_RANGE * WIRELESS_RANGE) {
                    best = station.level;
                    if (best == 15) {
                        break;
                    }
                }
            }
        }
        return best;
    }

    void publish(long from, Instrument link) {
        data.computeIfAbsent(link.channel, unused -> new ArrayList<>())
            .add(new Message(from, link.reading, link.line, link.text, link.mode == Instrument.Mode.TEXT));
    }

    /** A whole row listens at its rightmost digit. At equal distance the packed position wins. */
    @Nullable
    Message nearest(long to, int channel) {
        return nearest(to, channel, -1);
    }

    /** A board can receive one addressed line over its sign's general programme.
     * Numeric tubes and lamps ignore message-only links. */
    @Nullable
    Message nearest(long to, int channel, int line) {
        Message best = null;
        long limit = DISPLAY_RANGE * DISPLAY_RANGE;
        var links = data.get(channel);
        if (links != null) {
            for (var link : links) {
                if (line < 0 ? link.letteringOnly : link.line != line) {
                    continue;
                }
                long distance = distance(to, link.position);
                if (distance < limit || distance == limit && (best == null || link.position < best.position)) {
                    best = link;
                    limit = distance;
                }
            }
        }
        return best;
    }

    private static long distance(long a, long b) {
        long dx = x(a) - x(b), dy = y(a) - y(b), dz = z(a) - z(b);
        return dx * dx + dy * dy + dz * dz;
    }
}
