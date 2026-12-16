package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import javax.annotation.Nullable;

/** A side-driven cog with fluid sockets on its axis. Only the wrench setting survives a reload. */
public final class MechanicalPump implements Component<ChunkStore> {
    public static final String BLOCK = "Kinetic_Mechanical_Pump";
    static final String ID = "KineticMechanicalPump";
    static ComponentType<ChunkStore, MechanicalPump> type;
    public static final BuilderCodec<MechanicalPump> CODEC = BuilderCodec.builder(MechanicalPump.class, MechanicalPump::new)
        .documentation("Pumps fluid along its axis when the surrounding gear turns.")
        .append(new KeyedCodec<>("Flipped", Codec.BOOLEAN), (p, v) -> p.flipped = v, p -> p.flipped)
        .documentation("Reverse the flow for the same rotation.").add().build();

    private boolean flipped;
    int cursor;
    int moved;
    boolean relaying;
    String fluid = "";
    String status = "Stopped";

    @Nullable
    public static MechanicalPump at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public boolean flipped() {
        return flipped;
    }

    /** Total millibuckets through the cog in the last pressure step, across all branches. */
    public int throughput() { return moved; }

    public boolean relaying() { return relaying; }

    void flip() {
        flipped = !flipped;
    }

    /** Millibuckets per twentieth of a second, shared across every branch. */
    public static int rate(float rpm) {
        return rpm == 0 || !Float.isFinite(rpm) ? 0 : Math.max(1, (int) (Math.abs(rpm) / 2));
    }

    @Override
    public MechanicalPump clone() {
        MechanicalPump copy = new MechanicalPump();
        copy.flipped = flipped;
        copy.cursor = cursor;
        copy.moved = moved;
        copy.relaying = relaying;
        copy.fluid = fluid;
        copy.status = status;
        return copy;
    }
}
