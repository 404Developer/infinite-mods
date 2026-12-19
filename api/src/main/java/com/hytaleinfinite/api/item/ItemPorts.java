package com.hytaleinfinite.api.item;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/**
 * A block component whose block takes and gives items. Implement it on a machine's component and
 * register the component with {@link ItemLookup#registerComponent}, and every chute can feed the
 * machine and empty it.
 */
public interface ItemPorts {
    /**
     * A station that a mechanical hand can operate one item at a time. Only expose
     * the touched face, and only completed products for collection. An empty hand
     * cannot pull ingredients out of an ordinary stockpile. A hand carrying a liquid
     * may be redirected to a fluid connection by returning null.
     */
    interface Station extends ItemPorts {
        @Nullable default ItemPort handPort(Direction side, @Nullable ItemStack held) {
            return port(side);
        }
    }

    /** The block's port as seen through {@code side} (null: the block as a whole), or null if items can't go through there. */
    @Nullable
    ItemPort port(@Nullable Direction side);

    /** Resolve a physical face against the current rotation, even immediately after a wrench turn. */
    @Nullable
    default ItemPort port(World world, int x, int y, int z, @Nullable Direction side) {
        return port(side);
    }
}
