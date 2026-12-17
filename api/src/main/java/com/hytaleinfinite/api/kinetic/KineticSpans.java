package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.LongList;
import java.util.HashMap;
import java.util.Map;

/** One-to-one drives. Both loaded endpoints must agree before a span can transmit power. */
public final class KineticSpans {
    @FunctionalInterface
    public interface Provider {
        /** Loaded peers in packed world coordinates. Mark both ends dirty when this changes. */
        LongList peers(World world, int x, int y, int z);
    }

    private record Registration(Provider provider, boolean corner) {}

    record Links(LongList peers, boolean corner) {
        static final Links NONE = new Links(LongList.of(), false);

        boolean accepts(Links other, boolean parallel) {
            return corner == other.corner && corner != parallel;
        }
    }

    private static final Map<String, Registration> PROVIDERS = new HashMap<>();

    private KineticSpans() {}

    public static void register(String block, Provider provider) {
        register(block, provider, false);
    }

    /** Mutually selected perpendicular shafts. Ordinary parallel spans remain independent. */
    public static void registerCorner(String block, Provider provider) {
        register(block, provider, true);
    }

    private static void register(String block, Provider provider, boolean corner) {
        if (PROVIDERS.putIfAbsent(block, new Registration(provider, corner)) != null)
            throw new IllegalArgumentException("Drive spans already registered for " + block);
    }

    static Links read(BlockType type, World world, int x, int y, int z) {
        var provider = PROVIDERS.get(Blocks.withoutState(type).getId());
        if (provider == null) return Links.NONE;
        var peers = provider.provider().peers(world, x, y, z);
        return peers.isEmpty() ? Links.NONE : new Links(peers, provider.corner());
    }
}
