package com.hytaleinfinite.lattice;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Lay out a Hytale material recipe in declaration order. Use the same exact-before-tag
 * matching rule as the pack's machines. Only loose surplus can leave the tray. */
record GridFill(List<ItemStack> slots,List<ItemStack> displaced,List<ItemStack> withdrawals) {
    static GridFill plan(List<MaterialQuantity> needs,List<ItemStack> available,int[] take,int bagStart,SlotEdit bag) {
        var slots=new ArrayList<ItemStack>(9);
        var displaced=new ArrayList<ItemStack>();
        var withdrawals=new ArrayList<ItemStack>();
        var sources=new ArrayList<Integer>();
        for (int i=0;i<take.length;i++) {
            if (take[i]==0) continue;
            var stack=available.get(i);
            sources.add(i);
            if (i>=bagStart) {
                int left=stack.getQuantity()-take[i];
                bag.put(i-bagStart,left==0 ? null : stack.withQuantity(left));
            } else if (i>=9) withdrawals.add(stack.withQuantity(take[i]));
        }
        sources.sort(Comparator.comparingInt(i->rank(needs,available.get(i))));
        for (var i:sources) {
            var stack=available.get(i);
            int left=topUp(slots,stack,take[i]);
            int limit=stack.getItem().getMaxStack();
            while (left>0) {
                if (slots.size()>=9 || limit<=0) return null;
                int n=Math.min(limit,left);
                slots.add(stack.withQuantity(n));
                left-=n;
            }
        }
        for (int i=0;i<9;i++) {
            var item=available.get(i);
            if (ItemStack.isEmpty(item)) continue;
            int excess=topUp(slots,item,item.getQuantity()-take[i]);
            if (excess>0) displaced.add(item.withQuantity(excess));
        }
        // Re-check tag overlap in display order. No unused stack may obscure the result.
        int[] used=MachineRecipes.take(needs,slots);
        if (used==null) return null;
        for (int i=used.length-1;i>=0;i--) if (used[i]==0) displaced.add(slots.remove(i));
        while (slots.size()<9) slots.add(ItemStack.EMPTY);
        return new GridFill(slots,displaced,withdrawals);
    }

    // Keep tray, network and bag indices stable for settlement. Prefer the bag
    // only when the ordinary network-first plan exceeds the available power.
    static int[] fromPack(List<MaterialQuantity> needs,List<ItemStack> available,int bagStart) {
        var ordered=new ArrayList<>(available.subList(0,9));
        ordered.addAll(available.subList(bagStart,available.size()));
        ordered.addAll(available.subList(9,bagStart));
        var priority=MachineRecipes.take(needs,ordered);
        if (priority==null) return null;
        var result=new int[priority.length];
        int bag=available.size()-bagStart;
        System.arraycopy(priority,0,result,0,9);
        System.arraycopy(priority,9,result,bagStart,bag);
        System.arraycopy(priority,9+bag,result,9,bagStart-9);
        return result;
    }

    private static int rank(List<MaterialQuantity> needs,ItemStack item) {
        int first=needs.size();
        for (int i=0;i<needs.size();i++) if (CraftingManager.matches(needs.get(i).clone(1),item)) {
            if (needs.get(i).getItemId()!=null) return i;
            first=Math.min(first,i);
        }
        return first;
    }

    private static int topUp(List<ItemStack> slots,ItemStack item,int amount) {
        for (int i=0;i<slots.size() && amount>0;i++) {
            var held=slots.get(i);
            if (!held.isStackableWith(item)) continue;
            int n=Math.min(held.getItem().getMaxStack()-held.getQuantity(),amount);
            if (n>0) {
                slots.set(i,held.withQuantity(held.getQuantity()+n));
                amount-=n;
            }
        }
        return amount;
    }
}
