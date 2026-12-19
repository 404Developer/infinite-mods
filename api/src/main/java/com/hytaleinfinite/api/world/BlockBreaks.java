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
    private static final ScopedValue<BreakBlockEvent> CONSULTING = ScopedValue.newInstance();

    /** Ask the ordinary protection listeners before a future edit, without reporting a completed break. */
    public static void consult(com.hypixel.hytale.component.Ref<EntityStore> player, BreakBlockEvent event) {
        ScopedValue.where(CONSULTING, event).run(() -> player.getStore().invoke(player, event));
    }

    public static boolean consulting(BreakBlockEvent event) {
        return CONSULTING.isBound() && CONSULTING.get() == event;
    }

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
        if (consulting(event) || !event.getChunkGrid().isMainChunkGrid()) return;
        // Other handlers can still cancel or retarget this break.
        buffer.run(after -> {
            var target = event.getTargetBlock();
            if (!event.isCancelled() && target != null) {
                Blocks.replaced(after.getExternalData().getWorld(), BlockPos.pack(target.x, target.y, target.z));
            }
        });
    }
}
