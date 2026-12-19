package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import javax.annotation.Nullable;

/** The latch remembers which limit the reading last reached. Inversion only changes the output. */
public final class ThresholdSwitch implements Component<ChunkStore> {
    public enum Unit {
        PERCENT("%", Kind.AUTO, 25, 75), ITEMS(" items", Kind.ITEMS, 64, 128), STACKS(" stacks", Kind.ITEMS, 1, 2),
        BUCKETS(" buckets", Kind.FLUID, 1, 2), MB(" mB", Kind.FLUID, 1000, 2000);

        public final String suffix;
        public final Kind kind;
        public final int low, high;
        Unit(String suffix, Kind kind, int low, int high) {
            this.suffix = suffix;
            this.kind = kind;
            this.low = low;
            this.high = high;
        }

        public int limit() { return this == PERCENT ? 100 : 99_999; }
    }

    public static final String ID = "KineticThresholdSwitch";
    public static final int DEFAULT_LOW = 25;
    public static final int DEFAULT_HIGH = 75;
    static ComponentType<ChunkStore, ThresholdSwitch> type;

    public static final BuilderCodec<ThresholdSwitch> CODEC = BuilderCodec.builder(ThresholdSwitch.class, ThresholdSwitch::new)
        .documentation("Controls a signal with separate upper and lower limits.")
        .append(new KeyedCodec<>("Low", Codec.INTEGER), (s, v) -> s.low = v, ThresholdSwitch::low)
        .documentation("Value at or below which the latch clears.").add()
        .append(new KeyedCodec<>("High", Codec.INTEGER), (s, v) -> s.high = v, ThresholdSwitch::high)
        .documentation("Value at or above which the latch sets.").add()
        .append(new KeyedCodec<>("Inverted", Codec.BOOLEAN), (s, v) -> s.inverted = v, ThresholdSwitch::inverted)
        .documentation("Supply power while the latch is clear and attached.").add()
        .append(new KeyedCodec<>("Kind", new EnumCodec<>(Kind.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (s, v) -> s.kind = v, ThresholdSwitch::kind)
        .documentation("The measurement to watch, or Auto.").add()
        .append(new KeyedCodec<>("Units", new EnumCodec<>(Unit.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (s, v) -> s.unit = v, ThresholdSwitch::unit)
        .documentation("Percentage, item count, equivalent full stacks, buckets or millibuckets.").add()
        .append(new KeyedCodec<>("Sample", Codec.STRING), (s, v) -> s.sample = v, s -> s.sample)
        .documentation("Item type to count. Empty selects every type.").add()
        .append(new KeyedCodec<>("Liquid", Codec.STRING), (s, v) -> s.liquid = v, s -> s.liquid)
        .documentation("Liquid in a filled sample container.").add()
        .append(new KeyedCodec<>("Rule", HandlingFilter.CODEC), (s, v) -> s.rule = v, s -> s.rule)
        .documentation("Copied list or attribute rule.").add()
        .append(new KeyedCodec<>("Latched", Codec.BOOLEAN), (s, v) -> s.latched = v, ThresholdSwitch::latched)
        .documentation("Last crossing, before inversion.").add()
        .afterDecode(s -> s.configure(s.low, s.high, s.inverted, s.kind, s.unit))
        .build();

    private int low = DEFAULT_LOW;
    private int high = DEFAULT_HIGH;
    private boolean inverted;
    private Kind kind = Kind.AUTO;
    private Unit unit = Unit.PERCENT;
    private String sample = "", liquid = "";
    @Nullable private HandlingFilter rule;
    private boolean latched;
    @Nullable private Reading reading;

    @Nullable
    public static ThresholdSwitch at(World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public int low() { return low; }
    public int high() { return high; }
    public boolean inverted() { return inverted; }
    public Kind kind() { return kind; }
    public Unit unit() { return unit; }
    public boolean latched() { return latched; }
    @Nullable public Reading reading() { return reading; }
    public boolean powered() { return reading != null && latched != inverted; }

    public boolean filter(@Nullable ItemStack held) {
        var rule = RoutingTools.card(held) ? HandlingFilter.read(held) : null;
        if (rule != null && !rule.ready()) return false;
        this.rule = rule;
        sample = rule != null || ItemStack.isEmpty(held) ? "" : held.getItemId();
        var drain = sample.isEmpty() ? null : LiquidMeasure.drain(held);
        liquid = drain == null ? "" : drain.liquid();
        if (unit == Unit.PERCENT && filtered() && kind != Kind.FLUID) {
            kind = liquid.isEmpty() ? Kind.ITEMS : Kind.FLUID;
        }
        latched = false;
        return true;
    }

    @Nullable public ItemStack example() {
        if (rule != null) return rule.card();
        if (sample.isEmpty()) return null;
        if (FluidContainers.SAMPLE.equals(sample) && !liquid.isEmpty()) {
            return FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), liquid);
        }
        return new ItemStack(sample);
    }

    public boolean filtered() { return rule != null || !sample.isEmpty(); }

    public String description(String language) {
        if (rule != null) return rule.describe();
        if (sample.isEmpty()) return "All";
        if (kind == Kind.FLUID && !liquid.isEmpty()) return FluidContainers.name(liquid);
        var item = Item.getAssetMap().getAsset(sample);
        return item == null ? sample : Format.name(item, language);
    }

    private boolean accepts(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (rule != null ? rule.accepts(stack) : sample.isEmpty() || sample.equals(stack.getItemId()));
    }

    private boolean accepts(String id) {
        if (rule == null) return sample.isEmpty() || id.equals(liquid);
        var filled = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), id);
        return filled != null && rule.accepts(filled);
    }

    @Nullable
    Reading measure(World world, int x, int y, int z, Direction side) {
        if (unit == Unit.PERCENT && (!filtered() || kind != Kind.ITEMS && kind != Kind.FLUID)) {
            return SignalReadings.read(world, x, y, z, kind);
        }
        if (kind == Kind.FLUID) {
            long total = 0, capacity = 0;
            for (var port : FluidLookup.findAll(world, x, y, z, side)) {
                if (port.amount() > 0 && accepts(port.fluid())) total += port.amount();
                capacity += port.capacity();
            }
            if (capacity <= 0) return null;
            double divisor = unit == Unit.BUCKETS ? FluidContainers.VOLUME : 1;
            return new Reading(Kind.FLUID, total / divisor, capacity / divisor);
        }

        var gauge = SignalReadings.read(world, x, y, z, Kind.ITEMS);
        double[] sum = new double[2];
        if (!WorkshopContents.visit(world, x, y, z, side, stack -> {
            if (accepts(stack)) {
                sum[0] += stack.getQuantity();
                sum[1] += (double) stack.getQuantity() / Math.max(1, stack.getItem().getMaxStack());
            }
        })) return null;
        if (unit == Unit.ITEMS) return new Reading(Kind.ITEMS, sum[0], high);
        double capacity = gauge == null ? high : gauge.capacity();
        return new Reading(Kind.ITEMS, sum[1], capacity);
    }

    private double value() { return reading == null ? 0 : unit == Unit.PERCENT ? reading.fraction() : reading.amount(); }
    public boolean above() { return value() >= (unit == Unit.PERCENT ? high / 100.0 : high); }
    public boolean below() { return value() <= (unit == Unit.PERCENT ? low / 100.0 : low); }

    public String amountText() {
        if (unit == Unit.PERCENT || reading == null) return percentText();
        double amount = reading.amount();
        if (amount > 999_999) return "999999+";
        if (amount == Math.floor(amount)) return Long.toString((long) amount);
        double floor = Math.floor(amount * 1000) / 1000;
        if (floor == 0) return "<0.001";
        if (floor == low && amount > low) return ">" + low;
        return java.math.BigDecimal.valueOf(floor).stripTrailingZeros().toPlainString();
    }

    /** Do not show a limit as reached just because the gauge rounded towards it. */
    public String percentText() {
        if (reading == null) {
            return "—";
        }
        int percent = reading.percent();
        if (percent == high && reading.fraction() < high / 100.0) {
            return "<" + high + "%";
        }
        if (percent == low && reading.fraction() > low / 100.0) {
            return ">" + low + "%";
        }
        return percent + "%";
    }

    public void configure(int low, int high, boolean inverted, Kind kind) {
        configure(low, high, inverted, kind, Unit.PERCENT);
    }

    public void configure(int low, int high, boolean inverted, Kind kind, Unit unit) {
        if (unit == null) unit = Unit.PERCENT;
        if (unit != this.unit) latched = false;
        this.unit = unit;
        this.low = Math.clamp(low, 0, unit.limit() - 1);
        this.high = Math.clamp(high, this.low + 1, unit.limit());
        this.inverted = inverted;
        this.kind = unit != Unit.PERCENT ? unit.kind : kind == null ? Kind.AUTO : kind;
    }

    /** Return whether the saved latch changed. A temporarily unloaded neighbour must not erase it. */
    boolean update(@Nullable Reading next, boolean loaded) {
        boolean before = latched;
        reading = next;
        if (next == null) {
            latched = !loaded && before;
        } else if (above()) {
            latched = true;
        } else if (below()) {
            latched = false;
        }
        return before != latched;
    }

    @Override
    public ThresholdSwitch clone() {
        ThresholdSwitch copy = new ThresholdSwitch();
        copyInto(copy);
        return copy;
    }

    public void copyInto(ThresholdSwitch copy) {
        copy.configure(low, high, inverted, kind, unit);
        copy.sample = sample;
        copy.liquid = liquid;
        copy.rule = rule;
        copy.latched = latched;
        copy.reading = reading;
    }
}
