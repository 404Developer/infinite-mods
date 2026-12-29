package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** One run of consecutive tray slots. The adjacent forms are alternative prices for one balance. */
final class Compression {
    private static final BuilderCodec<Compression> CODEC = BuilderCodec.builder(Compression.class, Compression::new)
        .append(new KeyedCodec<>("First", Codec.INTEGER), (c,v) -> c.first=v, c -> c.first).add()
        .append(new KeyedCodec<>("Recipe", Codec.STRING), (c,v) -> c.id=v, c -> c.id).add()
        .append(new KeyedCodec<>("Forms", Codec.STRING_ARRAY), (c,v) -> c.forms=v, c -> c.forms).add()
        .append(new KeyedCodec<>("Ratios", Codec.INT_ARRAY), (c,v) -> c.ratios=v, c -> c.ratios).add()
        .append(new KeyedCodec<>("Balance", Codec.INTEGER), (c,v) -> c.balance=v, c -> c.balance).add()
        .build();
    static final ArrayCodec<Compression> GROUPS = new ArrayCodec<>(CODEC, n -> {
        if (n > 66) throw new IllegalArgumentException("Too many compression groups");
        return new Compression[n];
    });

    private int first = -1, balance = -1;
    private String id;
    private String[] forms;
    private int[] ratios;

    private Compression() {}

    static Compression[] copy(Compression[] source) {
        if (source == null) return null;
        var result = new Compression[source.length];
        for (int i = 0; i < source.length; i++) {
            var band = source[i];
            var next = new Compression();
            next.first = band.first;
            next.id = band.id;
            next.forms = band.forms.clone();
            next.ratios = band.ratios.clone();
            next.balance = band.balance;
            result[i] = next;
        }
        return result;
    }

    int first() { return first; }
    int width() { return forms.length; }
    int balance() { return balance; }
    boolean holds(int slot) { return first <= slot && slot < first + width(); }

    private Compaction.Recipe specification() {
        return new Compaction.Recipe(id, List.of(forms), Arrays.stream(ratios).boxed().toList());
    }

    /** Removing a recipe freezes the affected range. A changed ratio cannot redeem old stock. */
    boolean active() {
        var live = Compaction.lookup(forms[0]);
        return live != null && live.equals(specification()) && Compaction.eligible(new ItemStack(forms[0]),width()) == live;
    }

    static boolean valid(Cabinet tray, Compression[] groups, SimpleItemContainer gear, StackScale scale) {
        if (groups == null) return true;
        if (groups.length == 0 || !tray.plannable() || !tray.supportsGear() || gear == null
                || Fitting.COMPRESSION.active(gear) == null || Fitting.COMPACTOR.index(gear) >= 0) return false;
        int next = 0;
        var ids = new HashSet<String>();
        try {
            for (var group : groups) {
                if (group == null || group.first < next || group.first > tray.slots() - group.width()
                        || group.balance < 0 || !ids.add(group.specification().id())) return false;
                next = group.first + group.width();
                for (int slot = group.first; slot < next; slot++) {
                    if (!ItemStack.isEmpty(tray.items().getItemStack((short)slot)) || tray.reserved(slot)
                            || tray.excluded(slot) || tray.remembered(slot) != null || tray.displaySlot() == slot) return false;
                }
                if (group.active() && group.balance > group.capacity(scale)) return false;
            }
            return true;
        } catch (RuntimeException bad) {
            return false;
        }
    }

    static Compression start(Cabinet tray, int first) {
        if (!tray.plannable() || first < 0 || first >= tray.slots()) return null;
        var sample = tray.items().getItemStack((short)first);
        if (ItemStack.isEmpty(sample)) return null;
        var recipe = Compaction.lookup(sample.getItemId());
        if (recipe == null || tray.group(sample) != null || first > tray.slots() - recipe.items().size()) return null;
        var band = new Compression();
        band.first = first;
        band.id = recipe.id();
        band.forms = recipe.items().toArray(String[]::new);
        band.ratios = recipe.ratios().stream().mapToInt(Integer::intValue).toArray();
        long sum = 0;
        for (int slot = first; slot < first + band.width(); slot++) {
            if (tray.linked(slot) != null || tray.preserveSlot(slot) || tray.displaySlot() == slot) return null;
            var here = tray.items().getItemStack((short)slot);
            if (ItemStack.isEmpty(here)) continue;
            if (Compaction.eligible(here,band.width()) != recipe) return null;
            sum += (long) tray.units(slot) * band.price(band.form(here));
        }
        if (sum < 1 || sum > band.capacity(tray.space() == null ? null : tray.space().scale())) return null;
        band.balance = (int)sum;
        return band;
    }

    int form(ItemStack sample) {
        if (ItemStack.isEmpty(sample)) return -1;
        for (int i = 0; i < width(); i++) {
            if (forms[i].equals(sample.getItemId()) && new ItemStack(forms[i],sample.getQuantity()).equals(sample)) return i;
        }
        return -1;
    }

    private int price(int form) {
        int cost = 1;
        for (int i = 0; i < form; i++) cost *= ratios[i];
        return cost;
    }

    int capacity(StackScale scale) {
        long limit = 0;
        for (int i = 0; i < width(); i++) {
            var sample = new ItemStack(forms[i]);
            int size = scale == null ? sample.getItem().getMaxStack() : scale.limit(sample);
            limit += (long)price(i) * size;
        }
        return (int)Math.min(limit,Integer.MAX_VALUE);
    }

    int units(int slot) { return balance / price(slot-first); }

    int offer(StackScale scale, ItemStack sample, int count, boolean simulate) {
        int form = form(sample);
        if (form < 0 || !active() || count <= 0) return 0;
        int cost = price(form);
        int n = Math.min(count, Math.max(0, capacity(scale)-balance) / cost);
        if (!simulate) balance += n * cost;
        return n;
    }

    ItemStack canonical() { return new ItemStack(forms[0]); }

    ItemStack preview(int slot, int max) {
        if (!active() || max <= 0) return null;
        var sample = new ItemStack(forms[slot-first]);
        int n = Math.min(max, Math.min(units(slot),sample.getItem().getMaxStack()));
        return n == 0 ? null : sample.withQuantity(n);
    }

    ItemStack display(int slot) {
        if (!active()) return ItemStack.EMPTY;
        var stack = new ItemStack(forms[slot-first], Math.max(1,units(slot)));
        if (units(slot) > 0) return stack;
        var title = com.hypixel.hytale.server.core.Message.raw("No " + forms[slot-first].replace('_', ' ') + " ready");
        var hint = com.hypixel.hytale.server.core.Message.raw("Linked form. " + balance + " base items in this group.");
        return stack.withMetadata(com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata.KEYED_CODEC,
            new com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata(title,hint));
    }

    void debit(int slot, int quantity) {
        if (!holds(slot) || quantity < 0 || quantity > units(slot)) throw new IllegalArgumentException("Invalid form debit");
        balance -= quantity * price(slot-first);
    }
}
