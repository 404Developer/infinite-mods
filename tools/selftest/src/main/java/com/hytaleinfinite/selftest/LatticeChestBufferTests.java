package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticeChestBufferTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Copper").withMetadata("Batch",Codec.INTEGER,61);
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private long count(int i) { return CellContents.read(at(i).bays().getItemStack((short)0)).count(BAR); }
    private void check(boolean ok,String msg) { test.expect(ok,"Lattice waiting slot • "+msg); }
    private ItemStack waiting() { return at(0).result().getItemStack((short)0); }

    void build() {
        test.place(x,y,z,"Lattice_Cell_Chest",UP);
        test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x+2,y,z,"Lattice_Drive",UP);
        test.later(17,()->test.when(()->at(0).online() && at(2).online(),60,()->{
            for (int i:new int[]{0,2}) {
                at(i).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
                at(i).changed();
            }
            var chest=at(0);
            chest.configure(DOWN,null,0,1);
            var feed=chest.port(UP);
            try (var tx=chest.beginCellTransaction()) {
                check(tx.insert(BAR,8126)==8126 && tx.commit(),"two spaces free");
            }
            var five=BAR.withQuantity(5);
            check(feed.insert(five,true)==5 && feed.canInsertAll(List.of(five)) && count(0)==8126 && ItemStack.isEmpty(waiting()),
                "preview includes the waiting slot without changing it");
            check(feed.insert(five,false)==5 && count(0)==8128 && waiting().equals(BAR.withQuantity(3))
                && feed.insert(BAR,false)==0,"two stored and three tagged bars waiting");
            chest.configure(DOWN,null,0,0);
            test.later(14,()->check(count(2)==0 && BAR.withQuantity(3).equals(waiting()),
                "Network storage does not divert the pending stack"));
        }));
    }

    void visit(PretendPlayer p,Runnable done) {
        p.stand(x+.5,y+1,z+1.5);
        var actor=p.ref().getReference();
        var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        bag.clear();
        check(count(0)==8128 && count(2)==0 && BAR.withQuantity(3).equals(waiting()),
            "the original cartridge and waiting stack survive restart separately");
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x,y,z)));
        test.later(6,()->{
            check("CELL    WAITING".equals(p.text("BayTitle")) && p.slots("Bay1").contains("3 "+BAR.getItemId()),
                "Waiting shows the exact unfiled quantity "+p.slots("Bay1"));
            p.click("Bay1",0,false);
        });
        test.later(13,()->{
            check(Containers.stacks(bag).equals(List.of(BAR.withQuantity(3))) && ItemStack.isEmpty(waiting())
                && count(0)==8128 && count(2)==0,"player recovers the exact remainder without changing stock");
            p.dismiss();
            var chest=at(0);
            chest.configure(DOWN,null,0,1);
            var feed=chest.port(UP);
            check(feed.insert(BAR,false)==0 && BAR.equals(feed.extract(1,BAR::isStackableWith,false))
                && feed.insert(BAR.withQuantity(4),false)==4 && BAR.withQuantity(3).equals(waiting()),
                "a full cartridge refuses a new stack until one space opens");
            check(BAR.withQuantity(4).equals(feed.extract(4,BAR::isStackableWith,false)),"make room for retry");
            test.later(18,()->{
                check(count(0)==8127 && count(2)==0 && ItemStack.isEmpty(waiting()),
                    "the next storage step deposits exactly three tagged bars");
                bag.clear();
                done.run();
            });
        });
    }
}
