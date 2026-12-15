package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hytaleinfinite.api.Format;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** A reusable stencil. Machines copy the rule, never a sample stack or its contents. */
public final class HandlingFilter {
    enum Trait {
        ITEMS("Items"), STACKABLE("Stackable"), PLACEABLE("Placeable blocks"), TOOL("Tools"),
        DURABLE("Has durability"), CATEGORY("Same category"), QUALITY("Same quality");

        final String label;
        Trait(String label) { this.label = label; }
    }

    static final String KEY = "HandlingFilter";
    public static final int LIMIT = 9;

    public static final BuilderCodec<HandlingFilter> CODEC = BuilderCodec.builder(HandlingFilter.class, HandlingFilter::new)
        .documentation("A list of item identifiers or a property to match.")
        .append(new KeyedCodec<>("Samples", Codec.STRING_ARRAY),
            (f, v) -> f.samples = Arrays.stream(v).filter(s -> !s.isBlank()).distinct().limit(LIMIT).toList(),
            f -> f.samples.toArray(String[]::new)).documentation("Sample item types.").add()
        .append(new KeyedCodec<>("Trait", new EnumCodec<>(Trait.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (f, v) -> f.trait = v, f -> f.trait).documentation("Property shared with the sample.").add()
        .append(new KeyedCodec<>("Deny", Codec.BOOLEAN), (f, v) -> f.deny = v, f -> f.deny)
        .documentation("Reject matches instead of accepting them.").add()
        .build();

    private List<String> samples = List.of();
    private Trait trait = Trait.ITEMS;
    private boolean deny;

    public HandlingFilter() {}

    private HandlingFilter(List<String> samples, Trait trait, boolean deny) {
        this.samples = samples;
        this.trait = trait;
        this.deny = deny;
    }

    /** Read a player's card. A blank attribute card starts with stackable items. */
    public static HandlingFilter read(ItemStack card) {
        var rule = card.getFromMetadataOrNull(KEY, CODEC);
        if (rule == null || rule.attribute() != Handling.ATTRIBUTE.equals(card.getItemId())) {
            return new HandlingFilter(List.of(), Handling.ATTRIBUTE.equals(card.getItemId()) ? Trait.STACKABLE : Trait.ITEMS, false);
        }
        return rule;
    }

    public boolean attribute() { return trait != Trait.ITEMS; }
    public boolean denies() { return deny; }
    public List<String> samples() { return samples; }
    public boolean needsSample() { return trait == Trait.ITEMS || trait == Trait.CATEGORY || trait == Trait.QUALITY; }
    public boolean ready() { return !needsSample() || !samples.isEmpty(); }

    public HandlingFilter clear() { return new HandlingFilter(List.of(), trait, deny); }

    public HandlingFilter sample(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) {
            return this;
        }
        String id = stack.getItemId();
        List<String> ids = attribute() ? List.of(id)
            : Stream.concat(samples.stream(), Stream.of(id)).distinct().limit(LIMIT).toList();
        return new HandlingFilter(ids, trait, deny);
    }

    public HandlingFilter change(boolean crouch) {
        if (!attribute() || crouch) {
            return new HandlingFilter(samples, trait, !deny);
        }
        var traits = Trait.values();
        return new HandlingFilter(samples, traits[1 + trait.ordinal() % (traits.length - 1)], deny);
    }

    public boolean accepts(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || !ready()) {
            return false;
        }
        boolean matches = switch (trait) {
            case ITEMS -> samples.contains(stack.getItemId());
            case STACKABLE -> stack.getItem().getMaxStack() > 1;
            case PLACEABLE -> stack.getBlockKey() != null && !stack.getBlockKey().isBlank();
            case TOOL -> stack.getItem().getTool() != null;
            case DURABLE -> stack.getMaxDurability() > 0;
            case CATEGORY, QUALITY -> {
                Item example = Item.getAssetMap().getAsset(samples.getFirst());
                if (example == null) {
                    yield false;
                }
                if (trait == Trait.QUALITY) {
                    yield example.getQualityIndex() == stack.getItem().getQualityIndex();
                }
                String[] wanted = example.getCategories();
                String[] actual = stack.getItem().getCategories();
                yield wanted != null && actual != null && Arrays.stream(wanted).anyMatch(Arrays.asList(actual)::contains);
            }
        };
        return matches != deny;
    }

    public String describe() {
        String prefix = deny ? "Deny " : "Allow ";
        String names = samples.stream().map(id -> {
            var item = Item.getAssetMap().getAsset(id);
            return item == null ? id : Format.name(item, I18nModule.DEFAULT_LANGUAGE);
        }).collect(Collectors.joining(", "));
        if (!ready()) {
            return prefix + trait.label + " · Left click a storage block to sample";
        }
        return prefix + (attribute() ? trait.label + (names.isEmpty() ? "" : " · " + names) : names);
    }
}
