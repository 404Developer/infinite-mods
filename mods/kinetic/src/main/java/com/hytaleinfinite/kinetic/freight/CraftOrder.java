package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.kinetic.tutorial.BookRecipe;
import com.hytaleinfinite.kinetic.tutorial.RecipeIndex;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import javax.annotation.Nullable;

/** Reusable recipe instructions. Only the current recipe book can define a craft and its ingredient counts. */
public final class CraftOrder {
    private static final String KEY = "KineticCraftOrder";
    private static final ArrayCodec<String> DATA = new ArrayCodec<>(Codec.STRING, n -> {
        if (n > 3 + Parcel.SLOTS) throw new IllegalArgumentException("Too many material choices");
        return new String[n];
    });
    private final BookRecipe recipe;
    private final List<String> choices;
    private final List<ItemStack> unit;
    private final int count;

    private CraftOrder(BookRecipe recipe, List<String> choices, List<ItemStack> unit, int count) {
        this.recipe = recipe;
        this.choices = List.copyOf(choices);
        this.unit = unit;
        this.count = count;
    }

    public String product() { return recipe.outputs().getFirst().icon(); }
    public List<ItemStack> unit() { return unit; }
    public int count() { return count; }
    public List<ItemStack> lines() { return unit.stream().map(s -> s.withQuantity(s.getQuantity() * count)).toList(); }

    public int limit() {
        int max = 100;
        for (var part : unit) max = Math.min(max, ShoppingListUse.ORDER_LIMIT / part.getQuantity());
        return max;
    }

    public int available(List<Freight.Offer> stock) {
        int max = limit();
        for (var part : unit) {
            var sample = part.withQuantity(1);
            int found = 0;
            for (var offer : stock) if (sample.equals(offer.sample())) found = Math.max(found, offer.count());
            max = Math.min(max, found / part.getQuantity());
        }
        return max;
    }

    public CraftOrder times(int quantity) {
        return new CraftOrder(recipe, choices, unit, Math.clamp(quantity, 1, limit()));
    }

    /** An explicit sample pins a family to that material. Otherwise prefer a stocked member. */
    @Nullable
    public static CraftOrder draft(BookRecipe recipe, ItemContainer bar) {
        var choices = new ArrayList<String>();
        for (var part : recipe.inputs()) {
            if (!part.key().startsWith("#")) continue;
            String chosen = null;
            for (short i = 0; i < bar.getCapacity(); i++) {
                var item = bar.getItemStack(i);
                if (!ItemStack.isEmpty(item) && part.accepts(item.getItemId())) {
                    chosen = item.getItemId();
                    break;
                }
            }
            if (chosen == null) {
                String icon = part.icon();
                if (icon.isEmpty() || !part.accepts(icon)) {
                    icon = Item.getAssetMap().getAssetMap().keySet().stream()
                        .filter(id -> !id.startsWith("*") && part.accepts(id)).min(String::compareTo).orElse("");
                }
                if (icon.isEmpty()) return null;
                chosen = "*" + icon;
            }
            choices.add(chosen);
        }
        return resolve(recipe, choices, 1);
    }

    public CraftOrder stocked(List<Freight.Offer> stock) {
        if (choices.isEmpty()) return this;
        var selected = new ArrayList<>(choices);
        int index = 0;
        for (var part : recipe.inputs()) {
            if (!part.key().startsWith("#")) continue;
            String choice = choices.get(index);
            if (choice.startsWith("*")) {
                int best = 0;
                for (var offer : stock) {
                    var id = offer.sample().getItemId();
                    if (offer.count() > best && part.accepts(id) && new ItemStack(id).equals(offer.sample())) {
                        best = offer.count();
                        selected.set(index, "*" + id);
                    }
                }
            }
            index++;
        }
        var result = resolve(recipe, selected, count);
        return result == null ? this : result;
    }

    @Nullable
    private static CraftOrder resolve(BookRecipe recipe, List<String> choices, int count) {
        if (count < 1 || count > 100 || choices.size() > Parcel.SLOTS || recipe.outputs().isEmpty()) return null;
        var amounts = new LinkedHashMap<ItemStack, Integer>();
        int index = 0;
        for (var part : recipe.inputs()) {
            if (part.liquid()) continue;
            String id = part.key();
            if (id.startsWith("#")) {
                if (index == choices.size()) return null;
                String pick = choices.get(index++);
                id = pick.startsWith("*") ? pick.substring(1) : pick;
                if (id.isEmpty() || Item.getAssetMap().getAsset(id) == null || !part.accepts(id)) return null;
            }
            // Shared sample canisters have the same item ID. Keep each liquid distinct at every quantity.
            var sample = part.sampleFluid() == null ? new ItemStack(id)
                : FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), part.sampleFluid());
            if (sample == null || !id.equals(sample.getItemId())) return null;
            int prior = amounts.getOrDefault(sample, 0);
            if (part.quantity() < 1 || part.quantity() > ShoppingListUse.ORDER_LIMIT / count - prior) return null;
            amounts.put(sample, prior + part.quantity());
        }
        if (index != choices.size() || amounts.isEmpty() || amounts.size() > Parcel.SLOTS) return null;
        var unit = amounts.entrySet().stream().map(e -> e.getKey().withQuantity(e.getValue())).toList();
        return ShoppingListUse.validOrder(unit) ? new CraftOrder(recipe, choices, unit, count) : null;
    }

    public boolean fitsParcel() { return ShoppingListUse.valid(unit); }

    static ItemStack clear(ItemStack sheet) {
        var data = sheet.getFromMetadataOrNull(KEY, DATA);
        return data == null || data.length == 0 ? sheet : sheet.withMetadata(KEY, DATA, new String[0]);
    }

    @Nullable
    public ItemStack write(ItemStack sheet, boolean partial) {
        var totals = lines();
        var written = ShoppingListUse.write(sheet, totals, partial);
        if (written == null || !fitsParcel()) return written;
        try {
            var data = new ArrayList<>(List.of(recipe.group().name(), recipe.id(), Integer.toString(count)));
            data.addAll(choices);
            var description = Message.raw(count + (count == 1 ? " craft" : " crafts") + " · " + recipe.outputs().getFirst().name()
                + "\n" + ShoppingListUse.summary(totals) + (partial ? "\nWhole crafts up to the available stock" : ""));
            var result = written.withMetadata(KEY, DATA, data.toArray(String[]::new))
                .withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(sheet.getItem().getTranslationMessage(), description));
            return read(result) == null ? null : result;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @Nullable
    public static CraftOrder read(@Nullable ItemStack sheet) {
        if (!ShoppingListUse.paper(sheet)) return null;
        try {
            String[] data = sheet.getFromMetadataOrNull(KEY, DATA);
            if (data == null || data.length < 3) return null;
            var lines = ShoppingListUse.read(sheet);
            int count = Integer.parseInt(data[2]);
            for (var entry : RecipeIndex.read("en-US").entries()) {
                if (!entry.group().name().equals(data[0]) || !entry.id().equals(data[1])) continue;
                var order = resolve(entry, List.of(data).subList(3, data.length), count);
                if (order != null && order.fitsParcel() && order.lines().equals(lines)) return order;
            }
        } catch (RuntimeException invalid) {
            return null;
        }
        return null;
    }
}
