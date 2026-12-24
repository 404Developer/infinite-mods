package com.hytaleinfinite.circuitry.storage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nonnull;

/** The block has an empty native drop list. A removed component supplies exactly one packed item. */
abstract class StorageTracker<T extends StorageBlock<T>> extends BlockTracker {
    private final ComponentType<ChunkStore, T> type;
    private final Codec<T> codec;
    private final StoragePlacement placements;

    StorageTracker(ComponentType<ChunkStore, T> type, Codec<T> codec, StoragePlacement placements) {
        super(type);
        this.type = type;
        this.codec = codec;
        this.placements = placements;
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason,
                              @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityAdded(ref, reason, store, buffer);
        T unit = buffer.getComponent(ref, type);
        if (unit == null) return;
        unit.detached = false;
        unit.dirty = true;
        if (reason != AddReason.SPAWN) return;
        var pos = BlockEntities.position(ref, buffer);
        if (pos == null) return;
        var world = buffer.getExternalData().getWorld();
        long target = BlockPos.pack(pos.x, pos.y, pos.z);
        if (StorageTransfer.moving(world, target)) return;
        var request = placements.take(world, pos);
        if (!IndustrialStorage.install(world, target, unit, codec)) {
            if (request == null || !unit.pristine() || !unit.item().equals(request.stack().getItemId())) return;
            T contents = IndustrialStorage.read(request.stack(), codec);
            if (contents == null || !request.commit(pos)) return;
            unit.copyFrom(contents);
        }
        var state = buffer.getComponent(ref, BlockModule.BlockStateInfo.getComponentType());
        if (state != null) state.markNeedsSaving();
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason,
                               @Nonnull Store<ChunkStore> store, @Nonnull CommandBuffer<ChunkStore> buffer) {
        super.onEntityRemove(ref, reason, store, buffer);
        T unit = buffer.getComponent(ref, type);
        if (unit == null || unit.detached) return;
        unit.detached = true;
        if (reason != RemoveReason.REMOVE) return;
        var pos = BlockEntities.position(ref, buffer);
        if (pos == null || StorageTransfer.moving(buffer.getExternalData().getWorld(), BlockPos.pack(pos.x, pos.y, pos.z))) return;
        var drop = unit.packed();
        var world = buffer.getExternalData().getWorld();
        ScatterOnBreak.release(world, pos, List.of(drop));
    }

    void tick(World world) {
        long[] positions = positions(world);
        // Overflow cascades have deterministic order even when adjoining chunks reload.
        if (type == IndustrialStorage.bulk) Arrays.sort(positions);
        for (long pos : positions) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var section = Blocks.sectionRef(world, x, y, z);
            if (section == null || section.getStore().getComponent(section, ChunkStore.REGISTRY.getNonTickingComponentType()) != null) {
                continue;
            }
            var unit = BlockEntities.get(type, world, x, y, z);
            if (unit != null && !unit.detached && unit.needsTick()) {
                unit.dirty = !Blocks.setState(world, x, y, z, unit.appearance(world, x, y, z));
            }
        }
    }
}
