package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nonnull;

/** Detect player building without treating a signal's own changing model as a vibration. */
final class SensorBuilding {
    private SensorBuilding() {}

    static final class Place extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Place() { super(PlaceBlockEvent.class); }

        @Override
        public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            var target = event.getTargetBlock();
            if (target == null || event.isCancelled() || !event.getChunkGrid().isMainChunkGrid()) {
                return;
            }
            Sensors.building(store.getExternalData().getWorld(), BlockPos.pack(target.x, target.y, target.z));
            if (com.hytaleinfinite.api.kinetic.KineticPlacement.planned(event)) return;
            ItemStack item = event.getItemInHand();
            String key = ItemStack.isEmpty(item) ? null : item.getBlockKey();
            if (key != null && Blocks.template(BlockType.getAssetMap().getAsset(key), SignalSensor.type) != null) {
                HeadRotation head = chunk.getComponent(index, HeadRotation.getComponentType());
                if (head != null) {
                    var look = head.getDirection();
                    event.setRotation(SignalPlacement.along(look.x(), look.z()));
                }
            }
        }
    }

    static final class Break extends EntityEventSystem<EntityStore, BreakBlockEvent> {
        Break() { super(BreakBlockEvent.class); }

        @Override
        public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BreakBlockEvent event) {
            var target = event.getTargetBlock();
            if (target != null && !event.isCancelled() && event.getChunkGrid().isMainChunkGrid()) {
                Sensors.building(store.getExternalData().getWorld(), BlockPos.pack(target.x, target.y, target.z));
            }
        }
    }
}
