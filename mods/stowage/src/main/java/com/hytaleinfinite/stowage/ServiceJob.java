package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Only the immutable quote lives on the page. Confirm always builds a new trial from live stock. */
record ServiceJob(Quote quote, BooleanSupplier commit) {
    record Quote(Object version, short slot, ItemStack input, ItemStack result, List<ItemStack> cost,
                 String action, String details, boolean dangerous) {}

    static ServiceJob stop(String reason) {
        return new ServiceJob(new Quote(null, (short) -1, null, null, List.of(), reason, "", false), null);
    }

    static String name(ItemStack item) {
        return ItemStack.isEmpty(item) ? "" : item.getItemId().replace("Ingredient_", "").replace("Weapon_", "")
            .replace("Plant_Crop_", "").replace('_', ' ');
    }
}
