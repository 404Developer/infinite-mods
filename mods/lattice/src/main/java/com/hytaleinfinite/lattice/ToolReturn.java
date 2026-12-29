package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.List;

/** An unambiguous single implement in the inputs and secondary outputs of a
 * physical process. Only wear may vary. A repair or a gear order stays exact. */
record ToolReturn(int input,int output,ItemStack sample,double wear) {
    private static boolean single(ItemStack[] row,ItemStack tool) {
        int count=0;
        for (var item:row) if (item.getItemId().equals(tool.getItemId()) && ++count>1) return false;
        return count==1;
    }

    static List<ToolReturn> find(ProcessSheet.Bill bill) {
        var pairs=new ArrayList<ToolReturn>();
        for (int i=0;i<bill.materials.length;i++) {
            var tool=bill.materials[i];
            if (tool.getQuantity()!=1 || tool.getMaxDurability()<=0 || tool.getItem().getMaxStack()!=1
                    || !Double.isFinite(tool.getMaxDurability()) || !(tool.getDurability()>0)
                    || tool.getDurability()>tool.getMaxDurability() || !single(bill.materials,tool)
                    || !single(bill.products,tool)) continue;
            for (int j=1;j<bill.products.length;j++) {
                var returned=bill.products[j];
                double hp=returned.getDurability();
                if (hp>=0 && hp<=tool.getDurability() && tool.withDurability(hp).equals(returned))
                    pairs.add(new ToolReturn(i,j,tool,tool.getDurability()-hp));
            }
        }
        return List.copyOf(pairs);
    }

    boolean accepts(ItemStack stack) {
        double hp=stack.getDurability();
        return hp>0 && hp>=wear && hp<=sample.getMaxDurability()
            && sample.getItemId().equals(stack.getItemId()) && sample.withDurability(hp).equals(stack);
    }

    // Calculate the receipt from the real shipment. The CPU must still collect
    // that exact stack via a return port before it can use the tool again.
    ItemStack receipt(List<ItemStack> sent) {
        for (var stack:sent) if (accepts(stack)) return stack.withDurability(stack.getDurability()-wear);
        return null;
    }
}
