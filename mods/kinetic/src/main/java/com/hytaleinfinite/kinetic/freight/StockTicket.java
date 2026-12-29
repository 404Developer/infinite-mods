package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.UUID;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** The return address for a top-up. Never stores product, quantity or an authority to create either. */
final class StockTicket {
    private static final String KEY = "KineticStockTicket";
    static final BuilderCodec<StockTicket> CODEC = BuilderCodec.builder(StockTicket.class, StockTicket::new)
        .append(new KeyedCodec<>("Order", Codec.UUID_STRING), (t, v) -> t.order = v, t -> t.order)
        .documentation("The one top-up that may be acknowledged.").add()
        .append(new KeyedCodec<>("Gauge", Codec.LONG), (t, v) -> t.gauge = v, t -> t.gauge)
        .documentation("The gauge that issued this order.").add()
        .append(new KeyedCodec<>("Destination", Codec.LONG), (t, v) -> t.destination = v, t -> t.destination)
        .documentation("Physical store being restocked.").add()
        .build();

    private UUID order;
    private long gauge;
    private long destination;
    // Only needed while selecting local suppliers. The parcel still carries one return address.
    private long[] members = new long[0];

    private StockTicket() {}

    StockTicket(long gauge, long destination, ItemPort stock) {
        this.order = UUID.randomUUID();
        this.gauge = gauge;
        this.destination = destination;
        members = StockNetwork.sources(stock).stream().mapToLong(part -> part.storageBase(destination))
            .filter(base -> base != destination).toArray();
    }

    boolean targets(World world, long inventory) {
        if (StockNetwork.sameStore(world, inventory, destination)) return true;
        for (long member : members) if (StockNetwork.sameStore(world, inventory, member)) return true;
        return false;
    }

    static boolean same(@Nullable StockTicket a, @Nullable StockTicket b) {
        return a == b || a != null && b != null && a.order.equals(b.order)
            && a.gauge == b.gauge && a.destination == b.destination;
    }

    UUID id() { return order; }
    long destination() { return destination; }

    @Nullable
    ItemStack attach(ItemStack box) {
        try {
            ItemStack result = box.withMetadata(KEY, CODEC, this);
            StockTicket decoded = read(result);
            return decoded != null && order.equals(decoded.order) && gauge == decoded.gauge
                && destination == decoded.destination ? result : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @Nullable
    static StockTicket read(ItemStack box) {
        try {
            StockTicket ticket = box.getFromMetadataOrNull(KEY, CODEC);
            return ticket == null || ticket.order == null ? null : ticket;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    /** Keep the goods at the unpacker if the receiving store is loaded but its gauge isn't. */
    boolean waitForGauge(World world, long store) {
        return StockNetwork.sameStore(world, store, destination) && !FreightSystem.loaded(world, gauge);
    }

    void received(World world, long store, ItemStack goods, int accepted) {
        if (order == null || !StockNetwork.sameStore(world, store, destination)) return;
        StockMarket market = StockMarket.at(world, x(gauge), y(gauge), z(gauge));
        if (market != null && market.received(order, goods, accepted)) FreightSystem.changed(world, gauge);
    }
}
