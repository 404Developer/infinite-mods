package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;

/** Owns one real stack and the route that was wound for it, even when the spring is retargeted. */
final class EjectorFlight {
    static final BuilderCodec<EjectorFlight> CODEC = BuilderCodec.builder(EjectorFlight.class, EjectorFlight::new)
        .documentation("A launched stack and its arc.")
        .append(new KeyedCodec<>("Cargo", ItemStack.CODEC), (f, v) -> f.cargo = v, f -> f.cargo)
        .documentation("Undelivered part of this load.").add()
        .append(new KeyedCodec<>("Distance", Codec.INTEGER),
            (f, v) -> f.distance = Math.clamp(v, 1, HandlingUnit.RANGE), f -> f.distance)
        .documentation("Forward reach at launch.").add()
        .append(new KeyedCodec<>("Rise", Codec.INTEGER),
            (f, v) -> f.rise = Math.clamp(v, -HandlingUnit.RISE, HandlingUnit.RISE), f -> f.rise)
        .documentation("Change in height at launch.").add()
        .append(new KeyedCodec<>("Progress", Codec.DOUBLE),
            (f, v) -> f.progress = Double.isFinite(v) ? Math.clamp(v, 0, 1) : 0, f -> f.progress)
        .documentation("Fraction of the route travelled.").add()
        .build();

    ItemStack cargo;
    int distance = 3, rise;
    double progress;

    private EjectorFlight() {}

    EjectorFlight(ItemStack cargo, int distance, int rise, double progress) {
        this.cargo = cargo;
        this.distance = distance;
        this.rise = rise;
        this.progress = progress;
    }

    EjectorFlight copy() { return new EjectorFlight(cargo, distance, rise, progress); }
}
