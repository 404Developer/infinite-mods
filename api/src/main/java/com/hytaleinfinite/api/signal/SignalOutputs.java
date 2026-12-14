package com.hytaleinfinite.api.signal;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

/** Outputs are sampled before the wiring driver settles and publishes any inputs for this step. */
public final class SignalOutputs {
    /** Face is in world space. A null face broadcasts to all six neighbours. */
    public record Output(int level, @Nullable Direction face) {
        public Output {
            level = Math.clamp(level, 0, SignalInputs.MAX);
        }
    }

    @FunctionalInterface
    public interface Source {
        /** Sample once per signal step on the world thread. Return the face even while off. */
        Output sample(World world, int x, int y, int z);
    }

    private static final Map<String, Source> SOURCES = new HashMap<>();

    private SignalOutputs() {}

    /** Register by base block ID. Each placed source needs a block entity for loading and removal. */
    public static void register(String block, Source source) {
        if (SOURCES.putIfAbsent(block, source) != null) {
            throw new IllegalArgumentException("Signal output already registered for " + block);
        }
    }

    @Nullable
    public static Source source(@Nullable BlockType type) {
        BlockType base = Blocks.withoutState(type);
        return base == null ? null : SOURCES.get(base.getId());
    }
}
