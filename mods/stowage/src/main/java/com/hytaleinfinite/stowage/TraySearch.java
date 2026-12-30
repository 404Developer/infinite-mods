package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.Format;
import java.text.Normalizer;
import java.util.Comparator;
import java.util.Locale;

/** Match Kinetic's @source and #tag syntax even when Stowage is the only installed workshop mod. */
final class TraySearch {
    private final String[] terms;

    TraySearch(String query) {
        terms = fold(query.strip()).split("\\s+");
    }

    private static String fold(String text) {
        return Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
    }

    private static boolean contains(String text, String term) {
        return text != null && fold(text).contains(term);
    }

    static String name(ItemStack stack, String language) {
        String label = Format.name(stack.getItem(), language);
        if (label.equals(stack.getItemId()) && !"en-US".equals(language))
            label = Format.name(stack.getItem(), "en-US");
        return label;
    }

    private static String source(ItemStack stack) {
        String pack = Item.getAssetMap().getAssetPack(stack.getItemId());
        return pack == null ? "" : pack;
    }

    private static boolean from(ItemStack stack, String term) {
        String id = stack.getItemId();
        int end = id.indexOf('_');
        return contains(source(stack), term) || end > 0 && contains(id.substring(0, end), term);
    }

    private static boolean tagged(Item item, String term) {
        if (contains(item.getSubCategory(), term)) return true;
        var categories = item.getCategories();
        if (categories != null) for (var category : categories) if (contains(category, term)) return true;
        var data = item.getData();
        if (data == null || data.getRawTags() == null) return false;
        for (var entry : data.getRawTags().entrySet()) {
            if (contains(entry.getKey(), term)) return true;
            var values = entry.getValue();
            if (values != null) for (var value : values) if (contains(value, term)) return true;
        }
        return false;
    }

    boolean matches(ItemStack stack, String language) {
        if (ItemStack.isEmpty(stack) || stack.getItem() == null) return false;
        String label = null;
        for (String term : terms) {
            if (term.startsWith("@")) {
                if (!from(stack, term.substring(1))) return false;
            } else if (term.startsWith("#")) {
                if (!tagged(stack.getItem(), term.substring(1))) return false;
            } else if (!contains(stack.getItemId(), term)) {
                if (label == null) label = name(stack, language).replace(' ', '_');
                if (!contains(label, term)) return false;
            }
        }
        return true;
    }

    /** Never use the iteration order of an asset's tag map as a sort key. */
    private static String tag(ItemStack stack) {
        var item = stack.getItem();
        var data = item.getData();
        String first = null;
        if (data != null && data.getRawTags() != null) {
            for (var key : data.getRawTags().keySet()) {
                if (first == null || key.compareToIgnoreCase(first) < 0) first = key;
            }
        }
        if (first != null) return first;
        var categories = item.getCategories();
        if (categories != null) for (var category : categories) {
            if (category != null && (first == null || category.compareToIgnoreCase(first) < 0)) first = category;
        }
        return first != null ? first : item.getSubCategory();
    }

    static Comparator<ItemStack> order(int choice, String language) {
        Comparator<ItemStack> name = Comparator.comparing(s -> name(s, language),
            String.CASE_INSENSITIVE_ORDER);
        return switch (choice) {
            case 1 -> Comparator.comparing(TraySearch::source, String.CASE_INSENSITIVE_ORDER).thenComparing(ItemStack::getItemId);
            case 2 -> Comparator.comparingInt(ItemStack::getQuantity).reversed().thenComparing(name);
            case 3 -> Comparator.comparing(TraySearch::tag, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)).thenComparing(name);
            default -> name;
        };
    }
}
