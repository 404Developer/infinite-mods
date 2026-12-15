package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockAnimations;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.Arrays;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.x;
import static com.hytaleinfinite.api.world.BlockPos.y;
import static com.hytaleinfinite.api.world.BlockPos.z;

/** Sample settled inputs, route a complete frame and publish outputs for the next signal step. */
public final class Instruments {
    public static final String WIRELESS = "Kinetic_Wireless_Link";
    public static final String OBSERVER = "Kinetic_Smart_Observer";
    public static final String LINK = "Kinetic_Display_Link";
    public static final String BOARD = "Kinetic_Display_Board";
    public static final String TUBE = "Kinetic_Number_Tube";
    public static final String LAMP = "Kinetic_Indicator_Lamp";
    public static final String CLOCK = "Kinetic_Clock";

    private Instruments() {}

    public static void setup(JavaPlugin plugin) {
        Instrument.type = plugin.getChunkStoreRegistry().registerComponent(Instrument.class, Instrument.ID, Instrument.CODEC);
        var interactions = plugin.getCodecRegistry(Interaction.CODEC);
        interactions.register(Instrument.ID, InstrumentUse.class, InstrumentUse.CODEC);
        interactions.register("KineticRemote", RemoteControl.class, RemoteControl.CODEC);
        interactions.register("KineticRemoteTune", RemoteControl.Tune.class, RemoteControl.Tune.CODEC);
        WrenchInteraction.register(InstrumentUse::wrench);
        Inspector.register(Instruments::inspect);
        for (String id : List.of(WIRELESS, OBSERVER, LINK, TUBE, LAMP)) {
            SignalInputs.registerDirectional(id, false);
        }
        for (String id : List.of(WIRELESS, OBSERVER, LAMP, CLOCK)) {
            SignalOutputs.register(id, (world, x, y, z) -> {
                Instrument s = Instrument.at(world, x, y, z);
                var face = CLOCK.equals(id) ? Direction.DOWN : front(world, x, y, z);
                return new SignalOutputs.Output(s == null ? 0 : s.output, face);
            });
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                if (kind != SignalReadings.Kind.ACTIVITY) {
                    return null;
                }
                var s = Instrument.at(world, x, y, z);
                return s == null ? null : new SignalReadings.Reading(kind, s.output, 15);
            });
        }
    }

    public static void start(JavaPlugin plugin) {
        BlockTracker tracker = new BlockTracker(Instrument.type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        WorldTicks.register(world -> tick(world, tracker.positions(world)));
    }

    static String block(World world, int x, int y, int z) {
        var type = Blocks.withoutState(Blocks.type(world, x, y, z));
        return type == null ? "" : type.getId();
    }

    static Direction front(World world, int x, int y, int z) {
        Direction front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
        return front != null && front.dy == 0 ? front : Direction.SOUTH;
    }

    record Station(long pos, String id, Direction front, Instrument device) {
        void show(World world, String state) {
            int x = x(pos), y = y(pos), z = z(pos);
            if (!BOARD.equals(id) && !CLOCK.equals(id)) {
                Blocks.setState(world, x, y, z, state);
                return;
            }
            // Changing the hand or digit texture rebuilds the model. Rejoin the moving gear
            // at its solved angle immediately, without resending the entire drive network.
            if (state.equals(Blocks.state(world, x, y, z)) || !Blocks.setState(world, x, y, z, state)) {
                return;
            }
            var node = KineticNetworks.of(world).node(x, y, z);
            var animations = BlockAnimationModule.get();
            if (node != null && animations != null && node.isTurning()) {
                float rate = node.speed() / KineticAnimation.ANIMATION_RPM;
                float phase = KineticAnimation.frame(node, front, 0, false, rate < 0, KineticAnimation.seconds());
                if (animations.setBlockAnimationSpeed(world.getChunkStore(), x, y, z, rate, phase)
                    && BlockAnimations.afterChange(world, x, y, z)) {
                    animations.setBlockAnimationPhase(world.getChunkStore(), x, y, z, phase);
                    BlockAnimations.afterChange(world, x, y, z);
                }
            }
        }

        void save(World world) {
            BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        }

        int input(World world) {
            return SignalInputs.level(world, x(pos), y(pos), z(pos), front.opposite());
        }

        float rpm(World world) {
            return Math.abs(KineticNetworks.of(world).speed(x(pos), y(pos), z(pos)));
        }
    }

    private static void tick(World world, long[] loaded) {
        Radio.expire(world);
        if (loaded.length == 0) {
            return;
        }
        Arrays.sort(loaded);
        var stations = new Long2ObjectLinkedOpenHashMap<Station>(loaded.length);
        Radio frame = new Radio();
        frame.remotes(world);
        for (long pos : loaded) {
            int x = x(pos), y = y(pos), z = z(pos);
            Instrument s = Instrument.at(world, x, y, z);
            if (s == null) {
                continue;
            }
            var at = new Station(pos, block(world, x, y, z), front(world, x, y, z), s);
            stations.put(pos, at);
            switch (at.id) {
                case WIRELESS -> {
                    if (!s.receiving) {
                        int level = at.input(world);
                        frame.send(pos, s.channel, level);
                        s.output = 0;
                        s.reading = Reading.signal(level);
                        at.show(world, level > 0 ? "On" : Blocks.DEFAULT_STATE);
                    }
                }
                case CLOCK -> clock(world, at);
                case OBSERVER -> observe(world, at);
            }
        }
        // Links read this frame's clock and observer values. No link can recursively drive itself.
        for (Station at : stations.values()) {
            Instrument s = at.device;
            if (LINK.equals(at.id)) {
                link(world, at, frame);
            } else if (WIRELESS.equals(at.id) && s.receiving) {
                s.output = frame.receive(at.pos, s.channel);
                s.reading = Reading.signal(s.output);
                at.show(world, s.output == 0 ? "Receive" : "ReceiveOn");
            }
        }
        Displays.draw(world, stations, frame);
    }

    private static void clock(World world, Station at) {
        Instrument s = at.device;
        if (at.rpm(world) == 0) {
            s.reading = null;
            s.output = 0;
            return; // A stopped hand stays where it was.
        }
        var time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameDateTime();
        int h = time.getHour();
        s.reading = new Reading(h * 100L + time.getMinute(), "time");
        s.output = s.alarm == h ? 15 : 0;
        at.show(world, h % 12 == 0 ? Blocks.DEFAULT_STATE : "Hour" + (h % 12));
    }

    private static void observe(World world, Station at) {
        Instrument s = at.device;
        long target = BlockPos.offset(at.pos, at.front.opposite());
        s.reading = Reading.measure(world, x(target), y(target), z(target), at.front, s, true, at.input(world));
        if (s.value() > 0) {
            // Brief items crossing the lens remain visible for three tenths of a second.
            int steps = s.reading.unit().equals("block") ? 3 : 6;
            s.holdUntil = world.getTick() + Math.max(1, (steps * world.getTps() + 19) / 20);
        }
        s.output = world.getTick() < s.holdUntil ? 15 : 0;
        at.show(world, s.output > 0 ? "On" : Blocks.DEFAULT_STATE);
    }

    private static void link(World world, Station at, Radio frame) {
        Instrument s = at.device;
        int input = at.input(world);
        if ((input > 0) != s.high) {
            s.high = input > 0;
            if (s.high && s.count < Long.MAX_VALUE) {
                s.count++;
            }
            at.save(world);
        }
        long target = BlockPos.offset(at.pos, at.front.opposite());
        s.reading = Reading.measure(world, x(target), y(target), z(target), at.front, s, false, input);
        if (s.reading != null) {
            frame.publish(at.pos, s.channel, s.reading);
        }
        at.show(world, s.reading == null ? Blocks.DEFAULT_STATE : "On");
    }

    static String setting(String id, Instrument s) {
        String channel = "Channel " + s.channel;
        return switch (id) {
            case WIRELESS -> (s.receiving ? "Receive" : "Send") + " · " + channel + " · Crouch + F to tune";
            case OBSERVER -> {
                var item = s.filter.isEmpty() ? null : Item.getAssetMap().getAsset(s.filter);
                String name = item == null ? "Any" : Format.name(item, I18nModule.DEFAULT_LANGUAGE);
                yield s.mode.label + " · Filter " + name + " · Crouch + F to change reading";
            }
            case LINK -> channel + " · " + s.mode.label + " · " + Format.number(s.count) + " pulses";
            case LAMP -> channel + " · " + s.colour + " · Lights at " + Format.number(Instrument.LIMITS[s.limit]);
            case CLOCK -> "Alarm " + Reading.two(s.alarm) + ":00 · Output below";
            default -> channel + " · F to tune row";
        };
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        Instrument s = Instrument.at(world, x, y, z);
        if (s == null) {
            return;
        }
        String id = block(world, x, y, z);
        Direction front = front(world, x, y, z);
        lines.add(setting(id, s));
        if (s.reading != null) {
            lines.add(s.reading.label() + (s.source == null ? "" : " · Link at " + BlockPos.toString(s.source)));
        }
        switch (id) {
            case WIRELESS -> lines.add((s.receiving ? "Output " + front : "Input " + front.opposite()) + " · Range 256");
            case OBSERVER -> lines.add("Watching " + front.opposite() + " · Output " + front + " · " + s.output + " / 15");
            case LINK -> lines.add("Source " + front.opposite() + (s.reading == null ? " unavailable" : " · Range 64"));
            case LAMP -> lines.add("Output " + front + " · " + s.output + " / 15 · Wrench for colour or latch");
            case CLOCK -> lines.add(s.reading == null ? "Stopped · Drive the rear shaft" : "Alarm output " + s.output + " / 15");
            case BOARD, TUBE -> {
                if (BOARD.equals(id) && Math.abs(KineticNetworks.of(world).speed(x, y, z)) < 30) {
                    lines.add("Drive the rear cog at 30 RPM or faster");
                } else if (s.reading == null) {
                    lines.add("No Display Link on this channel within 64 blocks");
                } else if (s.digits < Long.toString(s.value()).length()) {
                    lines.add("Showing the last " + s.digits + " digits · Extend the row to see more");
                }
            }
        }
    }
}
