package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import javax.annotation.Nonnull;

/** A moving support holds the actual building block until the cabin docks. */
final class CabinBreakGuard extends EntityEventSystem<EntityStore, BreakBlockEvent> {
    CabinBreakGuard() { super(BreakBlockEvent.class); }

    @Override
    public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
        var pos = event.getTargetBlock();
        if (pos == null || event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) {
            return;
        }
        var world = store.getExternalData().getWorld();
        if (ElevatorStop.original(world, BlockPos.pack(pos.x, pos.y, pos.z)).isEmpty()) {
            return;
        }
        event.setCancelled(true);
        PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
        if (player != null) {
            player.sendMessage(Message.translation("kinetic.elevator.movingBlock"));
        }
    }
}
