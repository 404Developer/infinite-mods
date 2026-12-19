package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockConfigSync;
import javax.annotation.Nonnull;

/**
 * "KineticHandCrank": a source that turns while a player holds Use on it, and stops soon after
 * they let go. Its block also lists the API's InfiniteKineticSource, which carries the speed.
 */
public final class HandCrank implements Component<ChunkStore>, BlockConfigSync.Configurable<HandCrank> {
    public static final String ID = "KineticHandCrank";

    public static final BuilderCodec<HandCrank> CODEC = BuilderCodec.builder(HandCrank.class, HandCrank::new)
        .documentation("A source that turns while a player holds Use on it.")
        .append(new KeyedCodec<>("Speed", Codec.FLOAT), (c, v) -> c.speed = v, c -> c.speed)
        .documentation("RPM it turns at while held: clockwise looking at its front, or the other way while the player crouches.")
        .add()
        .build();

    private float speed = 32;
    /** Last world tick with input. Held state is deliberately transient. */
    long turnedAt;
    boolean turning;
    /** Average repeat interval in world ticks. Zero until known. */
    long interval;
    KineticSource drive;

    @javax.annotation.Nullable public KineticSource drive() { return drive; }

    public HandCrank() {}

    private HandCrank(HandCrank other) {
        copySettingsFrom(other);
    }

    @Override
    public void copySettingsFrom(@Nonnull HandCrank template) {
        speed = template.speed;
    }

    public float speed() {
        return speed;
    }

    @Override
    public Component<ChunkStore> clone() {
        return new HandCrank(this);
    }
}
