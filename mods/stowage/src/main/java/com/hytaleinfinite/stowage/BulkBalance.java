package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.AbstractList;
import java.util.Objects;

/** Each non-empty bin keeps a real first stack. Units includes it. Remaining stacks are virtual. */
final class BulkBalance {
    static final BuilderCodec<BulkBalance> CODEC = BuilderCodec.builder(BulkBalance.class, BulkBalance::new)
        .append(new KeyedCodec<>("Units", Codec.INT_ARRAY), (b, v) -> b.units = v, b -> b.units).add()
        .append(new KeyedCodec<>("Recipe", Codec.STRING), (b, v) -> b.recipe = v, b -> b.recipe).add()
        .build();
    private int[] units = new int[4];
    private String recipe = "";

    BulkBalance copy() {
        var copy = new BulkBalance();
        copy.units = units.clone();
        copy.recipe = recipe;
        return copy;
    }

    private static int bins(Cabinet tray) { return tray.spec().compact() ? 1 : tray.spec().compartments(); }
    private static int bin(Cabinet tray, int part) { return tray.spec().compact() ? 0 : part; }

    private static ItemStack base(Cabinet tray, int index) {
        var stack = tray.items().getItemStack((short) tray.start(index));
        return ItemStack.isEmpty(stack) ? tray.lock(index) : stack.withQuantity(1);
    }

    private Compaction.Recipe chain(Cabinet tray) {
        var low = base(tray, 0);
        if (low == null || !tray.spec().compact()) return null;
        // A bridge may have claimed one form since the first deposit. Do not convert
        // that balance into another item while it is portable.
        var result = Compaction.eligible(low, tray.spec().compartments());
        // A removed or changed recipe can always be emptied in the original base units.
        return result != null && result.signature().equals(recipe) ? result : null;
    }

    int factor(Cabinet tray, int part) {
        if (!tray.spec().compact() || part == 0) return 1;
        var chain = chain(tray);
        return chain == null || part >= chain.items().size() ? 0 : chain.weight(part);
    }

    ItemStack sample(Cabinet tray, int part) {
        if (!tray.spec().compact() || part == 0) return base(tray, part);
        var chain = chain(tray);
        if (chain == null || part >= chain.items().size()) return null;
        var item = new ItemStack(chain.items().get(part));
        return Cargo.allowed(item) ? item : null;
    }

    int count(Cabinet tray, int part) {
        int factor = factor(tray, part);
        return factor > 0 ? units[bin(tray, part)] / factor : 0;
    }

    private static int capacity(Cabinet tray, ItemStack base, DrawerFittings fittings) {
        int size = base.getItem().getMaxStack();
        int baseLimit = tray.spec().compact() ? StowageSettings.current().compacting(tray.spec().compartments())
            : (int) Math.min(Integer.MAX_VALUE, (long) size * tray.spec().stacks());
        return fittings.capacity(baseLimit, size);
    }
    int capacity(Cabinet tray, int part) {
        int ratio = factor(tray, part);
        var low = base(tray, bin(tray, part));
        return low == null || ratio == 0 ? 0 : capacity(tray, low, tray.fittings()) / ratio;
    }
    boolean fits(Cabinet tray, DrawerFittings next) {
        // An intentional hardware change must still fit every item.
        for (int i = 0; i < bins(tray); i++) {
            var sample = base(tray, i);
            if (units[i] > 0 && (sample == null || !Cargo.retained(sample) || units[i] > capacity(tray, sample, next))) return false;
        }
        return true;
    }

    boolean valid(Cabinet tray, boolean recovering) {
        if (units == null || units.length != 4 || recipe == null || recipe.length() > 768 || !tray.spec().rack()) return false;
        if (tray.spec().compact() ? recipe.isEmpty() != (base(tray, 0) == null) : !recipe.isEmpty()) return false;
        for (int p = 0; p < units.length; p++) {
            if (units[p] < 0 || p >= bins(tray) && (units[p] != 0 || tray.lock(p) != null)) return false;
        }
        for (short s = 0; s < tray.slots(); s++) {
            int p = s / tray.spec().stacks();
            var real = tray.items().getItemStack(s);
            if (p >= bins(tray) || units[p] == 0 || s != tray.start(p)) {
                if (!ItemStack.isEmpty(real)) return false;
            } else if (ItemStack.isEmpty(real) || real.getQuantity() > units[p]
                    || !Cargo.retained(real.withQuantity(1), recovering)
                    || tray.lock(p) != null && !Cargo.same(tray.lock(p), real)) return false;
        }
        return true;
    }

    /** Units includes the visible stack. Resize just the display, never the balance. */
    void restore(Cabinet tray) {
        for (int i = 0; i < bins(tray); i++) {
            if (units[i] == 0) continue;
            var stack = tray.items().getItemStack((short) tray.start(i));
            if (stack.getQuantity() != Math.min(units[i], stack.getItem().getMaxStack()))
                set(tray, i, stack, units[i]);
        }
    }

    int rank(Cabinet tray, int part, ItemStack item) {
        if (tray.spec().compact()) {
            var next = Compaction.eligible(item, tray.spec().compartments());
            if (next == null || next.items().indexOf(item.getItemId()) != part
                    || !recipe.isEmpty() && !recipe.equals(next.signature())) return -1;
        }
        var sample = sample(tray, part);
        if (sample == null) return 2;
        return Cargo.same(item, sample) ? (tray.locked(part) ? 0 : 1) : -1;
    }

    void set(Cabinet tray, int bin, ItemStack low, int quantity) {
        units[bin] = quantity;
        tray.items().setItemStackForSlot((short) tray.start(bin), quantity == 0 ? ItemStack.EMPTY
            : low.withQuantity(Math.min(quantity, low.getItem().getMaxStack())), false);
        if (quantity == 0 && !tray.locked(bin)) recipe = "";
    }

    void bind(Compaction.Recipe chain) { recipe = chain == null ? "" : chain.signature(); }

    int put(Cabinet tray, int part, ItemStack item, boolean simulate) {
        return putAmount(tray, part, item, item.getQuantity(), simulate);
    }

    int putAmount(Cabinet tray, int part, ItemStack item, int amount, boolean simulate) {
        var chain = tray.spec().compact() ? Compaction.eligible(item, tray.spec().compartments()) : null;
        if (tray.spec().compact() && chain == null) return 0;
        int ratio = chain == null ? 1 : chain.weight(part);
        var low = chain == null ? item : new ItemStack(chain.items().getFirst());
        int i = bin(tray, part);
        int n = Math.min(amount, Math.max(0, capacity(tray, low, tray.fittings()) - units[i]) / ratio);
        if (!simulate && n > 0) {
            if (chain != null) bind(chain);
            set(tray, i, low, units[i] + n * ratio);
        }
        return Math.max(n, 0);
    }

    ItemStack preview(Cabinet tray, int part, int max) {
        int n = Math.min(count(tray, part), max);
        if (n <= 0) return null;
        var sample = sample(tray, part);
        return sample == null ? null : sample.withQuantity(Math.min(n, sample.getItem().getMaxStack()));
    }

    void remove(Cabinet tray, int part, int n) {
        int ratio = factor(tray, part), i = bin(tray, part);
        if (ratio <= 0 || n <= 0 || n > units[i] / ratio) throw new IllegalArgumentException("Invalid bulk withdrawal");
        set(tray, i, base(tray, i), units[i] - n * ratio);
    }

    /** A bounded-memory snapshot for existing callers. StockView uses report() directly. */
    java.util.List<ItemStack> contents(Cabinet tray) {
        var examples = new ItemStack[bins(tray)];
        var totals = units.clone();
        long n = 0;
        for (int i = 0; i < examples.length; i++) {
            if (totals[i] == 0) continue;
            examples[i] = Objects.requireNonNull(base(tray, i));
            n += Math.ceilDiv(totals[i], examples[i].getItem().getMaxStack());
        }
        int size = (int) Math.min(Integer.MAX_VALUE, n);
        return new AbstractList<>() {
            @Override public int size() { return size; }
            @Override public ItemStack get(int slot) {
                Objects.checkIndex(slot, size);
                for (int i = 0; i < examples.length; i++) {
                    if (examples[i] == null) continue;
                    int max = examples[i].getItem().getMaxStack();
                    int stacks = Math.ceilDiv(totals[i], max);
                    if (slot < stacks) return examples[i].withQuantity(Math.min(max, totals[i] - slot * max));
                    slot -= stacks;
                }
                throw new IndexOutOfBoundsException();
            }
        };
    }
}
