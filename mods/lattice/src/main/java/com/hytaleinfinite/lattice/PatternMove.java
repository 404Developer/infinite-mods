package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.item.ContainerPort;

/** The caller has checked access and owns the selected provider's slot lock.
 * Resolve both local and linked moves against the original inventory slot. */
final class PatternMove {
    private PatternMove() {}

    static String put(DriveSlots bank,short slot,ItemStack prior,ItemContainer from,short index,ItemStack held,boolean remote) {
        if (ItemStack.isEmpty(held) || from.getItemStack(index)!=held || bank.read(slot)!=prior) return "Slot changed";
        if (!ItemStack.isEmpty(prior)) {
            if (held.getQuantity()!=1 || prior.getQuantity()!=1) return "Select a single pattern";
            if (!from.replaceItemStackInSlot(index,held,prior).succeeded()) return "Inventory changed";
            bank.exchange(slot,held,remote);
            return "Patterns exchanged";
        }
        if (!from.removeItemStackFromSlot(index,1).succeeded()) return "Slot changed";
        bank.exchange(slot,held.withQuantity(1),remote);
        return "Pattern installed";
    }

    static String take(DriveSlots bank,short slot,ItemStack[] pictured,ItemContainer pockets,boolean remote,String action) {
        return take(bank,slot,pictured,ContainerPort.of(pockets),remote,action);
    }

    static String take(DriveSlots bank,short slot,ItemStack[] pictured,com.hytaleinfinite.api.item.ItemPort bag,boolean remote,String action) {
        boolean all=action.equals("Row"), copy=action.equals("Copy");
        short start=all ? 0 : slot;
        int end=all ? bank.getCapacity() : slot+1;
        for (short i=start;i<end;i++) if (bank.read(i)!=pictured[i]) return "Provider changed";
        int count=0;
        boolean full=false;
        for (short i=start;i<end;i++) {
            var item=pictured[i];
            if (ItemStack.isEmpty(item)) continue;
            int n=bag.insert(all ? item : item.withQuantity(1),false);
            if (n==0) { full=true; continue; }
            if (copy) return "Pattern copied";
            int left=item.getQuantity()-n;
            if (left>0) full=true;
            bank.exchange(i,left==0 ? null : item.withQuantity(left),remote);
            count+=n;
        }
        if (count==0) return full ? "Inventory full" : "No pattern in this slot";
        return all ? "Returned "+count+(full ? "   /   Inventory full" : "") : "Pattern returned";
    }
}
