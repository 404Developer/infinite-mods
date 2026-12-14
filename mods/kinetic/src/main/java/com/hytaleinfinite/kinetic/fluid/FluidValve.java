package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;

/** The pointer and the last end stop it reached survive a stopped shaft and a world reload. */
public final class FluidValve implements Component<ChunkStore> {
    static final String ID = "KineticFluidValve";
    static ComponentType<ChunkStore, FluidValve> type;
    public static final BuilderCodec<FluidValve> CODEC = BuilderCodec.builder(FluidValve.class, FluidValve::new)
        .append(new KeyedCodec<>("Travel", Codec.DOUBLE), (v, d) -> v.travel = Math.clamp(d, 0, 1), v -> v.travel)
        .documentation("Position of the pointer from shut to fully open.").add()
        .append(new KeyedCodec<>("Open", Codec.BOOLEAN), (v, b) -> v.open = b, v -> v.open)
        .documentation("Whether the line is passing fluid.").add()
        .append(new KeyedCodec<>("Across", Codec.BOOLEAN), (v, b) -> v.across = b, v -> v.across)
        .documentation("Pipe turned a quarter turn about the shaft.").add()
        .build();

    private static final double RPM_FOR_ONE_SECOND = 16;
    private static final int STEPS = 8;
    private double travel;
    private boolean open;
    boolean across;

    @Nullable
    public static FluidValve at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public double travel() {
        return travel;
    }

    public boolean open() {
        return open;
    }

    /** A reverse turn must reach the opposite stop before the fluid path changes. */
    boolean advance(float rpm, int ticksPerSecond) {
        double next = travel + rpm / (RPM_FOR_ONE_SECOND * Math.max(1, ticksPerSecond));
        // Reach a stop on the exact tick even for a repeating fraction of a turn.
        next = next < 1e-9 ? 0 : next > 1 - 1e-9 ? 1 : next;
        if (next == travel) {
            return false;
        }
        travel = next;
        if (travel == 0 || travel == 1) {
            open = travel == 1;
        }
        return true;
    }

    String state(boolean reversed) {
        int step = travel == 0 ? 0 : travel == 1 ? STEPS : Math.clamp((int) Math.round(travel * STEPS), 1, STEPS - 1);
        String state = reversed ? KineticAnimation.REVERSE_STATE : "";
        if (across) {
            state += "Across";
        }
        if (step == STEPS) {
            return state + "Open";
        }
        if (step == 0) {
            return state.isEmpty() ? Blocks.DEFAULT_STATE : state;
        }
        return state + (open ? "Passing" : "Shut") + step;
    }

    @Override
    public FluidValve clone() {
        FluidValve copy = new FluidValve();
        copy.travel = travel;
        copy.open = open;
        copy.across = across;
        return copy;
    }
}
