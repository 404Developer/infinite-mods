package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.Blocks;

/** The transfer happens once, three quarters of the way through a one-second stroke. */
final class FillingStroke {
    static final BuilderCodec<FillingStroke> CODEC = BuilderCodec.builder(FillingStroke.class, FillingStroke::new)
        .append(new KeyedCodec<>("Fluid", Codec.STRING), (s, v) -> s.fluid = v, s -> s.fluid)
        .documentation("The liquid visible during this stroke.").add()
        .append(new KeyedCodec<>("Elapsed", Codec.DOUBLE), (s, v) -> s.elapsed = Math.clamp(v, 0, 1), s -> s.elapsed)
        .documentation("Seconds since the start, including the return movement after transfer.").add()
        .build();

    private static final double HANDOFF = .75;
    private String fluid = "";
    private double elapsed;

    boolean active() {
        return !fluid.isEmpty();
    }

    boolean returning() {
        return active() && elapsed >= HANDOFF;
    }

    /** Tip the container over as the flow starts, then right it after the last drop. */
    double tilt() {
        double t = Math.clamp(Math.min(elapsed / .2, (1 - elapsed) / (1 - HANDOFF)), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Reserve no resources. Recheck the real item and liquid until the exchange is made. */
    boolean ready(String available) {
        if (!returning() && !fluid.equals(available)) {
            elapsed = 0;
            fluid = available;
        }
        return active();
    }

    /** Advance once on the world thread. True only on crossing the transfer point. */
    boolean advance(int tps) {
        double next = elapsed + 1.0 / Math.max(1, tps);
        if (!returning() && next >= HANDOFF - 1e-9) {
            elapsed = Math.max(HANDOFF, next);
            return true;
        }
        if (next >= 1 - 1e-9) {
            reset();
        } else {
            elapsed = next;
        }
        return false;
    }

    void reset() {
        fluid = "";
        elapsed = 0;
    }

    String state(FluidStore tank) {
        if (active()) {
            return "Filling" + FluidContainers.skin(fluid);
        }
        return tank.amount() > 0 ? FluidContainers.skin(tank.fluid()) : Blocks.DEFAULT_STATE;
    }

    FillingStroke copy() {
        FillingStroke copy = new FillingStroke();
        copy.fluid = fluid;
        copy.elapsed = elapsed;
        return copy;
    }
}
