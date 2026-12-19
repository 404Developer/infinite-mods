package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences.Search;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Server-side search shared by the catalogue and recipe pages. All words must match. */
public final class StockSearch {
    private final List<String> words = new ArrayList<>();
    private final List<String> selectors = new ArrayList<>();

    public StockSearch(String query) {
        String bounded = Search.bound(query).strip();
        if (bounded.isEmpty()) return;
        for (String word : bounded.toLowerCase(Locale.ROOT).split("\\s+")) {
            if (word.startsWith("@") || word.startsWith("#")) selectors.add(word);
            else words.add(word);
        }
    }

    public boolean active() { return !words.isEmpty() || hasSelectors(); }
    public boolean hasSelectors() { return !selectors.isEmpty(); }
    public String terms() { return String.join(" ", words); }

    public boolean matches(String id, String name) {
        for (String word : words) if (!contains(name, word) && !contains(id, word)) return false;
        return accepts(id);
    }

    /** All pack and tag filters must match one item. */
    public boolean accepts(String id) {
        for (String word : selectors) {
            if (word.startsWith("@")) {
                String pack = word.substring(1);
                int end = id.indexOf('_');
                if (!contains(Item.getAssetMap().getAssetPack(id), pack)
                    && !(end > 0 && contains(id.substring(0, end), pack))) return false;
            } else if (!tagged(Item.getAssetMap().getAsset(id), word.substring(1))) return false;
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
