package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Wake a track on load or on passage. Idle loops need no per-segment timers or chunk scans. */
final class FieldLights extends RefSystem<ChunkStore> {
    private final Query<ChunkStore> query;
    private final Map<World, LongOpenHashSet> lit = Collections.synchronizedMap(new WeakHashMap<>());

    FieldLights(ComponentType<ChunkStore, FieldDetector> type) {
        query = Query.and(BlockModule.BlockStateInfo.getComponentType(), type);
    }

    @Override public Query<ChunkStore> getQuery() { return query; }

    @Override public void onEntityAdded(Ref<ChunkStore> ref, AddReason reason, Store<ChunkStore> store,
                                         CommandBuffer<ChunkStore> buffer) {
        var pos = BlockEntities.position(ref, buffer);
        if (pos != null) {
            wake(buffer.getExternalData().getWorld(), BlockPos.pack(pos.x, pos.y, pos.z));
        }
    }

    @Override public void onEntityRemove(Ref<ChunkStore> ref, RemoveReason reason, Store<ChunkStore> store,
                                          CommandBuffer<ChunkStore> buffer) {
        // The next tick discards unloaded positions without retaining their components or chunks.
    }

    void wake(World world, long pos) {
        lit.computeIfAbsent(world, w -> new LongOpenHashSet()).add(pos);
    }

    void tick(World world) {
        var active = lit.get(world);
        if (active == null || active.isEmpty()) {
            return;
        }
        for (long pos : active.toLongArray()) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var gate = Accelerators.trackAt(world, x, y, z);
            if (gate == null || !gate.fade(world, x, y, z)) {
                active.remove(pos);
            }
        }
    }
}
