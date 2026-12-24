package com.hytaleinfinite.api.signal;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Map;
import javax.annotation.Nullable;

/** Outputs are sampled before the wiring driver settles and publishes any inputs for this step. */
public final class SignalOutputs {
    /** Directions are in world space. A null face broadcasts to all unmasked neighbours.
     * A strong output can additionally power a conducting block on its support side. */
    public record Output(int level, @Nullable Direction face, int excluded, @Nullable Direction support, int comparator) {
        /** A negative comparator reading leaves the physical output authoritative. */
        public Output(int level, @Nullable Direction face, int excluded, @Nullable Direction support) {
            this(level, face, excluded, support, -1);
        }

        public Output(int level, @Nullable Direction face) {
            this(level, face, 0, null);
        }

        public static Output except(int level, Direction target) {
            return new Output(level, null, 1 << target.ordinal(), null);
        }

        public boolean emits(Direction side) {
            return (face == null || face == side) && (excluded & (1 << side.ordinal())) == 0;
        }

        public Output {
            level = Math.clamp(level, 0, SignalInputs.MAX);
            comparator = Math.clamp(comparator, -1, SignalInputs.MAX);
        }
    }

    @FunctionalInterface
    public interface Source {
        /** Sample once per signal step on the world thread. Return the face even while off. */
        Output sample(World world, int x, int y, int z);
    }

    /** A sensor may own pending observations outside its saved block component. This
     * check is read-only. It never takes a new sample, advances time or consumes an event. */
    public interface Listener extends Source {
        /** Is this empty site or installed listener quiet, including its observation range? */
        boolean quiet(World world, int x, int y, int z);
    }

    private static final Map<String, Source> SOURCES = Registrations.table();

    private SignalOutputs() {}

    /** Register by base block ID. Each placed source needs a block entity for loading and removal. */
    public static void register(String block, Source source) {
        if (!Registrations.add(SOURCES, block, source)) {
            throw new IllegalArgumentException("Signal output already registered for " + block);
        }
    }

    @Nullable
    public static Source source(@Nullable BlockType type) {
        BlockType base = Blocks.withoutState(type);
        return base == null ? null : SOURCES.get(base.getId());
    }
}
