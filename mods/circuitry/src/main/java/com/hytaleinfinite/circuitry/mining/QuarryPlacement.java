package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import javax.annotation.Nonnull;

/** A placed block is never virgin ground, even if a player replaces stone with the same stone. */
final class QuarryPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    QuarryPlacement() { super(PlaceBlockEvent.class); }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) {
            return;
        }
        var player = chunk.getComponent(index, PlayerRef.getComponentType());
        var world = store.getExternalData().getWorld();
        var item = event.getItemInHand();
        boolean laser = item != null && MiningMachines.LASER.equals(item.getBlockKey());
        world.execute(() -> {
            var at = event.getTargetBlock();
            if (event.isCancelled() || at == null) {
                return;
            }
            QuarryGround.protect(world, BlockPos.pack(at.x, at.y, at.z));
            if (laser && player != null) {
                var controller = MiningMachines.controller(world, at.x, at.y, at.z);
                var machine = MiningMachines.at(world, at.x, at.y, at.z);
                if (at.equals(controller) && machine != null && machine.kind() == MiningMachine.Kind.LASER
                        && machine.plan.owner == null) {
                    machine.plan.owner = player.getUuid();
                    BlockEntities.markChanged(world, at.x, at.y, at.z);
                }
            }
        });
    }
}
