package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;

/** Interoperable wear information for filters and sorting. Hytale normally
 * discards both durability values when making a stack unbreakable. An add-on
 * which grants temporary protection can retain and restore the exact pair. */
public record ToolWear(double remaining,double maximum) {
    private static final KeyedCodec<double[]> SAVED=new KeyedCodec<>("LatticeProtectedWear",Codec.DOUBLE_ARRAY);
    private static final ToolWear NONE=new ToolWear(0,0);

    public static ToolWear of(ItemStack item) {
        if (!item.isUnbreakable()) return new ToolWear(item.getDurability(),item.getMaxDurability());
        try {
            var wear=item.getFromMetadataOrNull(SAVED);
            if (wear!=null && wear.length==2 && wear[0]>=0 && wear[0]<=wear[1] && wear[1]>0 && Double.isFinite(wear[1]))
                return new ToolWear(wear[0],wear[1]);
        } catch (RuntimeException malformed) {
            // Never guess the old durability of an unknown protection format.
        }
        return NONE;
    }

    public double fraction() { return maximum>0 ? remaining/maximum : 1; }
    public double used() { return Math.max(0,maximum-remaining); }

    /** The returned item is natively unbreakable even outside the network. */
    public static ItemStack protect(ItemStack item) {
        if (item.isUnbreakable()) return item;
        var wear=of(item);
        return item.withMaxDurability(0).withMetadata(SAVED,new double[]{wear.remaining,wear.maximum});
    }

    /** Ignore ordinary tools and unbreakable items without a saved limit. */
    public static ItemStack restore(ItemStack item) {
        if (!item.isUnbreakable()) return item;
        var wear=of(item);
        if (wear.maximum<=0) return item;
        return item.withMetadata(SAVED,null).withMaxDurability(wear.maximum).withDurability(wear.remaining);
    }
}
