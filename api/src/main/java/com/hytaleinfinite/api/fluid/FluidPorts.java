package com.hytaleinfinite.api.fluid;

import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** Register the block component implementing this interface with {@link FluidLookup}. */
public interface FluidPorts {
    /** The port on this face, or null for no connection. A null side asks for the whole block. */
    @Nullable
    FluidPort fluidPort(@Nullable Direction side);
}
