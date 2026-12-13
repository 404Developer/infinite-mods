package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import javax.annotation.Nullable;

/**
 * "KineticDrill": breaks the block in front of it while it turns, the faster the faster it turns
 * and the softer the block, and hurts whoever walks into its bit; see {@link Drills}.
 */
public final class Drill implements Component<ChunkStore> {
    public static final String ID = "KineticDrill";

    public static final BuilderCodec<Drill> CODEC = BuilderCodec.builder(Drill.class, Drill::new)
        .documentation("Breaks the block in front of it while it turns.")
        .append(new KeyedCodec<>("Progress", Codec.INTEGER), (d, v) -> d.progress = v, d -> d.progress)
        .documentation("How far it's got through the block in front of it, in tenths of the way.")
        .add()
        .append(new KeyedCodec<>("Wait", Codec.INTEGER), (d, v) -> d.wait = v, d -> d.wait)
        .documentation("How many of its steps, each a twentieth of a second, until its next blow; -1 while there's nothing in front of it to break.")
        .add()
        .build();

    /** How far it's got through the block in front of it, in tenths of the way ({@link Drills#THROUGH}). */
    int progress;
    /** How many steps until its next blow; {@link Drills#IDLE} while there's nothing to break. */
    int wait;
    /** The time it's turned since its last step, in seconds. */
    double since;
    /** The block it's working at: another there, it starts afresh. */
    @Nullable
    BlockType working;
    /** Steps until it next hurts whoever's in its way. */
    int hurting;

    public Drill() {}

    @Override
    public Component<ChunkStore> clone() {
        Drill copy = new Drill();
        copy.progress = progress;
        copy.wait = wait;
        return copy;
    }
}
