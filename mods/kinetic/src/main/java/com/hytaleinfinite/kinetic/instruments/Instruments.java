package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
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
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockAnimations;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.freight.GaugeRoute;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.motion.MountedControl;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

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
    public static final String SURPRISE = "Kinetic_Surprise_Clock";

    public static boolean isClock(String id) { return CLOCK.equals(id) || SURPRISE.equals(id); }
    public static final String STAND = "Kinetic_Control_Stand";
    public static final String OUTFIT = "Kinetic_Outfit_Stand";
    public static final String PLACARD = "Kinetic_Item_Placard";
    public static final String SIGN = "Kinetic_Workshop_Sign";
    public static final String BELL = "Kinetic_Workshop_Bell";
    public static final String VEIL = "Kinetic_Veil_Bell";

    public static boolean isBell(String id) { return BELL.equals(id) || VEIL.equals(id); }

    private Instruments() {}

    /** A radio address belongs to the sending link, not to the saved receiver.
     * Detect a live message even on a blank or stopped display or at a vacant site. */
    public static boolean clearDisplay(World world, long pos, String id) {
        if (!world.isInThread()) return false;
        var state = Radio.spectrum(world);
        var frame = state.latest;
        long now = world.getTick();
        if (frame == null || frame.addressedTo(pos, now) || state.pairing.pending(pos, now)) return false;
        // Fresh boards and tubes listen to channel one. Signs only accept direct messages.
        return switch (id) {
            case BOARD -> frame.broadcast(pos, 1).read(1) == null;
            case TUBE -> frame.tube(pos, 1) == null;
            case SIGN -> true;
            default -> false;
        };
    }

    public static void setup(JavaPlugin plugin) {
        Instrument.type = plugin.getChunkStoreRegistry().registerComponent(Instrument.class, Instrument.ID, Instrument.CODEC);
        for (String item : List.of(TUBE, LAMP, STAND, OUTFIT, PLACARD, SIGN, BELL, VEIL,
                OBSERVER, WIRELESS, LINK)) new IdleStock<>(Instrument.type) {
            @Override public boolean clear(World world, long pos) {
                return !TUBE.equals(item) && !SIGN.equals(item) || clearDisplay(world, pos, item);
            }
            @Override protected String emptyState(String id, Instrument part) {
                return TUBE.equals(id) ? "Value0" : null;
            }
            @Override protected boolean idle(World world, long pos, Instrument part) {
                return !part.tuned && part.pair == null && part.destination == null && part.outfit.isEmpty()
                    && !part.receiving && !part.paused && part.throughput == 0 && part.sampleBy <= world.getTick()
                    && part.displayItem == null && !part.high && !part.latched && part.travel == null
                    && part.pendingTaps == 0 && !part.selectLamp && part.lampMask == 0 && part.lampLevel == 0
                    && part.output == 0 && part.holdUntil <= world.getTick() && part.pulseUntil <= world.getTick()
                    && part.veilReady <= world.getTick() && part.song == 0 && part.elapsed == 0;
            }
        }.register(item);
        var interactions = plugin.getCodecRegistry(Interaction.CODEC);
        interactions.register(Instrument.ID, InstrumentUse.class, InstrumentUse.CODEC);
        interactions.register("KineticRemote", RemoteControl.class, RemoteControl.CODEC);
        interactions.register("KineticRemoteTune", RemoteControl.Tune.class, RemoteControl.Tune.CODEC);
        BlockScreen.register(LINK, DisplayDesk::open);
        BlockScreen.register(SIGN, SignPage::open);
        BlockScreen.register(RemoteControl.ITEM, RemoteDesk::open);
        Radio.setup(plugin);
        WorkshopScores.setup(plugin);
        for (var id : List.of(WIRELESS, OBSERVER, LINK, BOARD, TUBE, LAMP, CLOCK, SURPRISE, SIGN, BELL, VEIL, PLACARD, STAND)) {
            MountedControl.register(id, MountedControl.Kind.INSTRUMENT);
        }
        WrenchInteraction.register(InstrumentUse::wrench);
        Inspector.register(Instruments::inspect);
        SignalInputs.register(WIRELESS);
        SignalInputs.register(LINK); // Links select one of the six settled face readings.
        SignalInputs.register(TUBE);
        for (String id : List.of(OBSERVER, LAMP, BELL, VEIL)) {
            SignalInputs.registerDirectional(id, false);
        }
        for (String id : List.of(WIRELESS, OBSERVER, LAMP, CLOCK, SURPRISE, BELL, VEIL, PLACARD, STAND)) {
            SignalOutputs.register(id, (world, x, y, z) -> {
                Instrument s = Instrument.at(world, x, y, z);
                if (s != null && WIRELESS.equals(id)) {
                    s.sampleBy = 0; // The wiring step has now observed this high or low.
                }
                if (s != null && PLACARD.equals(id)) ItemPlacard.sample(s);
                int level = s == null ? 0 : s.output;
                return switch (id) {
                    case WIRELESS -> new SignalOutputs.Output(level, null, 0, s != null && s.receiving
                        ? Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, -1, 0)) : null);
                    case OBSERVER -> SignalOutputs.Output.except(level, front(world, x, y, z).opposite());
                    case STAND -> new SignalOutputs.Output(0, null, 0, null, s == null || ItemStack.isEmpty(s.displayItem) ? 0 : 15);
                    case PLACARD -> new SignalOutputs.Output(level, null, 0, front(world, x, y, z).opposite());
                    case BELL, VEIL -> new SignalOutputs.Output(level, null, 0,
                        Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, -1, 0)));
                    case CLOCK, SURPRISE -> new SignalOutputs.Output(level, Direction.DOWN);
                    case LAMP -> new SignalOutputs.Output(level, null, s == null ? 0 : s.lampMask, null, s == null ? 0 : s.lampLevel);
                    default -> throw new IllegalStateException("Unknown instrument " + id);
                };
            });
            SignalReadings.register(id, (world, x, y, z, kind) -> {
                if (kind != SignalReadings.Kind.ACTIVITY) {
                    return null;
                }
                var s = Instrument.at(world, x, y, z);
                return s == null ? null : new SignalReadings.Reading(kind, LAMP.equals(id) ? s.lampLevel : s.output, 15);
            });
        }
    }

    public static void start(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new InstrumentPlacement());
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(Instrument.type,
            s -> s.displayItem == null ? s.outfit : List.of(s.displayItem)) {});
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
        return front != null ? front : Direction.SOUTH;
    }

    /** Change a complete link programme on the world thread. Readings come from the next settled frame. */
    public static boolean configure(World world, int x, int y, int z, int channel, Instrument.Port port,
                                    Instrument.Mode mode, int line, String caption, String litCaption) {
        return configure(world, x, y, z, channel, port, mode, line, caption, litCaption, true);
    }

    static boolean configure(World world, int x, int y, int z, int channel, Instrument.Port port,
                             Instrument.Mode mode, int line, String caption, String litCaption, boolean tune) {
        if (channel < 1 || channel > Instrument.CHANNELS || line < 0 || line > DisplayText.LINES
            || port == null || mode == null || !LINK.equals(block(world, x, y, z))) {
            return false;
        }
        Instrument s = Instrument.at(world, x, y, z);
        if (s == null) {
            return false;
        }
        if ((s.mode == Instrument.Mode.PLUGIN || mode == Instrument.Mode.PLUGIN)
                && (s.mode != mode || s.port != port || s.channel != channel || s.line != line)) {
            s.clearPublication();
        }
        s.channel = channel;
        s.tuned |= tune;
        if (s.port != port || s.mode.rate() != mode.rate()) {
            s.rate = null;
            s.throughput = 0;
        }
        if (s.mode != mode || s.port != port) {
            s.elapsed = 0;
            s.paused = false;
        }
        s.port = port;
        s.mode = mode;
        s.line = line;
        s.caption = DisplayText.clean(caption);
        s.litCaption = DisplayText.clean(litCaption);
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    public static String watch(World world, long pos, @Nullable GaugeRoute.Watch panel, boolean remove) {
        if (!world.isInThread() || !LINK.equals(block(world, x(pos), y(pos), z(pos)))) return "Display Link unavailable";
        var link = Instrument.at(world, x(pos), y(pos), z(pos));
        if (link == null) return "Display Link unavailable";
        var rows = new java.util.ArrayList<>(link.gauges);
        if (remove) {
            if (panel == null) rows.clear();
            else if (!rows.removeIf(panel::same)) return "Gauge not listed";
        } else {
            if (panel == null || panel.read(world, pos) == null) return "Gauge unavailable";
            if (rows.stream().anyMatch(panel::same)) return "Gauge already listed";
            if (rows.size() >= DisplayText.LINES) return "No more display rows";
            rows.add(panel);
            configure(world, x(pos), y(pos), z(pos), link.channel, link.port, Instrument.Mode.GAUGE_ROW,
                link.line, link.caption, link.litCaption, false);
        }
        link.gauges = List.copyOf(rows);
        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        return rows.isEmpty() ? "Gauge rows cleared · Reading the source block" : "Gauge rows · " + rows.size();
    }

    record Station(long pos, String id, Direction front, Instrument device) {
        void show(World world, String state) {
            int x = x(pos), y = y(pos), z = z(pos);
            if (!BOARD.equals(id) && !isClock(id)) {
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

    public static boolean tune(World world, int x, int y, int z, Frequency frequency) {
        var link = Instrument.at(world, x, y, z);
        if (link == null || !WIRELESS.equals(block(world, x, y, z)) || frequency == null || !frequency.available()) return false;
        link.pair = frequency.paired() ? frequency : null;
        if (!frequency.paired()) link.channel = frequency.number();
        link.pendingTaps = link.output = 0;
        link.sampleBy = 0;
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    public static int dispatchLevel(World world, Frequency channel) {
        return world.isInThread() ? Radio.dispatch(world, channel) : 0;
    }

    public static int wireless(World world, long pos, int channel) {
        return world.isInThread() && channel >= 1 && channel <= Instrument.CHANNELS ? Radio.level(world, pos, channel) : 0;
    }

    private static void tick(World world, long[] loaded) {
        Radio frame = new Radio(world.getTick(), world.getTps());
        Radio.sample(world, frame);
        var placards = Radio.spectrum(world).placards;
        var mounted = new it.unimi.dsi.fastutil.longs.LongArrayList();
        if (loaded.length == 0) {
            frame.publish(world);
            placards.keep(world, loaded);
            Radio.spectrum(world).letters.finish(world);
            Radio.spectrum(world).signs.finish(world);
            Radio.spectrum(world).boards.finish(world);
            return;
        }
        Arrays.sort(loaded);
        var stations = new Long2ObjectLinkedOpenHashMap<Station>(loaded.length);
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
                        int level = SignalInputs.level(world, x, y, z);
                        frame.send(pos, s.frequency(), level);
                        s.output = 0;
                        s.reading = Reading.signal(level);
                        at.show(world, level > 0 ? "On" : Blocks.DEFAULT_STATE);
                    }
                }
                case OUTFIT -> {
                    if (!s.outfit.isEmpty()) {
                        mounted.add(pos);
                        OutfitStand.show(placards, world, pos, at.front, s);
                    }
                }
                case STAND -> {
                    if (s.displayItem != null) {
                        mounted.add(pos);
                        RemoteStand.show(placards, world, pos, at.front, s.displayItem);
                    }
                    at.show(world, s.output > 0 ? "On" : Blocks.DEFAULT_STATE);
                }
                case PLACARD -> {
                    if (s.displayItem != null) {
                        mounted.add(pos);
                        ItemPlacard.show(placards, world, pos, at.front, s.displayItem);
                    }
                    if (!SignalInputs.hasDriver()) {
                        int rate = Math.max(1, world.getTps()), tick = Math.floorMod(world.getTick(), rate);
                        for (int steps = (tick + 1) * 20 / rate - tick * 20 / rate; steps > 0; steps--) ItemPlacard.sample(s);
                    }
                    at.show(world, s.output > 0 ? "On" : Blocks.DEFAULT_STATE);
                }
                case CLOCK, SURPRISE -> clock(world, at);
                case OBSERVER -> observe(world, at);
                case BELL, VEIL -> bell(world, at);
            }
        }
        frame.publish(world);
        placards.keep(world, mounted.toLongArray());
        // Links read this frame's clock and observer values. No link can recursively drive itself.
        for (Station at : stations.values()) {
            Instrument s = at.device;
            if (LINK.equals(at.id)) {
                link(world, at, frame);
            } else if (WIRELESS.equals(at.id) && s.receiving) {
                s.output = frame.receive(at.pos, s);
                s.reading = Reading.signal(s.output);
                at.show(world, s.output == 0 ? "Receive" : "ReceiveOn");
            }
        }
        // Resolve signs only after every link has published, regardless of block insertion order.
        for (Station at : stations.values()) if (SIGN.equals(at.id)) {
            var writing = at.device.sign.display(frame, at.pos);
            at.device.text = String.join("|", writing.lines());
            Radio.spectrum(world).signs.show(world, at.pos, writing);
        }
        Displays.draw(world, stations, frame);
        Radio.spectrum(world).letters.finish(world);
        Radio.spectrum(world).signs.finish(world);
        Radio.spectrum(world).boards.finish(world);
    }

    public static int signLetters(World world, int x, int y, int z) {
        return Radio.spectrum(world).signs.visible(world, BlockPos.pack(x, y, z));
    }

    public static int boardLetters(World world, int x, int y, int z, boolean glowing) {
        return Radio.spectrum(world).boards.visible(world, BlockPos.pack(x, y, z), glowing);
    }

    public static int tubeLetters(World world, int x, int y, int z) {
        return Radio.spectrum(world).letters.visible(world, BlockPos.pack(x, y, z));
    }

    private static void clock(World world, Station at) {
        Instrument s = at.device;
        if (at.rpm(world) == 0) {
            if (s.song != 0) {
                at.show(world, s.song == 1 ? Blocks.DEFAULT_STATE : "Hour6");
                s.song = 0;
            }
            s.reading = null;
            s.output = 0;
            s.nextTickSound = 0;
            return; // A stopped hand stays where it was.
        }
        var time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameDateTime();
        int h = time.getHour();
        long now = world.getTick();
        int rate = Math.max(1, world.getTps());
        long minute = 60L * h + time.getMinute(), stamp = 1440 * time.toLocalDate().toEpochDay() + minute;
        // Catch a short jump across a minute boundary without replaying a whole night's chimes on wake.
        long skipped = s.reading == null || stamp <= s.clockMinute ? 0 : Math.min(3, stamp - s.clockMinute);
        if (s.clockMinute != stamp) {
            for (int singer = 1; singer <= 2; singer++) {
                long age = minute - (singer == 1 ? 720 : 1111);
                if (age == 0 || age > 0 && age < skipped) {
                    if (SURPRISE.equals(at.id)) {
                        s.clockMinute = stamp;
                        world.execute(() -> SurpriseClock.burst(world, at));
                        return;
                    }
                    s.song = singer;
                    s.holdUntil = now + 2L * rate;
                    InstrumentUse.sound(world, x(at.pos), y(at.pos), z(at.pos),
                        singer == 1 ? Instrument.Tone.HIGH.sound : Instrument.Tone.LOW.sound);
                }
            }
            s.clockMinute = stamp;
        }
        if (s.song != 0 && now >= s.holdUntil) s.song = 0;
        if (now >= s.nextTickSound) {
            if (s.song == 0 && s.nextTickSound != 0) {
                InstrumentUse.sound(world, x(at.pos), y(at.pos), z(at.pos),
                    s.tock ? "SFX_Kinetic_Clock_Tock" : "SFX_Kinetic_Clock_Tick");
                s.tock = !s.tock;
            }
            s.nextTickSound = now + rate;
        }
        s.reading = new Reading(h * 100L + time.getMinute(), "time");
        s.output = s.alarm == h ? 15 : 0;
        at.show(world, s.song == 1 ? "Sunfinch" : s.song == 2 ? "Moonowl"
            : h % 12 == 0 ? Blocks.DEFAULT_STATE : "Hour" + (h % 12));
    }

    private static void observe(World world, Station at) {
        Instrument s = at.device;
        long target = BlockPos.offset(at.pos, at.front.opposite());
        s.reading = Reading.measure(world, x(target), y(target), z(target), at.front, s, true, at.input(world));
        if (s.value() > 0) {
            // Brief items crossing the lens remain visible for three tenths of a second.
            int steps = switch (s.reading.unit()) {
                case "block" -> 3;
                case "passing" -> 4;
                case "flowing" -> 1;
                default -> 6;
            };
            s.holdUntil = world.getTick() + Math.max(1, (steps * world.getTps() + 19) / 20);
        }
        s.output = world.getTick() < s.holdUntil ? 15 : 0;
        at.show(world, s.output > 0 ? "On" : Blocks.DEFAULT_STATE);
    }

    private static void bell(World world, Station at) {
        Instrument s = at.device;
        BellTravel.settle(world, at.pos, s);
        boolean high = at.input(world) > 0;
        if (high != s.high) {
            s.high = high;
            if (high) {
                ring(world, at);
            } else {
                at.save(world);
            }
        }
        s.output = world.getTick() < s.pulseUntil ? 15 : 0;
        s.reading = new Reading(s.count, "rings");
        if (world.getTick() >= s.holdUntil) {
            at.show(world, Blocks.DEFAULT_STATE);
        }
    }

    static void ring(World world, Station at) {
        Instrument s = at.device;
        if (s.count < Long.MAX_VALUE) {
            s.count++;
        }
        int x = x(at.pos), y = y(at.pos), z = z(at.pos);
        if ("Ringing".equals(Blocks.state(world, x, y, z))) {
            // An edge can arrive before the previous swing settles. Restart the existing
            // animation in place instead of briefly replacing the bell with an idle model.
            var module = BlockAnimationModule.get();
            if (module != null && (module.setBlockAnimationPhase(world.getChunkStore(), x, y, z, 0)
                    || module.setBlockAnimationSpeed(world.getChunkStore(), x, y, z, 1, 0))
                && BlockAnimations.afterChange(world, x, y, z)) {
                module.setBlockAnimationPhase(world.getChunkStore(), x, y, z, 0);
                BlockAnimations.afterChange(world, x, y, z);
            }
        } else {
            at.show(world, "Ringing");
        }
        s.holdUntil = world.getTick() + 12;
        s.pulseUntil = world.getTick() + Math.max(1, world.getTps());
        s.output = 15;
        at.save(world);
        InstrumentUse.sound(world, x, y, z, s.tone.sound);
        if (VEIL.equals(at.id)) VeilBell.ring(world, s, x, y, z);
    }

    private static void link(World world, Station at, Radio frame) {
        Instrument s = at.device;
        Direction side = s.port.side(at.front);
        int input = SignalInputs.level(world, x(at.pos), y(at.pos), z(at.pos), side);
        // Use the opposite port for control. A powered source must still reach the counter.
        boolean paused = SignalInputs.level(world, x(at.pos), y(at.pos), z(at.pos), side.opposite()) > 0;
        if (s.mode == Instrument.Mode.PLUGIN) {
            s.paused = paused;
            s.samplePublication(paused);
            if (s.reading != null) frame.publish(at.pos, s);
            at.show(world, s.reading == null ? Blocks.DEFAULT_STATE : "On");
            return;
        }
        if (paused) {
            s.paused = true;
            if (s.reading != null) frame.publish(at.pos, s);
            return;
        }
        if (s.paused) {
            s.paused = false;
            s.count = s.elapsed = s.throughput = 0;
            s.rate = null;
            s.high = input > 0;
            at.save(world);
        }
        if (s.mode == Instrument.Mode.STOPWATCH && s.elapsed < Long.MAX_VALUE) s.elapsed++;
        if ((input > 0) != s.high) {
            s.high = input > 0;
            if (s.high && s.count < Long.MAX_VALUE) {
                s.count++;
            }
            at.save(world);
        }
        long target = BlockPos.offset(at.pos, side);
        long previous = s.throughput;
        s.reading = Reading.measure(world, x(target), y(target), z(target), side.opposite(), s, false, input);
        if (previous != s.throughput) at.save(world);
        s.text = s.reading == null ? "" : DisplayText.render(s);
        if (s.reading != null) {
            frame.publish(at.pos, s);
        }
        at.show(world, s.reading == null ? Blocks.DEFAULT_STATE : "On");
    }

    static String setting(String id, Instrument s) {
        String channel = s.destination == null ? "Channel " + s.channel : "Display " + BlockPos.toString(s.destination);
        return switch (id) {
            case OUTFIT -> OutfitStand.describe(s);
            case STAND -> s.displayItem == null ? "Empty stand · F with a remote"
                : s.output > 0 ? "In use · Comparator 15" : "Ready · F empty-handed";
            case PLACARD -> s.displayItem == null ? "Item Placard · F to mount one sample"
                : "Display · " + s.displayItem.getItemId() + " · Crouch + F empty-handed to take";
            case SIGN -> s.sign.address().isEmpty() ? "Workshop Sign" : "Address · " + s.sign.address();
            case WIRELESS -> (s.receiving ? "Receive" : "Send") + " · " + s.frequency().label();
            case OBSERVER -> {
                var item = s.filter.isEmpty() ? null : Item.getAssetMap().getAsset(s.filter);
                String name = s.rule != null ? s.rule.describe() : item == null ? "Any" : Format.name(item, I18nModule.DEFAULT_LANGUAGE);
                yield s.mode.label + " · Filter " + name + " · Crouch + F to change reading";
            }
            case LINK -> (s.destination == null && !s.tuned ? "Choose a display or channel" : channel)
                + " · " + s.mode.label + (s.paused ? " · Paused" : "") + " · " + (s.line == 0 ? "Whole sign" : "Row " + s.line);
            case BELL, VEIL -> s.tone.label + " chime · F to ring · Wrench to tune";
            case BOARD -> s.twoLines ? channel + " · " + s.digits + " columns · Lines " + s.row + "–" + (s.row + 1)
                : channel + " · " + (s.digits / 2) + " × " + s.height + " · Row " + s.row + " · F to tune sign";
            case LAMP -> channel + " · " + s.colour + " · Lights at " + Format.number(Instrument.LIMITS[s.limit]);
            case CLOCK -> "Alarm " + Reading.two(s.alarm) + ":00 · Output below";
            case SURPRISE -> "Alarm " + Reading.two(s.alarm) + ":00 · Fire Essence · Bursts at noon or 18:31";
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
        if (SIGN.equals(id)) {
            for (String line : s.sign.lines()) if (!line.isBlank()) lines.add(line);
            return;
        }
        if (s.reading != null) {
            lines.add(s.reading.label() + (s.source == null ? "" : " · Link at " + BlockPos.toString(s.source)));
        }
        if (!s.text.isEmpty()) {
            lines.add(s.text.length() > 64 ? s.text.substring(0, 63) + "…" : s.text);
        }
        switch (id) {
            case WIRELESS -> lines.add((s.receiving ? "Output" : "Input") + " on all sides · Range " + com.hytaleinfinite.kinetic.KineticSettings.current().wirelessRange());
            case OBSERVER -> lines.add("Watching " + front.opposite() + " · Other sides " + s.output + " / 15");
            case LINK -> {
                if (!s.gauges.isEmpty()) lines.add("Gauge rows · " + s.gauges.size());
                lines.add("Source " + s.port.side(front) + (s.reading == null ? " unavailable" : " · Range " + com.hytaleinfinite.kinetic.KineticSettings.current().displayRange()));
                lines.add(Format.number(s.count) + " pulses · Wrench to reset");
            }
            case BELL, VEIL -> lines.add("Trigger " + front.opposite() + " · One-second output " + s.output + " / 15");
            case LAMP -> lines.add("Output " + s.output + " · Comparator " + s.lampLevel + " · Wrench toggles · Crouch + wrench for colour");
            case CLOCK, SURPRISE -> {
                lines.add(s.reading == null ? "Stopped · Drive the rear shaft" : "Alarm output " + s.output + " / 15");
                if (SURPRISE.equals(id)) lines.add(com.hytaleinfinite.kinetic.KineticSettings.current().clockBlockDamage()
                    ? "Blast radius 3 · Damages players and blocks" : "Blast radius 3 · Damages players · Blocks protected");
            }
            case BOARD, TUBE -> {
                if (!s.ink.isEmpty()) lines.add("Colour · " + s.ink.replace('_', ' '));
                if (s.glowing) lines.add("Glowing letters");
                if (!s.caption.isEmpty()) lines.add("Written here · F with an empty hand clears this row");
                else lines.add("F with a clipboard or address tag to write directly");
                if (BOARD.equals(id) && Math.abs(KineticNetworks.of(world).speed(x, y, z)) < 30) {
                    lines.add("Drive the rear cog at 30 RPM or faster");
                } else if (s.reading == null) {
                    lines.add("No Display Link on this channel within " + com.hytaleinfinite.kinetic.KineticSettings.current().displayRange() + " blocks");
                } else if (s.text.isEmpty() && s.digits < s.reading.digits()) {
                    lines.add("Scrolling · Extend the row to " + s.reading.digits() + " digits for a steady reading");
                }
            }
        }
    }
}
