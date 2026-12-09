package com.hytaleinfinite.api.world;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Data blocks keep in their block entity. Call on the world's thread. */
public final class BlockEntities {
    private BlockEntities() {}

    /** The block's component of this type, or null if the block has none or isn't loaded. */
    @Nullable
    public static <T extends Component<ChunkStore>> T get(@Nonnull ComponentType<ChunkStore, T> type, @Nonnull World world, int x, int y, int z) {
        return BlockModule.getComponent(type, world, x, y, z);
    }

    /** Tells the server the block's data changed, so its chunk is saved. */
    public static void markChanged(@Nonnull World world, int x, int y, int z) {
        BlockModule.BlockStateInfo info = BlockModule.getComponent(BlockModule.BlockStateInfo.getComponentType(), world, x, y, z);
        if (info != null) {
            info.markNeedsSaving();
        }
    }
}
