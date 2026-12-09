package com.hytaleinfinite.api.tick;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.system.tick.TickingSystem;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import javax.annotation.Nonnull;

/** Once per tick of each world's block store, queues {@link WorldTicks} on the world's thread. */
public final class WorldTickSystem extends TickingSystem<ChunkStore> {
    @Override
    public void tick(float dt, int index, @Nonnull Store<ChunkStore> store) {
        World world = store.getExternalData().getWorld();
        world.execute(() -> WorldTicks.run(world));
    }
}
