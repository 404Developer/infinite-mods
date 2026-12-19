package com.hytaleinfinite.kinetic.handling;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.assembly.AssemblySteps;
import com.hytaleinfinite.kinetic.fan.Airing;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.machine.Crushers;
import com.hytaleinfinite.kinetic.machine.SawCuts;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/** An immutable rule. Examples are comparison data only and can never be withdrawn as items. */
public final class HandlingFilter {
    /** Bit positions are saved on cards and machines. Append new choices at the end. */
    public enum Trait {
        ITEMS("Items"), STACKABLE("Stackable"), PLACEABLE("Placeable blocks"), TOOL("Tools"),
        DURABLE("Has durability"), CATEGORY("Same category"), QUALITY("Same quality"),
        DAMAGED("Worn down"), CONSUMABLE("Consumable"), FUEL("Fuel"), ARMOUR("Armour"),
        STORAGE("Holds items"), LIGHT("Gives light"),
        WASHABLE("Washable"), CRUSHABLE("Crushable"), SMELTABLE("Smeltable"), MILLABLE("Millable"),
        PRESSABLE("Pressable"), SMOKABLE("Smokable"), HAUNTABLE("Hauntable"), SAWABLE("Cuttable on saw"),
        TAG("Shared tag"), PACK("Same asset pack"), NAME("Same name"), COLOR("Same color"),
        FLUID("Same liquid"), RESOURCE("Shared resource"), BOOK("Same book type"), EFFECT("Shared effect"),
        BADLY_DAMAGED("Badly damaged"), RENAMED("Renamed"), FLUID_CONTAINER("Fluid container");

        private final String label;
        Trait(String label) { this.label = label; }
        public String label() { return label; }
        private boolean sampled() { return this == CATEGORY || this == QUALITY || ordinal() >= TAG.ordinal() && ordinal() <= EFFECT.ordinal(); }
        private int bit() { return this == ITEMS ? 0 : 1 << (ordinal() - 1); }
    }

    public static final List<Trait> PROPERTIES = Arrays.stream(Trait.values()).skip(1).toList();
    private static final int SAMPLED = PROPERTIES.stream().filter(Trait::sampled).mapToInt(Trait::bit).sum();
    private static final int MASK = (1 << PROPERTIES.size()) - 1;
    static final String KEY = "HandlingFilter";
    public static final int LIMIT = 18;
    private static final int LEVELS = 4;
    private static final int MAX_ENTRIES = LIMIT * LEVELS;

    public static final BuilderCodec<HandlingFilter> CODEC = BuilderCodec.builder(HandlingFilter.class, HandlingFilter::new)
        .documentation("Item identifiers or a combination of properties to match.")
        .append(new KeyedCodec<>("Samples", Codec.STRING_ARRAY),
            (f, v) -> {
                if (f.examples.isEmpty()) f.examples = Arrays.stream(v).filter(s -> !s.isBlank()).distinct()
                    .limit(LIMIT).map(id -> new ItemStack(id, 1)).toList();
            }, f -> f.samples().toArray(String[]::new)).documentation("Types on earlier cards.").add()
        .append(new KeyedCodec<>("Examples", new ArrayCodec<>(ItemStack.CODEC, ItemStack[]::new)),
            (f, v) -> f.examples = Arrays.stream(v).filter(e -> !ItemStack.isEmpty(e)).limit(LIMIT)
                .map(e -> e.withQuantity(1)).toList(),
            f -> f.examples.isEmpty() ? null : f.examples.toArray(ItemStack[]::new))
        .documentation("Unit samples, including individual properties and nested rules.").add()
        .append(new KeyedCodec<>("MatchData", Codec.BOOLEAN), (f, v) -> f.exact = v, f -> f.exact)
        .documentation("Also compare the item's data and condition.").add()
        .append(new KeyedCodec<>("TagChoice", Codec.STRING), (f, v) -> f.tag = v, f -> f.tag.isEmpty() ? null : f.tag)
        .documentation("One sampled asset tag, or any shared tag when absent.").add()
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

    private List<ItemStack> examples = List.of();
    private boolean exact;
    private record Entry(ItemStack item, HandlingFilter nested) {}
    private volatile List<Entry> compiled;
    private String mailName = "";
    private String tag = "";
    private Trait trait = Trait.ITEMS;
    private boolean deny;
    private int enabled = -1;
    private int inverted;
    private boolean all;
    private int quality = -1;

    public HandlingFilter() {}

    private HandlingFilter(List<ItemStack> examples, Trait trait, boolean deny, int enabled, int inverted, boolean all, int quality) {
        this.examples = examples;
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

    /** A drawing may describe a filter. Never serialize arbitrary item metadata into a shared file. */
    public static void writeSample(DataOutput out, ItemStack sample) throws IOException {
        writeSample(out, sample, LEVELS, new int[]{MAX_ENTRIES + 1}, false);
    }

    private static void writeSample(DataOutput out, ItemStack sample, int depth, int[] remaining, boolean exact)
            throws IOException {
        if (ItemStack.isEmpty(sample)) {
            out.writeByte(0);
            return;
        }
        if (--remaining[0] < 0 || !sample.isValid()) throw new IOException("Invalid sample");
        if (!RoutingTools.card(sample)) {
            String id = sample.getItemId();
            if (id.length() > 192 || exact && !sample.equals(new ItemStack(id))) throw new IOException("Custom sample data");
            out.writeByte(1);
            out.writeUTF(id);
            return;
        }
        var filter = read(sample);
        if (depth <= 0 || !filter.ready() || filter.examples.size() > LIMIT) throw new IOException("Invalid filter");
        out.writeByte(2);
        out.writeByte(filter.trait.ordinal());
        boolean tagged = filter.attribute() && filter.selected(Trait.TAG) && !filter.tag.isEmpty();
        out.writeByte((filter.deny ? 1 : 0) | (filter.all ? 2 : 0) | (filter.exact ? 4 : 0) | (tagged ? 8 : 0));
        out.writeInt(filter.bits());
        out.writeInt(filter.inverted);
        out.writeUTF(filter.mailName);
        if (tagged) out.writeUTF(filter.tag);
        out.writeByte(filter.examples.size());
        for (var example : filter.examples)
            writeSample(out, example, depth - 1, remaining, filter.exact || filter.attribute());
    }

    public static ItemStack readSample(DataInput in) throws IOException {
        return readSample(in, LEVELS, new int[]{MAX_ENTRIES + 1});
    }

    private static ItemStack readSample(DataInput in, int depth, int[] remaining) throws IOException {
        int code = in.readUnsignedByte();
        if (code == 0) return null;
        if (--remaining[0] < 0) throw new IOException("Too many samples");
        if (code == 1) {
            String id = in.readUTF();
            if (id.isBlank() || id.length() > 192 || Item.getAssetMap().getAsset(id) == null) throw new IOException("Unknown sample");
            var sample = new ItemStack(id);
            if (!sample.isValid() || RoutingTools.card(sample)) throw new IOException("Invalid sample");
            return sample;
        }
        if (code != 2 || depth <= 0) throw new IOException("Invalid filter depth");
        int kind = in.readUnsignedByte(), flags = in.readUnsignedByte();
        int enabled = in.readInt(), inverted = in.readInt();
        String address = in.readUTF();
        String tag = (flags & 8) == 0 ? "" : in.readUTF();
        int count = in.readUnsignedByte();
        if (kind >= Trait.values().length || flags > 15
                || (flags & 8) != 0 && (tag.isBlank() || tag.length() > 192 || (enabled & Trait.TAG.bit()) == 0)
                || ((enabled | inverted) & ~MASK) != 0
                || (kind == 0) != (enabled == 0) || count > (kind == 0 ? LIMIT : 1)
                || !Parcel.clean(address).equals(address) || !address.isEmpty() && (count != 0 || kind != 0))
            throw new IOException("Invalid filter settings");
        var examples = new ArrayList<ItemStack>();
        for (int i = 0; i < count; i++) {
            var sample = readSample(in, depth - 1, remaining);
            if (ItemStack.isEmpty(sample)) throw new IOException("Missing sample");
            examples.add(sample);
        }
        var filter = new HandlingFilter(List.copyOf(examples), Trait.values()[kind], (flags & 1) != 0,
            enabled, inverted, (flags & 2) != 0, kind == 0 || count == 0 ? -1 : examples.getFirst().getQualityIndex());
        filter.mailName = address;
        filter.exact = (flags & 4) != 0;
        filter.tag = tag;
        if (!filter.ready()) throw new IOException("Incomplete filter");
        return filter.card();
    }

    private int bits() { return enabled < 0 ? trait.bit() : enabled; }
    public ItemStack card() {
        if (!mailName.isEmpty()) return Parcel.tune(new ItemStack(Parcel.TAG), mailName);
        return RoutingTools.write(new ItemStack(attribute() ? Handling.ATTRIBUTE : Handling.FILTER), this);
    }

    public boolean attribute() { return trait != Trait.ITEMS; }
    public boolean denies() { return deny; }
    public boolean all() { return all; }
    public int count() { return Integer.bitCount(bits()); }
    public boolean selected(Trait property) { return (bits() & property.bit()) != 0; }
    public boolean inverted(Trait property) { return (inverted & property.bit()) != 0; }
    public List<String> samples() { return examples.stream().map(ItemStack::getItemId).toList(); }
    public List<ItemStack> examples() { return examples; }
    public boolean matchData() { return exact; }
    public boolean needsSample() { return !attribute() || (bits() & SAMPLED) != 0; }

    public boolean ready() {
        if (!mailName.isEmpty()) return true;
        if (attribute() && bits() == 0) return false;
        if (!needsSample()) return true;
        if (examples.isEmpty()) return false;
        if (!attribute()) {
            if (compiled == null && !compile(LEVELS, new int[]{MAX_ENTRIES})) compiled = List.of();
            return !compiled.isEmpty();
        }
        var sample = examples.getFirst();
        if (sample.getItem() == null) return false;
        for (var trait : PROPERTIES) {
            if (!trait.sampled() || !selected(trait) || trait == Trait.QUALITY) continue;
            if (!test(trait, sample)) return false;
        }
        return true;
    }

    /** Bound the work of a card before a belt or an arm begins using it every tick. */
    private boolean compile(int levels, int[] remaining) {
        if (attribute() || !mailName.isEmpty()) return ready();
        if (levels <= 0 || examples.isEmpty() || (remaining[0] -= examples.size()) < 0) return false;
        var rules = new ArrayList<Entry>(examples.size());
        for (var example : examples) {
            var nested = RoutingTools.card(example) ? read(example) : null;
            if (nested != null && !nested.compile(levels - 1, remaining)) return false;
            rules.add(new Entry(example, nested));
        }
        compiled = List.copyOf(rules);
        return true;
    }

    private HandlingFilter copy(List<ItemStack> entries, boolean denied, boolean match) {
        var result = new HandlingFilter(entries, trait, denied, bits(), inverted, all, attribute() ? quality : -1);
        result.exact = match;
        if (attribute() && !entries.isEmpty()) result.tag = tag;
        return result;
    }

    public HandlingFilter clear() {
        var result = copy(List.of(), deny, exact);
        result.quality = -1;
        return result;
    }

    public HandlingFilter matchData(boolean value) { return copy(examples, deny, value); }

    public HandlingFilter remove(int index) {
        if (index < 0 || index >= examples.size()) return this;
        var entries = new ArrayList<>(examples);
        entries.remove(index);
        return copy(List.copyOf(entries), deny, exact);
    }

    private boolean same(ItemStack saved, ItemStack stack) {
        return saved.getItemId().equals(stack.getItemId()) && (!exact && !RoutingTools.card(saved)
            || saved.equals(stack.withQuantity(1)));
    }

    public boolean canSample(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (attribute() || examples.size() < LIMIT
            && examples.stream().noneMatch(e -> same(e, stack)));
    }

    public HandlingFilter sample(ItemStack stack) {
        if (!canSample(stack)) return this;
        if (attribute()) {
            var result = new HandlingFilter(List.of(stack.withQuantity(1)), trait, deny, bits(), inverted, all, stack.getQualityIndex());
            // Never broaden an exact tag to any shared tag when the player resamples another property.
            result.tag = tag;
            return result;
        }
        var entries = new ArrayList<>(examples);
        entries.add(stack.withQuantity(1));
        var result = copy(List.copyOf(entries), deny, exact);
        return result.ready() ? result : this;
    }

    private boolean itemMatches(ItemStack stack) {
        if (!ready()) return false;
        for (var entry : compiled) {
            if (entry.nested != null ? entry.nested.accepts(stack) : same(entry.item, stack)) return true;
        }
        return false;
    }

    public HandlingFilter change(boolean crouch) {
        if (!attribute() || crouch) {
            return copy(examples, !deny, exact);
        }
        Trait next = PROPERTIES.get(trait.ordinal() % PROPERTIES.size());
        return new HandlingFilter(examples, next, deny, next.bit(), 0, all, quality);
    }

    public HandlingFilter toggleAll() {
        var result = copy(examples, deny, exact);
        result.all = !all;
        return result;
    }

    public HandlingFilter resetProperties() {
        return new HandlingFilter(examples, trait, deny, 0, 0, all, quality);
    }

    /** Ignore, require, exclude, then ignore again. Each press changes just one property. */
    public HandlingFilter cycle(Trait property) {
        if (!attribute() || property == Trait.ITEMS) return this;
        return cycle(property, property == Trait.TAG ? "" : tag);
    }

    /** An empty choice keeps the broad shared-tag rule used by older cards. */
    public String tagChoice() { return tag; }

    public List<String> tags() {
        return attribute() && !examples.isEmpty() ? ItemTraits.tags(examples.getFirst().getItem()) : List.of();
    }

    public boolean testTag(String choice, ItemStack stack) {
        return !ItemStack.isEmpty(stack) && ItemTraits.hasTag(stack.getItem(), choice);
    }

    public HandlingFilter cycleTag(String choice) {
        return tags().contains(choice) ? cycle(Trait.TAG, choice) : this;
    }

    private HandlingFilter cycle(Trait property, String choice) {
        int bit = property.bit();
        int chosen = inverted(property) ? bits() & ~bit : bits() | bit;
        int negative = selected(property) && !inverted(property) ? inverted | bit : inverted & ~bit;
        if (property == Trait.TAG && !choice.equals(tag)) {
            chosen = bits() | bit;
            negative = inverted & ~bit;
        }
        var result = new HandlingFilter(examples, property, deny, chosen, negative, all, quality);
        if ((chosen & Trait.TAG.bit()) != 0) result.tag = choice;
        return result;
    }

    public boolean test(Trait property, ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getItem() == null) return false;
        return switch (property) {
            case ITEMS -> !attribute() && mailName.isEmpty() && itemMatches(stack);
            case STACKABLE -> stack.getItem().getMaxStack() > 1;
            case PLACEABLE -> stack.getBlockKey() != null && !stack.getBlockKey().isBlank();
            case TOOL -> stack.getItem().getTool() != null;
            case DURABLE -> stack.getMaxDurability() > 0;
            case DAMAGED -> stack.getMaxDurability() > 0 && stack.getDurability() < stack.getMaxDurability();
            case BADLY_DAMAGED -> stack.getMaxDurability() > 0 && stack.getDurability() <= stack.getMaxDurability() / 4;
            case RENAMED -> ItemTraits.renamed(stack);
            case FLUID_CONTAINER -> ItemTraits.container(stack);
            case CONSUMABLE -> stack.getItem().isConsumable();
            case FUEL -> com.hytaleinfinite.kinetic.mixing.Burner.quality(stack) > 0;
            case ARMOUR -> stack.getItem().getArmor() != null;
            case STORAGE -> Containers.holdsItems(stack);
            case LIGHT -> stack.getItem().getLight() != null;
            case WASHABLE -> Airing.WASHING.treats(stack);
            case CRUSHABLE -> MachineRecipes.find(Crushers.CRUSHING, stack) != null
                || MachineRecipes.find("Kinetic_Millstone", stack) != null;
            case SMELTABLE -> MachineRecipes.find("Furnace", stack) != null;
            case MILLABLE -> MachineRecipes.find("Kinetic_Millstone", stack) != null;
            case PRESSABLE -> AssemblySteps.pressing("Kinetic_Press", stack) != null;
            case SMOKABLE -> Airing.SMOKING.treats(stack);
            case HAUNTABLE -> Airing.HAUNTING.treats(stack);
            case SAWABLE -> !SawCuts.matching(stack, "").isEmpty();
            case TAG -> !examples.isEmpty() && (tag.isEmpty()
                ? ItemTraits.matches(property, examples.getFirst(), stack) : testTag(tag, stack));
            case PACK, NAME, COLOR, FLUID, RESOURCE, BOOK, EFFECT ->
                !examples.isEmpty() && ItemTraits.matches(property, examples.getFirst(), stack);
            case CATEGORY, QUALITY -> {
                Item example = examples.isEmpty() ? null : examples.getFirst().getItem();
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
        String names = samples().stream().map(id -> {
            var item = Item.getAssetMap().getAsset(id);
            return item == null ? id : Format.name(item, I18nModule.DEFAULT_LANGUAGE);
        }).collect(Collectors.joining(", "));
        if (!attribute()) return prefix + (ready() ? (exact ? "exact · " : "") + names : "Items · Left click a storage block to sample");
        String rules = PROPERTIES.stream().filter(this::selected)
            .map(p -> (inverted(p) ? "no " : "") + (p == Trait.TAG && !tag.isEmpty() ? tag : p.label))
            .collect(Collectors.joining(all ? " + " : " / "));
        return prefix + rules + (!needsSample() ? "" : ready() ? " · " + names : " · Choose a sample");
    }
}
