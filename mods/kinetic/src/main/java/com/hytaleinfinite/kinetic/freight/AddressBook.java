package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** A local snapshot for the person writing the tag. No network directories or private stock records. */
public final class AddressBook {
    private static final int LIMIT = 256;
    private final LinkedHashMap<String, String> names = new LinkedHashMap<>();

    private AddressBook() {}

    public static List<String> collect(PlayerRef reader, short current) {
        var ref = reader.getReference();
        if (ref == null || !ref.isValid()) return List.of();
        var book = new AddressBook();
        var inventory = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        for (short i = 0; i < inventory.getCapacity() && book.names.size() < LIMIT; i++) {
            var item = inventory.getItemStack(i);
            if (i == current || ItemStack.isEmpty(item)) continue;
            if (Parcel.TAG.equals(item.getItemId())) book.add(Parcel.destination(item));
            else book.read(item);
        }
        return List.copyOf(book.names.values());
    }

    private void read(ItemStack board) {
        for (var line : ClipboardBook.lines(board, false)) {
            String text = line.text().strip();
            if (text.startsWith("#")) add(Parcel.clean(text.substring(1).strip()));
        }
    }

    private void add(String value) {
        if (!value.isEmpty() && names.size() < LIMIT) names.putIfAbsent(value.toLowerCase(Locale.ROOT), value);
    }
}
