package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.Format;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Energy held in an item: in a battery, say, that was broken with some in it. Items that hold
 * different amounts don't stack.
 */
public final class ItemEnergy {
    /** Where it's kept, in the item's metadata. */
    public static final KeyedCodec<Long> KEY = new KeyedCodec<>("InfiniteEnergy", Codec.LONG);
    /** What the item's tooltip says, in infinite.lang. */
    private static final String HELD = "infinite.energy.held";

    private ItemEnergy() {}

    /** How much energy an item holds: none, for most. */
    public static long get(@Nullable ItemStack item) {
        Long energy = ItemStack.isEmpty(item) ? null : item.getFromMetadataOrNull(KEY);
        return energy == null ? 0 : Math.max(0, energy);
    }

    /** The same item, holding this much energy, as its tooltip then says. */
    @Nonnull
    public static ItemStack with(@Nonnull ItemStack item, long energy, long capacity) {
        Message held = Message.translation(HELD).param("energy", Format.number(energy)).param("capacity", Format.number(capacity));
        return item.withMetadata(KEY, energy)
            .withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(item.getItem().getTranslationMessage(), held));
    }
}
