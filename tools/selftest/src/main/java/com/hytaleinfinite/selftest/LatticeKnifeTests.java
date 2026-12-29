package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.Handheld;

record LatticeKnifeTests(SelfTest test) {
    private static final short BAR=8;
    private static final ItemStack ANCHORS=new ItemStack("Lattice_Cable_Anchor",4);
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice knife • "+label); }

    void visit(PretendPlayer player,Runnable done) {
        trial(player,"Prism","Iron",()->trial(player,"Ember","Copper",done));
    }

    private void trial(PretendPlayer player,String kind,String metal,Runnable done) {
        var actor=player.ref().getReference();
        var store=actor.getStore();
        var hot=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var storage=store.getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        var bag=InventoryComponent.getCombined(store,actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var saved=new SimpleItemContainer(bag.getCapacity());
        Containers.copy(bag,saved);
        var bar=hot.getInventory();
        short index=hot.getActiveSlot();
        var knife=new ItemStack("Lattice_"+kind+"_Knife");
        var bars=new ItemStack("Ingredient_Bar_"+metal,2);
        for (short i=0;i<bag.getCapacity();i++) bag.setItemStackForSlot(i,new ItemStack("Rock_Stone",100),false);
        bar.setItemStackForSlot(index,knife,false);
        storage.setItemStackForSlot(BAR,bars,false);
        player.open(Handheld.open(player.ref(),bar,index));
        test.later(4,()->{
            check(player.hasPage() && "Cut 4 anchors".equals(player.text("ModeText"))
                && "Engrave press".equals(player.text("ActionText")),kind+" two actions");
            check("Pick a bar. Only presses need a name.".equals(player.text("Hint")),kind+" explains when a name is needed");
            player.click("Mode");
        });
        test.later(8,()->{
            check("Select a metal bar".equals(player.text("Reply")) && knife.equals(bar.getItemStack(index)),
                kind+" no selection costs nothing");
            player.click("Storage",BAR,false);
        });
        test.later(12,()->player.click("Action"));
        test.later(16,()->{
            check("Type a name of 1 to 32 characters".equals(player.text("Reply")) && knife.equals(bar.getItemStack(index))
                && bars.equals(storage.getItemStack(BAR)),kind+" blank press name costs nothing");
            player.click("Mode");
        });
        test.later(20,()->{
            check("Free a slot".equals(player.text("Reply")) && knife.equals(bar.getItemStack(index))
                && bars.equals(storage.getItemStack(BAR)),kind+" full bag returns both inputs");
            storage.removeItemStackFromSlot((short)9);
            player.click("Mode");
        });
        test.later(24,()->{
            check(ANCHORS.equals(storage.getItemStack((short)9)) && bars.withQuantity(1).equals(storage.getItemStack(BAR))
                && bar.getItemStack(index).getDurability()==knife.getDurability()-1,kind+" and "+metal+" make four anchors");
            player.click("Mode");
        });
        test.later(28,()->{
            check(ANCHORS.equals(storage.getItemStack((short)9)) && ANCHORS.equals(storage.getItemStack(BAR))
                && bar.getItemStack(index).getDurability()==knife.getDurability()-2,kind+" last bar becomes four more anchors");
            player.click("Mode");
        });
        test.later(32,()->{
            check("No matching bar".equals(player.text("Reply")) && bar.getItemStack(index).getDurability()==knife.getDurability()-2,
                kind+" no extra wear");
            player.dismiss();
            bag.clear();
            Containers.copy(saved,bag);
            test.later(3,done);
        });
    }
}
