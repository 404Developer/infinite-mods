package com.hytaleinfinite.api.tick;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;

/** Queue at most one outstanding simulation step per world, outside the block store write lock. */
public final class WorldTickSystem extends TickingSystem<ChunkStore> {
    // Under load the world task queue can span multiple physical frames. Replaying old steps in
    // a burst would advance machines repeatedly against the very same entity and spatial indexes.
    private final Set<ChunkStore> pending = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    @Override
    public void tick(float dt, int index, @Nonnull Store<ChunkStore> store) {
        // An existing world may be ticking while mods still load assets and connect their drivers.
        if (!HytaleServer.get().isBooted()) return;
        World world = store.getExternalData().getWorld();
        if (!pending.add(world.getChunkStore())) return;
        try {
            world.execute(() -> {
                try {
                    WorldTicks.run(world);
                } finally {
                    pending.remove(world.getChunkStore());
                }
            });
        } catch (RuntimeException rejected) {
            pending.remove(world.getChunkStore());
            throw rejected;
        }
    }
}
