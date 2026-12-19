package com.hytaleinfinite.api.world;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
import javax.annotation.Nullable;

/**
 * Runtime state owned by one instance of a world. World equality compares names, so a weak map
 * keyed by World can return a stopped instance's networks for a fresh load of the same save.
 * Chunk stores are unique per load. The returned values still belong to their own world thread.
 */
public final class WorldCache<V> {
    private final Map<ChunkStore, V> entries = new WeakHashMap<>();

    @Nullable public synchronized V get(World world) {
        return entries.get(world.getChunkStore());
    }

    public synchronized V getOrDefault(World world, V fallback) {
        return entries.getOrDefault(world.getChunkStore(), fallback);
    }

    public synchronized V computeIfAbsent(World world, Function<World, V> create) {
        var existing = get(world);
        if (existing != null) return existing;
        var value = create.apply(world);
        if (value != null) put(world, value);
        return value;
    }

    @Nullable public synchronized V put(World world, V value) {
        var store = world.getChunkStore();
        // Some values retain the world they simulate. Clear stopped instances when adding a new one.
        if (!entries.containsKey(store)) entries.keySet().removeIf(key -> !key.getWorld().isAlive());
        return entries.put(store, value);
    }

    @Nullable public synchronized V remove(World world) {
        return entries.remove(world.getChunkStore());
    }

    public synchronized void forEach(BiConsumer<World, V> visit) {
        entries.forEach((key, value) -> visit.accept(key.getWorld(), value));
    }
}
