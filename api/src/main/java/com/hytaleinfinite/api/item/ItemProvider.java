package com.hytaleinfinite.api.item;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Finds ports for blocks that {@link ItemLookup} doesn't know, as an adapter for another mod's blocks would. */
@FunctionalInterface
public interface ItemProvider {
    /**
     * The block's port as seen through {@code side} (null: the block as a whole), or null if it has
     * none. A block that fills more than one block space is asked for at its own place, not at the
     * others it fills.
     */
    @Nullable
    ItemPort find(@Nonnull World world, int x, int y, int z, @Nullable Direction side);
}
