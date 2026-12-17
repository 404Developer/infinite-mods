package com.hytaleinfinite.kinetic;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hytaleinfinite.api.world.BlockMotion;

/** Loaded once per server start. Reducing an assembly limit never invalidates an existing saved load. */
public final class KineticSettings {
    public static final BuilderCodec<KineticSettings> CODEC = BuilderCodec.builder(KineticSettings.class, KineticSettings::new)
        .documentation("Server settings for Kinetic.")
        .append(new KeyedCodec<>("MovingBlocks", Codec.INTEGER),
            (s, v) -> s.movingBlocks = Math.clamp(v, 1, BlockMotion.MAX_BLOCKS), s -> s.movingBlocks)
        .documentation("Maximum blocks in a new moving load.").add()
        .append(new KeyedCodec<>("ChassisReach", Codec.INTEGER),
            (s, v) -> s.chassisReach = Math.clamp(v, 1, 64), s -> s.chassisReach)
        .documentation("Blocks picked up along the working face of a linear chassis.").add()
        .append(new KeyedCodec<>("BearingRadius", Codec.INTEGER),
            (s, v) -> s.bearingRadius = Math.clamp(v, 1, 64), s -> s.bearingRadius)
        .documentation("Maximum distance from a bearing spindle, in blocks.").add()
        .append(new KeyedCodec<>("BearingHeight", Codec.INTEGER),
            (s, v) -> s.bearingHeight = Math.clamp(v, 2, 128), s -> s.bearingHeight)
        .documentation("Maximum span along the spindle, in blocks.").add()
        .append(new KeyedCodec<>("DeliveryRange", Codec.INTEGER),
            (s, v) -> s.deliveryRange = Math.clamp(v, 1, 512), s -> s.deliveryRange)
        .documentation("Flight range from a Delivery Port to a Postbox in loaded terrain.").add()
        .append(new KeyedCodec<>("PublicStockRange", Codec.INTEGER),
            (s, v) -> s.publicStockRange = Math.clamp(v, 0, 8192), s -> s.publicStockRange)
        .documentation("Maximum range for shared stock links. Zero covers the entire loaded world.").add()
        .append(new KeyedCodec<>("GaugeExpirySeconds", Codec.INTEGER),
            (s, v) -> s.gaugeExpirySeconds = v <= 0 ? 0 : Math.clamp(v, 30, 1860), s -> s.gaugeExpirySeconds)
        .documentation("Default timeout for new Factory Gauges. Zero waits indefinitely.").add()
        .build();

    private static volatile KineticSettings active = new KineticSettings();

    private int movingBlocks = BlockMotion.MAX_BLOCKS;
    private int chassisReach = 16;
    private int bearingRadius = 32;
    private int bearingHeight = 64;
    private int deliveryRange = 64;
    private int publicStockRange;
    private int gaugeExpirySeconds = 120;

    static void use(KineticSettings settings) { active = settings; }
    public static KineticSettings current() { return active; }
    public int movingBlocks() { return movingBlocks; }
    public int chassisReach() { return chassisReach; }
    public int bearingRadius() { return bearingRadius; }
    public int bearingHeight() { return bearingHeight; }
    public int deliveryRange() { return deliveryRange; }
    public int publicStockRange() { return publicStockRange; }
    public int gaugeExpirySeconds() { return gaugeExpirySeconds; }
}
