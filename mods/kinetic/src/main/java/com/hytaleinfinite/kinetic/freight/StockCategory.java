package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;

/** The sample and its position are common to the ledger. Only visibility belongs to an individual. */
public final class StockCategory {
    public static final int LIMIT = 6;
    private static final int MAX_VIEWERS = 512;
    public enum Mode { OPEN, FOLDED, HIDDEN }

    private static final BuilderCodec<StockCategory> CODEC = BuilderCodec.builder(StockCategory.class, StockCategory::new)
        .append(new KeyedCodec<>("Card", ItemStack.CODEC), (c, v) -> c.set(v), c -> c.card)
        .documentation("Sample of the item, attribute or address filter that selects this category.").add()
        .append(new KeyedCodec<>("Views", Codec.STRING_ARRAY), StockCategory::restore, StockCategory::views)
        .documentation("Players who collapsed or hid this category.").add()
        .build();

    static final ArrayCodec<StockCategory> ARRAY = new ArrayCodec<>(CODEC, count -> {
        if (count > LIMIT) throw new IllegalArgumentException("Too many stock categories");
        return new StockCategory[count];
    });

    private ItemStack card;
    private HandlingFilter rule;
    private final Map<UUID, Mode> viewers = new LinkedHashMap<>();

    private StockCategory() {}

    private boolean set(@Nullable ItemStack sample) {
        if (!RoutingTools.card(sample)) return false;
        var filter = HandlingFilter.read(sample);
        if (!filter.ready()) return false;
        card = sample.withQuantity(1);
        rule = filter;
        return true;
    }

    StockCategory(ItemStack sample) { set(sample); }

    boolean valid() { return rule != null; }
    boolean same(ItemStack sample) { return card.equals(sample.withQuantity(1)); }

    StockCategory copy() {
        var copy = new StockCategory(card);
        copy.viewers.putAll(viewers);
        return copy;
    }

    public ItemStack icon() { return new ItemStack(card.getItemId()); }
    public String name() { return rule.describe(); }
    public boolean matches(ItemStack item) { return rule.accepts(item); }
    public Mode mode(UUID player) { return viewers.getOrDefault(player, Mode.OPEN); }

    void show(UUID player, Mode mode) {
        viewers.remove(player);
        if (mode == Mode.OPEN) return;
        if (viewers.size() >= MAX_VIEWERS) viewers.remove(viewers.keySet().iterator().next());
        viewers.put(player, mode);
    }

    private String[] views() {
        return viewers.entrySet().stream().map(e -> (e.getValue() == Mode.HIDDEN ? "H" : "F") + e.getKey())
            .toArray(String[]::new);
    }

    private void restore(String[] values) {
        for (String value : values) {
            if (value.length() != 37 || value.charAt(0) != 'H' && value.charAt(0) != 'F') continue;
            try {
                show(UUID.fromString(value.substring(1)), value.charAt(0) == 'H' ? Mode.HIDDEN : Mode.FOLDED);
            } catch (IllegalArgumentException invalid) {
                // A malformed preference must not lose the link's filter.
            }
        }
    }
}
