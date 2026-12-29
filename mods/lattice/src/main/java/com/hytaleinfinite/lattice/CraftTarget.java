package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import java.util.List;

/** Destination of a single craft. A drag reserves the requested square for
 * the main result. Nothing can spill to a different slot during the preview. */
record CraftTarget(ItemContainer items,int slot) {
    static final CraftTarget SYSTEM=new CraftTarget(null,-1);
    static CraftTarget pack(ItemContainer items) { return new CraftTarget(items,-1); }
    boolean system() { return items==null; }

    SlotEdit stage(List<ItemStack> output) {
        if (system() || output.isEmpty() || slot>=items.getCapacity()) return null;
        var change=new SlotEdit(items);
        int first=0;
        if (slot>=0) {
            var product=output.getFirst();
            var current=change.get(slot);
            if (!ItemStack.isEmpty(current) && !current.isStackableWith(product)) return null;
            int have=ItemStack.isEmpty(current) ? 0 : current.getQuantity();
            if (product.getQuantity()>product.getItem().getMaxStack()-have) return null;
            change.put(slot,product.withQuantity(have+product.getQuantity()));
            first=1;
        }
        for (int i=first;i<output.size();i++) if (!change.give(output.get(i))) return null;
        return change;
    }

    String full() {
        return system() ? "No room in the system" : slot>=0 ? "Choose a slot with room" : "Make room in your pack";
    }
}
