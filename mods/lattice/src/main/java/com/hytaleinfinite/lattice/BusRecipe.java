package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.List;

/** Direct terminal crafts can use inventories outside the atomic cell snapshot.
 * A port may accept less than it offered, or disconnect another port on a write. */
final class BusRecipe {
    private BusRecipe() {}

    static String craft(Device terminal,CraftingRecipe recipe,TerminalRecipient recipient,CraftTarget target) {
        var grid=terminal.grid;
        var storage=grid.storage;
        var inputs=RecipeStock.payment(terminal,recipe);
        if (inputs==null) return "Missing ingredients";
        var outputs=Crafting.products(recipe);
        var bag=target.stage(outputs);
        if (outputs.isEmpty() || (target.system() ? !storage.roomForRecipe(inputs,outputs) : bag==null)) return target.full();
        var debit=new Power.Ticket();
        var held=new ArrayList<ItemStack>();
        boolean made=false,packed=false;
        String failure="Stock changed";
        try {
            if (!grid.pay(Power.craftingCost(1),debit)) return "Waiting for power";
            if (withdraw(storage,inputs,held)) {
                failure="Storage changed";
                boolean connected=terminal.grid==grid && terminal.online() && terminal.attached();
                if (connected && bag!=null) {
                    made=SlotEdit.commit(bag);
                    if (made) held.clear();
                } else if (connected && target.system() && storage.canInsertAll(outputs)) {
                    for (var output:outputs) {
                        int moved=storage.insert(output,false);
                        if (!made) {
                            if (moved==0) break;
                            // Once any product leaves, all inputs have been spent.
                            // From here on we owe only the remainder of the products.
                            made=true;
                            held.clear();
                        }
                        int limit=Math.max(1,output.getItem().getMaxStack());
                        for (int left=output.getQuantity()-moved;left>0;left-=limit)
                            held.add(output.withQuantity(Math.min(limit,left)));
                    }
                }
            }
        } finally {
            debit.settle(made);
            // Reinserting a refund could feed a Void Card or a machine.
            if (!held.isEmpty()) {
                if (recipient!=null) {
                    packed=true;
                    for (var stack:held) packed&=recipient.give(stack);
                } else DroppedItems.scatter(grid.world,BlockPos.x(terminal.pos),BlockPos.y(terminal.pos),
                        BlockPos.z(terminal.pos),held);
            }
        }
        if (held.isEmpty()) return made ? "" : failure;
        String where=recipient==null ? "at terminal" : packed ? "in pack" : "in pack or at feet";
        return (made ? "Crafted / Rest " : "Stopped / Inputs ")+where;
    }

    private static boolean withdraw(Storage storage,List<ItemStack> inputs,List<ItemStack> held) {
        for (var input:inputs) {
            int left=input.getQuantity();
            while (left>0) {
                var taken=storage.extract(left,input::isStackableWith,false);
                if (ItemStack.isEmpty(taken)) return false;
                held.add(taken);
                left-=taken.getQuantity();
            }
        }
        return true;
    }
}
