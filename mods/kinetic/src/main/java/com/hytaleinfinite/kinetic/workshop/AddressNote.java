package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.kinetic.freight.AddressBook;
import com.hytaleinfinite.kinetic.freight.Parcel;

/** The selected destination is independent of the deduplicated list of # lines. */
enum AddressNote implements ClipboardBook.Profile {
    DESTINATION;

    private static final String KEY = "WorkshopNote_Destination";

    static String selected(ItemStack board) {
        try {
            return Parcel.clean(board.getFromMetadataOrNull(KEY, Codec.STRING));
        } catch (RuntimeException invalid) {
            return "";
        }
    }

    static ItemStack copy(ItemStack board, String address) {
        String clean = Parcel.clean(address);
        if (clean.isEmpty()) return null;
        var updated = AddressBook.record(board, clean);
        return ClipboardBook.describe(updated.withMetadata(KEY, Codec.STRING, clean));
    }

    @Override public String line(ItemStack board) {
        return "Destination · " + selected(board);
    }

    @Override public ItemStack forget(ItemStack board) {
        return ClipboardBook.describe(board.withMetadata(KEY, Codec.STRING, ""));
    }

    @Override public ItemStack transfer(ItemStack board, ItemStack recipient) {
        return recipient.withMetadata(KEY, Codec.STRING, selected(board));
    }
}
