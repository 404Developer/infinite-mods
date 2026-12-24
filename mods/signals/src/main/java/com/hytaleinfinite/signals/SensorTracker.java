package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.function.LongPredicate;
import javax.annotation.Nonnull;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Keep local searches independent of sensors elsewhere in the world. Updates follow
 * the block entity, including placement or removal since the last signal tick. */
final class SensorTracker extends BlockTracker {
    private final WorldCache<Long2ObjectOpenHashMap<LongOpenHashSet>> sections = new WorldCache<>();

    SensorTracker() {
        super(SignalSensor.type);
    }

    private static long section(int x, int y, int z) {
        return pack(ChunkUtil.chunkCoordinate(x), ChunkUtil.chunkCoordinate(y), ChunkUtil.chunkCoordinate(z));
    }

    @Override public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityAdded(ref, reason, store, buffer);
        var at = BlockEntities.position(ref, buffer);
        if (at == null) return;
        var index = sections.computeIfAbsent(buffer.getExternalData().getWorld(), w -> new Long2ObjectOpenHashMap<>());
        index.computeIfAbsent(section(at.x, at.y, at.z), key -> new LongOpenHashSet()).add(pack(at.x, at.y, at.z));
    }

    @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityRemove(ref, reason, store, buffer);
        var at = BlockEntities.position(ref, buffer);
        var index = sections.get(buffer.getExternalData().getWorld());
        if (index == null || at == null) return;
        long key = section(at.x, at.y, at.z);
        var cells = index.get(key);
        if (cells != null && cells.remove(pack(at.x, at.y, at.z)) && cells.isEmpty()) index.remove(key);
    }

    /** The predicate is read-only, on the world thread. */
    boolean anyWithin(World world, long center, int range, LongPredicate check) {
        var index = sections.get(world);
        if (index == null || index.isEmpty()) return false;
        long low = section(x(center) - range, y(center) - range, z(center) - range);
        long high = section(x(center) + range, y(center) + range, z(center) + range);
        for (int i = x(low); i <= x(high); i++) {
            for (int j = y(low); j <= y(high); j++) {
                for (int k = z(low); k <= z(high); k++) {
                    var cells = index.get(pack(i, j, k));
                    if (cells == null) continue;
                    for (var it = cells.iterator(); it.hasNext();) {
                        long at = it.nextLong();
                        int dx = x(at) - x(center), dy = y(at) - y(center), dz = z(at) - z(center);
                        if (dx * dx + dy * dy + dz * dz <= range * range && check.test(at)) return true;
                    }
                }
            }
        }
        return false;
    }
}
