package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** One world-thread snapshot. No placed transmitter survives removal or a chunk unload. */
final class Radio {
    private static long wirelessRangeSquared() {
        long range = KineticSettings.current().wirelessRange();
        return range * range;
    }
    private static long displayRangeSquared() {
        long range = KineticSettings.current().displayRange();
        return range * range;
    }

    private static final int BURST = 8;
    private static final int SIGNAL_STEPS = 20;
    private static ResourceType<EntityStore, Spectrum> type;

    public static final class Spectrum implements Resource<EntityStore> {
        final Handsets clicks = new Handsets();
        final TubeLetters letters = new TubeLetters();
        final com.hytaleinfinite.api.item.ItemDisplays placards = new com.hytaleinfinite.api.item.ItemDisplays();
        final BoardLetters boards = new BoardLetters();
        final SignLetters signs = new SignLetters();
        final GaugePanels gauges = new GaugePanels();
        final VeilBell veil = new VeilBell();
        final DisplayPairing pairing = new DisplayPairing();
        final RemoteStand stands = new RemoteStand();
        final RemoteKeys keys = new RemoteKeys();
        Radio latest;
        @Override public Spectrum clone() { return new Spectrum(); }
    }

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerResource(Spectrum.class, Spectrum::new);
        RemoteKeys.setup(plugin);
    }

    static Spectrum spectrum(World world) { return world.getEntityStore().getStore().getResource(type); }

    private record Button(UUID player, Frequency channel) {}
    private static final class Pulse {
        long position;
        long until;
        long next;
        int taps;
    }

    /** One entry per operator and frequency. Capture new clicks separately from the held level. */
    static final class Handsets {
        private final Map<Button, Pulse> held = new HashMap<>();

        boolean press(long tick, int tps, long position, UUID player, Frequency channel) {
            if (channel == null) {
                return false;
            }
            var pulse = held.computeIfAbsent(new Button(player, channel), unused -> new Pulse());
            // Each tap needs a high and a low sample. Allow a short packet burst without
            // accepting an unbounded backlog or extending the hold for rejected packets.
            long slot = Math.max(tick, pulse.next);
            int spacing = Math.max(2, (2 * tps + SIGNAL_STEPS - 1) / SIGNAL_STEPS);
            if (slot - tick >= spacing * BURST) {
                return false;
            }
            pulse.next = slot + spacing;
            pulse.position = position;
            pulse.until = tick + Math.max(2, (3L * tps + 1) / 2);
            pulse.taps++;
            return true;
        }

        void sample(long tick, Radio frame) {
            var iterator = held.entrySet().iterator();
            while (iterator.hasNext()) {
                var entry = iterator.next();
                var pulse = entry.getValue();
                if (tick >= pulse.until) {
                    iterator.remove();
                    continue;
                }
                frame.commands.computeIfAbsent(entry.getKey().channel, unused -> new ArrayList<>())
                    .add(new Command(pulse.position, pulse.taps));
                pulse.taps = 0;
            }
        }
    }

    private record Transmission(long position, int level) {}
    private record Command(long position, int taps) {}
    record Message(long position, Reading reading, int line, String text, boolean letteringOnly) {}

    private final Map<Frequency, List<Transmission>> power = new HashMap<>();
    private final Map<Frequency, List<Command>> commands = new HashMap<>();
    private final Map<Integer, List<Message>> data = new HashMap<>();
    private final Map<Long, List<Message>> targets = new HashMap<>();
    private final Map<Long, List<Message>> grouped = new HashMap<>();
    private final long tick;
    private final int sampleWindow;

    Radio(long tick, int tps) {
        this.tick = tick;
        sampleWindow = Math.max(1, (tps + SIGNAL_STEPS - 1) / SIGNAL_STEPS);
    }

    static boolean press(World world, long position, UUID player, Frequency channel) {
        return world.isInThread() && spectrum(world).clicks.press(world.getTick(), world.getTps(), position, player, channel);
    }

    static void sample(World world, Radio frame) {
        var state = spectrum(world);
        state.pairing.tick(world);
        state.veil.tick(world);
        state.stands.check(world);
        state.keys.sample(world, frame);
        state.clicks.sample(world.getTick(), frame);
        state.latest = frame;
    }

    // Publish only immutable levels. The train's thread never reads another world's instruments.
    private static final WorldCache<Map<Frequency, Integer>> DISPATCH = new WorldCache<>();

    void publish(World world) {
        if (power.isEmpty() && commands.isEmpty() || Universe.get().getWorlds().size() < 2) {
            DISPATCH.remove(world);
            return;
        }
        var levels = new HashMap<Frequency, Integer>();
        for (Frequency frequency : power.keySet()) levels.put(frequency, strongest(frequency));
        for (Frequency frequency : commands.keySet()) levels.put(frequency, 15);
        DISPATCH.put(world, Map.copyOf(levels));
    }

    /** Timetables hear every loaded world. Ordinary receivers remain local and distance-limited. */
    static int dispatch(World world, Frequency channel) {
        var frame = spectrum(world).latest;
        int best = frame == null || world.getTick() - frame.tick > 1 ? 0 : frame.strongest(channel);
        if (best == 15) return best;
        var worlds = Universe.get().getWorlds();
        if (worlds.size() < 2) return best;
        for (var peer : worlds.values()) {
            if (peer == world || !peer.isAlive()) continue;
            var levels = DISPATCH.get(peer);
            if (levels != null) best = Math.max(best, levels.getOrDefault(channel, 0));
            if (best == 15) break;
        }
        return best;
    }

    private int strongest(Frequency channel) {
        if (commands.containsKey(channel)) return 15;
        int best = 0;
        var senders = power.get(channel);
        if (senders != null) for (var sender : senders) {
            if (sender.level > best) best = sender.level;
            if (best == 15) break;
        }
        return best;
    }

    /** Sample a local preset without consuming edges from any receiver. */
    static int level(World world, long to, int preset) {
        var channel = Frequency.numbered(preset);
        var frame = spectrum(world).latest;
        if (frame == null || world.getTick() - frame.tick > 1) return 0;
        var local = frame.commands.get(channel);
        if (local != null) {
            for (var command : local) if (distance(to, command.position) < wirelessRangeSquared()) return 15;
        }
        return frame.power(to, channel);
    }

    void send(long from, Frequency channel, int level) {
        if (level > 0) {
            power.computeIfAbsent(channel, unused -> new ArrayList<>()).add(new Transmission(from, level));
        }
    }

    private int power(long to, Frequency channel) {
        int best = 0;
        var stations = power.get(channel);
        if (stations != null) {
            for (var station : stations) {
                if (station.level > best && distance(to, station.position) < wirelessRangeSquared()) {
                    best = station.level;
                    if (best == 15) {
                        break;
                    }
                }
            }
        }
        return best;
    }

    int receive(long to, Instrument receiver) {
        Frequency channel = receiver.frequency();
        int best = power(to, channel);
        // Only nearby handsets contribute. Combine their clicks at this receiver so another
        // player's overlapping hold cannot swallow a press, or silence a distant receiver.
        var local = commands.get(channel);
        boolean active = false;
        if (receiver.nextTapTick != tick) {
            receiver.pendingTaps = 0;
            receiver.sampleBy = 0;
        }
        if (local != null) {
            for (var command : local) {
                if (distance(to, command.position) < wirelessRangeSquared()) {
                    active = true;
                    receiver.pendingTaps = Math.min(2 * BURST, receiver.pendingTaps + command.taps);
                }
            }
        }
        if (best > 0) {
            // Never interrupt a physical transmitter.
            receiver.pendingTaps = 0;
            receiver.sampleBy = 0;
            return active ? 15 : best;
        }
        receiver.nextTapTick = tick + 1;
        // Wiring may sample less often than the world runs. Keep each transition visible
        // until sampled, with a bounded fallback for worlds without a wiring driver.
        if (tick < receiver.sampleBy) {
            return receiver.output;
        }
        if (receiver.pendingTaps > 0) {
            receiver.sampleBy = tick + sampleWindow;
            if (receiver.output > 0) {
                return 0; // One entire signal step off before the next rising edge.
            }
            receiver.pendingTaps--;
            return 15;
        }
        return active ? 15 : 0;
    }

    void publish(long from, Instrument link) {
        if (link.destination == null && !link.tuned) return;
        var message = new Message(from, link.reading, link.line, link.text, link.mode == Instrument.Mode.TEXT);
        if (link.destination == null) data.computeIfAbsent(link.channel, unused -> new ArrayList<>()).add(message);
        else if (withinDisplayRange(from, link.destination)) {
            targets.computeIfAbsent(link.destination, unused -> new ArrayList<>()).add(message);
        }
    }

    static boolean withinDisplayRange(long from, long to) {
        return distance(from, to) <= displayRangeSquared();
    }

    /** A marked cell remains the destination even when the row grows beyond it. */
    void gather(long anchor, List<Instruments.Station> row) {
        if (targets.isEmpty()) return;
        for (var cell : row) {
            var linked = targets.get(cell.pos());
            if (linked != null) grouped.computeIfAbsent(anchor, unused -> new ArrayList<>()).addAll(linked);
        }
    }

    /** A whole row listens at its rightmost digit. At equal distance the packed position wins. */
    @Nullable
    Message nearest(long to, int channel) {
        return closest(to, -1, displayRangeSquared(), data.get(channel));
    }

    /** Tubes accept the closest message on any row. Lamps ignore plain text. */
    @Nullable
    Message tube(long to, int channel) {
        var direct = grouped.get(to);
        return direct == null ? closest(to, -2, displayRangeSquared(), data.get(channel))
            : closest(to, -2, Long.MAX_VALUE, direct);
    }

    /** Read both programmes in row order so a directly addressed line only covers the rows it writes. */
    static final class Rows {
        private final long position;
        private final long range;
        private final List<Message> messages;
        private final Message general;
        private Message continuation;
        private int last;

        private Rows(long position, long range, @Nullable List<Message> messages) {
            this.position = position;
            this.range = range;
            this.messages = messages;
            general = closest(position, 0, range, messages);
        }

        @Nullable Message read(int line) {
            var message = line <= DisplayText.LINES ? closest(position, line, range, messages) : null;
            if (message != null) {
                continuation = message;
                last = line;
                for (int i = 0; i < message.text().length(); i++) {
                    if (message.text().charAt(i) == '|') last++;
                }
            }
            return line <= last ? continuation : general;
        }
    }

    Rows broadcast(long to, int channel) { return new Rows(to, displayRangeSquared(), data.get(channel)); }

    @Nullable Rows overlay(long to) {
        var links = grouped.get(to);
        return links == null ? null : new Rows(to, Long.MAX_VALUE, links);
    }

    boolean addressedTo(long to, long now) {
        return now - tick <= 1 && targets.containsKey(to);
    }

    @Nullable Message addressed(long to, int line) {
        return closest(to, line, displayRangeSquared(), targets.get(to));
    }

    @Nullable private static Message closest(long to, int line, long limit, @Nullable List<Message> links) {
        Message best = null;
        if (links != null) {
            for (var link : links) {
                if (line == -1 && link.letteringOnly || line >= 0 && link.line != line) {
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
