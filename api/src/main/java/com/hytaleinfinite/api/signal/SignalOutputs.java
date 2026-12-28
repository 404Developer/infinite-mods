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
    /** A value snapshot allows the driver to notice a channel change even at the same scalar level. */
    public record Channels(int down, int up, int north, int south, int west, int east) {
        int toward(Direction side) {
            return switch (side) {
                case DOWN -> down;
                case UP -> up;
                case NORTH -> north;
                case SOUTH -> south;
                case WEST -> west;
                case EAST -> east;
            } & 0xffff;
        }
    }

    /** Directions are in world space. A null face broadcasts to all unmasked neighbours.
     * A strong output can additionally power a conducting block on its support side. */
    public record Output(int level, @Nullable Direction face, int excluded, @Nullable Direction support, int comparator,
                         int faceLevels, @Nullable Channels channels) {
        public Output(int level, @Nullable Direction face, int excluded, @Nullable Direction support, int comparator,
                      int faceLevels) {
            this(level, face, excluded, support, comparator, faceLevels, null);
        }

        /** The six masks use world direction order, white at bit zero through black at bit fifteen. */
        public Output withBundled(int[] masks) {
            if (masks.length != 6) throw new IllegalArgumentException("Expected six bundled outputs");
            return new Output(level, face, excluded, support, comparator, faceLevels,
                new Channels(masks[0], masks[1], masks[2], masks[3], masks[4], masks[5]));
        }

        /** A negative value means that the block has no bundled terminal on this face. */
        public int bundled(Direction side) {
            return channels == null || !emits(side) ? -1 : channels.toward(side);
        }

        public Output(int level, @Nullable Direction face, int excluded, @Nullable Direction support, int comparator) {
            this(level, face, excluded, support, comparator, -1);
        }

        /** Six independent four-bit outputs packed in world Direction order. */
        public static Output sided(int levels) {
            int peak = 0;
            for (Direction side : Direction.ALL) peak = Math.max(peak, (levels >>> (4 * side.ordinal())) & 15);
            return new Output(peak, null, 0, null, -1, levels & 0xffffff);
        }

        public int toward(Direction side) {
            if (!emits(side)) return 0;
            return faceLevels < 0 ? level : (faceLevels >>> (4 * side.ordinal())) & 15;
        }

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
