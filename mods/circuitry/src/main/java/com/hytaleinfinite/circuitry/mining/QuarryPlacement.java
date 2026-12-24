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
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FieldContacts;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Record the placer of the actual controller, without starting it or transferring a run. */
final class QuarryPlacement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    QuarryPlacement() { super(PlaceBlockEvent.class); }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        if (event.isCancelled() || !event.getChunkGrid().isMainChunkGrid() || event.getTargetBlock() == null) {
            return;
        }
        var player = chunk.getComponent(index, PlayerRef.getComponentType());
        var owner = player == null ? null : player.getUuid();
        var world = store.getExternalData().getWorld();
        var item = event.getItemInHand();
        boolean laser = item != null && MiningMachines.LASER.equals(item.getBlockKey());
        var requested = new Vector3i(event.getTargetBlock());
        FieldContacts.afterPlacement(world, event, () -> {
            var at = event.getTargetBlock();
            if (event.isCancelled() || at == null) {
                return;
            }
            var placed = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
            if (placed == null || Blocks.isClear(placed)) return;
            QuarryGround.protect(world, BlockPos.pack(at.x, at.y, at.z));
            if (laser && owner != null && requested.equals(at) && MiningMachines.LASER.equals(placed.getId())) {
                var controller = MiningMachines.controller(world, at.x, at.y, at.z);
                var machine = MiningMachines.at(world, at.x, at.y, at.z);
                if (at.equals(controller) && machine != null && machine.kind() == MiningMachine.Kind.LASER
                        && machine.plan.owner == null) {
                    machine.plan.owner = owner;
                    BlockEntities.markChanged(world, at.x, at.y, at.z);
                }
            }
        });
    }
}
