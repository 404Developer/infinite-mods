package com.hytaleinfinite.circuitry;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.components.PlacedByInteractionComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;

/** Connected-block rules replace a bare line's entity when its visible arms change.
 * Carry the native builder only across that exact change of shape. */
final class LineOwners extends RefSystem<ChunkStore> {
    private static final Set<String> LINES = Set.of("Circuitry_Cable", "Circuitry_Advanced_Cable",
        "Circuitry_Ultimate_Cable", "Circuitry_Item_Pipe", "Circuitry_Fluid_Pipe");
    private final Query<ChunkStore> query = Query.or(EnergyCable.getComponentType(),
        ItemPipe.getComponentType(), FluidPipe.getComponentType());
    private final WorldCache<Lines> worlds = new WorldCache<>();

    private record Reshape(BlockType shape, long tick, UUID owner) {}
    private static final class Lines {
        final Long2ObjectOpenHashMap<BlockType> bases = new Long2ObjectOpenHashMap<>();
        final Long2ObjectOpenHashMap<Reshape> pending = new Long2ObjectOpenHashMap<>();
    }

    static void start(JavaPlugin plugin) {
        var tracker = new LineOwners();
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        WorldTicks.register(world -> {
            var lines = tracker.worlds.get(world);
            if (lines != null) lines.pending.clear();
        });
    }

    @Override public Query<ChunkStore> getQuery() { return query; }

    @Override public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        var at = BlockEntities.position(ref, buffer);
        if (at == null) return;
        var world = buffer.getExternalData().getWorld();
        var lines = worlds.computeIfAbsent(world, w -> new Lines());
        long pos = BlockPos.pack(at.x, at.y, at.z);
        var old = lines.pending.remove(pos);
        var shape = Blocks.type(world, at.x, at.y, at.z);
        var base = Blocks.withoutState(shape);
        if (base == null || !LINES.contains(base.getId())) return;
        lines.bases.put(pos, base);
        var type = PlacedByInteractionComponent.getComponentType();
        if (old == null || reason != AddReason.SPAWN || old.shape != shape || old.tick != world.getTick()
                || StorageTransfer.moving(world, pos) || buffer.getComponent(ref, type) != null) return;
        buffer.addComponent(ref, type, new PlacedByInteractionComponent(old.owner));
        buffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType()).markNeedsSaving();
    }

    @Override public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
            @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        var at = BlockEntities.position(ref, buffer);
        if (at == null) return;
        var world = buffer.getExternalData().getWorld();
        var lines = worlds.get(world);
        if (lines == null) return;
        long pos = BlockPos.pack(at.x, at.y, at.z);
        var base = lines.bases.remove(pos);
        lines.pending.remove(pos);
        if (base == null || reason != RemoveReason.REMOVE || StorageTransfer.moving(world, pos)) return;
        // At REMOVE the section already shows the destination. A real break shows air.
        var shape = Blocks.type(world, at.x, at.y, at.z);
        if (shape == null || !shape.isState() || Blocks.withoutState(shape) != base) return;
        var stamp = buffer.getComponent(ref, PlacedByInteractionComponent.getComponentType());
        if (stamp != null && stamp.getWhoPlacedUuid() != null)
            lines.pending.put(pos, new Reshape(shape, world.getTick(), stamp.getWhoPlacedUuid()));
    }
}
