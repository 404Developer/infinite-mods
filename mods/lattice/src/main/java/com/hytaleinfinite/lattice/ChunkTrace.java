package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;

final class ChunkTrace extends RefSystem<ChunkStore> {
    private static final HytaleLogger LOG=HytaleLogger.forEnclosingClass();
    static volatile boolean enabled;

    @Override public Query<ChunkStore> getQuery() { return WorldChunk.getComponentType(); }

    @Override public void onEntityAdded(Ref<ChunkStore> ref,AddReason reason,Store<ChunkStore> store,CommandBuffer<ChunkStore> buffer) {
        if (enabled) record("load",ref,buffer);
    }

    @Override public void onEntityRemove(Ref<ChunkStore> ref,RemoveReason reason,Store<ChunkStore> store,CommandBuffer<ChunkStore> buffer) {
        if (enabled) record("unload",ref,buffer);
    }

    private void record(String action,Ref<ChunkStore> ref,CommandBuffer<ChunkStore> buffer) {
        var chunk=buffer.getComponent(ref,WorldChunk.getComponentType());
        if (chunk!=null) LOG.atInfo().log("Lattice chunk %s %s [%d, %d]%s",action,
            buffer.getExternalData().getWorld().getName(),chunk.getX(),chunk.getZ(),
            LatticeTrace.TRACE.enabled ? " via "+LatticeTrace.stack() : "");
    }
}
