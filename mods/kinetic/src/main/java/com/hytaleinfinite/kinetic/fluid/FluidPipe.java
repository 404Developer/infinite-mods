package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** A passive six-way joint. Pipe0 through Pipe63 show only the connected world faces. */
public final class FluidPipe implements Component<ChunkStore> {
    public static final String BLOCK = "Kinetic_Fluid_Pipe";
    static final String ID = "KineticFluidPipe";
    static ComponentType<ChunkStore, FluidPipe> type;
    public static final BuilderCodec<FluidPipe> CODEC = BuilderCodec.builder(FluidPipe.class, FluidPipe::new)
        .documentation("Carries pressure from a mechanical pump.")
        .append(new KeyedCodec<>("Closed", Codec.INTEGER), (p, v) -> p.closed = v & 63, p -> p.closed)
        .documentation("Faces isolated with the wrench.").add().build();

    private int closed;

    @Nullable
    public static FluidPipe at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    static int bit(Direction side) {
        return 1 << side.ordinal();
    }

    public boolean open(Direction side) {
        return (closed & bit(side)) == 0;
    }

    void toggle(Direction side) {
        closed ^= bit(side);
    }

    @Override
    public FluidPipe clone() {
        FluidPipe copy = new FluidPipe();
        copy.closed = closed;
        return copy;
    }
}
