package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** All six sides share one volume. The bottom also feeds a port immediately below it. */
public final class FluidTank implements TankExchange.Host {
    public static final String BLOCK = "Circuitry_Fluid_Tank";
    static final String ID = "CircuitryFluidTank";
    static ComponentType<ChunkStore, FluidTank> type;
    public static final int CAPACITY = 256_000;
    public static final BuilderCodec<FluidTank> CODEC = BuilderCodec.builder(FluidTank.class, FluidTank::new)
        .documentation("Stores one fluid and drains downwards.")
        .append(new KeyedCodec<>("Contents", FluidStore.CODEC), FluidTank::restore, t -> t.store)
        .documentation("Stored fluid.").add()
        .append(new KeyedCodec<>("Exchange", TankExchange.CODEC), (t, v) -> t.trays = v, FluidTank::exchange)
        .documentation("Containers being filled, emptied or returned.").add().build();

    private final FluidStore store = new FluidStore(CAPACITY);
    private TankExchange trays = new TankExchange();

    @Override public TankExchange exchange() { return trays; }

    @Nullable
    public static FluidTank at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    @Override
    public FluidPort fluidPort(@Nullable Direction side) {
        return store;
    }

    void restore(FluidStore contents) {
        store.set(contents.fluid(), contents.amount());
    }

    FluidStore contents() {
        return store.copy();
    }

    void step(World world, int x, int y, int z) {
        if (trays.step(store)) BlockEntities.markChanged(world, x, y, z);
        if (store.amount() == 0 || !FluidRoute.allowed(world, x, y, z, Direction.DOWN)) {
            return;
        }
        for (var below : FluidLookup.findAll(world, x, y - 1, z, Direction.UP)) {
            if (FluidLookup.move(store, below, store.amount()) > 0) {
                BlockEntities.markChanged(world, x, y, z);
                break;
            }
        }
    }

    /** Show the first drop immediately and reserve the last mark for a full tank. */
    String state() {
        int amount = store.amount();
        if (amount == 0) {
            return Blocks.DEFAULT_STATE;
        }
        int level = amount == CAPACITY ? 8 : Math.min(7, Math.ceilDiv(amount * 8, CAPACITY));
        String id = store.fluid();
        return (FluidContainers.industrialWindow(id) && !id.equals("Water") ? id : "Fill") + level;
    }

    public static String describe(FluidPort contents) {
        String fluid = contents.amount() > 0 ? FluidContainers.name(contents.fluid()) : "Empty";
        return fluid + " · " + Format.number(contents.amount()) + " / " + Format.number(contents.capacity()) + " mB";
    }

    public String describe() { return describe(store); }

    @Override
    public FluidTank clone() {
        FluidTank copy = new FluidTank();
        copy.restore(store);
        copy.trays = trays.copy();
        return copy;
    }
}
