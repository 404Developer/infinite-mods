package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import java.util.UUID;

/** One restock shipment. A receipt or timeout for one ticket never alters a different ticket. */
final class GaugeDelivery {
    static final BuilderCodec<GaugeDelivery> CODEC = BuilderCodec.builder(GaugeDelivery.class, GaugeDelivery::new)
        .append(new KeyedCodec<>("Ticket", Codec.UUID_STRING), (d, v) -> d.id = v, d -> d.id)
        .documentation("Unique receipt on the sealed shipment.").add()
        .append(new KeyedCodec<>("Quantity", Codec.INTEGER),
            (d, v) -> d.quantity = Math.clamp(v, 0, Parcel.LIMIT * Parcel.SLOTS), d -> d.quantity)
        .documentation("Items not yet accepted by the destination.").add()
        .append(new KeyedCodec<>("Age", Codec.INTEGER), (d, v) -> d.age = Math.clamp(v, 0, StockMarket.MAX_TIMEOUT), d -> d.age)
        .documentation("Loaded seconds since progress on this delivery.").add()
        .build();

    UUID id;
    int quantity;
    int age;

    private GaugeDelivery() {}

    GaugeDelivery(UUID id, int quantity, int age) {
        this.id = id;
        this.quantity = quantity;
        this.age = age;
    }
}
