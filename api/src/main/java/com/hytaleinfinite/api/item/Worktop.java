package com.hytaleinfinite.api.item;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A block component whose block holds items out on its top, for machines to work on where they
 * lie: a depot, say. A machine that works from above, as a press does, stands two blocks over it,
 * with a block's space clear between them for its arm to reach through, and finds it with
 * {@link ItemLookup#worktop}. Implement this on a block's component, and register the component
 * with {@link ItemLookup#registerComponent}.
 *
 * <p>Call on the world's thread.
 */
public interface Worktop extends Workplace {
    /** What lies on it to be worked on; null if nothing does. */
    @Nullable
    ItemStack held();

    /**
     * Makes something of what lies on it: takes {@code count} of it away, and puts down
     * {@code made}. Returns whether it did: not if there's too little, or no room for all that's
     * made. If it's asked to simulate, it changes nothing, and says whether it would.
     */
    boolean make(int count, @Nonnull List<ItemStack> made, boolean simulate);

    /**
     * Says that a machine has something to do with what lies on it, so that nothing else takes it
     * away in the meantime. Call it every tick that's so.
     *
     * @param starting whether the machine sets to work on it this tick: what it last made there is
     *     put aside
     */
    void claim(boolean starting);
}
