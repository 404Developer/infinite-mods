package com.hytaleinfinite.kinetic.fluid;

import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidStore;

/** The paid balance belongs to one physical mouth, even when its pump reverses. */
final class PipeOutlet {
    final FluidStore buffer = new FluidStore(FluidContainers.VOLUME);
    long dripAt;

    void restore(FluidStore saved) {
        buffer.set(saved.fluid(), saved.amount());
    }
}
