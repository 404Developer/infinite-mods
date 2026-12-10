package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Tells the networks when kinetic blocks appear and disappear. */
public final class KineticSystem extends RefSystem<ChunkStore> {
    private final Query<ChunkStore> query =
        Query.and(BlockModule.BlockStateInfo.getComponentType(), KineticBlock.getComponentType());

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
        Vector3i pos = position(ref, commandBuffer);
        if (pos != null) {
            KineticNetworks networks = KineticNetworks.of(world(commandBuffer));
            // A new block entity shows nothing yet: its solve must send it everything, even when it
            // replaced an identical block within this tick (a builder's paste, or a section waking)
            // and so finds its network just as it was. What its place showed is kept, so the
            // network carries on from the angle it stood at.
            networks.markFresh(pos.x, pos.y, pos.z);
        }
    }

    @Override
    public void onEntityRemove(
        @Nonnull Ref<ChunkStore> ref,
        @Nonnull RemoveReason reason,
        @Nonnull Store<ChunkStore> store,
        @Nonnull CommandBuffer<ChunkStore> commandBuffer
    ) {
        Vector3i pos = position(ref, commandBuffer);
        if (pos == null) {
            return;
        }
        KineticNetworks networks = KineticNetworks.of(world(commandBuffer));
        if (reason == RemoveReason.UNLOAD) {
            // Its section unloaded, or went to sleep with no player near: kept until its chunk is
            // gone, so if it only slept it carries on from the angle it stood at.
            networks.park(pos.x, pos.y, pos.z);
        } else {
            networks.markDirtyAround(pos.x, pos.y, pos.z);
        }
    }

    private static World world(CommandBuffer<ChunkStore> commandBuffer) {
        return commandBuffer.getExternalData().getWorld();
    }

    private static Vector3i position(Ref<ChunkStore> ref, CommandBuffer<ChunkStore> commandBuffer) {
        BlockModule.BlockStateInfo info = commandBuffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
        if (info == null) {
            return null;
        }
        Vector3i pos = new Vector3i();
        return info.fillWorldPos(commandBuffer, pos) ? pos : null;
    }
}
