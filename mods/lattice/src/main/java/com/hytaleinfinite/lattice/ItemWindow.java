package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;
import java.util.function.IntPredicate;
import java.util.function.Predicate;

/** An indexed view of real Hytale stacks for a Lattice machine. A nested
 * range still points directly into the underlying tray. Iteration skips
 * empty slots. Read and mutate on the machine's owning world thread. */
public final class ItemWindow implements ItemPort,Iterable<ItemStack> {
    private final SimpleItemContainer tray;
    private final int start,size;
    private final IntPredicate editable;
    private final IntUnaryOperator limits;
    private static final IntUnaryOperator NATIVE=slot->Integer.MAX_VALUE;
    private static final int TOP_UP_SIZE=54;
    private final Changes changes;

    private static final class Changes {
        final IntConsumer listener;
        Transaction active;
        Changes(IntConsumer listener) { this.listener=Objects.requireNonNull(listener); }

        void wrote(short index,ItemStack before) {
            if (active==null) listener.accept(index);
            else active.remember(index,before);
        }
    }

    /** Opens a savepoint shared by every view of this tray. Changes are readable
     * immediately on the world thread. Use try-with-resources, and commit the
     * innermost scope first. Closing without commit restores its previous state. */
    public Transaction beginTransaction() {
        return changes.active=new Transaction(changes.active);
    }

    public final class Transaction implements AutoCloseable {
        private final Transaction parent;
        private final LinkedHashMap<Short,ItemStack> saved=new LinkedHashMap<>();
        private boolean closed;

        private Transaction(Transaction parent) { this.parent=parent; }

        private void remember(short at,ItemStack before) {
            // Null is a saved empty slot, distinct from an untouched slot.
            if (!saved.containsKey(at)) saved.put(at,before);
        }

        private void finish() {
            if (closed || changes.active!=this) throw new IllegalStateException("Expected the active inventory transaction");
            closed=true;
            changes.active=parent;
        }

        /** Publish each changed slot once in first-write order on outer commit. */
        public void commit() {
            finish();
            if (parent!=null) saved.forEach(parent::remember);
            else {
                var indices=new ArrayList<Short>();
                saved.forEach((at,previous)->{
                    if (!Objects.equals(previous,tray.getItemStack(at))) indices.add(at);
                });
                for (short at:indices) changes.listener.accept(at);
            }
        }

        @Override public void close() {
            if (closed) return;
            finish();
            saved.forEach((at,previous)->{
                if (ItemStack.isEmpty(previous)) tray.removeItemStackFromSlot(at);
                else tray.setItemStackForSlot(at,previous,false);
            });
        }
    }


    /** The predicate receives absolute slot indices, including for nested windows. */
    public ItemWindow(int size,IntPredicate editable) { this(size,editable,i->{}); }

    /** Both callbacks receive absolute slots, even for writes through a range. */
    public ItemWindow(int size,IntPredicate editable,IntConsumer changed) {
        this(size,editable,NATIVE,changed);
    }

    /** A machine can further restrict normal transfers on an absolute slot.
     * A non-positive limit leaves the slot open for withdrawal only. */
    public ItemWindow(int size,IntPredicate editable,IntUnaryOperator limits,IntConsumer changed) {
        this.limits=Objects.requireNonNull(limits);
        this.changes=new Changes(changed);
        if (size<0 || size>Short.MAX_VALUE) throw new IllegalArgumentException("Invalid capacity");
        tray=new SimpleItemContainer((short)Math.max(1,size));
        this.size=size;
        this.start=0;
        this.editable=Objects.requireNonNull(editable);
    }

    public ItemWindow(int size) { this(size,i->true); }

    // Internal trays have no native per-slot limits. Machines decide what goes in.
    ItemWindow(SimpleItemContainer tray) { this(tray,0,tray.getCapacity(),i->true,NATIVE,new Changes(i->{})); }

    private ItemWindow(SimpleItemContainer tray,int start,int size,IntPredicate editable,IntUnaryOperator limits,Changes changes) {
        this.limits=limits;
        this.changes=changes;
        this.tray=tray;
        this.start=start;
        this.size=size;
        this.editable=editable;
    }

    public int size() { return size; }

    public ItemWindow range(int offset,int length) {
        Objects.checkFromIndexSize(offset,length,size);
        return new ItemWindow(tray,start+offset,length,editable,limits,changes);
    }

    public ItemWindow slot(int index) { return range(index,1); }

    public ItemWindow readOnly() { return new ItemWindow(tray,start,size,i->false,limits,changes); }

    private short absolute(int index) { return (short)(start+Objects.checkIndex(index,size)); }

    public ItemStack get(int index) { return tray.getItemStack(absolute(index)); }

    public boolean set(int index,ItemStack stack) {
        if (!ItemStack.isEmpty(stack) && stack.getQuantity()>capacity(index,stack)) return false;
        return setDirect(index,stack);
    }

    /** Restore a saved internal slot even if its historical stack was larger
     * than today's insertion limit. Normal withdrawals still respect native
     * item limits. The edit mask applies to every write, including restores. */
    public boolean setDirect(int index,ItemStack stack) {
        short at=absolute(index);
        if (!editable.test(at)) return false;
        var previous=tray.getItemStack(at);
        if (ItemStack.isEmpty(stack)) {
            if (ItemStack.isEmpty(previous)) return true;
            if (!tray.removeItemStackFromSlot(at).succeeded()) return false;
        } else {
            if (stack.equals(previous)) return true;
            if (!tray.setItemStackForSlot(at,stack,true).succeeded()) return false;
        }
        changes.wrote(at,previous);
        return true;
    }

    @Override public boolean canInsert() {
        for (int i=0;i<size;i++) if (editable.test(start+i) && limits.applyAsInt(start+i)>0) return true;
        return false;
    }
    @Override public boolean canExtract() {
        for (int i=0;i<size;i++) if (editable.test(start+i)) return true;
        return false;
    }

    public boolean isEmpty() {
        for (int i=0;i<size;i++) if (!ItemStack.isEmpty(get(i))) return false;
        return true;
    }

    @Override public Iterator<ItemStack> iterator() {
        var snapshot=new ArrayList<ItemStack>();
        for (int i=0;i<size;i++) {
            var held=get(i);
            if (!ItemStack.isEmpty(held)) snapshot.add(held);
        }
        return List.copyOf(snapshot).iterator();
    }

    private static int limit(ItemStack item) { return Math.max(1,item.getItem().getMaxStack()); }

    public int capacity(int index,ItemStack sample) {
        int cap=limits.applyAsInt(absolute(index));
        return ItemStack.isEmpty(sample) ? 0 : Math.clamp(cap,0,limit(sample));
    }

    /** Normalized 0–15 inventory fullness for Signals integrations. */
    public int signal() {
        double sum=0;
        for (var held:this) sum+=Math.min(1,(double)held.getQuantity()/limit(held));
        return sum<=0 ? 0 : 1+(int)(14*sum/size);
    }

    /** Compact trays prefer partial stacks. Larger inventories scan only once. */
    public int destination(ItemStack sample) {
        if (ItemStack.isEmpty(sample)) return -1;
        int empty=-1;
        for (int i=0;i<size;i++) {
            if (!editable.test(start+i)) continue;
            int cap=capacity(i,sample);
            if (cap==0) continue;
            var held=get(i);
            if (ItemStack.isEmpty(held)) {
                if (size>TOP_UP_SIZE) return i;
                if (empty<0) empty=i;
            } else if (sample.isStackableWith(held) && held.getQuantity()<cap) return i;
        }
        return empty;
    }

    public int insert(int index,ItemStack stack,boolean simulate) {
        short at=absolute(index);
        if (!editable.test(at) || ItemStack.isEmpty(stack)) return 0;
        var previous=tray.getItemStack(at);
        if (!ItemStack.isEmpty(previous) && !previous.isStackableWith(stack)) return 0;
        int current=ItemStack.isEmpty(previous) ? 0 : previous.getQuantity();
        int add=Math.min(stack.getQuantity(),capacity(index,stack)-current);
        if (add<=0) return 0;
        var portion=stack.withQuantity(add);
        // The portion is already clipped to this slot. Hytale's all-or-nothing
        // preview rejects even exact top-ups on occupied slots. Use the
        // incremental probe with native filters enabled.
        if (simulate) return tray.canAddItemStackToSlot(at,portion,false,true) ? add : 0;
        var result=tray.addItemStackToSlot(at,portion,true,true);
        if (!result.succeeded()) return 0;
        changes.wrote(at,previous);
        return add;
    }

    @Override public int insert(ItemStack stack,boolean simulate) {
        if (ItemStack.isEmpty(stack)) return 0;
        int left=stack.getQuantity();
        int scans=size<=TOP_UP_SIZE ? 2 : 1;
        for (int pass=0;pass<scans && left>0;pass++) for (int i=0;i<size && left>0;i++) {
            if (scans==2 && ItemStack.isEmpty(get(i))!=(pass==1)) continue;
            left-=insert(i,stack.withQuantity(left),simulate);
        }
        return stack.getQuantity()-left;
    }

    @Override public boolean canInsertAll(List<ItemStack> stacks) {
        var trial=new ItemWindow(tray.clone(),start,size,editable,limits,new Changes(i->{}));
        for (var stack:stacks)
            if (ItemStack.isEmpty(stack) || trial.insert(stack,false)!=stack.getQuantity()) return false;
        return true;
    }

    public ItemStack extract(int index,ItemStack key,int max,boolean simulate) {
        short at=absolute(index);
        var held=tray.getItemStack(at);
        if (max<1 || !editable.test(at) || ItemStack.isEmpty(held)
                || ItemStack.isEmpty(key) || !held.isStackableWith(key)) return null;
        int count=Math.min(max,Math.min(limit(held),held.getQuantity()));
        if (simulate) return held.withQuantity(count);
        var removed=tray.removeItemStackFromSlot(at,held,count,true,true);
        if (!removed.succeeded()) return null;
        changes.wrote(at,held);
        return removed.getOutput();
    }

    /** ItemPort filters see complete held stacks. */
    @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) {
        return collect(max,null,filter,simulate,false);
    }

    /** A destination can instead check each exact proposed portion, in order.
     * Once one variant is accepted, no incompatible variants are offered. */
    public ItemStack take(int max,ItemStack key,Predicate<ItemStack> destination,boolean simulate) {
        return collect(max,key,destination,simulate,true);
    }

    private ItemStack collect(int max,ItemStack key,Predicate<ItemStack> accept,boolean simulate,boolean clipped) {
        int count=0;
        for (int i=0;i<size && count<max;i++) {
            var held=get(i);
            if (ItemStack.isEmpty(held) || !editable.test(start+i)
                    || !ItemStack.isEmpty(key) && !held.isStackableWith(key)) continue;
            var offer=extract(i,held,max-count,true);
            if (ItemStack.isEmpty(offer)) continue;
            if (accept!=null && !accept.test(clipped ? offer : held) || get(i)!=held) continue;
            var moved=simulate ? offer : extract(i,held,offer.getQuantity(),false);
            if (ItemStack.isEmpty(moved)) continue;
            if (ItemStack.isEmpty(key)) key=moved;
            count+=moved.getQuantity();
        }
        return count==0 ? null : key.withQuantity(count);
    }
}
