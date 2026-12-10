package com.hytaleinfinite.api;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import java.util.Locale;
import javax.annotation.Nonnull;

/** Numbers, and things by number, as players read them. */
public final class Format {
    private Format() {}

    /** 1234567 as "1,234,567". */
    public static String number(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    /** A float with at most one decimal: 16 as "16", 2.5 as "2.5". */
    public static String number(float value) {
        if (value == Math.rint(value) && Math.abs(value) < 1.0e15f) {
            return number((long) value);
        }
        return String.format(Locale.ROOT, "%,.1f", value);
    }

    /** How many of what: 5 of the item Plant_Crop_Wheat_Item as "5 Wheat". */
    public static String items(@Nonnull ItemStack stack) {
        Item item = stack.getItem();
        return number(stack.getQuantity()) + " " + (item == null ? stack.getItemId() : name(item, I18nModule.DEFAULT_LANGUAGE));
    }

    /** What an item is called, in a language; the item's id if it has no name. */
    public static String name(@Nonnull Item item, @Nonnull String language) {
        I18nModule texts = I18nModule.get();
        String name = texts == null ? null : texts.getMessage(language, item.getTranslationKey());
        return name == null || name.isBlank() ? item.getId() : name;
    }
}
