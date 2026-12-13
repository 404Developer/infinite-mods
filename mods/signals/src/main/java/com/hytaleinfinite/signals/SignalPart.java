package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;

/** The switch position and wire appearance are block states. Strength is solved from the switches. */
public final class SignalPart implements Component<ChunkStore> {
    public static final String ID = "InfiniteSignalPart";
    public static final BuilderCodec<SignalPart> CODEC = BuilderCodec.builder(SignalPart.class, SignalPart::new)
        .documentation("A surface wire or a control that feeds the wires beside it.")
        .append(new KeyedCodec<>("Lever", Codec.BOOLEAN), (s, v) -> s.lever = v, s -> s.lever)
        .documentation("A lever holds its signal until switched again.")
        .add()
        .append(new KeyedCodec<>("Button", Codec.BOOLEAN), (s, v) -> s.button = v, s -> s.button)
        .documentation("A button sends one timed pulse per press.")
        .add().build();

    static ComponentType<ChunkStore, SignalPart> type;
    boolean lever;
    boolean button;

    boolean source() {
        return lever || button;
    }

    @Nullable
    static SignalPart of(@Nullable BlockType block) {
        return Blocks.template(block, type);
    }

    @Override
    public SignalPart clone() {
        SignalPart copy = new SignalPart();
        copy.lever = lever;
        copy.button = button;
        return copy;
    }
}
