package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** Ephemeral motion only. A reload always starts with a fresh target check and no reserved goods. */
public final class MobileTool implements Component<ChunkStore> {
    static ComponentType<ChunkStore, MobileTool> type;
    static final BuilderCodec<MobileTool> CODEC = BuilderCodec.builder(MobileTool.class, MobileTool::new).build();

    long until;
    String status = "";
    long started;
    long next;
    long last;
    long seen;
    int transferred;
    boolean reversed;
    Boolean loading;
    boolean done;
    Direction travel;
    String target = "";

    @Nullable
    static MobileTool at(World world, long pos) {
        return BlockEntities.get(type, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    void reset() {
        started = next = last = seen = until = 0;
        transferred = 0;
        loading = null;
        done = false;
        travel = null;
        target = status = "";
    }

    @Override public MobileTool clone() { return new MobileTool(); }
}
