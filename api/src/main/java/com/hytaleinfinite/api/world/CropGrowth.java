package com.hytaleinfinite.api.world;

import com.hypixel.hytale.server.core.universe.world.World;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;

/** Resolve a crop's stage set immediately before a machine previews or applies growth.
 * The owning mod may reject the site (null), or select a different set after a soil change. */
public final class CropGrowth {
    private CropGrowth() {}

    @FunctionalInterface
    public interface Rule {
        @Nullable String stageSet(World world, int x, int y, int z, String crop);
    }

    private static final Map<String,Rule> RULES = new ConcurrentHashMap<>();

    public static Runnable register(Collection<String> crops, Rule rule) {
        var keys = java.util.List.copyOf(crops);
        for (String crop : keys) RULES.put(crop, rule);
        return () -> keys.forEach(crop -> RULES.remove(crop, rule));
    }

    @Nullable
    public static String stageSet(World world, int x, int y, int z, String crop, @Nullable String fallback) {
        Rule rule = RULES.get(crop);
        return rule == null ? fallback : rule.stageSet(world, x, y, z, crop);
    }
}
