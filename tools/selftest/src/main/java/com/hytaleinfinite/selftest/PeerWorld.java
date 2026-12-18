package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.tick.WorldTicks;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Pin one section on the second world's own tick thread for the lifetime of a two-world trial. */
final class PeerWorld {
    private PeerWorld() {}

    static CompletableFuture<Boolean> prepare(World other, int x, int y, int z, BooleanSupplier build) {
        var loaded = other.getChunkStore().getChunkSectionReferenceAtBlockAsync(x, y, z);
        return loaded.thenApplyAsync(ref -> {
            if (ref == null) return false;
            var store = ref.getStore();
            var section = store.getComponent(ref, ChunkSection.getComponentType());
            var chunk = other.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(x, z), WorldChunk.getComponentType());
            chunk.addKeepLoaded();
            section.addKeepLoaded();
            WorldTicks.register(w -> {
                if (w != other || !ref.isValid()) return;
                section.resetActiveTimer();
                var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
                if (store.getComponent(ref, sleeping) != null) store.tryRemoveComponent(ref, sleeping);
            });
            return build.getAsBoolean();
        }, other);
    }
}
