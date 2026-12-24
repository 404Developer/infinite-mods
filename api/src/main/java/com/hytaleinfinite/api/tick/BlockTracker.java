package com.hytaleinfinite.api.tick;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * Keeps the positions of every loaded block with a given component, per world, so a mod can run
 * its machines each tick without scanning chunks. Register it as a chunk-store system in your
 * plugin's start, then loop with {@link #positions(World)} from a {@link WorldTicks} handler.
 *
 * <p>The server allows one system per class, so make a subclass for each component; an anonymous
 * one is enough: {@code new BlockTracker(type) {}}.
 */
public abstract class BlockTracker extends RefSystem<ChunkStore> {
    private final Query<ChunkStore> query;
    private final WorldCache<LongOpenHashSet> worlds = new WorldCache<>();
    /** Made on a running server, by a mod that was just reloaded. It isn't told about blocks loaded before it. */
    private final boolean late = HytaleServer.get().isBooted();
    private final WorldCache<Boolean> caughtUp = new WorldCache<>();

    protected BlockTracker(@Nonnull ComponentType<ChunkStore, ? extends Component<ChunkStore>> type) {
        this.query = Query.and(BlockModule.BlockStateInfo.getComponentType(), type);
    }

    @Override
    public Query<ChunkStore> getQuery() {
        return query;
    }

    /** The packed positions (see {@link BlockPos}) of the tracked blocks in a world: a copy, safe to change blocks while looping. */
    @Nonnull
    public long[] positions(@Nonnull World world) {
        if (late && caughtUp.get(world) == null && world.isInThread()) {
            caughtUp.put(world, true);
            BlockEntities.visitLoaded(world, query,
                (ref, buffer) -> onEntityAdded(ref, AddReason.LOAD, world.getChunkStore().getStore(), buffer));
        }
        LongOpenHashSet set = worlds.get(world);
        return set == null ? new long[0] : set.toLongArray();
    }

    @Override
    public void onEntityAdded(
        @Nonnull Ref<ChunkStore> ref,
        @Nonnull AddReason reason,
        @Nonnull Store<ChunkStore> store,
        @Nonnull CommandBuffer<ChunkStore> commandBuffer
    ) {
        Vector3i pos = BlockEntities.position(ref, commandBuffer);
        if (pos != null) {
            World world = commandBuffer.getExternalData().getWorld();
            worlds.computeIfAbsent(world, w -> new LongOpenHashSet()).add(BlockPos.pack(pos.x, pos.y, pos.z));
        }
    }

    @Override
    public void onEntityRemove(
        @Nonnull Ref<ChunkStore> ref,
        @Nonnull RemoveReason reason,
        @Nonnull Store<ChunkStore> store,
        @Nonnull CommandBuffer<ChunkStore> commandBuffer
    ) {
        Vector3i pos = BlockEntities.position(ref, commandBuffer);
        if (pos != null) {
            LongOpenHashSet set = worlds.get(commandBuffer.getExternalData().getWorld());
            if (set != null) {
                set.remove(BlockPos.pack(pos.x, pos.y, pos.z));
            }
        }
    }
}
