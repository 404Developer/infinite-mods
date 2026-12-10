package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Tells the cables when blocks with a block entity, cables and machines among them, come and go. */
public final class CableSystem extends RefSystem<ChunkStore> {
    private final Query<ChunkStore> query = BlockModule.BlockStateInfo.getComponentType();

    @Override
    public Query<ChunkStore> getQuery() {
        return query;
    }

    @Override
    public void onEntityAdded(
        @Nonnull Ref<ChunkStore> ref,
        @Nonnull AddReason reason,
        @Nonnull Store<ChunkStore> store,
        @Nonnull CommandBuffer<ChunkStore> commandBuffer
    ) {
        Vector3i pos = BlockEntities.position(ref, commandBuffer);
        if (pos == null) {
            return;
        }
        EnergyNetworks networks = EnergyNetworks.of(commandBuffer.getExternalData().getWorld());
        EnergyCable cable = commandBuffer.getComponent(ref, EnergyCable.getComponentType());
        if (cable != null && reason == AddReason.SPAWN) {
            networks.placed(pos.x, pos.y, pos.z, cable);
        }
        networks.refresh(pos.x, pos.y, pos.z);
    }

    @Override
    public void onEntityRemove(
        @Nonnull Ref<ChunkStore> ref,
        @Nonnull RemoveReason reason,
        @Nonnull Store<ChunkStore> store,
        @Nonnull CommandBuffer<ChunkStore> commandBuffer
    ) {
        Vector3i pos = BlockEntities.position(ref, commandBuffer);
        if (pos == null) {
            return;
        }
        EnergyNetworks networks = EnergyNetworks.of(commandBuffer.getExternalData().getWorld());
        EnergyCable cable = commandBuffer.getComponent(ref, EnergyCable.getComponentType());
        if (cable != null && reason == RemoveReason.REMOVE) {
            networks.removed(pos.x, pos.y, pos.z, cable);
        }
        networks.refresh(pos.x, pos.y, pos.z);
    }
}
