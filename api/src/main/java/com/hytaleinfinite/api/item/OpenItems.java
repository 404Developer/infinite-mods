package com.hytaleinfinite.api.item;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Things lying out in the open on a block, where what passes over it reaches them: on a depot, say,
 * or a belt. Air blown over them through water washes them where they lie (a {@link Treatment}).
 * Implement this on a block's component, registered with {@link ItemLookup#registerComponent}, or
 * register a provider that finds them with {@link ItemLookup#registerOpen}, and find them with
 * {@link ItemLookup#open}.
 *
 * <p>Call on the world's thread.
 */
public interface OpenItems {
    /** The stacks lying out on it. */
    @Nonnull
    List<Lying> lying();

    /**
     * A tick of a treatment on each stack lying out on it: each that's done becomes what the
     * treatment makes of it ({@link Treated#tick}). Returns how many were done.
     *
     * @param treatment what they're under now: null for nothing, which stops any that were
     */
    default int treat(@Nullable Treatment treatment) {
        int done = 0;
        for (Lying lying : lying()) {
            List<ItemStack> made = lying.treated().tick(lying.stack(), treatment);
            if (made != null) {
                lying.become(made);
                done++;
            }
        }
        return done;
    }

    /** A stack lying out on a block. */
    interface Lying {
        @Nonnull
        ItemStack stack();

        /** How far it's got with the treatment it's under: change it, and it's kept. */
        @Nonnull
        Treated treated();

        /** Where it lies, in the world. */
        @Nonnull
        Vector3d where();

        /** Puts these where it lies, in its place: none, to take it away. */
        void become(@Nonnull List<ItemStack> things);
    }
}
