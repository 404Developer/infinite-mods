package com.hytaleinfinite.api.item;

import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/**
 * A block component whose block takes and gives items. Implement it on a machine's component and
 * register the component with {@link ItemLookup#registerComponent}, and every chute can feed the
 * machine and empty it.
 */
public interface ItemPorts {
    /** The block's port as seen through {@code side} (null: the block as a whole), or null if items can't go through there. */
    @Nullable
    ItemPort port(@Nullable Direction side);
}
