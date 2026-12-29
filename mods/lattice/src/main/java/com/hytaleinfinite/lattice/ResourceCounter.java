package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ordered item and fluid totals for stock, signed requests and differences.
 * Counts are exact per variant and independent of the key's stack size.
 * Iterators support removal. Edit the counter only on the calling thread. */
public final class ResourceCounter implements Iterable<ResourceCounter.Balance> {
    /** Exactly one of item or fluid is present. Liquid quantities use mB. */
    public record Balance(ItemStack item,String fluid,long amount) {
        public Balance {
            if (item==null ? fluid==null || fluid.isBlank() : ItemStack.isEmpty(item) || fluid!=null)
                throw new IllegalArgumentException("One item or fluid is required");
            if (item!=null && item.getQuantity()!=1) item=item.withQuantity(1);
        }
    }

    // Normalized ItemStack equality preserves wear, max durability, quality and metadata.
    // A fluid id is always distinct from an item with the same id.
    private final Map<Object,Long> totals=new LinkedHashMap<>();

    private static ItemStack key(ItemStack item) {
        java.util.Objects.requireNonNull(item,"item");
        if (ItemStack.isEmpty(item)) throw new IllegalArgumentException("Missing item");
        return item.getQuantity()==1 ? item : item.withQuantity(1);
    }

    public long add(ItemStack item,long count) {
        return totals.merge(key(item),count,Math::addExact);
    }

    public long addFluid(String id,long amount) {
        if (id==null || id.isBlank()) throw new IllegalArgumentException("Missing fluid");
        return totals.merge(id,amount,Math::addExact);
    }

    public long count(ItemStack item) { return totals.getOrDefault(key(item),0L); }
    public long volume(String id) { return totals.getOrDefault(id,0L); }
    public int size() { return totals.size(); }
    boolean sameStock(ResourceCounter other) { return other!=null && totals.equals(other.totals); }
    public boolean isEmpty() { return totals.isEmpty(); }
    public void clear() { totals.clear(); }
    public void removeZeros() { totals.values().removeIf(n->n==0); }
    /** Zero the counts while keeping the set and order of known keys. */
    public void reset() { totals.replaceAll((k,n)->0L); }

    public Balance first() {
        return isEmpty() ? null : balance(totals.entrySet().iterator().next());
    }

    /** Filter by the same remaining-life boundary used by a Fuzzy Card. */
    public List<Balance> variants(ItemStack item,int percent) {
        java.util.Objects.requireNonNull(item,"item");
        if (ItemStack.isEmpty(item)) return List.of();
        var result=new ArrayList<Balance>();
        totals.forEach((k,n)->{
            if (k instanceof ItemStack sample && CellRules.similar(item,sample,percent))
                result.add(new Balance(sample,null,n));
        });
        return List.copyOf(result);
    }

    private static Balance balance(Map.Entry<Object,Long> row) {
        return row.getKey() instanceof ItemStack item ? new Balance(item,null,row.getValue())
            : new Balance(null,(String)row.getKey(),row.getValue());
    }

    @Override public Iterator<Balance> iterator() {
        var rows=totals.entrySet().iterator();
        return new Iterator<>() {
            public boolean hasNext() { return rows.hasNext(); }
            public Balance next() { return balance(rows.next()); }
            public void remove() { rows.remove(); }
        };
    }

    // Two filtered views of a shared inventory overlap. Independent stores add.
    void union(ResourceCounter other) { other.totals.forEach((k,v)->totals.merge(k,v,Math::max)); }
    void combine(ResourceCounter other) { other.totals.forEach((k,v)->totals.merge(k,v,Math::addExact)); }

    List<Storage.Entry> itemEntries() {
        var out=new ArrayList<Storage.Entry>(size());
        totals.forEach((k,n)->{ if (k instanceof ItemStack item) out.add(new Storage.Entry(item,n)); });
        return out;
    }
}
