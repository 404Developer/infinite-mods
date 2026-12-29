package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticePatternMoveTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String msg) {test.expect(ok,"Lattice pattern moves • "+msg);}
    private Device at(int dx) {return Device.at(world,x+dx,y,z);}
    private static ItemStack marked(ItemStack sample,int n) {return sample.withMetadata("Lot",Codec.INTEGER,n);}
    void visit(PretendPlayer p,Runnable done) {
        String[] ids={"Creative_Energy_Cell","Pattern_Access_Terminal","Pattern_Terminal","Pattern_Provider","Pattern_Provider"};
        for (int i=0;i<ids.length;i++) test.place(x+i,y,z,"Lattice_"+ids[i],UP);
        for (int i=3;i<=4;i++) test.place(x+i,y+1,z,"Lattice_Assembler",UP);
        p.stand(x+1.5,y+1,z+2.5);
        test.when(()->at(1)!=null && at(1).online() && at(4).online(),160,()->prepare(p,done));
    }

    private void prepare(PretendPlayer p,Runnable done) {
        var recipe=MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
            && "Lattice_Glass_Fibre".equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
            .findFirst().orElseThrow().getId();
        at(2).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Blank_Pattern"),false);
        check(Crafting.encode(at(2),recipe),"create sample");
        var sample=at(2).result().getItemStack((short)0);
        var ref=p.ref().getReference();
        var full=InventoryComponent.getCombined(ref.getStore(),ref,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        full.clear();
        var first=at(3).bays();
        var second=at(4).bays();
        for (short i=0;i<8;i++) first.setItemStackForSlot(i,marked(sample,i),false);
        at(3).changed();
        for (short i=0;i<3;i++) bag.setItemStackForSlot(i,marked(sample,8+i),false);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+1,y,z)));
        test.later(6,()->p.click("Provider1",6,false));
        test.later(13,()->p.type("ProviderName","Workshop"));
        test.later(20,()->p.click("Set"));
        test.later(27,()->p.click("Storage",0,true));
        test.later(34,()->{
            check(marked(sample,8).equals(bag.getItemStack((short)0)) && second.isEmpty()
                && p.text("Reply").contains("one group"),"ambiguous quick move leaves the original in place "+p.text("Reply"));
            p.type("Search","Workshop");
        });
        test.later(41,()->p.click("Storage",0,true));
        test.later(48,()->{
            check(marked(sample,8).equals(second.getItemStack((short)0)) && Containers.stacks(first).size()==8,
                "restrict quick install to the filtered group");
            p.click("Provider0",0,true);
        });
        test.later(55,()->p.click("Reset"));
        test.later(62,()->p.type("Search",""));
        test.later(69,()->{
            check(second.isEmpty() && marked(sample,8).equals(bag.getItemStack((short)0)),"recover the card and reset the name");
            remaining(p,done,sample,full,bag,first,second);
        });
    }

    private void remaining(PretendPlayer p,Runnable done,ItemStack sample,ItemContainer full,ItemContainer bag,
                           ItemContainer first,ItemContainer second) {
        var ref=p.ref().getReference();
        test.later(6,()->p.click("Sort"));
        test.later(12,()->p.click("Storage",0,true));
        test.later(19,()->{
            check(marked(sample,8).equals(first.getItemStack((short)8)) && p.text("Page").startsWith("2 providers")
                && p.text("SortText").equals("Room"),"a quick install fills the ninth slot without moving its row "+p.text("Reply"));
            p.click("Storage",1,true);
        });
        test.later(26,()->{
            check(marked(sample,9).equals(second.getItemStack((short)0)),"quick install advances to the next provider");
            for (short i=0;i<full.getCapacity();i++) if (ItemStack.isEmpty(full.getItemStack(i)))
                full.setItemStackForSlot(i,new ItemStack("Rock_Stone"),false);
            p.click("Provider0",8,false);
        });
        test.later(33,()->p.click("Storage",2,false));
        test.later(40,()->{
            check(marked(sample,8).equals(bag.getItemStack((short)2)) && marked(sample,10).equals(first.getItemStack((short)8)),
                "swap in place with a full player inventory "+p.text("Reply"));
            p.click("ToolToggle");
        });
        test.later(47,()->{
            check(Containers.stacks(first).size()==9 && p.text("Reply").contains("Inventory full"),"refuse taking a row with no free slots");
            bag.removeItemStackFromSlot((short)4);
            p.click("ToolToggle");
        });
        test.later(55,()->{
            check(Containers.stacks(first).size()==8 && marked(sample,0).equals(bag.getItemStack((short)4))
                && ItemStack.isEmpty(first.getItemStack((short)0)) && p.text("Reply").contains("Inventory full"),
                "one spare slot moves one original pattern "+p.text("Reply"));
            full.clear();
            p.middleClick("Provider0",8);
        });
        test.later(62,()->{
            check(full.isEmpty() && Containers.stacks(first).size()==8,"ordinary middle click cannot copy");
            Player.setGameMode(ref,GameMode.Creative,ref.getStore());
            p.middleClick("Provider0",8);
        });
        test.later(70,()->{
            check(Containers.stacks(full).equals(java.util.List.of(marked(sample,10))) && Containers.stacks(first).size()==8,
                "Creative visitor can copy a marked card");
            Player.setGameMode(ref,GameMode.Adventure,ref.getStore());
            full.clear();
            p.click("ToolToggle");
        });
        test.later(79,()->{
            check(first.isEmpty() && Containers.stacks(full).size()==8 && Containers.stacks(second).size()==1,
                "take just the selected row "+p.text("Reply"));
            p.dismiss();
            done.run();
        });
    }
}
