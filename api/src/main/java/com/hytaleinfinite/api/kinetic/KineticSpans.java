package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.LongList;
import java.util.HashMap;
import java.util.Map;

/** Long-distance, one-to-one drives. Both loaded endpoints must agree before a span can transmit power. */
public final class KineticSpans {
    @FunctionalInterface
    public interface Provider {
        /** Loaded peers in packed world coordinates. Mark both ends dirty when this changes. */
        LongList peers(World world, int x, int y, int z);
    }

    private static final Map<String, Provider> PROVIDERS = new HashMap<>();

    private KineticSpans() {}

    public static void register(String block, Provider provider) {
        if (PROVIDERS.putIfAbsent(block, provider) != null)
            throw new IllegalArgumentException("Drive spans already registered for " + block);
    }

    static LongList read(BlockType type, World world, int x, int y, int z) {
        var provider = PROVIDERS.get(Blocks.withoutState(type).getId());
        return provider == null ? LongList.of() : provider.peers(world, x, y, z);
    }
}
