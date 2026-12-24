package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.tick.WorldTicks;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Pin one section on the second world's own tick thread for the lifetime of a two-world trial. */
final class PeerWorld {
    private PeerWorld() {}

    /**
     * Poll on the peer's clock without blocking either world or queuing multiple reads.
     * Return null while waiting. A true or false verdict ends the trial, so an extraction
     * or other final check made at that transition is never retried.
     */
    static void await(SelfTest test, World peer, int ticks, Supplier<Boolean> probe, Consumer<Boolean> done) {
        class Poll {
            CompletableFuture<Boolean> read = CompletableFuture.completedFuture(null);
            boolean resolved() {
                if (!read.isDone()) return false;
                if (read.getNow(null) != null) return true;
                read = CompletableFuture.supplyAsync(probe, peer);
                return false;
            }
        }
        var poll = new Poll();
        test.when(poll::resolved, ticks, () -> {
            // On timeout a queued peer read must not extract from a later trial.
            if (!poll.read.isDone()) poll.read.cancel(false);
            done.accept(!poll.read.isCancelled() && Boolean.TRUE.equals(poll.read.getNow(null)));
        });
    }

    static CompletableFuture<Boolean> prepare(World other, int x, int y, int z, BooleanSupplier build) {
        var loaded = other.getChunkStore().getChunkSectionReferenceAtBlockAsync(x, y, z);
        return loaded.thenApplyAsync(ref -> {
            if (ref == null || !ref.isValid()) return false;
            var store = ref.getStore();
            var section = store.getComponent(ref, ChunkSection.getComponentType());
            var chunk = other.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(x, z), WorldChunk.getComponentType());
            chunk.addKeepLoaded();
            section.addKeepLoaded();
            Runnable wake = () -> {
                section.resetActiveTimer();
                var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
                if (store.getComponent(ref, sleeping) != null) store.tryRemoveComponent(ref, sleeping);
            };
            // The caller can place a paid block in this same step, before any tick listener runs.
            wake.run();
            WorldTicks.register(w -> {
                if (w == other && ref.isValid()) wake.run();
            });
            return build.getAsBoolean();
        }, other);
    }
}
