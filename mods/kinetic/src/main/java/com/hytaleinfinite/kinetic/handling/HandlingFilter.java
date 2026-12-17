package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** A reusable stencil. Machines copy the rule, never a sample stack or its contents. */
public final class HandlingFilter {
    /** Bit positions are saved on cards and machines. Append new choices at the end. */
    public enum Trait {
        ITEMS("Items"), STACKABLE("Stackable"), PLACEABLE("Placeable blocks"), TOOL("Tools"),
        DURABLE("Has durability"), CATEGORY("Same category"), QUALITY("Same quality"),
        DAMAGED("Worn down"), CONSUMABLE("Consumable"), FUEL("Fuel"), ARMOUR("Armour"),
        STORAGE("Holds items"), LIGHT("Gives light");

        private final String label;
        Trait(String label) { this.label = label; }
        public String label() { return label; }
        private int bit() { return this == ITEMS ? 0 : 1 << (ordinal() - 1); }
    }

    public static final List<Trait> PROPERTIES = Arrays.stream(Trait.values()).skip(1).toList();
    private static final int MASK = (1 << PROPERTIES.size()) - 1;
    static final String KEY = "HandlingFilter";
    public static final int LIMIT = 9;

    public static final BuilderCodec<HandlingFilter> CODEC = BuilderCodec.builder(HandlingFilter.class, HandlingFilter::new)
        .documentation("Item identifiers or a combination of properties to match.")
        .append(new KeyedCodec<>("Samples", Codec.STRING_ARRAY),
            (f, v) -> f.samples = Arrays.stream(v).filter(s -> !s.isBlank()).distinct().limit(LIMIT).toList(),
            f -> f.samples.toArray(String[]::new)).documentation("Sample item types.").add()
        .append(new KeyedCodec<>("MailName", Codec.STRING), (f, v) -> f.mailName = Parcel.clean(v), f -> f.mailName)
        .documentation("Destination pattern copied from a tag.").add()
        .append(new KeyedCodec<>("Trait", new EnumCodec<>(Trait.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (f, v) -> f.trait = v, f -> f.trait).documentation("Single property on older cards.").add()
        .append(new KeyedCodec<>("Deny", Codec.BOOLEAN), (f, v) -> f.deny = v, f -> f.deny)
        .documentation("Reject matches instead of accepting them.").add()
        .append(new KeyedCodec<>("Properties", Codec.INTEGER), (f, v) -> f.enabled = v & MASK, HandlingFilter::bits)
        .documentation("Active properties.").add()
        .append(new KeyedCodec<>("Inverted", Codec.INTEGER), (f, v) -> f.inverted = v & MASK, f -> f.inverted)
        .documentation("Properties which must be absent.").add()
        .append(new KeyedCodec<>("All", Codec.BOOLEAN), (f, v) -> f.all = v, f -> f.all)
        .documentation("Match all selected properties instead of any one.").add()
        .append(new KeyedCodec<>("Quality", Codec.INTEGER), (f, v) -> f.quality = v, f -> f.quality)
        .documentation("Quality of the sampled stack, including an individual override.").add()
        .build();

    private List<String> samples = List.of();
    private String mailName = "";
    private Trait trait = Trait.ITEMS;
    private boolean deny;
    private int enabled = -1;
    private int inverted;
    private boolean all;
    private int quality = -1;

    public HandlingFilter() {}

    private HandlingFilter(List<String> samples, Trait trait, boolean deny, int enabled, int inverted, boolean all, int quality) {
        this.samples = samples;
        this.trait = trait;
        this.deny = deny;
        this.enabled = enabled;
        this.inverted = inverted;
        this.all = all;
        this.quality = quality;
    }

    /** Read a player's card. A blank attribute card starts with stackable items. */
    public static HandlingFilter read(ItemStack card) {
        if (Parcel.TAG.equals(card.getItemId())) {
            var rule = new HandlingFilter();
            rule.mailName = Parcel.destination(card);
            return rule;
        }
        boolean attribute = Handling.ATTRIBUTE.equals(card.getItemId());
        try {
            var rule = card.getFromMetadataOrNull(KEY, CODEC);
            if (rule != null && rule.attribute() == attribute) return rule;
            return new HandlingFilter(List.of(), attribute ? Trait.STACKABLE : Trait.ITEMS, false, -1, 0, false, -1);
        } catch (RuntimeException damaged) {
            return new HandlingFilter(List.of(), attribute ? Trait.STACKABLE : Trait.ITEMS, false, 0, 0, false, -1);
        }
    }

    private int bits() { return enabled < 0 ? trait.bit() : enabled; }
    public boolean attribute() { return trait != Trait.ITEMS; }
    public boolean denies() { return deny; }
    public boolean all() { return all; }
    public int count() { return Integer.bitCount(bits()); }
    public boolean selected(Trait property) { return (bits() & property.bit()) != 0; }
    public boolean inverted(Trait property) { return (inverted & property.bit()) != 0; }
    public List<String> samples() { return samples; }
    public boolean needsSample() { return !attribute() || selected(Trait.CATEGORY) || selected(Trait.QUALITY); }

    public boolean ready() {
        if (!mailName.isEmpty()) return true;
        if (attribute() && bits() == 0) return false;
        if (!needsSample()) return true;
        if (samples.isEmpty()) return false;
        if (!attribute()) return true;
        Item sample = Item.getAssetMap().getAsset(samples.getFirst());
        return sample != null && (!selected(Trait.CATEGORY)
            || sample.getCategories() != null && sample.getCategories().length > 0);
    }

    public HandlingFilter clear() {
        return new HandlingFilter(List.of(), trait, deny, bits(), inverted, all, -1);
    }

    public HandlingFilter sample(ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return this;
        String id = stack.getItemId();
        List<String> ids = attribute() ? List.of(id)
            : Stream.concat(samples.stream(), Stream.of(id)).distinct().limit(LIMIT).toList();
        return new HandlingFilter(ids, trait, deny, bits(), inverted, all, attribute() ? stack.getQualityIndex() : -1);
    }

    public HandlingFilter change(boolean crouch) {
        if (!attribute() || crouch) {
            return new HandlingFilter(samples, trait, !deny, bits(), inverted, all, quality);
        }
        Trait next = PROPERTIES.get(trait.ordinal() % PROPERTIES.size());
        return new HandlingFilter(samples, next, deny, next.bit(), 0, all, quality);
    }

    public HandlingFilter toggleAll() {
        return new HandlingFilter(samples, trait, deny, bits(), inverted, !all, quality);
    }

    public HandlingFilter resetProperties() {
        return new HandlingFilter(samples, trait, deny, 0, 0, all, quality);
    }

    /** Ignore, require, exclude, then ignore again. Each press changes just one property. */
    public HandlingFilter cycle(Trait property) {
        if (!attribute() || property == Trait.ITEMS) return this;
        int bit = property.bit();
        int chosen = inverted(property) ? bits() & ~bit : bits() | bit;
        int negative = selected(property) && !inverted(property) ? inverted | bit : inverted & ~bit;
        return new HandlingFilter(samples, property, deny, chosen, negative, all, quality);
    }

    public boolean test(Trait property, ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getItem() == null) return false;
        return switch (property) {
            case ITEMS -> samples.contains(stack.getItemId());
            case STACKABLE -> stack.getItem().getMaxStack() > 1;
            case PLACEABLE -> stack.getBlockKey() != null && !stack.getBlockKey().isBlank();
            case TOOL -> stack.getItem().getTool() != null;
            case DURABLE -> stack.getMaxDurability() > 0;
            case DAMAGED -> stack.getMaxDurability() > 0 && stack.getDurability() < stack.getMaxDurability();
            case CONSUMABLE -> stack.getItem().isConsumable();
            case FUEL -> stack.getItem().getFuelQuality() > 0;
            case ARMOUR -> stack.getItem().getArmor() != null;
            case STORAGE -> stack.getItem().getItemStackContainerConfig() != null;
            case LIGHT -> stack.getItem().getLight() != null;
            case CATEGORY, QUALITY -> {
                Item example = samples.isEmpty() ? null : Item.getAssetMap().getAsset(samples.getFirst());
                if (example == null) yield false;
                if (property == Trait.QUALITY) {
                    yield (quality < 0 ? example.getQualityIndex() : quality) == stack.getQualityIndex();
                }
                String[] wanted = example.getCategories();
                String[] actual = stack.getItem().getCategories();
                yield wanted != null && actual != null && Arrays.stream(wanted).anyMatch(Arrays.asList(actual)::contains);
            }
        };
    }

    public boolean accepts(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || !ready() || stack.getItem() == null) return false;
        if (!mailName.isEmpty()) return Parcel.box(stack) && Parcel.matches(mailName, Parcel.destination(stack));
        if (!attribute()) return test(Trait.ITEMS, stack) != deny;
        for (Trait property : PROPERTIES) {
            if (!selected(property)) continue;
            boolean matches = test(property, stack) != inverted(property);
            if (matches != all) return matches != deny;
        }
        return all != deny;
    }

    public String describe() {
        if (!mailName.isEmpty()) return "Mail for " + mailName;
        String prefix = deny ? "Deny " : "Allow ";
        if (attribute() && bits() == 0) return "Right-click to choose properties";
        String names = samples.stream().map(id -> {
            var item = Item.getAssetMap().getAsset(id);
            return item == null ? id : Format.name(item, I18nModule.DEFAULT_LANGUAGE);
        }).collect(Collectors.joining(", "));
        if (!attribute()) return prefix + (ready() ? names : "Items · Left click a storage block to sample");
        String rules = PROPERTIES.stream().filter(this::selected)
            .map(p -> (inverted(p) ? "no " : "") + p.label)
            .collect(Collectors.joining(all ? " + " : " / "));
        return prefix + rules + (!needsSample() ? "" : ready() ? " · " + names : " · Choose a sample");
    }
}
