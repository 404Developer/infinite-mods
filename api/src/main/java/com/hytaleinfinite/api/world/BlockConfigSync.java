package com.hytaleinfinite.api.world;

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
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * Keeps saved blocks in step with their JSON. A block's component is saved with its chunk,
 * settings included, so after an update a machine placed earlier would keep its old capacity or
 * rate. When such a block loads, this copies the settings from its block type again, leaving its
 * state (stored energy, progress) alone.
 *
 * <p>The server allows one system per class, so make a subclass for each component; an anonymous
 * one is enough: {@code new BlockConfigSync<>(type) {}}.
 */
public abstract class BlockConfigSync<T extends BlockConfigSync.Configurable<T>> extends RefSystem<ChunkStore> {
    /** A block component whose settings come from its block type's JSON. */
    public interface Configurable<T> extends Component<ChunkStore> {
        /** Copies the settings (not the state) from the block type's own copy of the component. */
        void copySettingsFrom(@Nonnull T template);
    }

    private final ComponentType<ChunkStore, T> type;
    private final Query<ChunkStore> query;

    protected BlockConfigSync(@Nonnull ComponentType<ChunkStore, T> type) {
        this.type = type;
        this.query = Query.and(BlockModule.BlockStateInfo.getComponentType(), type);
    }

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
        if (reason != AddReason.LOAD) {
            return; // Newly placed blocks were just copied from their type.
        }
        T instance = commandBuffer.getComponent(ref, type);
        BlockModule.BlockStateInfo info = commandBuffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
        if (instance == null || info == null) {
            return;
        }
        Vector3i pos = new Vector3i();
        if (!info.fillWorldPos(commandBuffer, pos)) {
            return;
        }
        World world = commandBuffer.getExternalData().getWorld();
        world.execute(() -> {
            T template = Blocks.template(Blocks.type(world, pos.x, pos.y, pos.z), type);
            if (template != null && template != instance) {
                instance.copySettingsFrom(template);
            }
        });
    }

    @Override
    public void onEntityRemove(
        @Nonnull Ref<ChunkStore> ref,
        @Nonnull RemoveReason reason,
        @Nonnull Store<ChunkStore> store,
        @Nonnull CommandBuffer<ChunkStore> commandBuffer
    ) {}
}
