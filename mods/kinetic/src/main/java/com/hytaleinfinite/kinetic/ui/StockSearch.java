package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import java.util.Arrays;
import java.util.Locale;

/** Server-side search shared by the catalogue and recipe pages. All words must match. */
public final class StockSearch {
    private final String[] words;

    public StockSearch(String query) {
        String bounded = query.substring(0, Math.min(query.length(), 48)).strip();
        words = bounded.isEmpty() ? new String[0] : bounded.toLowerCase(Locale.ROOT).split("\\s+");
    }

    public boolean active() { return words.length != 0; }

    public boolean matches(String id, String name) {
        if (!active()) return true;
        for (String word : words) {
            if (word.startsWith("@")) {
                String pack = word.substring(1);
                int end = id.indexOf('_');
                if (!contains(Item.getAssetMap().getAssetPack(id), pack)
                    && !(end > 0 && contains(id.substring(0, end), pack))) return false;
            } else if (word.startsWith("#")) {
                if (!tagged(Item.getAssetMap().getAsset(id), word.substring(1))) return false;
            } else if (!contains(name, word) && !contains(id, word)) return false;
        }
        return true;
    }

    private static boolean contains(String haystack, String needle) {
        return haystack != null && haystack.toLowerCase(Locale.ROOT).contains(needle);
    }

    private static boolean tagged(Item item, String word) {
        if (item == null) return false;
        if (contains(item.getSubCategory(), word) || item.getCategories() != null
            && Arrays.stream(item.getCategories()).anyMatch(s -> contains(s, word))) return true;
        var data = item.getData();
        if (data == null || data.getRawTags() == null) return false;
        for (var tag : data.getRawTags().entrySet()) {
            if (contains(tag.getKey(), word)) return true;
            if (tag.getValue() != null && Arrays.stream(tag.getValue()).anyMatch(s -> contains(s, word))) return true;
        }
        return false;
    }
}
