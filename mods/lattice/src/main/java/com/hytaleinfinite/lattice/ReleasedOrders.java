package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.UUID;

/** Explicit cancellations survive a severed link and a server restart. Only IDs
 * cross the bridge. Neither the refund nor the provider's buffer is copied. */
final class ReleasedOrders implements Resource<ChunkStore> {
    private static ResourceType<ChunkStore,ReleasedOrders> type;
    private static final BuilderCodec<ReleasedOrders> CODEC=BuilderCodec.builder(ReleasedOrders.class,ReleasedOrders::new)
        .append(new KeyedCodec<>("Released",new ArrayCodec<>(Codec.UUID_STRING,UUID[]::new)),
            (r,v)->Collections.addAll(r.pending,v),ReleasedOrders::snapshot).add().build();
    private final LinkedHashSet<UUID> pending=new LinkedHashSet<>();

    static void setup(JavaPlugin plugin) {
        type=plugin.getChunkStoreRegistry().registerResource(ReleasedOrders.class,"LatticeReleasedOrders",CODEC);
    }

    static ReleasedOrders of(World world) {
        return world.getChunkStore().getStore().getResource(type);
    }

    // A removed provider may never acknowledge its order. Bound abandoned IDs
    // rather than retaining old worlds, chunks or live processor references.
    synchronized void release(UUID id) {
        pending.add(id);
        if (pending.size()>4096) pending.removeFirst();
    }

    synchronized boolean take(UUID id) { return pending.remove(id); }
    private synchronized UUID[] snapshot() { return pending.toArray(UUID[]::new); }

    @Override public synchronized ReleasedOrders clone() {
        var copy=new ReleasedOrders();
        copy.pending.addAll(pending);
        return copy;
    }
}
