package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** A fitted ring only lends faces to the base. It never owns a second copy of its inventory. */
public final class PrismRing implements Component<ChunkStore>, FluidPorts, ItemPorts {
    public static final String ID = "CircuitryPrismRing";
    public static final BuilderCodec<PrismRing> CODEC = BuilderCodec.builder(PrismRing.class, PrismRing::new)
        .documentation("A stackable extension of a crystal reactor.").build();

    PrismPorts ports;

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction face) {
        return ports == null ? null : ports.fluidPort(face);
    }

    @Override @Nullable
    public ItemPort port(@Nullable Direction face) {
        return ports == null ? null : ports.port(face);
    }

    @Override public PrismRing clone() { return new PrismRing(); }
}
