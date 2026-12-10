package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.protocol.ToClientPacket;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * Keeps turning blocks in step for players who are sent their chunk later: arriving in the world,
 * or coming back into range. The chunk tells their game how fast each block turns but not where it
 * has got to, so each kinetic block in it has its angle sent again on the next tick.
 */
final class KineticChunkSync extends ChunkStore.LoadPacketDataQuerySystem {
    private final Query<ChunkStore> query =
        Query.and(BlockModule.BlockStateInfo.getComponentType(), KineticBlock.getComponentType());

    @Override
    public Query<ChunkStore> getQuery() {
        return query;
    }

    @Override
    public void fetch(
        int index,
        @Nonnull ArchetypeChunk<ChunkStore> chunk,
        @Nonnull Store<ChunkStore> store,
        @Nonnull CommandBuffer<ChunkStore> commandBuffer,
        @Nonnull PlayerRef player,
        @Nonnull List<ToClientPacket> packets
    ) {
        BlockModule.BlockStateInfo info = chunk.getComponent(index, BlockModule.BlockStateInfo.getComponentType());
        if (info == null) {
            return;
        }
        Vector3i pos = new Vector3i();
        if (info.fillWorldPos(commandBuffer, pos)) {
            KineticNetworks.of(commandBuffer.getExternalData().getWorld()).refreshLater(pos.x, pos.y, pos.z);
        }
    }
}
