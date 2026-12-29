package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;

record LatticeCrystalRepairTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String text) { test.expect(ok,"Lattice crystal repair • "+text); }

    private Device station() { return Device.at(world,x+3,y,z); }
    private ItemContainer grid() { return station().craftingGrid(); }
    private void load(ItemStack tool,ItemStack first,ItemStack second) {
        grid().clear();
        grid().setItemStackForSlot((short)6,tool,false);
        grid().setItemStackForSlot((short)3,first,false);
        if (second!=null) grid().setItemStackForSlot((short)8,second,false);
        station().changed();
    }

    private void open(PretendPlayer p) {
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        test.later(4,()->p.click("Source"));
        test.later(8,()->p.click("Source"));
        test.later(12,()->p.click("Traffic"));
    }

    void run(PretendPlayer p,Runnable done) {
        var actor=p.ref().getReference();
        var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        bag.clear();
        var named=new ItemStack("Lattice_Prism_Sword").withDurability(120.25)
            .withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(Message.raw("Harbour"),null));
        var charged=new ItemStack("Lattice_Charged_Prism");
        var prism=new ItemStack("Lattice_Prism",7);
        var ember=new ItemStack("Lattice_Ember_Prism",2);
        var blade=new ItemStack("Lattice_Ember_Knife").withDurability(0);
        var pick=new ItemStack("Lattice_Phase_Pickaxe").withDurability(0);
        var phase=new ItemStack("Lattice_Phase_Crystal",6);
        p.stand(x+3.5,y+1,z+1.5);
        p.keepUp(true);
        load(named,charged,prism);
        open(p);
        test.later(20,()->{
            check(p.slots("CraftResult").contains("1 "+named.getItemId()),"named sword accepts mixed charged and regular crystals "+p.slots("CraftResult"));
            for(short i=0;i<bag.getCapacity();i++) bag.setItemStackForSlot(i,new ItemStack("Lattice_Item_Cell_1K"),false);
            p.click("Action");
        });
        test.later(26,()->{
            check(p.text("Reply").contains("Make room") && named.equals(grid().getItemStack((short)6))
                && charged.equals(grid().getItemStack((short)3)) && prism.equals(grid().getItemStack((short)8)),
                "no space leaves the tool, wear and both inputs untouched");
            bag.clear();
            p.click("Action");
        });
        test.later(32,()->{
            check(Containers.stacks(bag).contains(named.withDurability(250))
                && Containers.stacks(grid()).size()==1 && prism.withQuantity(5).equals(grid().getItemStack((short)8)),
                "three crystals cap the sword at 250 with its name and five loose crystals left");
            bag.clear();
            p.dismiss();
        });
        test.later(36,()->{
            load(blade,ember,null);
            open(p);
        });
        test.later(55,()->p.click("Action"));
        test.later(61,()->{
            check(Containers.stacks(bag).contains(blade.withDurability(125)) && grid().isEmpty(),
                "two Ember Prisms return the broken knife at half strength "+p.text("Reply"));
            bag.clear();
            p.dismiss();
        });
        test.later(65,()->{
            load(pick,phase,null);
            open(p);
        });
        test.later(85,()->p.click("Action"));
        test.later(91,()->{
            check(Containers.stacks(bag).contains(pick.withDurability(1500))
                && phase.withQuantity(2).equals(grid().getItemStack((short)3)),
                "four Phase Crystals restore the broken pick and two stay in place "+p.text("Reply"));
            p.dismiss();
            bag.clear();
        });
        test.later(96,()->{
            load(named,charged,ember);
            open(p);
        });
        test.later(116,()->p.click("Action"));
        test.later(121,()->{
            check(!p.slots("CraftResult").contains("1 "+named.getItemId()) && bag.isEmpty()
                && Containers.stacks(grid()).size()==3,"a foreign crystal invalidates the whole job");
            p.dismiss();
        });
        test.later(126,()->{
            load(named.withDurability(250),charged,null);
            open(p);
        });
        test.later(146,()->p.click("Action"));
        test.later(152,()->{
            check(bag.isEmpty() && Containers.stacks(grid()).size()==2
                && !p.slots("CraftResult").contains("1 "+named.getItemId()),"a pristine sword spends nothing");
            p.dismiss();
            grid().clear();
            station().changed();
            bag.clear();
            test.later(5,done);
        });
    }
}
