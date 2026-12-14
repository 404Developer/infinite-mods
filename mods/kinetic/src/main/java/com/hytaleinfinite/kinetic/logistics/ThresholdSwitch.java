package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.signal.SignalReadings.Reading;
import com.hytaleinfinite.api.world.BlockEntities;
import javax.annotation.Nullable;

/** The latch remembers which limit the reading last reached. Inversion only changes the output. */
public final class ThresholdSwitch implements Component<ChunkStore> {
    public static final String ID = "KineticThresholdSwitch";
    public static final int DEFAULT_LOW = 25;
    public static final int DEFAULT_HIGH = 75;
    static ComponentType<ChunkStore, ThresholdSwitch> type;

    public static final BuilderCodec<ThresholdSwitch> CODEC = BuilderCodec.builder(ThresholdSwitch.class, ThresholdSwitch::new)
        .documentation("Controls a signal with separate upper and lower limits.")
        .append(new KeyedCodec<>("Low", Codec.INTEGER), (s, v) -> s.low = v, ThresholdSwitch::low)
        .documentation("Percentage at or below which the latch clears.").add()
        .append(new KeyedCodec<>("High", Codec.INTEGER), (s, v) -> s.high = v, ThresholdSwitch::high)
        .documentation("Percentage at or above which the latch sets.").add()
        .append(new KeyedCodec<>("Inverted", Codec.BOOLEAN), (s, v) -> s.inverted = v, ThresholdSwitch::inverted)
        .documentation("Supply power while the latch is clear and attached.").add()
        .append(new KeyedCodec<>("Kind", new EnumCodec<>(Kind.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (s, v) -> s.kind = v, ThresholdSwitch::kind)
        .documentation("The measurement to watch, or Auto.").add()
        .append(new KeyedCodec<>("Latched", Codec.BOOLEAN), (s, v) -> s.latched = v, ThresholdSwitch::latched)
        .documentation("Last crossing, before inversion.").add()
        .afterDecode(s -> s.configure(s.low, s.high, s.inverted, s.kind))
        .build();

    private int low = DEFAULT_LOW;
    private int high = DEFAULT_HIGH;
    private boolean inverted;
    private Kind kind = Kind.AUTO;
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
    public boolean latched() { return latched; }
    @Nullable public Reading reading() { return reading; }
    public boolean powered() { return reading != null && latched != inverted; }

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
        this.low = Math.clamp(low, 0, 99);
        this.high = Math.clamp(high, this.low + 1, 100);
        this.inverted = inverted;
        this.kind = kind == null ? Kind.AUTO : kind;
    }

    /** Return whether the saved latch changed. A temporarily unloaded neighbour must not erase it. */
    boolean update(@Nullable Reading next, boolean loaded) {
        boolean before = latched;
        reading = next;
        if (next == null) {
            latched = !loaded && before;
        } else if (next.fraction() >= high / 100.0) {
            latched = true;
        } else if (next.fraction() <= low / 100.0) {
            latched = false;
        }
        return before != latched;
    }

    @Override
    public ThresholdSwitch clone() {
        ThresholdSwitch copy = new ThresholdSwitch();
        copy.configure(low, high, inverted, kind);
        copy.latched = latched;
        copy.reading = reading;
        return copy;
    }
}
