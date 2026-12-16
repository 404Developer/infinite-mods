package com.hytaleinfinite.api.world;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nonnull;

/** Forward completed main-world breaks to the same listeners as programmatic replacements. */
public final class BlockBreaks extends EntityEventSystem<EntityStore, BreakBlockEvent> {
    public BlockBreaks() {
        super(BreakBlockEvent.class);
    }

    @Override
    public Query<EntityStore> getQuery() {
        return Query.any();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
        if (!event.getChunkGrid().isMainChunkGrid()) return;
        // Other handlers can still cancel or retarget this break.
        buffer.run(after -> {
            var target = event.getTargetBlock();
            if (!event.isCancelled() && target != null) {
                Blocks.replaced(after.getExternalData().getWorld(), BlockPos.pack(target.x, target.y, target.z));
            }
        });
    }
}
