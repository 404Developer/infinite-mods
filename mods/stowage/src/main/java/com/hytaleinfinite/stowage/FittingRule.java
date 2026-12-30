package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import java.util.Objects;

/** A matching rule travels with its fitting. Samples are references, never withdrawable inventory. */
final class FittingRule {
    enum Mode {
        DEFAULT("Default"), EXACT("Exact stack"), TYPE("Item type"), STOCK("In stock"),
        CATEGORY("Category"), SOURCE("Source mod"), DATA("Item data"), DURABILITY("Durability"), TAG("Shared tag");

        final String title;
        Mode(String title) { this.title = title; }

        boolean test(ItemStack sample, ItemStack item) {
            if (Cargo.same(sample, item)) return true;
            var a = sample.getItem();
            var b = item.getItem();
            if (a == null || b == null) return false;
            boolean sameType = sample.getItemId().equals(item.getItemId());
            return switch (this) {
                case TYPE -> sameType;
                case DATA -> sameType && metadata(sample, item);
                case DURABILITY -> sameType && sample.getDurability() == item.getDurability()
                    && sample.getMaxDurability() == item.getMaxDurability();
                case SOURCE -> sameType || sameSource(sample, item);
                case CATEGORY -> sameType || sameCategory(a, b);
                case TAG -> sameType || sameTag(a, b);
                default -> false;
            };
        }

        @SuppressWarnings("deprecation")
        private static boolean metadata(ItemStack a, ItemStack b) {
            return Objects.equals(a.getMetadata(), b.getMetadata());
        }

        private static boolean sameSource(ItemStack a, ItemStack b) {
            var source = Item.getAssetMap().getAssetPack(a.getItemId());
            return source != null && !source.isBlank() && source.equals(Item.getAssetMap().getAssetPack(b.getItemId()));
        }

        private static boolean sameCategory(Item a, Item b) {
            if (a.getSubCategory() != null && !a.getSubCategory().isBlank() && a.getSubCategory().equals(b.getSubCategory())) return true;
            if (a.getCategories() == null || b.getCategories() == null) return false;
            for (var x : a.getCategories()) for (var y : b.getCategories()) if (x.equals(y)) return true;
            return false;
        }

        private static boolean sameTag(Item a, Item b) {
            if (a.getData() == null || b.getData() == null) return false;
            var left = a.getData().getRawTags();
            var right = b.getData().getRawTags();
            if (left == null || right == null) return false;
            for (var entry : left.entrySet()) {
                if (!right.containsKey(entry.getKey())) continue;
                var x = entry.getValue();
                var y = right.get(entry.getKey());
                if (x == null || y == null) {
                    if (x == y) return true;
                } else {
                    if (x.length == 0 && y.length == 0) return true;
                    for (var value : x) for (var other : y) if (value.equals(other)) return true;
                }
            }
            return false;
        }
    }

    static final String KEY = "StowageFitting";
    private static final BuilderCodec<FittingRule> CODEC = BuilderCodec.builder(FittingRule.class, FittingRule::new)
        .append(new KeyedCodec<>("Version", Codec.INTEGER), (p, v) -> p.version = v, p -> p.version).add()
        .append(new KeyedCodec<>("Mode", Codec.STRING), (p, v) -> p.mode = Mode.valueOf(v), p -> p.mode.name()).add()
        .append(new KeyedCodec<>("Provider", Codec.STRING), (p, v) -> p.provider = v, p -> p.provider).add()
        .append(new KeyedCodec<>("Paused", Codec.BOOLEAN), (p, v) -> p.paused = v, p -> p.paused).add()
        .append(new KeyedCodec<>("Deny", Codec.BOOLEAN), (p, v) -> p.deny = v, p -> p.deny).add()
        .append(new KeyedCodec<>("ChildFirst", Codec.BOOLEAN), (p, v) -> p.childFirst = v, p -> p.childFirst).add()
        .append(new KeyedCodec<>("Samples", SimpleItemContainer.CODEC), (p, v) -> p.samples = v, p -> p.samples).add()
        .append(new KeyedCodec<>("RefillSlots", Codec.INT_ARRAY), (p, v) -> p.refillSlots = v, p -> p.refillSlots).add()
        .append(new KeyedCodec<>("Unit", PackUnit.CODEC), (p, v) -> p.unit = v, p -> p.unit).add()
        .append(new KeyedCodec<>("SupplySeed", ItemStack.CODEC), (p,v) -> p.seed=v, p -> p.seed).add()
        .append(new KeyedCodec<>("Vending", Codec.UUID_STRING), (p,v) -> p.vending=v, p -> p.vending).add()
        .append(new KeyedCodec<>("Deck", ReelDeck.CODEC), (p,v) -> p.deck = v, p -> p.deck).add()
        .append(new KeyedCodec<>("Work", WorkOrder.CODEC), (p,v) -> p.work = v, p -> p.work).add()
        .append(new KeyedCodec<>("Press", Compactor.CODEC), (p,v) -> p.press = v, p -> p.press).add()
        .append(new KeyedCodec<>("Bin", Disposal.CODEC), (p,v) -> p.bin = v, p -> p.bin).add()
        .append(new KeyedCodec<>("Pipe", Pipeline.CODEC), (p, v) -> p.pipe = v, p -> p.pipe).add()
        .build();
    static final KeyedCodec<FittingRule> DATA = new KeyedCodec<>(KEY, CODEC);

    private int version = 1;
    String provider;
    boolean paused, deny, childFirst;
    PackUnit unit;
    Pipeline pipe;
    ItemStack seed;
    java.util.UUID vending;
    ReelDeck deck;
    WorkOrder work;
    Compactor press;
    Disposal bin;
    Mode mode = Mode.DEFAULT;
    static final short MAX_SAMPLES = 16;
    SimpleItemContainer samples = new SimpleItemContainer(MAX_SAMPLES);
    private int[] refillSlots;

    int refillSlot(int index) { return refillSlots == null ? 0 : refillSlots[index]; }

    boolean aim(int index, int target) {
        if (index < 0 || index >= 12 || target < 0 || target > Refill.HAND
                || ItemStack.isEmpty(samples.getItemStack((short) index))) return false;
        if (refillSlots == null) refillSlots = new int[12];
        refillSlots[index] = target;
        return true;
    }

    void clearSample(int index) {
        samples.setItemStackForSlot((short) index, ItemStack.EMPTY, false);
        if (index == 8) expand();
        if (refillSlots != null) refillSlots[index] = 0;
    }

    void clearSamples() {
        samples = new SimpleItemContainer(MAX_SAMPLES);
        refillSlots = null;
    }

    private boolean validTargets(ItemStack module) {
        if (refillSlots == null) return true;
        if (Fitting.type(module) != Fitting.REFILL || !Fitting.REFILL.advanced(module)
            || samples.getCapacity() != MAX_SAMPLES || refillSlots.length != 12) return false;
        for (short i = 0; i < refillSlots.length; i++)
            if (refillSlots[i] < 0 || refillSlots[i] > Refill.HAND
                    || refillSlots[i] != 0 && ItemStack.isEmpty(samples.getItemStack(i))) return false;
        return true;
    }

    static int limit(ItemStack module) {
        var kind = Fitting.type(module);
        boolean advanced = kind.advanced(module);
        return switch (kind) {
            case REFILL -> advanced ? 12 : 6;
            case TOOL -> 8;
            case CONSUMABLE -> advanced ? 8 : 4;
            default -> advanced ? MAX_SAMPLES : 9;
        };
    }

    // An older advanced tool or potion filter can have a ninth entry. Keep
    // showing and matching it until cleared, but never fill that slot again.
    int visibleSamples(ItemStack module) {
        return limit(module) == 8 && samples.getCapacity() == 9
            && !ItemStack.isEmpty(samples.getItemStack((short) 8)) ? 9 : limit(module);
    }
    static int modes(ItemStack module) { return Fitting.type(module).advanced(module) ? Mode.values().length : 4; }

    @SuppressWarnings("deprecation")
    static FittingRule read(ItemStack module) {
        var kind = Fitting.type(module);
        if (kind == null || !Cargo.allowed(module)) return null;
        try {
            var meta = module.getMetadata();
            if (meta == null || !meta.containsKey(KEY)) {
                var rule = new FittingRule();
                rule.provider = FittingProviders.signature(module);
                if (kind == Fitting.PLAYER) rule.deck = new ReelDeck(module);
                if (WorkOrder.role(kind)) rule.work = new WorkOrder();
                if (kind == Fitting.COMPACTOR) rule.press = new Compactor();
                if (kind == Fitting.DISPOSAL) rule.bin = new Disposal();
                if (Pipeline.role(kind)) rule.pipe = Pipeline.create(kind);
                return rule;
            }
            if (!meta.isDocument(KEY)) return null;
            var rule = module.getFromMetadataOrNull(DATA);
            if (rule == null || rule.version != 1 || rule.samples.getCapacity() != 9 && rule.samples.getCapacity() != MAX_SAMPLES
                    || rule.mode.ordinal() >= modes(module) || !rule.validTargets(module)
                    || !java.util.Objects.equals(rule.provider,FittingProviders.signature(module))
                    || rule.seed != null && !Supply.accepts(module,rule.seed)
                    || rule.vending != null && (rule.seed == null || rule.paused || !Supply.CREATIVE.equals(module.getItemId()))
                    || (kind == Fitting.PLAYER) != (rule.deck != null) || rule.deck != null && !rule.deck.valid(module)
                    || WorkOrder.role(kind) != (rule.work != null) || rule.work != null && !rule.work.valid(module)
                    || (kind == Fitting.COMPACTOR) != (rule.press != null) || rule.press != null && !rule.press.valid(module)
                    || (kind == Fitting.DISPOSAL) != (rule.bin != null)
                    || Pipeline.role(kind) != (rule.pipe != null) || rule.pipe != null && !rule.pipe.valid(module)
                    || rule.unit != null && (!rule.unit.valid(module) || rule.paused && rule.unit.stored != 0)
                    || rule.childFirst && kind != Fitting.NEST || !kind.filter && (rule.mode != Mode.DEFAULT
                    || rule.deny || !rule.samples.isEmpty()) || !SaveNumbers.fitting(meta.getDocument(KEY)).equals(CODEC.encode(rule))) return null;
            boolean legacy = rule.samples.getCapacity() == 9;
            int bound = legacy ? kind.advanced(module) ? 9 : 4 : limit(module);
            for (short i = 0; i < rule.samples.getCapacity(); i++) {
                var sample = rule.samples.getItemStack(i);
                if (ItemStack.isEmpty(sample)) continue;
                if (i >= bound || !sampleAllowed(sample) && !Cargo.withdrawalOnly(sample) || sample.getQuantity() != 1) return null;
            }
            if (legacy && rule.visibleSamples(module) <= limit(module)) rule.expand();
            // Verify the encoded record before normalising an older armed filter.
            if (rule.bin != null && !rule.bin.restore(rule)) return null;
            return rule;
        } catch (RuntimeException bad) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    ItemStack write(ItemStack module) {
        try {
            var kind = Fitting.type(module);
            if (kind == null) return null;
            if (deck == null && kind == Fitting.PLAYER) deck = new ReelDeck(module);
            if (work == null && WorkOrder.role(kind)) work = new WorkOrder();
            if (press == null && kind == Fitting.COMPACTOR) press = new Compactor();
            if (bin == null && kind == Fitting.DISPOSAL) bin = new Disposal();
            if (pipe == null && Pipeline.role(kind)) pipe = Pipeline.create(kind);
            if (unit != null) {
                var previous = read(module);
                if (previous != null && previous.unit != null && (paused != previous.paused
                        || unit.side != previous.unit.side || unit.flow != previous.unit.flow)) {
                    // Reopening the same face later must not revive a previously detached cable or pipe.
                    unit.id = java.util.UUID.randomUUID();
                }
            }
            var changed = module.withMetadata(DATA, this);
            ItemMetadataValidation.requireValid(changed.getMetadata());
            return read(changed) == null ? null : changed;
        } catch (RuntimeException bad) {
            return null;
        }
    }

    private static boolean sampleAllowed(ItemStack stack) {
        return Cargo.allowed(stack) && !Fitting.known(stack.getItemId());
    }

    private void expand() {
        if (samples.getCapacity() == MAX_SAMPLES) return;
        var old = samples;
        samples = new SimpleItemContainer(MAX_SAMPLES);
        for (short i = 0; i < old.getCapacity(); i++) {
            var item = old.getItemStack(i);
            if (!ItemStack.isEmpty(item)) samples.setItemStackForSlot(i, item, false);
        }
    }

    boolean sample(ItemStack item, int limit) {
        if (!sampleAllowed(item) || limit > samples.getCapacity() || limit <= 0) return false;
        if (samples.getCapacity() > limit && !ItemStack.isEmpty(samples.getItemStack((short) limit))
                && Cargo.same(samples.getItemStack((short) limit), item)) return false;
        short empty = -1;
        for (short i = 0; i < limit; i++) {
            var there = samples.getItemStack(i);
            if (Cargo.same(there, item)) return false;
            if (empty == -1 && ItemStack.isEmpty(there)) empty = i;
        }
        if (empty == -1) return false;
        samples.setItemStackForSlot(empty, item.withQuantity(1), false);
        if (mode == Mode.DEFAULT || mode == Mode.STOCK) mode = Mode.EXACT;
        return true;
    }

    boolean matches(ItemStack item, SimpleItemContainer stock) {
        if (mode == Mode.DEFAULT) return true;
        boolean found = mode == Mode.STOCK ? Cargo.count(stock, item) > 0
            : Containers.stacks(samples).stream().anyMatch(sample -> mode.test(sample, item));
        return found != deny;
    }
}
