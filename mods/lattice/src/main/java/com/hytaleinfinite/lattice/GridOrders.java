package com.hytaleinfinite.lattice;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

/** Reserve real ingredients in the tray before quoting the missing products.
 * Suggestions never hold a CPU. Opening a preview or skipping it costs nothing. */
record GridOrders(List<MaterialQuantity> present,List<Line> lines,boolean incoming) {
    record Line(String recipe,int batches) {}

    static GridOrders plan(Device station,Handheld.Handle handle,List<MaterialQuantity> needs,List<ItemStack> available) {
        var patterns=Crafting.craftable(station);
        var visible=CellWorkbench.filters(station,handle);
        var demand=new LinkedHashMap<String,Integer>();
        var present=new ArrayList<MaterialQuantity>();
        int[] used=new int[available.size()];
        // Match exact requirements before material groups just like MachineRecipes.
        var ordered=new ArrayList<>(needs);
        ordered.sort(Comparator.comparing(q->q.getItemId()==null));
        for (var need:ordered) {
            int total=Math.max(1,need.getQuantity()),left=total;
            var one=need.clone(1);
            for (int i=0;i<available.size() && left>0;i++) {
                var stack=available.get(i);
                if (ItemStack.isEmpty(stack) || used[i]>=stack.getQuantity() || !CraftingManager.matches(one,stack)) continue;
                int n=Math.min(left,stack.getQuantity()-used[i]);
                left-=n;
                used[i]+=n;
            }
            if (left<total) present.add(need.clone(total-left));
            if (left==0) continue;
            for (var entry:patterns.entrySet()) {
                var product=entry.getValue();
                if (ItemStack.isEmpty(product) || FluidParcel.fluid(product)!=null || ToolRepair.repair(entry.getKey())
                    || !CellWorkbench.visible(visible,product,null) || !CraftingManager.matches(one,product)) continue;
                demand.merge(entry.getKey(),left,Integer::sum);
                break;
            }
        }

        var lines=new ArrayList<Line>();
        boolean incoming=false;
        for (var entry:demand.entrySet()) {
            var product=patterns.get(entry.getKey());
            long pending=0;
            for (var cpu:station.grid.processors) {
                if (!cpu.online() || cpu.pending<=0 || cpu.reserved!=null && !ItemStack.isEmpty(cpu.reserved.shipment)) continue;
                var current=patterns.get(cpu.job);
                if (current!=null && current.isStackableWith(product)) pending+=(long)cpu.pending*current.getQuantity();
            }
            for (var cpu:QuantumJobs.processors(station)) {
                if (!cpu.routed() && cpu.pending()>0 && product.isStackableWith(cpu.icon())) pending+=(long)cpu.pending()*cpu.icon().getQuantity();
            }
            incoming|=pending>0;
            if (pending>=entry.getValue()) continue;
            int batches=Math.ceilDiv(entry.getValue()-(int)pending,product.getQuantity());
            lines.add(new Line(entry.getKey(),batches));
        }
        return new GridOrders(present,List.copyOf(lines),incoming);
    }
}
