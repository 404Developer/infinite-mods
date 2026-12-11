package com.hytaleinfinite.api.assembly;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * Tells {@link Assemblies} when blocks with a component come and go. The server allows one system
 * per class: there's a subclass for machines, and one for parts.
 */
abstract class AssemblySystem<T extends Component<ChunkStore>> extends RefSystem<ChunkStore> {
    private final Query<ChunkStore> query;

    AssemblySystem(@Nonnull ComponentType<ChunkStore, T> type) {
        this.query = Query.and(BlockModule.BlockStateInfo.getComponentType(), type);
    }

    /** A block has come, or gone: been placed or broken, or woken or fallen asleep. */
    protected abstract void changed(Assemblies assemblies, long pos, boolean there);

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
        tell(ref, commandBuffer, true);
    }

    @Override
    public void onEntityRemove(
        @Nonnull Ref<ChunkStore> ref,
        @Nonnull RemoveReason reason,
        @Nonnull Store<ChunkStore> store,
        @Nonnull CommandBuffer<ChunkStore> commandBuffer
    ) {
        tell(ref, commandBuffer, false);
    }

    private void tell(Ref<ChunkStore> ref, CommandBuffer<ChunkStore> commandBuffer, boolean there) {
        Vector3i pos = BlockEntities.position(ref, commandBuffer);
        if (pos != null) {
            changed(Assemblies.of(commandBuffer.getExternalData().getWorld()), BlockPos.pack(pos.x, pos.y, pos.z), there);
        }
    }
}
