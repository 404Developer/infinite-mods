package com.hytaleinfinite.api.world;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import java.util.function.BiConsumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Data blocks keep in their block entity. Call on the world's thread. */
public final class BlockEntities {
    private BlockEntities() {}

    /** The block's component of this type, or null if the block has none or isn't loaded. */
    @Nullable
    public static <T extends Component<ChunkStore>> T get(@Nonnull ComponentType<ChunkStore, T> type, @Nonnull World world, int x, int y, int z) {
        return BlockModule.getComponent(type, world, x, y, z);
    }

    /**
     * Where the block of a block entity is, or null if that isn't in the world itself: the game can
     * have grids of blocks that move about in it, with places of their own.
     */
    @Nullable
    public static Vector3i position(@Nonnull Ref<ChunkStore> entity, @Nonnull ComponentAccessor<ChunkStore> accessor) {
        BlockModule.BlockStateInfo info = accessor.getComponent(entity, BlockModule.BlockStateInfo.getComponentType());
        Vector3i pos = new Vector3i();
        if (info == null || !info.fillWorldPos(accessor, pos)) {
            return null;
        }
        ChunkGrid grid = ChunkGrid.getParentChunkGrid(accessor, info.getSectionRef());
        return grid == null || grid.isMainChunkGrid() ? pos : null;
    }

    /** Visits every loaded block entity that matches, on the world's thread and outside its systems. Only look: don't change blocks. */
    public static void visitLoaded(@Nonnull World world, @Nonnull Query<ChunkStore> query,
                                   @Nonnull BiConsumer<Ref<ChunkStore>, CommandBuffer<ChunkStore>> visit) {
        world.getChunkStore().getStore().forEachChunk(query, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) visit.accept(chunk.getReferenceTo(i), buffer);
        });
    }

    /** Tells the server the block's data changed, so its chunk is saved. */
    public static void markChanged(@Nonnull World world, int x, int y, int z) {
        BlockModule.BlockStateInfo info = BlockModule.getComponent(BlockModule.BlockStateInfo.getComponentType(), world, x, y, z);
        if (info != null) {
            info.markNeedsSaving();
        }
    }
}
