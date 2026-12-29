package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import java.util.regex.Pattern;

/** A portable preference has no store ID, stock, search history or access rights. */
final class StorePreset {
    static final String CARD = "Stowage_Store_Card";
    static final List<String> SORTS = List.of("Name", "Source", "Count", "Tag");
    static final int HOTBAR = 1, SEARCH = 2, TAB = 4;
    private static final String KEY = "StowagePreset";
    private static final Pattern UNSAFE = Pattern.compile("[\\p{Cntrl}\\p{Cf}\\p{Cs}]");
    static final BuilderCodec<StorePreset> CODEC = BuilderCodec.builder(StorePreset.class, StorePreset::new)
        .append(new KeyedCodec<>("Version", Codec.INTEGER), (s, v) -> s.version = v, s -> s.version).add()
        .append(new KeyedCodec<>("Name", Codec.STRING), (s, v) -> s.name = v, s -> s.name).add()
        .append(new KeyedCodec<>("Order", Codec.INTEGER), (s, v) -> s.order = v, s -> s.order).add()
        .append(new KeyedCodec<>("Options", Codec.INTEGER), (s, v) -> s.options = v, s -> s.options).add()
        .build();
    static final KeyedCodec<StorePreset> DATA = new KeyedCodec<>(KEY, CODEC);
    static final StorePreset STANDARD = new StorePreset("Standard", 0, 0);

    private String name;
    private int version, order, options;
    private StorePreset() {}

    StorePreset(String name, int order, int options) {
        this.version = 1;
        this.name = name;
        this.order = order;
        this.options = options;
    }

    String name() { return name; }
    int order() { return order; }
    boolean has(int flag) { return (options & flag) != 0; }
    StorePreset named(String name) { return new StorePreset(name, order, options); }
    StorePreset next() { return new StorePreset(name, (order + 1) % SORTS.size(), options); }
    StorePreset toggle(int option) { return new StorePreset(name, order, options ^ option); }

    boolean valid() {
        return version == 1 && name != null && name.length() <= 24 && !name.isBlank() && name.equals(name.strip())
            && !UNSAFE.matcher(name).find() && order >= 0 && order < SORTS.size() && (options & ~7) == 0;
    }

    static boolean card(ItemStack item) {
        return !ItemStack.isEmpty(item) && item.getQuantity() == 1 && CARD.equals(item.getItemId());
    }

    @SuppressWarnings("deprecation")
    static boolean blank(ItemStack item) {
        return card(item) && (item.getMetadata() == null || !item.getMetadata().containsKey(KEY));
    }

    @SuppressWarnings("deprecation")
    static StorePreset read(ItemStack item) {
        if (!card(item) || blank(item)) return null;
        try {
            var saved = item.getMetadata().getDocument(KEY);
            if (saved.size() != 4 || !saved.isString("Name") || saved.getString("Name").getValue().length() > 24) return null;
            var preset = item.getFromMetadataOrNull(DATA);
            return preset != null && preset.valid() && saved.equals(CODEC.encode(preset)) ? preset : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    ItemStack write(ItemStack item) {
        if (!valid() || !blank(item) && read(item) == null) return null;
        try {
            var next = item.withMetadata(DATA, this);
            ItemMetadataValidation.requireValid(next.getMetadata());
            return read(next) != null ? next : null;
        } catch (RuntimeException invalid) {
            return null;
        }
    }
}
