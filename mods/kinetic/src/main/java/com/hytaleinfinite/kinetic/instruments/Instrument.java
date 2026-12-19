package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.GaugeRoute;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess;
import java.util.List;
import javax.annotation.Nullable;

/** Only the settings, counter and latch travel with a saved block. Radio reception is always live. */
public final class Instrument implements Component<ChunkStore> {
    public enum Mode {
        AUTO("Automatic"), ITEMS("Item count"), FLUID("Fluid amount"), ENERGY("Energy"),
        RPM("Speed"), STRESS("Stress load"), ACTIVITY("Machine activity"), FILL("Fullness"),
        SIGNAL("Signal strength"), PULSES("Pulse count"), TEXT("Message"),
        ITEM_LIST("Stock list"), FLUID_LIST("Fluids"), NAMES("Line items"), ADDRESS("Address"),
        LOAD("Load %"), CAPACITY("Capacity"), FREE("Free SU"), STRESS_BAR("Load bar"),
        BOILER("Boiler"), GAUGE("Gauge"), STOPWATCH("Timer"),
        PASSED("Through"), PER_SECOND("Items/sec"), PER_MINUTE("Items/min"), PER_HOUR("Items/hr"),
        ARRIVALS("Arrivals"), TRAIN_STATUS("Train"), PASSING("Passing"),
        FLOOR("Floor"), SEATED("Seats"), TUBES("Tubes"), NOTES("Notes"),
        DEATHS("Deaths"), SCORES("Scores"), ARCANE("Arcane power"), GAUGE_ROW("Gauge row"), FLOOR_CODE("Floor code"),
        PLUGIN("Plugin"), RUNE_LEVEL("Rune level");

        final String label;

        Mode(String label) { this.label = label; }

        boolean rate() {
            return this == PASSED || this == PER_SECOND || this == PER_MINUTE || this == PER_HOUR;
        }

        Mode next(boolean observer) {
            int count = observer ? PULSES.ordinal() : values().length;
            return values()[(ordinal() + 1) % count];
        }
    }

    enum Colour { Auto, Red, Amber, Green, Blue, Latch }

    /** Relative to the person looking at the link. A rotated link keeps its choice of port. */
    public enum Port {
        REAR, ABOVE, BELOW, LEFT, RIGHT, FRONT;

        Direction side(Direction front) {
            return switch (this) {
                case REAR -> front.opposite();
                case ABOVE -> Direction.UP;
                case BELOW -> Direction.DOWN;
                case LEFT -> Direction.of(-front.dz, 0, front.dx);
                case RIGHT -> Direction.of(front.dz, 0, -front.dx);
                case FRONT -> front;
            };
        }
    }

    public enum Tone {
        LOW("Low", "SFX_Kinetic_Chime_Low"), MIDDLE("Middle", "SFX_Kinetic_Chime"), HIGH("High", "SFX_Kinetic_Chime_High");

        final String label;
        final String sound;

        Tone(String label, String sound) {
            this.label = label;
            this.sound = sound;
        }
    }

    static final int[] LIMITS = {1, 5, 10, 15, 25, 50, 75, 100, 500, 1000, 10000};
    static final int CHANNELS = 16;
    public static final int MESSAGE_LIMIT = DisplayText.LIMIT;
    static ComponentType<ChunkStore, Instrument> type;
    static final String ID = "KineticInstrument";

    public static final BuilderCodec<Instrument> CODEC = BuilderCodec.builder(Instrument.class, Instrument::new)
        .documentation("Settings of one wireless control, sensor, display, lamp, clock or bell.")
        .append(new KeyedCodec<>("Frequency", Codec.STRING),
            (s, v) -> s.pair = Frequency.read(v), s -> s.pair == null ? null : s.pair.code())
        .documentation("An ordered pair of item identifiers on a wireless link.").add()
        .append(new KeyedCodec<>("DisplayTarget", Codec.LONG), (s, v) -> s.destination = v, s -> s.destination)
        .documentation("Specific board or tube cell, overriding numbered broadcast.").add()
        .append(new KeyedCodec<>("Channel", Codec.INTEGER), (s, v) -> {
            s.channel = Math.clamp(v, 1, CHANNELS);
            s.tuned = true;
        }, s -> s.tuned || s.channel != 1 ? s.channel : null)
        .documentation("Wireless or display channel. The two networks are separate.").add()
        .append(new KeyedCodec<>("Receiving", Codec.BOOLEAN), (s, v) -> s.receiving = v, s -> s.receiving)
        .documentation("A receiving link emits a signal on every face.").add()
        .append(new KeyedCodec<>("Mode", new EnumCodec<>(Mode.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (s, v) -> s.mode = v, s -> s.mode)
        .documentation("Quantity measured by an observer or display link.").add()
        .append(new KeyedCodec<>("GaugeRows", new ArrayCodec<>(GaugeRoute.Watch.CODEC, n -> {
            if (n > DisplayText.LINES) throw new IllegalArgumentException("Too many gauge rows");
            return new GaugeRoute.Watch[n];
        })), (s, v) -> s.gauges = List.of(v), s -> s.gauges.isEmpty() ? null : s.gauges.toArray(GaugeRoute.Watch[]::new))
        .documentation("Ordered Factory Gauge rows for this display.").add()
        .append(new KeyedCodec<>("Filter", Codec.STRING), (s, v) -> s.filter = v, s -> s.filter)
        .documentation("Observed item or block ID. No copies of the item are stored.").add()
        .append(new KeyedCodec<>("Rule", HandlingFilter.CODEC), (s, v) -> s.rule = v, s -> s.rule)
        .documentation("The list or attribute rule from a filter card.").add()
        .append(new KeyedCodec<>("Limit", Codec.INTEGER), (s, v) -> s.limit = Math.clamp(v, 0, LIMITS.length - 1), s -> s.limit)
        .documentation("Index of the lamp's minimum reading.").add()
        .append(new KeyedCodec<>("Colour", new EnumCodec<>(Colour.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (s, v) -> s.colour = v, s -> s.colour)
        .documentation("Lamp colour, automatic range or latching bank.").add()
        .append(new KeyedCodec<>("Alarm", Codec.INTEGER), (s, v) -> s.alarm = Math.clamp(v, 0, 23), s -> s.alarm)
        .documentation("World hour during which the clock supplies a signal.").add()
        .append(new KeyedCodec<>("Count", Codec.LONG), (s, v) -> s.count = Math.max(0, v), s -> s.count)
        .documentation("Total rising edges counted by the link.").add()
        .append(new KeyedCodec<>("Throughput", Codec.LONG), (s, v) -> s.throughput = Math.max(0, v), s -> s.throughput)
        .documentation("Number of matching items that crossed the measured gate since reset.").add()
        .append(new KeyedCodec<>("High", Codec.BOOLEAN), (s, v) -> s.high = v, s -> s.high)
        .documentation("Last sampled level to prevent a second count on reload.").add()
        .append(new KeyedCodec<>("Latched", Codec.BOOLEAN), (s, v) -> s.latched = v, s -> s.latched)
        .documentation("Whether this lamp is selected in its bank.").add()
        .append(new KeyedCodec<>("Port", new EnumCodec<>(Port.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (s, v) -> s.port = v, s -> s.port)
        .documentation("Selected source relative to the front of a display link.").add()
        .append(new KeyedCodec<>("Line", Codec.INTEGER), (s, v) -> s.line = Math.clamp(v, 0, DisplayText.LINES), s -> s.line)
        .documentation("Board row counted from the top. Zero addresses the whole sign.").add()
        .append(new KeyedCodec<>("Caption", Codec.STRING), (s, v) -> s.caption = DisplayText.clean(v), s -> s.caption)
        .documentation("Board lettering with optional reading and line breaks.").add()
        .append(new KeyedCodec<>("LitCaption", Codec.STRING), (s, v) -> s.litCaption = DisplayText.clean(v), s -> s.litCaption)
        .documentation("Alternate lettering for a positive reading or live signal.").add()
        .append(new KeyedCodec<>("TwoLines", Codec.BOOLEAN), (s, v) -> s.twoLines = v,
            s -> s.twoLines).documentation("Four characters across and two rows per board.").add()
        .append(new KeyedCodec<>("LowerInk", Codec.STRING), (s, v) -> s.lowerInk = DisplayInk.clean(v),
            s -> s.lowerInk.isEmpty() ? null : s.lowerInk).documentation("Wool colour on the lower line.").add()
        .append(new KeyedCodec<>("LowerGlow", Codec.BOOLEAN), (s, v) -> s.lowerGlow = v,
            s -> s.lowerGlow).documentation("Bright lower line.").add()
        .append(new KeyedCodec<>("LowerCaption", Codec.STRING), (s, v) -> s.lowerCaption = DisplayText.clean(v),
            s -> s.lowerCaption.isEmpty() ? null : s.lowerCaption).documentation("Manual text on the lower line.").add()
        .append(new KeyedCodec<>("Glowing", Codec.BOOLEAN), (s, v) -> s.glowing = v,
            s -> s.glowing).documentation("Bright lettering on the board.").add()
        .append(new KeyedCodec<>("Ink", Codec.STRING), (s, v) -> s.ink = DisplayInk.clean(v),
            s -> s.ink.isEmpty() ? null : s.ink).documentation("Wool colour of the readout.").add()
        .append(new KeyedCodec<>("DisplayItem", ItemStack.CODEC),
            (s, v) -> s.displayItem = ItemStack.isEmpty(v) ? null : v.withQuantity(1), s -> s.displayItem)
        .documentation("The real sample installed in an item placard.").add()
        .append(new KeyedCodec<>("Outfit", new ArrayCodec<>(ItemStack.CODEC, n -> {
            if (n > 4) throw new IllegalArgumentException("Too many armor pieces");
            return new ItemStack[n];
        })), (s, v) -> s.outfit = List.of(v), s -> s.outfit.isEmpty() ? null : s.outfit.toArray(ItemStack[]::new))
        .documentation("Equipped armor in retrieval order.").add()
        .append(new KeyedCodec<>("SignText", Codec.STRING), (s, v) -> s.sign = WorkshopSign.read(v),
            s -> s.sign == WorkshopSign.EMPTY ? null : s.sign.save())
        .documentation("Four workshop sign lines and an optional stamped address.").add()
        .append(new KeyedCodec<>("Tone", new EnumCodec<>(Tone.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (s, v) -> s.tone = v, s -> s.tone)
        .documentation("Pitch of a workshop bell.").add()
        .build();

    @Nullable Long destination;
    @Nullable Frequency pair;
    int channel = 1;
    // A receiver can listen immediately. Only a deliberately programmed link may broadcast.
    // A saved channel, including channel one from older worlds, is an existing programme.
    boolean tuned;
    boolean receiving;
    Mode mode = Mode.AUTO;
    String filter = "";
    List<GaugeRoute.Watch> gauges = List.of();
    @Nullable HandlingFilter rule;
    int limit;
    Colour colour = Colour.Auto;
    int alarm = 12;
    long count;
    boolean high;
    boolean latched;
    Port port = Port.REAR;
    int line;
    boolean twoLines;
    String lowerInk = "";
    boolean lowerGlow;
    String lowerCaption = "";
    boolean glowing;
    String ink = "";
    String caption = "";
    String litCaption = "";
    Tone tone = Tone.MIDDLE;
    @Nullable ItemStack displayItem;
    List<ItemStack> outfit = List.of();
    int placardSteps;
    WorkshopSign sign = WorkshopSign.EMPTY;

    // Rebuilt on the world thread. Probe reads these without ever stepping the circuit.
    int output;
    int lampMask;
    int lampLevel;
    boolean selectLamp;
    // A receiver drains only contiguous live frames. No queued taps travel with a saved or moved block.
    int pendingTaps;
    long nextTapTick;
    long sampleBy;
    long holdUntil;
    long pulseUntil;
    @Nullable BellTravel.Sample travel;
    long veilReady;
    long clockMinute = Long.MIN_VALUE;
    long nextTickSound;
    boolean tock;
    int song;
    long elapsed;
    long throughput;
    @Nullable ItemRate rate;
    boolean paused;
    @Nullable Reading reading;
    @Nullable private WorkshopAccess.Publication latest;
    @Nullable private WorkshopAccess.Publication displayed;

    public boolean accept(WorkshopAccess.Publication sample) {
        if (mode != Mode.PLUGIN || sample == null || !sample.valid(this)) return false;
        latest = sample;
        return true;
    }

    void clearPublication() {
        latest = displayed = null;
        reading = null;
        text = "";
    }

    /** Pause holds the original sample only until its own expiry, even when new samples arrive. */
    void samplePublication(boolean hold) {
        if (latest != null && !latest.valid(this)) latest = null;
        if (displayed != null && displayed != latest && !displayed.valid(this)) displayed = null;
        boolean changed = latest != displayed;
        if (!hold) displayed = latest;
        if (displayed == null) {
            reading = null;
            text = "";
        } else if (!hold) {
            if (changed || reading == null) {
                reading = new Reading(displayed.value, "plugin", DisplayText.clean(displayed.lines));
            }
            text = DisplayText.render(this);
        }
    }

    @Nullable Long source;
    int digits;
    int row;
    int height;
    String text = "";
    String flap = "";
    long flippingUntil;
    long clackAfter;

    @Nullable
    public static Instrument at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable public Long destination() { return destination; }
    public Frequency frequency() { return pair == null ? Frequency.numbered(channel) : pair; }
    public boolean receiving() { return receiving; }
    public int channel() { return channel; }
    public boolean tuned() { return tuned; }
    public int output() { return output; }
    public long value() { return reading == null ? -1 : reading.value(); }
    public Mode mode() { return mode; }
    public long count() { return count; }
    public long nextSurvey() { return veilReady; }
    public int alarm() { return alarm; }
    public boolean observe(Mode source, @Nullable ItemStack example) {
        if (source == null || source.ordinal() >= Mode.PULSES.ordinal()) return false;
        var card = RoutingTools.card(example) ? HandlingFilter.read(example) : null;
        if (card != null && !card.ready()) return false;
        rule = card;
        filter = card != null || ItemStack.isEmpty(example) ? "" : example.getItemId();
        mode = source;
        holdUntil = 0;
        output = 0;
        return true;
    }

    public String filter() { return filter; }
    public int gaugeRows() { return gauges.size(); }
    @Nullable public HandlingFilter rule() { return rule; }
    public Port port() { return port; }
    public int line() { return line; }
    public boolean twoLines() { return twoLines; }
    public String lowerInk() { return lowerInk; }
    public boolean lowerGlow() { return lowerGlow; }
    public String lowerCaption() { return lowerCaption; }
    public boolean glowing() { return glowing; }
    public String ink() { return ink; }
    public String caption() { return caption; }
    public String litCaption() { return litCaption; }
    public String text() { return text; }
    public Tone tone() { return tone; }
    public String chime() { return tone.sound; }
    public List<ItemStack> outfit() { return outfit; }
    @Nullable public ItemStack displayItem() { return displayItem; }

    /** The mover has already reserved this exact item in a detached copy. */
    public boolean detachDisplay(@Nullable ItemStack expected) {
        if (!java.util.Objects.equals(displayItem, expected)) return false;
        displayItem = null;
        return true;
    }
    public WorkshopSign sign() { return sign; }
    public int row() { return row; }
    public int height() { return height; }

    static int tune(int channel, boolean previous) {
        return 1 + Math.floorMod(channel - 1 + (previous ? -1 : 1), CHANNELS);
    }

    @Override
    public Instrument clone() {
        Instrument copy = new Instrument();
        copyInto(copy, java.util.Map.of());
        return copy;
    }

    public void copyInto(Instrument copy, java.util.Map<Long, Long> destinations) {
        copy.channel = channel;
        copy.tuned = tuned;
        copy.destination = destination == null ? null : destinations.getOrDefault(destination, destination);
        copy.pair = pair;
        copy.receiving = receiving;
        copy.mode = mode;
        copy.filter = filter;
        copy.gauges = gauges;
        copy.rule = rule;
        copy.limit = limit;
        copy.colour = colour;
        copy.alarm = alarm;
        copy.count = count;
        copy.high = high;
        copy.latched = latched;
        copy.port = port;
        copy.line = line;
        copy.twoLines = twoLines;
        copy.lowerInk = lowerInk;
        copy.lowerGlow = lowerGlow;
        copy.lowerCaption = lowerCaption;
        copy.glowing = glowing;
        copy.ink = ink;
        copy.caption = caption;
        copy.litCaption = litCaption;
        copy.tone = tone;
        copy.sign = sign;
        copy.displayItem = displayItem;
        copy.outfit = outfit;
        copy.placardSteps = placardSteps;
        copy.output = output;
        copy.lampMask = lampMask;
        copy.lampLevel = lampLevel;
        copy.selectLamp = selectLamp;
        copy.holdUntil = holdUntil;
        copy.pulseUntil = pulseUntil;
        copy.travel = travel;
        copy.veilReady = veilReady;
        copy.clockMinute = clockMinute;
        copy.nextTickSound = nextTickSound;
        copy.tock = tock;
        copy.song = song;
        copy.elapsed = elapsed;
        copy.throughput = throughput;
        copy.rate = rate == null ? null : rate.copy();
        copy.paused = paused;
        copy.latest = copy.displayed = null;
        copy.reading = mode == Mode.PLUGIN ? null : reading;
        copy.source = source;
        copy.digits = digits;
        copy.row = row;
        copy.height = height;
        copy.text = mode == Mode.PLUGIN ? "" : text;
        copy.flap = flap;
        copy.flippingUntil = flippingUntil;
        copy.clackAfter = clackAfter;
    }
}
