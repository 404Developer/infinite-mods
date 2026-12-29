package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import java.util.ArrayList;
import java.util.Objects;

/** Stage changes to physical slots on the world thread. No item is moved during preview. */
final class SlotEdit {
    private final ItemContainer inventory;
    private final ItemStack[] before,after;

    SlotEdit(ItemContainer items) {
        inventory=items;
        before=new ItemStack[items.getCapacity()];
        for (short i=0;i<before.length;i++) before[i]=items.getItemStack(i);
        after=before.clone();
    }

    ItemStack get(int slot) { return after[slot]; }
    int size() { return after.length; }
    boolean unchanged() {
        for (short i=0;i<size();i++) if (!Objects.equals(inventory.getItemStack(i),before[i])) return false;
        return true;
    }

    void copyFrom(ItemContainer source) {
        if (source.getCapacity()!=size()) throw new IllegalArgumentException("Slot count changed");
        for (short i=0;i<size();i++) put(i,source.getItemStack(i));
    }
    void put(int slot,ItemStack value) { after[slot]=value; }

    ItemStack take(int i) {
        ItemStack item=after[i];
        if (ItemStack.isEmpty(item)) return null;
        after[i]=item.getQuantity()==1 ? null : item.withQuantity(item.getQuantity()-1);
        return item.withQuantity(1);
    }

    // If this fails the caller discards the staged edit.
    boolean give(ItemStack item) {
        int left=item.getQuantity(),limit=item.getItem().getMaxStack();
        for (int pass=0;pass<=1;pass++) for (short i=0;i<size();i++) {
            var held=get(i);
            boolean empty=ItemStack.isEmpty(held);
            if (empty ? pass==0 : pass==1 || !held.isStackableWith(item)) continue;
            int have=empty ? 0 : held.getQuantity();
            int n=Math.min(left,limit-have);
            if (n<=0) continue;
            put(i,item.withQuantity(have+n));
            if ((left-=n)==0) return true;
        }
        return false;
    }

    private record Change(ItemContainer inventory,short slot,ItemStack old,ItemStack next) {
        boolean current() { return Objects.equals(inventory.getItemStack(slot),old); }
        boolean write() {
            if (!current()) return false;
            return inventory.setItemStackForSlot(slot,next,true).succeeded()
                && Objects.equals(inventory.getItemStack(slot),next);
        }
        void undo() {
            if (Objects.equals(inventory.getItemStack(slot),next)) inventory.setItemStackForSlot(slot,old,false);
        }
    }

    static boolean commit(SlotEdit... edits) { return commitWith(()->true,edits); }

    static boolean commitWith(java.util.function.BooleanSupplier finish,SlotEdit... edits) {
        var changes=new ArrayList<Change>();
        for (var edit:edits) for (short i=0;i<edit.size();i++) {
            if (Objects.equals(edit.before[i],edit.after[i])) continue;
            changes.add(new Change(edit.inventory,i,edit.before[i],edit.after[i]));
        }
        if (!changes.stream().allMatch(Change::current)) return false;
        int written=0;
        boolean committed=false;
        try {
            for (var change:changes) {
                if (!change.write()) return false;
                written++;
            }
            committed=finish.getAsBoolean();
            return committed;
        } finally {
            if (!committed) while (written>0) changes.get(--written).undo();
        }
    }
}
