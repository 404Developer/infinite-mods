package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import java.util.UUID;
import javax.annotation.Nullable;

/** A side-driven cog with fluid sockets on its axis. The two sockets keep independent balances. */
public final class MechanicalPump implements Component<ChunkStore>, MachineOwners.Machine {
    public static final String BLOCK = "Kinetic_Mechanical_Pump";
    static final String ID = "KineticMechanicalPump";
    static ComponentType<ChunkStore, MechanicalPump> type;
    public static final BuilderCodec<MechanicalPump> CODEC = BuilderCodec.builder(MechanicalPump.class, MechanicalPump::new)
        .documentation("Pumps fluid along its axis when the surrounding gear turns.")
        .append(new KeyedCodec<>("Flipped", Codec.BOOLEAN), (p, v) -> {
            p.flipped = v;
            // Older saves always wrote Flipped. Do not start spilling from an existing factory.
            if (p.worldEnds == null) p.worldEnds = false;
        }, p -> p.flipped)
        .documentation("Reverse the flow for the same rotation.").add()
        .append(new KeyedCodec<>("WorldEnds", Codec.BOOLEAN), (p, v) -> p.worldEnds = v, MechanicalPump::worldEnds)
        .documentation("New pumps can draw or pour from the two uncovered sockets.").add()
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (p, v) -> p.owner = v, p -> p.owner)
        .documentation("Builder for permission checks at bare sockets.").add()
        .append(new KeyedCodec<>("Front", FluidStore.CODEC), (p, v) -> p.front.restore(v), p -> p.front.buffer)
        .documentation("Liquid held on the original arrow end.").add()
        .append(new KeyedCodec<>("Back", FluidStore.CODEC), (p, v) -> p.back.restore(v), p -> p.back.buffer)
        .documentation("Liquid held on the opposite end.").add().build();

    @Nullable private UUID owner;
    @Nullable private Boolean worldEnds;
    final PipeOutlet front = new PipeOutlet();
    final PipeOutlet back = new PipeOutlet();
    @Override @Nullable public UUID owner() { return owner; }
    @Override public void bind(UUID builder) { if (owner == null) owner = builder; }
    public boolean worldEnds() { return !Boolean.FALSE.equals(worldEnds); }
    public int buffered() { return front.buffer.amount() + back.buffer.amount(); }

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
        copy.owner = owner;
        copy.worldEnds = worldEnds;
        copy.front.restore(front.buffer);
        copy.back.restore(back.buffer);
        copy.cursor = cursor;
        copy.moved = moved;
        copy.relaying = relaying;
        copy.fluid = fluid;
        copy.status = status;
        return copy;
    }
}
