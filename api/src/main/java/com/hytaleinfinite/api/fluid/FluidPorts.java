package com.hytaleinfinite.api.fluid;

import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nullable;

/** Register the block component implementing this interface with {@link FluidLookup}. */
public interface FluidPorts {
    /** Opt in when the face keys of both methods below rotate with the block model. */
    default boolean localFluidFaces() { return false; }

    /** The port on this face, or null for no connection. A null side asks for the whole block. */
    @Nullable
    FluidPort fluidPort(@Nullable Direction side);

    /** All reservoirs accessible through this face, in preferred routing order. */
    default List<FluidPort> fluidPorts(@Nullable Direction side) {
        var port = fluidPort(side);
        return port == null ? List.of() : List.of(port);
    }
}
