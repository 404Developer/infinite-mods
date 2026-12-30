package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import java.util.Arrays;
import java.util.function.IntPredicate;

/** The visible tray always holds native stacks. Each occupied reserve is tied to its exact visible variant. */
final class StackSpace {
    static final BuilderCodec<StackSpace> CODEC = BuilderCodec.builder(StackSpace.class, StackSpace::new)
        .append(new KeyedCodec<>("Scale", Codec.STRING), (s,v) -> s.scale = StackScale.valueOf(v), s -> s.scale == null ? null : s.scale.name()).add()
        .append(new KeyedCodec<>("Reserve", Codec.INT_ARRAY), (s,v) -> s.extra = v, s -> s.extra).add()
        .append(new KeyedCodec<>("Samples", SimpleItemContainer.CODEC), (s,v) -> s.samples = v, s -> s.samples).add()
        .build();

    private int[] extra;
    private SimpleItemContainer samples;
    private StackScale scale;

    private StackSpace() {}

    StackSpace(StackScale scale, int capacity) {
        this.scale = scale;
        extra = new int[capacity];
        samples = new SimpleItemContainer((short)capacity);
    }

    /** Resize and reprice only after checking that the new tray can hold every existing balance. */
    StackSpace copy(StackScale next, int size) {
        var result = new StackSpace(next,size);
        result.extra = Arrays.copyOf(extra,size);
        com.hytaleinfinite.api.item.Containers.copy(samples,result.samples);
        return result;
    }

    StackSpace copy() { return copy(scale,extra.length); }
    StackScale scale() { return scale; }

    void adopt(StackSpace checked) {
        if (checked.scale != scale || checked.extra.length != extra.length) throw new IllegalArgumentException("Different tray");
        extra = checked.extra;
        samples = checked.samples;
    }

    double fullness(SimpleItemContainer stock) {
        double total = 0;
        for (short i = 0; i < stock.getCapacity(); i++) {
            var sample = stock.getItemStack(i);
            if (!ItemStack.isEmpty(sample)) total += (double) units(this, stock, i) / scale.limit(sample);
        }
        return total;
    }

    static boolean valid(StackSpace space, SimpleItemContainer stock, SimpleItemContainer fittings) {
        var wanted = StackScale.equipped(fittings);
        if (space == null) return wanted == null;
        return wanted != null && wanted == space.scale && space.check(stock,wanted);
    }

    private boolean check(SimpleItemContainer stock, StackScale next) {
        if (stock == null || extra == null || extra.length != stock.getCapacity() || samples == null
                || samples.getCapacity() != stock.getCapacity()) return false;
        for (short i=0; i<stock.getCapacity(); i++) {
            var visible = stock.getItemStack(i);
            var sample = samples.getItemStack(i);
            if (extra[i] < 0) return false;
            if (extra[i] == 0) {
                if (!ItemStack.isEmpty(sample)) return false;
            } else if (!Cargo.same(visible,sample) || sample.getQuantity() != 1 || !Cargo.stackCandidate(sample)
                    || visible.getQuantity() != visible.getItem().getMaxStack()) return false;
            if (!ItemStack.isEmpty(visible) && (!Cargo.resolved(visible)
                    || (long)visible.getQuantity()+extra[i] > limit(next,visible))) return false;
        }
        return true;
    }

    private static int limit(StackScale tier, ItemStack sample) {
        return tier == null ? sample.getItem().getMaxStack() : tier.limit(sample);
    }

    static boolean fits(StackSpace previous, SimpleItemContainer stock, StackScale next) {
        if (previous != null) return previous.check(stock,next);
        if (next == null) return true;
        for (short i=0; i<stock.getCapacity(); i++) {
            var sample = stock.getItemStack(i);
            if (!ItemStack.isEmpty(sample) && (!Cargo.resolved(sample) || sample.getQuantity() > next.limit(sample))) return false;
        }
        return true;
    }

    static StackSpace adjust(StackSpace previous, StackScale next, int capacity) {
        if (next == null) return null;
        if (previous == null) return new StackSpace(next,capacity);
        return previous.scale == next && previous.extra.length == capacity ? previous : previous.copy(next,capacity);
    }

    boolean loaded() {
        for (int amount : extra) if (amount > 0) return true;
        return false;
    }

    static int units(StackSpace space, SimpleItemContainer stock, int slot) {
        var item = stock.getItemStack((short)slot);
        return ItemStack.isEmpty(item) ? 0 : Math.addExact(item.getQuantity(),space == null ? 0 : space.extra[slot]);
    }

    static long total(StackSpace space, SimpleItemContainer stock, ItemStack sample) {
        long result = 0;
        for (short i=0; i<stock.getCapacity(); i++) if (Cargo.same(stock.getItemStack(i),sample)) result += units(space,stock,i);
        return result;
    }

    void set(SimpleItemContainer stock, short slot, ItemStack sample, int total) {
        if (total < 0 || total > scale.limit(sample)) throw new IllegalArgumentException("Stack outside fitting capacity");
        int visible = Math.min(total,sample.getItem().getMaxStack());
        extra[slot] = total-visible;
        samples.setItemStackForSlot(slot,extra[slot] == 0 ? ItemStack.EMPTY : sample.withQuantity(1),false);
        stock.setItemStackForSlot(slot,visible == 0 ? ItemStack.EMPTY : sample.withQuantity(visible),false);
    }

    /** Supports both native offers and a bounded quantity from a counted-stock host. */
    int offer(SimpleItemContainer stock, ItemStack sample, int amount, IntPredicate skip, boolean simulate) {
        if (amount <= 0 || !Cargo.allowed(sample)) return 0;
        int left = amount, ceiling = scale.limit(sample);
        for (int pass=0; pass<2; pass++) {
            for (short i=0; i<stock.getCapacity(); i++) {
                if (skip.test(i)) continue;
                var here = stock.getItemStack(i);
                if (pass == 0 ? !Cargo.same(here,sample) : !ItemStack.isEmpty(here)) continue;
                int before = units(this,stock,i);
                int n = Math.min(left,ceiling-before);
                if (n <= 0) continue;
                if (!simulate) set(stock,i,sample,before+n);
                left -= n;
                if (left == 0) return amount;
            }
        }
        return amount-left;
    }

    static void take(StackSpace space, SimpleItemContainer stock, short slot, int n) {
        if (space == null) {
            Cargo.remove(stock,slot,n);
            return;
        }
        var item = stock.getItemStack(slot);
        int total = units(space,stock,slot);
        if (n < 0 || n > total) throw new IllegalArgumentException("Invalid stack debit");
        if (n != 0) space.set(stock,slot,item,total-n);
    }

    /** UI snapshots only. Never use the rendered quantity as a payment or an inventory sample. */
    static java.util.List<ItemStack> display(StackSpace space, SimpleItemContainer stock, int start) {
        var rows = Cargo.grid(stock, start, 27);
        if (space != null) for (int i = 0; i < rows.size(); i++) {
            if (!ItemStack.isEmpty(rows.get(i))) rows.set(i, space.display(rows.get(i), start + i));
        }
        return rows;
    }

    ItemStack display(ItemStack item, int slot) {
        if (slot < 0 || slot >= extra.length || extra[slot] == 0 || ItemStack.isEmpty(item)) return item;
        return item.withQuantity(Math.addExact(item.getQuantity(), extra[slot]));
    }

    /** Reverse a partial foreign payment into the exact slot from which it came. */
    static void refund(StackSpace space, SimpleItemContainer stock, short slot, ItemStack remainder) {
        var here = stock.getItemStack(slot);
        if (!ItemStack.isEmpty(here) && !Cargo.same(here,remainder)) throw new IllegalStateException("Refund variant changed");
        int n = Math.addExact(units(space,stock,slot),remainder.getQuantity());
        if (space == null) stock.setItemStackForSlot(slot,remainder.withQuantity(n),false);
        else space.set(stock,slot,remainder,n);
    }
}
