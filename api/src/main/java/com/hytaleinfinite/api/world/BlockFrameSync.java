package com.hytaleinfinite.api.world;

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
 * Shows players who are sent a chunk later the frames its blocks are held at (see
 * {@link BlockFrames}): the chunk doesn't say.
 */
final class BlockFrameSync extends ChunkStore.LoadPacketDataQuerySystem {
    private final Query<ChunkStore> query = BlockModule.BlockStateInfo.getComponentType();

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
        Vector3i pos = BlockEntities.position(chunk.getReferenceTo(index), commandBuffer);
        if (pos != null) {
            BlockFrames.of(commandBuffer.getExternalData().getWorld()).sent(pos.x, pos.y, pos.z);
        }
    }
}
