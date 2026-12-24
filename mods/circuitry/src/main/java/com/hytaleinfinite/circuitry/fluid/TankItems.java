package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Match a broken tank to its drop, then restore that item's contents on placement. */
public final class TankItems {
    private static final String ITEM = FluidTank.BLOCK;
    private static final KeyedCodec<FluidStore> KEY = new KeyedCodec<>("InfiniteFluid", FluidStore.CODEC);
    private TankItems() {}

    @Nullable
    public static FluidStore contents(@Nullable ItemStack stack) {
        return ItemStack.isEmpty(stack) || !ITEM.equals(stack.getItemId()) ? null : stack.getFromMetadataOrNull(KEY);
    }

    static void registerReservoirs() {
        ItemMetadataValidation.registerCodec(KEY);
        for (String id : List.of(PortableTank.SMALL, PortableTank.LARGE)) {
            TankExchange.registerReservoir(id, stack -> {
                var tank = PortableTank.unpack(stack);
                return tank == null ? null : new TankExchange.Reservoir(tank, () -> tank.write(stack));
            });
        }
        TankExchange.registerReservoir(ITEM, stack -> {
            var stored = contents(stack);
            var tank = new FluidStore(FluidTank.CAPACITY);
            if (stored != null) {
                if (stored.amount() > tank.capacity()) return null;
                tank.set(stored.fluid(), stored.amount());
            }
            return new TankExchange.Reservoir(tank, () -> packed(stack, tank));
        });
        for (var kind : Equipment.values()) {
            if (!kind.jetpack()) continue;
            for (String suffix : List.of("", "_Low", "_Half", "_Full")) {
                TankExchange.registerReservoir(kind.id() + suffix, stack -> {
                    var tank = new FluidStore(kind.fuelCapacity());
                    tank.set("Turbofuel", Equipment.fuel(stack));
                    return new TankExchange.Reservoir(new FlightTank(tank), () -> Equipment.fuelled(stack, tank.amount()));
                });
            }
        }
    }

    /** The fuel store records an amount only. Never turn a different liquid into fuel. */
    private record FlightTank(FluidStore tank) implements FluidPort {
        @Override @Nonnull public String fluid() { return tank.fluid(); }
        @Override public int amount() { return tank.amount(); }
        @Override public int capacity() { return tank.capacity(); }
        @Override public int insert(@Nonnull String id, int amount, boolean simulate) {
            return "Turbofuel".equals(id) ? tank.insert(id, amount, simulate) : 0;
        }
        @Override public int extract(@Nonnull String id, int amount, boolean simulate) {
            return tank.extract(id, amount, simulate);
        }
    }

    public static ItemStack packed(ItemStack stack, FluidStore stored) {
        var old = stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var name = old == null || old.getName() == null ? stack.getItem().getTranslationMessage() : old.getName();
        var display = new ItemDisplayMetadata(name, Message.raw(FluidTank.describe(stored)));
        return stack.withMetadata(KEY, stored).withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
    }

    static void broken(World world, long pos, FluidTank tank) {
        BlockDrops.clear(world, pos);
        if (tank.fluidPort(null).amount() <= 0) return;
        var stored = tank.contents();
        BlockDrops.prepare(world, pos, stack -> ITEM.equals(stack.getItemId()) && contents(stack) == null,
            stack -> packed(stack, stored));
    }

    public static void place(World world, PlaceBlockEvent event) {
        place(world, event, null);
    }

    private static void place(World world, PlaceBlockEvent event, @Nullable PlayerRef actor) {
        var item = event.getItemInHand();
        if (ItemStack.isEmpty(item) || !ITEM.equals(item.getItemId())) return;
        var stored = contents(item);
        var pos = event.getTargetBlock();
        BlockDrops.placing(world, event, actor, stored != null && stored.amount() > 0 && pos != null
            && FluidTank.at(world, pos.x, pos.y, pos.z) == null);
    }

    static final class Placing extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placing() {
            super(PlaceBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (event.getChunkGrid().isMainChunkGrid()) {
                place(store.getExternalData().getWorld(), event, chunk.getComponent(index, PlayerRef.getComponentType()));
            }
        }
    }
}
