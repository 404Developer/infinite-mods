package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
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

/** Track placements and removals, including machines added beside wires already in the world. */
final class SignalSystem extends RefSystem<ChunkStore> {
    @Nonnull
    @Override
    public Query<ChunkStore> getQuery() {
        return BlockModule.BlockStateInfo.getComponentType();
    }

    static void join(Ref<ChunkStore> ref, CommandBuffer<ChunkStore> buffer) {
        changed(ref, buffer, true, false);
    }

    private static void changed(Ref<ChunkStore> ref, CommandBuffer<ChunkStore> buffer, boolean joining, boolean removed) {
        Vector3i p = BlockEntities.position(ref, buffer);
        if (p != null) {
            SignalNetwork network = SignalNetwork.of(buffer.getExternalData().getWorld());
            long pos = BlockPos.pack(p.x, p.y, p.z);
            network.changed(pos);
            if (removed) network.boundary.removed(pos);
            if (joining) {
                // Rejoin before the very first step, including a release due on that step.
                SignalTimer timer = buffer.getComponent(ref, SignalTimer.type);
                if (timer != null) {
                    network.track(pos, timer);
                }
            }
        }
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<ChunkStore> ref, @Nonnull AddReason reason, @Nonnull Store<ChunkStore> store,
                              @Nonnull CommandBuffer<ChunkStore> buffer) {
        changed(ref, buffer, true, false);
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<ChunkStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<ChunkStore> store,
                               @Nonnull CommandBuffer<ChunkStore> buffer) {
        changed(ref, buffer, false, reason != RemoveReason.UNLOAD);
    }
}
