package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockConfigSync;
import javax.annotation.Nonnull;

/**
 * "KineticWaterWheel": a source turned by the water flowing past it, the way the water pushes it.
 * Its block also lists the API's InfiniteKineticSource, which carries the speed.
 */
public final class WaterWheel implements Component<ChunkStore>, BlockConfigSync.Configurable<WaterWheel> {
    public static final String ID = "KineticWaterWheel";

    public static final BuilderCodec<WaterWheel> CODEC = BuilderCodec.builder(WaterWheel.class, WaterWheel::new)
        .documentation("A source turned by the water flowing past it.")
        .append(new KeyedCodec<>("Speed", Codec.FLOAT), (w, v) -> w.speed = v, w -> w.speed)
        .documentation("RPM it turns at while water flows past it, however much water there is.")
        .add()
        .build();

    private float speed = 8;

    public WaterWheel() {}

    private WaterWheel(WaterWheel other) {
        copySettingsFrom(other);
    }

    @Override
    public void copySettingsFrom(@Nonnull WaterWheel template) {
        speed = template.speed;
    }

    public float speed() {
        return speed;
    }

    @Override
    public Component<ChunkStore> clone() {
        return new WaterWheel(this);
    }
}
