package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.kinetic.mobile.MobileTool;

/**
 * "KineticDrill": breaks the block in front of it while it turns, the faster the faster it turns
 * and the softer the block, and hurts whoever walks into its bit; see {@link Drills}.
 */
public final class Drill implements Component<ChunkStore> {
    public static final String ID = "KineticDrill";

    public static final BuilderCodec<Drill> CODEC = BuilderCodec.builder(Drill.class, Drill::new)
        .documentation("Breaks the block in front of it while it turns.")
        .append(new KeyedCodec<>("Progress", Codec.INTEGER), (d, v) -> d.progress = Math.clamp(v, 0, 9), d -> d.progress)
        .documentation("How far it's got through the block in front of it, in tenths of the way.")
        .add()
        .append(new KeyedCodec<>("Wait", Codec.INTEGER), (d, v) -> d.wait = v, d -> d.wait)
        .documentation("How many of its steps, each a twentieth of a second, until its next blow; -1 while there's nothing in front of it to break.")
        .add()
        .append(new KeyedCodec<>("Target", Codec.STRING), (d, v) -> d.target = v, d -> d.target)
        .documentation("The material receiving the current cut.").add()
        .append(new KeyedCodec<>("CutAt", Codec.LONG), (d, v) -> d.cutAt = v, d -> d.cutAt)
        .documentation("The packed cell of that cut. Moving the drill starts a fresh cut.").add()
        .append(new KeyedCodec<>("Material", Codec.STRING), (d, v) -> d.material = v, d -> d.material)
        .documentation("A retained sample for a repeating job, or empty for any material.").add()
        .append(new KeyedCodec<>("Mounted", MobileTool.CODEC), (d, v) -> d.head = v, d -> d.head)
        .documentation("Whether the mounted tool already worked at the current stop.").add()
        .build();

    MobileTool head = new MobileTool();

    /** How far it's got through the block in front of it, in tenths of the way ({@link Drills#THROUGH}). */
    int progress;
    /** How many steps until its next blow; {@link Drills#IDLE} while there's nothing to break. */
    int wait;
    /** The time it's turned since its last step, in seconds. */
    double since;
    String target = "";
    long cutAt;
    TreeFelling.Hold hold;
    String material = "";
    /** Steps until it next hurts whoever's in its way. */
    int hurting;

    public Drill() {}

    public String material() {
        return material;
    }

    public int progress() {
        return progress;
    }

    boolean reset() {
        boolean dirty = progress != 0 || wait != Drills.IDLE || !target.isEmpty();
        target = "";
        hold = null;
        progress = 0;
        wait = Drills.IDLE;
        return dirty;
    }

    @Override
    public Drill clone() {
        Drill copy = new Drill();
        copy.progress = progress;
        copy.wait = wait;
        copy.target = target;
        copy.cutAt = cutAt;
        copy.material = material;
        copy.head = head.clone();
        return copy;
    }
}
