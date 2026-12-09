package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Finds the energy storage of a block, for blocks that don't keep it in a component. */
@FunctionalInterface
public interface EnergyProvider {
    /**
     * The storage reachable through the given face of the block (null side: the block as a whole),
     * or null if this provider doesn't know the block.
     */
    @Nullable
    EnergyStorage find(@Nonnull World world, int x, int y, int z, @Nullable Direction side);
}
