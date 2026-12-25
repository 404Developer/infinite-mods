package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Arrays;
import javax.annotation.Nullable;

/** Saved connections, settings and clocks. A filter stores only an item ID. */
public final class SignalSensor implements Component<ChunkStore> {
    static ComponentType<ChunkStore, SignalSensor> type;
    static final int MAX_LINKS = 4;
    private static final long[] NONE = {};
    public static final BuilderCodec<SignalSensor> CODEC = BuilderCodec.builder(SignalSensor.class, SignalSensor::new)
        .documentation("Signal terminals and sensors with saved timing and filter settings.")
        .append(new KeyedCodec<>("Mounted", Codec.BOOLEAN), (s, v) -> s.mounted = v, s -> s.mounted)
        .documentation("This terminal has a floor and detaches if the floor is removed.").add()
        .append(new KeyedCodec<>("Sources", Codec.LONG_ARRAY), (s, v) -> s.sources = links(v), s -> s.sources)
        .documentation("The other ends of incoming spans. Both ends must agree.").add()
        .append(new KeyedCodec<>("Targets", Codec.LONG_ARRAY), (s, v) -> s.targets = links(v), s -> s.targets)
        .documentation("The other ends of outgoing spans.").add()
        .append(new KeyedCodec<>("Setting", Codec.INTEGER), (s, v) -> s.setting = Math.clamp(v, 0, 4), s -> s.setting)
        .documentation("Relay delay, trigger group or storage event.").add()
        .append(new KeyedCodec<>("Boost", Codec.BOOLEAN), (s, v) -> s.boost = v, s -> s.boost)
        .documentation("Raise any nonzero relay signal to full strength.").add()
        .append(new KeyedCodec<>("Filter", Codec.STRING), (s, v) -> s.filter = v, s -> s.filter)
        .documentation("Optional item to count.").add()
        .append(new KeyedCodec<>("Pipeline", Codec.INTEGER), (s, v) -> s.pending = v, s -> s.pending)
        .documentation("Up to eight queued four-bit samples, soonest first.").add()
        .append(new KeyedCodec<>("Level", Codec.INTEGER), (s, v) -> s.level = Math.clamp(v, 0, 15), s -> s.level)
        .documentation("Last output, including an active pulse.").add()
        .append(new KeyedCodec<>("Hold", Codec.INTEGER), (s, v) -> s.hold = Math.clamp(v, 0, 30), s -> s.hold)
        .documentation("Steps remaining before release.").add()
        .append(new KeyedCodec<>("Travel", Codec.INTEGER), (s, v) -> s.travel = Math.clamp(v, 0, 8), s -> s.travel)
        .documentation("Travel time left before a vibration arrives.").add()
        .append(new KeyedCodec<>("Echo", Codec.INTEGER), (s, v) -> s.echo = Math.clamp(v, 0, 15), s -> s.echo)
        .documentation("Strength of the vibration in flight.").add()
        .append(new KeyedCodec<>("Cooldown", Codec.INTEGER), (s, v) -> s.cooldown = Math.clamp(v, 0, 10), s -> s.cooldown)
        .documentation("Quiet time after a vibration.").add()
        .append(new KeyedCodec<>("Tone", Codec.INTEGER), (s, v) -> s.tone = Math.clamp(v, 0, 15), s -> s.tone)
        .documentation("What the vibration was, as a comparator reads it.").add()
        .build();

    boolean mounted;
    long[] sources = NONE;
    long[] targets = NONE;
    int setting;
    boolean boost;
    String filter = "";
    int pending;
    int level;
    int hold;
    int travel;
    int echo;
    int cooldown;
    int tone;
    // The strength aimed at a listener. It hears only vibrations of that number, or every one at zero.
    int tuned;

    // The first reading after load or replacement establishes a baseline, never an event.
    @Nullable ItemContainerBlock chest;
    long count;
    int blocked;
    int sleeping;
    // A reloaded or replaced listener must complete its own first live sample.
    long observed = Long.MIN_VALUE;
    // When a listener last noted everything near it, and for which setting.
    long surveyed = Long.MIN_VALUE;
    int surveyedFor;

    @Nullable
    public static SignalSensor at(World world, int x, int y, int z) {
        return Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable
    static SignalSensor at(World world, long pos) {
        return at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    private static long[] links(long[] values) {
        return Arrays.stream(values).distinct().limit(MAX_LINKS).sorted().toArray();
    }

    public int connections() { return sources.length + targets.length; }
    public int delay() { return 1 << (setting & 3); }
    public boolean boosted() { return boost; }
    public String filter() { return filter; }
    public int level() { return level; }
    public int remaining() { return hold; }
    public int travel() { return travel; }
    public int cooldown() { return cooldown; }
    public int nextOutput() { return pending & 15; }

    boolean has(long pos, boolean outgoing) {
        return Arrays.binarySearch(outgoing ? targets : sources, pos) >= 0;
    }

    void link(long pos, boolean outgoing, boolean add) {
        long[] values = outgoing ? targets : sources;
        if (add) {
            values = Arrays.copyOf(values, values.length + 1);
            values[values.length - 1] = pos;
            Arrays.sort(values);
        } else {
            values = Arrays.stream(values).filter(v -> v != pos).toArray();
        }
        if (outgoing) {
            targets = values;
        } else {
            sources = values;
        }
    }

    void reset() {
        pending = level = hold = travel = echo = cooldown = tone = 0;
        chest = null;
        count = 0;
    }

    /** Shift even a single-step high or low through intact, including at the longest delay. */
    void enqueue(int input) {
        int next = boost && input > 0 ? 15 : input;
        pending = (pending >>> 4) | (next << (4 * (delay() - 1)));
    }

    void pulse(int strength, int duration) {
        level = strength;
        hold = duration;
    }

    void release() {
        if (hold == 0 || --hold == 0) {
            level = 0;
        }
    }

    /** Only the clocks change during a step. Skip chunk writes for steady signals. */
    long clocks() {
        return ((long) tone << 56) | (Integer.toUnsignedLong(pending) << 24) | (level << 20) | (hold << 15)
            | (travel << 10) | (echo << 5) | cooldown;
    }

    @Override
    public SignalSensor clone() {
        SignalSensor copy = new SignalSensor();
        copy.mounted = mounted;
        copy.sources = sources.clone();
        copy.targets = targets.clone();
        copy.setting = setting;
        copy.boost = boost;
        copy.filter = filter;
        copy.pending = pending;
        copy.level = level;
        copy.hold = hold;
        copy.travel = travel;
        copy.echo = echo;
        copy.cooldown = cooldown;
        copy.tone = tone;
        return copy;
    }
}
