package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalOutputs.Output;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** All terminals in one world read the previous settled inputs on the same signal step. */
public final class Sensors {
    enum Kind {
        POST("Wire_Post"), RELAY("Wire_Relay"), HOOK("Tripwire_Hook"),
        LIGHT("Light_Weighted_Pressure_Plate"), HEAVY("Heavy_Weighted_Pressure_Plate"),
        VIBRATION("Vibration_Sensor"), READER("Trapped_Reader"), RAIL("Detector_Rail");

        final String id;

        Kind(String name) { id = "Signals_" + name; }
        boolean wire() { return this == POST || this == RELAY; }
        boolean terminal() { return wire() || this == HOOK; }
        boolean plate() { return this == LIGHT || this == HEAVY; }
    }

    private static final Map<String, Kind> KINDS = new HashMap<>();
    private static final WorldCache<Sensors> WORLDS = new WorldCache<>();
    private static final Output OFF = new Output(0, null);
    private static SensorTracker tracker;

    private final Map<WireRun.Ends, WireRun> runs = new HashMap<>();

    /** The mod is being unloaded: take down the wire between posts. */
    static void leave() {
        WORLDS.forEach((world, sensors) -> {
            var drawn = new ArrayList<Ref<EntityStore>>();
            for (var run : sensors.runs.values()) run.drawn(drawn);
            if (world.isAlive()) ItemDisplays.dismiss(world, drawn);
        });
    }
    private final Long2ObjectOpenHashMap<Output> outputs = new Long2ObjectOpenHashMap<>();
    private final SensorContacts contacts = new SensorContacts();
    final SensorInteraction.Spool spool = new SensorInteraction.Spool();
    private final LongOpenHashSet carts = new LongOpenHashSet();
    private boolean rolled;
    private long sampled = -1;
    private long shown = -1;
    private boolean listening;

    private Sensors() {}

    static void setup(JavaPlugin plugin) {
        SignalSensor.type = plugin.getChunkStoreRegistry().registerComponent(SignalSensor.class, "InfiniteSignalSensor",
            SignalSensor.CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register("Signals_Sense", SensorInteraction.class, SensorInteraction.CODEC);
        WrenchInteraction.register(SensorInteraction::wrench);
        plugin.getEntityStoreRegistry().registerSystem(new TripwireShears());
        Inspector.register(SensorInteraction::inspect);
        for (Kind kind : Kind.values()) {
            KINDS.put(kind.id, kind);
            if (kind.wire()) {
                SignalInputs.registerDirectional(kind.id, false);
            }
            SignalOutputs.register(kind.id, kind == Kind.VIBRATION ? new Listener() : Sensors::sample);
        }
    }

    static java.util.function.Consumer<World> systems(JavaPlugin plugin) {
        tracker = new SensorTracker();
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        plugin.getEntityStoreRegistry().registerSystem(new SensorBuilding.Place());
        plugin.getEntityStoreRegistry().registerSystem(new SensorBuilding.Break());
        plugin.getEntityStoreRegistry().registerSystem(new SensorEvents.Use());
        plugin.getEntityStoreRegistry().registerSystem(new SensorEvents.Hurt());
        plugin.getEntityStoreRegistry().registerSystem(new SensorEvents.Death());
        plugin.getEntityStoreRegistry().registerSystem(new SensorEvents.Appear());
        plugin.getEntityStoreRegistry().registerSystem(new SensorEvents.Jump());
        return world -> {
            Sensors sensors = WORLDS.get(world);
            if (sensors != null) {
                sensors.draw(world, SignalNetwork.of(world).stepCount());
            }
        };
    }

    static Sensors of(World world) {
        return WORLDS.computeIfAbsent(world, ignored -> new Sensors());
    }

    @Nullable
    static Kind kind(World world, long pos) {
        var base = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
        return base == null ? null : KINDS.get(base.getId());
    }

    static Direction front(World world, long pos) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x(pos), y(pos), z(pos)), 0, 0, 1));
    }

    static void save(World world, long pos) {
        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
    }

    static void building(World world, long pos) {
        var contacts = listening(world);
        if (contacts != null) contacts.building(world, pos);
    }

    /** The ears of a world where a sensor is listening, or null. */
    @Nullable
    static SensorContacts listening(World world) {
        Sensors sensors = WORLDS.get(world);
        return sensors != null && sensors.listening ? sensors.contacts : null;
    }

    private static Output sample(World world, int x, int y, int z) {
        Sensors sensors = of(world);
        long step = SignalNetwork.of(world).stepCount();
        if (sensors.sampled != step) {
            sensors.sampled = step;
            sensors.advance(world);
        }
        return sensors.outputs.getOrDefault(pack(x, y, z), OFF);
    }

    /** Revalidate both ends from the live components, including new links which
     * have no WireRun yet. Never sample a sensor or change a link here. */
    static boolean clear(World world, long cell) {
        if (!world.isInThread() || tracker == null) return false;
        return !tracker.anyWithin(world, cell, WireRun.LINE, end -> {
            var sensor = SignalSensor.at(world, end);
            if (sensor == null) return true;
            for (long from : sensor.sources) if (WireRun.crosses(from, end, cell)) return true;
            for (long to : sensor.targets) if (WireRun.crosses(end, to, cell)) return true;
            return false;
        });
    }

    /** The taut tripwire that someone with their eyes here is looking at, within reach and with nothing in the way. */
    @Nullable
    WireRun.Ends line(World world, Vector3d eye, Vector3d look) {
        WireRun.Ends found = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (var entry : runs.entrySet()) {
            if (!entry.getKey().hook() || !entry.getValue().clear) continue;
            double distance = entry.getValue().aimed(world, eye, look);
            if (distance < nearest) {
                nearest = distance;
                found = entry.getKey();
            }
        }
        return found;
    }

    /** Only live, locally complete listeners can certify a paid installation or recovery. */
    private static final class Listener implements SignalOutputs.Listener {
        @Override public Output sample(World world, int x, int y, int z) {
            return Sensors.sample(world, x, y, z);
        }

        @Override public boolean quiet(World world, int x, int y, int z) {
            if (!world.isInThread() || tracker == null) return false;
            int edge = SensorContacts.MARGIN;
            if (y - edge < ChunkUtil.MIN_Y || y + edge >= ChunkUtil.HEIGHT) return false;
            long pos = pack(x, y, z);
            var sensors = WORLDS.get(world);
            if (Blocks.type(world, x, y, z) != BlockType.EMPTY) {
                var sensor = SignalSensor.at(world, pos);
                if (sensors == null || sensor == null || kind(world, pos) != Kind.VIBRATION
                        || !sensor.mounted || sensor.observed != sensors.sampled || sensor.clocks() != 0
                        || SignalBoundary.paused(world, x, y, z)) return false;
            }
            // A nineteen-cell box crosses at most one section boundary on each axis.
            // Check the corners and the provider's tracked listeners, never every air cell.
            for (int dx = -edge; dx <= edge; dx += edge * 2)
                for (int dy = -edge; dy <= edge; dy += edge * 2)
                    for (int dz = -edge; dz <= edge; dz += edge * 2)
                        if (!Controls.awake(world, offset(pos, dx, dy, dz))) return false;
            if (!SensorContacts.quiet(world, pos, sensors == null ? null : sensors.contacts)) return false;
            return !tracker.anyWithin(world, pos, SensorContacts.RANGE,
                other -> other != pos && kind(world, other) == Kind.VIBRATION);
        }
    }

    private static final class Node {
        final long pos;
        final Kind kind;
        final SignalSensor sensor;
        final Direction front;
        final long previous;
        final int oldLevel;
        final boolean held;
        final List<Node> next = new ArrayList<>();
        int input;
        boolean connectedInput;
        boolean sleepingInput;

        Node(World world, long pos, Kind kind, SignalSensor sensor) {
            this.pos = pos;
            this.kind = kind;
            this.sensor = sensor;
            this.previous = sensor.clocks();
            this.oldLevel = sensor.level;
            this.held = SignalNetwork.of(world).boundary.sleeping(pos);
            this.front = kind.wire() || kind == Kind.READER ? front(world, pos) : null;
            sensor.blocked = sensor.sleeping = 0;
            if (kind.wire()) {
                input = SignalInputs.level(world, x(pos), y(pos), z(pos));
            }
        }

        boolean paused() {
            return sleepingInput && !connectedInput && input == 0;
        }
    }

    private void advance(World world) {
        outputs.clear();
        listening = false;
        long[] positions = tracker.positions(world);
        Arrays.sort(positions);
        var indexed = new Long2ObjectOpenHashMap<Node>(positions.length);
        var nodes = new ArrayList<Node>(positions.length);
        for (long pos : positions) {
            Kind kind = kind(world, pos);
            SignalSensor sensor = kind == null ? null : SignalSensor.at(world, pos);
            if (sensor != null) {
                Node node = new Node(world, pos, kind, sensor);
                indexed.put(pos, node);
                nodes.add(node);
            }
        }
        for (Node node : nodes) {
            if (node.kind.terminal()) {
                for (long from : node.sensor.sources) {
                    validate(world, indexed, node, from, false);
                }
                for (long to : node.sensor.targets) {
                    Node target = validate(world, indexed, node, to, true);
                    if (target != null) {
                        join(world, node, target);
                    }
                }
            }
        }

        var queue = new ArrayDeque<Node>();
        for (Node node : nodes) {
            SignalSensor s = node.sensor;
            // Keep the published level, in-flight relay samples and release timers
            // together. An ordinary missing span still uses its own input rules.
            if (!node.held) switch (node.kind) {
                case POST -> s.level = node.input;
                // Do not replay the same queued edge for every step the far end is missing.
                case RELAY -> s.level = node.paused() ? 0 : s.nextOutput();
                case HOOK -> {
                    if (!node.connectedInput) {
                        s.reset();
                    }
                }
                case LIGHT, HEAVY -> {
                    int weight = SensorContacts.load(world, s, node.pos, node.pos);
                    if (weight > 0) {
                        s.pulse(node.kind == Kind.LIGHT ? Math.min(15, weight) : (weight + 9) / 10, 10);
                    } else {
                        s.release();
                    }
                }
                case VIBRATION -> {
                    listening = true;
                    s.tuned = SignalNetwork.of(world).aimed(node.pos);
                    contacts.listen(world, s, node.pos, sampled);
                    s.observed = sampled;
                }
                case READER -> SensorContacts.read(world, s, node.pos, node.front);
                case RAIL -> {
                    if (!rolled) RailCarts.contacts(world, carts);
                    rolled = true;
                    // It looks again once a second, so it stays on for whole seconds.
                    if (s.level == 0 || --s.hold <= 0) {
                        if (carts.contains(node.pos)) s.pulse(15, 20);
                        else s.level = s.hold = 0;
                    }
                }
            }
            if (node.kind.wire() && s.level > 0) {
                queue.add(node);
            }
        }
        contacts.finish();
        rolled = false;

        // Lossless spans start from fresh rear inputs and due relay outputs, never last step's posts.
        // A post can rise at most fifteen times. A loop containing a relay has an explicit clock edge.
        while (!queue.isEmpty()) {
            Node source = queue.removeFirst();
            for (Node target : source.next) {
                if (!target.held && target.input < source.sensor.level) {
                    target.input = source.sensor.level;
                    if (target.kind == Kind.POST) {
                        target.sensor.level = target.input;
                        queue.addLast(target);
                    }
                }
            }
        }
        for (Node node : nodes) {
            if (node.kind == Kind.RELAY && !node.held && !node.paused()) {
                node.sensor.enqueue(node.input);
            }
            publish(world, node);
        }
    }

    /** Missing section or block entity means wait. A loaded replacement cannot inherit a connection. */
    @Nullable
    private static Node validate(World world, Long2ObjectOpenHashMap<Node> indexed, Node node, long pos, boolean outgoing) {
        Node other = indexed.get(pos);
        boolean hook = node.kind == Kind.HOOK;
        if (WireRun.inRange(node.pos, pos, hook) && (!hook || WireRun.straight(node.pos, pos))) {
            if (other == null) {
                var block = Blocks.type(world, x(pos), y(pos), z(pos));
                if (block == null || Blocks.template(block, SignalSensor.type) != null) {
                    node.sensor.sleeping++;
                    node.sleepingInput |= !outgoing;
                    return null;
                }
            } else if ((hook ? other.kind == Kind.HOOK : other.kind.wire()) && other.sensor.has(node.pos, !outgoing)) {
                return other;
            }
        }
        node.sensor.link(pos, outgoing, false);
        save(world, node.pos);
        return null;
    }

    private void join(World world, Node source, Node target) {
        boolean hook = source.kind == Kind.HOOK;
        var ends = new WireRun.Ends(source.pos, target.pos, hook);
        WireRun run = runs.computeIfAbsent(ends, WireRun::new);
        var path = run.path(world);
        boolean strung = run.clear;
        run.seen = sampled;
        run.clear = path == WireRun.Path.CLEAR;
        SignalSensor a = source.sensor, b = target.sensor;
        if (path == WireRun.Path.UNLOADED) {
            a.sleeping++;
            b.sleeping++;
            target.sleepingInput = true;
        } else if (path == WireRun.Path.BLOCKED) {
            a.blocked++;
            b.blocked++;
            if (hook) {
                // Whatever breaks a line trips it once. A wrench or a spool cuts it without a pulse.
                source.connectedInput = target.connectedInput = true;
                if (source.held || target.held) return;
                if (strung) {
                    a.pulse(15, 10);
                } else {
                    a.release();
                }
                b.pulse(a.level, a.hold);
            }
        } else {
            target.connectedInput = true;
            if (hook) {
                source.connectedInput = true;
                if (source.held || target.held) return;
                if (SensorContacts.load(world, a, source.pos, target.pos) > 0) {
                    a.pulse(15, 10);
                } else {
                    a.release();
                }
                b.pulse(a.level, a.hold);
            } else {
                source.next.add(target);
            }
        }
    }

    private void publish(World world, Node node) {
        long pos = node.pos;
        SignalSensor s = node.sensor;
        // A listener's pulse tells how near a vibration was. A comparator asks what it was instead.
        int tone = node.kind != Kind.VIBRATION ? -1 : s.level > 0 ? s.tone : 0;
        outputs.put(pos, new Output(s.level, node.front, 0, node.kind.wire() ? null : Direction.DOWN, tone));
        if (node.held) return;
        if (node.previous != s.clocks()) {
            save(world, pos);
        }
        String state = switch (node.kind) {
            case LIGHT, HEAVY -> s.level == 0 ? Blocks.DEFAULT_STATE : "Level" + s.level;
            case VIBRATION -> s.level > 0 ? "On" : s.cooldown > 0 ? "Cooldown" : Blocks.DEFAULT_STATE;
            case RAIL -> RailPower.state(RailPower.shape(Blocks.state(world, x(pos), y(pos), z(pos))), s.level > 0);
            default -> s.level > 0 ? "On" : s.connections() > s.sleeping + s.blocked ? "Linked" : Blocks.DEFAULT_STATE;
        };
        Blocks.setState(world, x(pos), y(pos), z(pos), state);
        if ((node.oldLevel > 0) != (s.level > 0)) {
            switch (node.kind) {
                case LIGHT, HEAVY -> LeverInteraction.sound(world, x(pos), y(pos), z(pos), s.level > 0 ? "Press" : "Release");
                case HOOK -> {
                    if (s.level > 0 && s.targets.length > 0) {
                        LeverInteraction.sound(world, x(pos), y(pos), z(pos), "Trip");
                    }
                }
                case VIBRATION -> {
                    if (s.level > 0) {
                        LeverInteraction.sound(world, x(pos), y(pos), z(pos), "Echo");
                    }
                }
                default -> { }
            }
        }
    }

    /** Runs after the signal driver, even on the step the final terminal disappears. */
    private void draw(World world, long step) {
        if (step == shown) {
            return;
        }
        shown = step;
        spool.expire(step);
        if (sampled != step) {
            outputs.clear();
            contacts.finish();
            listening = false;
        }
        var it = runs.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            WireRun run = entry.getValue();
            if (run.seen != step) {
                run.remove(world);
                it.remove();
            } else if (!run.clear) {
                run.remove(world);
            } else {
                run.lit = outputs.get(entry.getKey().from()).level() > 0;
                run.show(world);
            }
        }
    }
}
