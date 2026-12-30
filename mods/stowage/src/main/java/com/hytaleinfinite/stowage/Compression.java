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
        .append(new KeyedCodec<>("FrontStride", Codec.INTEGER), (c,v) -> c.stride=v, c -> c.stride==1 ? null : c.stride).add()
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
    // Ordinary inventories group consecutive slots. A limited barrel reserves one entire front per form.
    private int stride = 1;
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
            next.stride = band.stride;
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
    int span() { return width() * stride; }
    boolean holds(int slot) { return first <= slot && slot < first + span(); }
    boolean anchor(int slot) { return holds(slot) && (slot-first)%stride==0; }
    int position(int form) { return first + form * stride; }
    int part(ItemStack item) { return stride == 1 ? 0 : first / stride + form(item); }
    int index(int slot) { return (slot-first)/stride; }
    ItemStack sample(int slot) { return new ItemStack(forms[index(slot)]); }
    int capacity(int slot, StackLimit scale) { return capacity(scale) / price(index(slot)); }
    void resize(int stacks) {
        if (stride == 1) return;
        first = first / stride * stacks;
        stride = stacks;
    }

    private Compaction.Recipe specification() {
        return new Compaction.Recipe(id, List.of(forms), Arrays.stream(ratios).boxed().toList());
    }

    /** Removing a recipe freezes the affected range. A changed ratio cannot redeem old stock. */
    boolean active() {
        var live = Compaction.lookup(forms[0]);
        return sameChain(live) && Compaction.eligible(new ItemStack(forms[0]),width()) == live;
    }

    private boolean sameChain(Compaction.Recipe live) {
        if (live == null || !id.equals(live.id()) || live.items().size() < width()) return false;
        if (stride == 1) return live.equals(specification());
        // Two fronts may expose the first pair in a three-form chain. No third form is redeemable.
        return List.of(forms).equals(live.items().subList(0,width()))
            && Arrays.stream(ratios).boxed().toList().equals(live.ratios().subList(0,width()-1));
    }

    // A reduction to one per stack disables new compaction. Only the exact,
    // unchanged recipe may still release the original base units. A missing
    // definition, new portable item or changed ratio keeps the run frozen.
    boolean redeemable() {
        if (active()) return true;
        if (!sameChain(Compaction.lookup(forms[0]))) return false;
        boolean single = false;
        for (var id : forms) {
            var item = new ItemStack(id);
            if (!Cargo.stackCandidate(item)) return false;
            if (item.getItem().getMaxStack() == 1) single = true;
        }
        return single;
    }

    static boolean valid(Cabinet tray, Compression[] groups, SimpleItemContainer gear, StackLimit scale) {
        if (groups == null) return true;
        boolean limited = tray.spec().family() == StoreKind.Family.LIMITED;
        if (groups.length == 0 || !tray.plannable() && !limited || !tray.supportsGear() || gear == null
                || Fitting.COMPRESSION.active(gear) == null || Fitting.COMPACTOR.index(gear) >= 0) return false;
        int next = 0;
        var ids = new HashSet<String>();
        try {
            for (var group : groups) {
                if (group == null || group.stride != (limited ? tray.spec().stacks() : 1)
                        || group.first < next || group.first % group.stride != 0 || group.first > tray.slots() - group.span()
                        || group.balance < 0 || !ids.add(group.specification().id())) return false;
                next = group.first + group.span();
                for (int slot = group.first; slot < next; slot++) {
                    if (limited && group.anchor(slot) && !tray.acceptsFront(slot/group.stride,group.sample(slot))) return false;
                    if (!ItemStack.isEmpty(tray.items().getItemStack((short)slot)) || tray.reserved(slot)
                            || tray.excluded(slot) || tray.remembered(slot) != null || tray.displaySlot() == slot) return false;
                }
                // Existing balances can exceed today's recipe capacity after a definition
                // change. Only a deliberate change of fitting must fit the new limit.
                if (!java.util.Objects.equals(scale, tray.space() == null ? null : tray.space().scale())
                        && group.redeemable() && group.balance > group.capacity(scale)) return false;
            }
            return true;
        } catch (RuntimeException bad) {
            return false;
        }
    }

    static Compression start(Cabinet tray, int first) {
        boolean limited = tray.spec().family() == StoreKind.Family.LIMITED;
        if (!tray.plannable() && !limited || first < 0 || first >= tray.slots()) return null;
        var sample = tray.items().getItemStack((short)first);
        if (ItemStack.isEmpty(sample)) return null;
        var recipe = Compaction.lookup(sample.getItemId());
        if (recipe == null || tray.group(sample) != null) return null;
        var band = new Compression();
        int width = recipe.items().size();
        if (limited) {
            band.stride = tray.spec().stacks();
            first -= first % band.stride;
            width = Math.min(width, (tray.slots() - first) / band.stride);
        }
        if (width < 2 || first > tray.slots() - width * band.stride) return null;
        band.first = first;
        band.id = recipe.id();
        band.forms = recipe.items().subList(0,width).toArray(String[]::new);
        band.ratios = recipe.ratios().subList(0,width-1).stream().mapToInt(Integer::intValue).toArray();
        long sum = 0;
        for (int slot = first; slot < first + band.span(); slot++) {
            if (tray.linked(slot) != null || tray.preserveSlot(slot) || tray.displaySlot() == slot) return null;
            if (limited && band.anchor(slot) && !tray.acceptsFront(slot/band.stride,band.sample(slot))) return null;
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

    int capacity(StackLimit scale) {
        long limit = 0;
        for (int i = 0; i < width(); i++) {
            var sample = new ItemStack(forms[i]);
            int size = scale == null ? sample.getItem().getMaxStack() : scale.limit(sample);
            limit += (long)price(i) * size * stride;
        }
        return (int)Math.min(limit,Integer.MAX_VALUE);
    }

    int units(int slot) { return anchor(slot) ? balance / price(index(slot)) : 0; }

    int offer(StackLimit scale, ItemStack sample, int count, boolean simulate) {
        int form = form(sample);
        if (form < 0 || !active() || count <= 0) return 0;
        int cost = price(form);
        int n = Math.min(count, Math.max(0, capacity(scale)-balance) / cost);
        if (!simulate) balance += n * cost;
        return n;
    }

    ItemStack canonical() { return new ItemStack(forms[0]); }

    ItemStack preview(int slot, int max) {
        if (!anchor(slot) || max <= 0 || !(slot == first ? redeemable() : active())) return null;
        var sample = sample(slot);
        int n = Math.min(max, Math.min(units(slot),sample.getItem().getMaxStack()));
        return n == 0 ? null : sample.withQuantity(n);
    }

    ItemStack display(int slot) {
        if (!anchor(slot) || !(slot == first ? redeemable() : active())) return ItemStack.EMPTY;
        var stack = new ItemStack(forms[index(slot)], Math.max(1,units(slot)));
        if (units(slot) > 0) return stack;
        var title = com.hypixel.hytale.server.core.Message.raw("No " + forms[index(slot)].replace('_', ' ') + " ready");
        var hint = com.hypixel.hytale.server.core.Message.raw("Linked form. " + balance + " base items in this group.");
        return stack.withMetadata(com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata.KEYED_CODEC,
            new com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata(title,hint));
    }

    void debit(int slot, int quantity) {
        if (!anchor(slot) || quantity < 0 || quantity > units(slot)) throw new IllegalArgumentException("Invalid form debit");
        balance -= quantity * price(index(slot));
    }
}
