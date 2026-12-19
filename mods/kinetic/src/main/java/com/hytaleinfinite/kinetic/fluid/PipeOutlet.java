package com.hytaleinfinite.kinetic.fluid;

import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidStore;

/** The paid balance belongs to one physical mouth, even when its pump reverses. */
final class PipeOutlet {
    final FluidStore buffer = new FluidStore(FluidContainers.VOLUME);
    long dripAt;
    private long nextSpray;
    private String lastSpray = "";

    boolean ready(long tick, String id) {
        return tick >= nextSpray || !id.equals(lastSpray);
    }

    void sprayed(long tick, int tps, String id) {
        lastSpray = id;
        nextSpray = tick + Math.max(1, Math.round(tps * .25f));
    }

    void restore(FluidStore saved) {
        buffer.set(saved.fluid(), saved.amount());
    }
}
