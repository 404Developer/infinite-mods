package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.GridLayout;
import com.hytaleinfinite.lattice.Monitor;
import java.util.Set;
import org.joml.Vector3i;

record LatticeStairTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack WOOD=new ItemStack("Wood_Jungle_Trunk");
    private static final String STAIRS="Wood_Jungle_Trunk_Stairs";
    private static final Direction FACE=Direction.NORTH;

    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice stairs • "+label); }
    private Device at(int offset) { return Device.at(world,x,y+offset,z); }

    void visit(PretendPlayer player,Runnable done) {
        test.place(x,y-1,z,"Lattice_Creative_Energy_Cell",Direction.UP);
        test.place(x,y,z,"Lattice_Drive",Direction.UP);
        test.place(x,y+1,z,"Lattice_Smart_Cable",Direction.UP);
        player.stand(x+.5,y+1,z-1.5);
        var actor=player.ref().getReference();
        var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        bag.clear();
        test.later(10,()->{
            at(0).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            at(0).changed();
            at(1).bays().setItemStackForSlot((short)FACE.ordinal(),new ItemStack("Lattice_Crafting_Terminal"),false);
            at(1).configure(FACE,null,0,0);
            test.when(()->at(1).part(FACE)!=null && at(1).part(FACE).online(),90,()->{
                var terminal=at(1).part(FACE);
                if (!check(terminal!=null && terminal.online(),"north-face crafting grid online")) { done.run(); return; }
                var tray=terminal.craftingGrid();
                for (int slot:new int[]{0,2,3,4,6,7}) tray.setItemStackForSlot((short)slot,WOOD,false);
                terminal.changed();
                if (!check(Monitor.use(player.ref(),world,new Vector3i(x,y+1,z),FACE,false),
                        "open the mounted terminal beside an empty drive")) { done.run(); return; }
                select(player,bag,tray,done);
            });
        });
    }

    private void dense(PretendPlayer player,ItemContainer bag,ItemContainer tray,Runnable done) {
        var battery=new ItemStack("Lattice_Energy_Cell");
        var chip=new ItemStack("Lattice_Calculation_Processor");
        var dense=new ItemStack("Lattice_Dense_Energy_Cell");
        bag.clear();
        tray.clear();
        for (short i=0;i<9;i++) tray.setItemStackForSlot(i,i==8 ? chip : battery,false);
        at(1).part(FACE).changed();
        for (int i=1;i<=3;i++) test.later(i*5,()->player.click("Source"));
        test.later(20,()->player.type("Search",dense.getItemId()));
        test.later(27,()->{
            int index=player.slots("Index").indexOf("1 "+dense.getItemId());
            if (check(index>=0,"find the dense cell from the grid")) player.click("Index",index,false);
        });
        test.later(34,()->player.click("Traffic"));
        test.later(43,()->{
            boolean placed=true;
            for (short i=0;i<9;i++) placed&=(i==4 ? chip : battery).equals(tray.getItemStack(i));
            check(placed && player.slots("CraftResult").contains("1 "+dense.getItemId()),
                "eight separate cells surround the processor "+player.slots("CraftGrid"));
            player.click("CraftResult",0,false);
        });
        test.later(51,()->{
            check(tray.isEmpty() && Containers.stacks(bag).equals(java.util.List.of(dense))
                && CellContents.read(at(0).bays().getItemStack((short)0)).types()==0,
                "one dense cell and no hidden payments");
            player.dismiss();
            test.later(6,done);
        });
    }

    private void select(PretendPlayer player,ItemContainer bag,ItemContainer tray,Runnable done) {
        test.later(5,()->player.click("Source"));
        test.later(10,()->player.click("Source"));
        test.later(15,()->player.type("Search",STAIRS));
        test.later(22,()->{
            var choices=player.slots("Index");
            int index=choices.indexOf("1 "+STAIRS);
            if (check(index>=0,"native jungle stairs recipe in "+player.text("SourceText")+" "+choices))
                player.click("Index",index,false);
        });
        test.later(29,()->player.click("Traffic"));
        test.later(37,()->{
            var used=Set.of(0,3,4,6,7,8);
            boolean placed=true;
            for (int slot=0;slot<9;slot++) {
                var item=tray.getItemStack((short)slot);
                placed&=used.contains(slot) ? WOOD.equals(item) : ItemStack.isEmpty(item);
            }
            check(placed && player.slots("CraftResult").contains("1 "+STAIRS),
                "move top right to bottom right and retain the five correct slots "+player.slots("CraftGrid"));
            check(bag.isEmpty() && CellContents.read(at(0).bays().getItemStack((short)0)).types()==0,
                "all six jungle pieces stay out of the drive and player inventory");
            player.click("CraftResult",0,false);
        });
        test.later(44,()->{
            var left=Containers.stacks(tray);
            check(Containers.stacks(bag).equals(java.util.List.of(new ItemStack(STAIRS)))
                && left.stream().allMatch(WOOD::isStackableWith) && left.stream().mapToInt(ItemStack::getQuantity).sum()==5
                && CellContents.read(at(0).bays().getItemStack((short)0)).types()==0,
                "one native craft spends one piece and leaves five "+player.text("Reply"));
            boolean rejected=false;
            try { new GridLayout(0,4,4); } catch (IllegalArgumentException expected) { rejected=true; }
            check(rejected,"a template cannot assign one square twice");
            dense(player,bag,tray,done);
        });
    }
}
