package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.function.Predicate;

/** Destination for a pointed transfer. Capacity and insertion refer to one
 * actual player slot even if another slot elsewhere could take the offer. */
record SlotPort(ItemContainer items,short index,int limit) implements ItemPort {
    SlotPort(ItemContainer items,short index) { this(items,index,Integer.MAX_VALUE); }
    @Override public boolean canExtract() { return false; }
    @Override public ItemStack extract(int max,Predicate<ItemStack> filter,boolean simulate) { return null; }

    @Override public int insert(ItemStack stack,boolean simulate) {
        if (ItemStack.isEmpty(stack) || index<0 || index>=items.getCapacity()) return 0;
        var current=items.getItemStack(index);
        if (!ItemStack.isEmpty(current) && !current.isStackableWith(stack)) return 0;
        if (!items.canAddItemStackToSlot(index,stack.withQuantity(1),false,true)) return 0;
        int have=ItemStack.isEmpty(current) ? 0 : current.getQuantity();
        int amount=Math.min(limit,Math.min(stack.getQuantity(),stack.getItem().getMaxStack()-have));
        if (amount<=0) return 0;
        if (simulate) return amount;
        var result=items.addItemStackToSlot(index,stack.withQuantity(amount),false,true);
        if (!result.succeeded()) return 0;
        var left=result.getRemainder();
        return amount-(ItemStack.isEmpty(left) ? 0 : left.getQuantity());
    }
}
