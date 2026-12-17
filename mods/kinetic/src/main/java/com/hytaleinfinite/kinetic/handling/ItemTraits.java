package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.kinetic.handling.HandlingFilter.Trait;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;

/** Compare the reference item in the card with a candidate. Missing values never match each other. */
final class ItemTraits {
    private static final Set<String> COLORS = Set.of("Black", "Blue", "Cyan", "Gray", "Green",
        "Orange", "Pink", "Purple", "Red", "White", "Yellow");

    private ItemTraits() {}

    static boolean matches(Trait trait, ItemStack sample, ItemStack candidate) {
        var left = sample.getItem();
        var right = candidate.getItem();
        if (left == null || right == null) return false;
        return switch (trait) {
            case TAG -> commonTag(left, right);
            case PACK -> same(Item.getAssetMap().getAssetPack(left.getId()), Item.getAssetMap().getAssetPack(right.getId()));
            case NAME -> same(name(sample), name(candidate));
            case COLOR -> same(color(left), color(right));
            case FLUID -> same(liquid(sample), liquid(candidate));
            case RESOURCE -> commonResource(left, right);
            case BOOK -> same(book(left), book(right));
            case EFFECT -> commonEffect(left, right);
            default -> false;
        };
    }

    private static boolean same(Object a, Object b) { return a != null && a.equals(b); }

    private static boolean commonTag(Item a, Item b) {
        if (a.getData() == null || b.getData() == null) return false;
        var first = a.getData().getRawTags();
        var second = b.getData().getRawTags();
        if (first == null || second == null) return false;
        for (var entry : first.entrySet()) {
            var other = second.get(entry.getKey());
            if (other == null || entry.getValue() == null) continue;
            if (other.length == 0 && entry.getValue().length == 0) return true;
            for (String tag : entry.getValue()) for (String target : other) if (same(tag, target)) return true;
        }
        return false;
    }

    private static boolean commonResource(Item a, Item b) {
        if (a.getResourceTypes() == null || b.getResourceTypes() == null) return false;
        for (var r : a.getResourceTypes()) for (var s : b.getResourceTypes()) if (same(r.id, s.id)) return true;
        return false;
    }

    private static Object name(ItemStack stack) {
        var message = stack.getDisplayName();
        return message == null ? stack.getItem().getTranslationKey() : message.getFormattedMessage();
    }

    /** Use named dye variants. Match Light Blue to its light variant, never to plain Blue. */
    private static String color(Item item) {
        var parts = item.getId().split("_");
        for (int i = parts.length - 1; i >= 0; i--) {
            if (COLORS.contains(parts[i])) {
                boolean light = i + 1 < parts.length && "Light".equals(parts[i + 1]);
                return parts[i] + (light ? "_Light" : "");
            }
        }
        return null;
    }

    private static String liquid(ItemStack stack) {
        var measure = LiquidMeasure.drain(stack);
        return measure == null ? null : measure.liquid();
    }

    private static String book(Item item) {
        if (item.getId().startsWith("Weapon_Spellbook_")) return "Spellbook";
        if (item.getId().startsWith("Recipe_Book_")) return "Recipe";
        if (item.getResourceTypes() != null) {
            for (var resource : item.getResourceTypes()) if ("Books".equals(resource.id)) return "Books";
        }
        return null;
    }

    private static boolean commonEffect(Item a, Item b) {
        if (a.getEffectsTooltip() == null || b.getEffectsTooltip() == null) return false;
        var first = a.getEffectsTooltip().toPacket().effects;
        var second = b.getEffectsTooltip().toPacket().effects;
        return first != null && second != null && Arrays.stream(first).filter(Objects::nonNull)
            .anyMatch(effect -> Arrays.asList(second).contains(effect));
    }
}
