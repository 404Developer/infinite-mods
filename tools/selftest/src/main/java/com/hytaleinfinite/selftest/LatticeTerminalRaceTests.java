package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;
import org.joml.Vector3d;
import static com.hytaleinfinite.api.world.Direction.*;

/** The stock visible at row zero changes while one client withholds page acknowledgements. */
record LatticeTerminalRaceTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron"),COPPER=new ItemStack("Ingredient_Bar_Copper");
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice contention • "+text); }
    private ItemPort stock() { return at(2).port(UP); }
    private int remaining(ItemStack sample) {
        var item=stock().extract(64,sample::isStackableWith,true);
        return ItemStack.isEmpty(item) ? 0 : item.getQuantity();
    }
    private ItemContainer bag(PretendPlayer p) {
        var ref=p.ref().getReference();
        return InventoryComponent.getCombined(ref.getStore(),ref,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
    }
    private int count(PretendPlayer p,ItemStack sample) {
        return Containers.stacks(bag(p)).stream().filter(sample::isStackableWith).mapToInt(ItemStack::getQuantity).sum();
    }
    private long spent(PretendPlayer p) {
        var ref=p.ref().getReference();
        var hot=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        return 5000-ItemEnergy.get(hot.getInventory().getItemStack(hot.getActiveSlot()));
    }
    private Runnable open(PretendPlayer p) {
        var ref=p.ref().getReference();
        var pos=new Vector3d(ref.getStore().getComponent(ref,TransformComponent.getComponentType()).getPosition());
        var pockets=bag(p);
        var before=new ItemStack[pockets.getCapacity()];
        for (short i=0;i<before.length;i++) before[i]=pockets.getItemStack(i);
        pockets.clear();
        p.keepUp(true);
        p.stand(x+.5,y+1.5,z+.5);
        var hot=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        short slot=hot.getActiveSlot();
        var radio=Handheld.pair(at(0),ItemEnergy.with(new ItemStack("Lattice_Wireless_Terminal"),5000,5000));
        hot.getInventory().setItemStackForSlot(slot,radio,false);
        var page=Handheld.open(p.ref(),hot.getInventory(),slot);
        if (check(page!=null,"open independent wireless view")) p.open(page);
        return ()->{
            pockets.clear();
            for (short i=0;i<before.length;i++) if (!ItemStack.isEmpty(before[i])) pockets.setItemStackForSlot(i,before[i],false);
            p.stand(pos.x,pos.y,pos.z);
        };
    }

    void visit(PretendPlayer first,PretendPlayer slow,Runnable done) {
        String[] pieces={"Wireless_Access_Point","Drive","Interface","Creative_Energy_Cell","Storage_Bus"};
        for (int i=0;i<pieces.length;i++) test.place(x+i,y,z,"Lattice_"+pieces[i],UP);
        test.place(x+4,y,z+1,"Lattice_Sky_Stone_Chest",UP);
        test.later(12,()->{
            at(4).configure(SOUTH,IRON,0,0);
            at(4).priority(-1);
            at(1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            at(1).changed();
            test.when(()->at(0).online() && at(4).online(),70,()->{
                var chest=ItemLookup.find(world,x+4,y,z+1,UP);
                check(stock().insert(IRON.withQuantity(10),false)==10 && chest.insert(IRON.withQuantity(7),false)==7
                    && remaining(IRON)==17,"two physical sources have seventeen iron bars");
                Runnable back=open(first),returnSlow=open(slow);
                test.later(12,()->{
                    int a=first.slots("Index").indexOf("17 "+IRON.getItemId());
                    int b=slow.slots("Index").indexOf("17 "+IRON.getItemId());
                    check(a>=0 && b>=0,"both see the same last stack at "+a+" and "+b);
                    if (a>=0) first.click("Index",a,false);
                    if (b>=0) slow.click("Index",b,false);
                });
                test.later(31,()->{
                    int a=count(first,IRON),b=count(slow,IRON);
                    check(remaining(IRON)==0 && a+b==17 && (a==0 || b==0),"only one recipient, inventories "+a+" / "+b);
                    check(spent(first)%20==a && spent(slow)%20==b,
                        "only successful transfers add to radio upkeep "+spent(first)+" / "+spent(slow));
                    slow.keepUp(false);
                    int sent=slow.pagesSent();
                    check(stock().insert(COPPER.withQuantity(9),false)==9,"replace iron with copper");
                    test.when(()->slow.pagesSent()>sent && slow.slots("Index").contains("9 "+COPPER.getItemId()),55,()->{
                        int i=slow.slots("Index").indexOf("9 "+COPPER.getItemId());
                        check(slow.pagesSent()>sent && i>=0,"send the newer page and delay its acknowledgement");
                        if (i>=0) slow.click("Index",i,false);
                        test.later(9,()->{
                            check(remaining(COPPER)==9 && count(slow,COPPER)==0 && spent(slow)%20==b,
                                "unconfirmed row cannot take the replacement or spend its transfer fee");
                            slow.keepUp(true);
                            test.later(10,()->{
                                if (i>=0) slow.click("Index",i,false);
                            });
                            test.later(18,()->{
                                check(count(slow,COPPER)==9 && count(first,COPPER)==0 && remaining(COPPER)==0
                                    && spent(slow)%20==(b+9)%20,"nine copper paid once after acknowledgement");
                                first.dismiss();
                                slow.dismiss();
                                test.later(6,()->{
                                    back.run();
                                    returnSlow.run();
                                    for (int k=0;k<5;k++) Blocks.place(world,x+k,y,z,"air",UP);
                                    Blocks.place(world,x+4,y,z+1,"air",UP);
                                    done.run();
                                });
                            });
                        });
                    });
                });
            });
        });
    }
}
