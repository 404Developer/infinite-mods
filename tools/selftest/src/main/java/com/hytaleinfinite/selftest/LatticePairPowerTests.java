package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Handheld;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticePairPowerTests(SelfTest test,World world,int x,int y,int z) {
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private void check(boolean ok,String text) {
        test.expect(ok,"Lattice pairing • "+text+" (network holds "+at(11).networkEnergy().getAmount()+" E)");
    }
    void visit(PretendPlayer p,Runnable done) {
        var ref=p.ref().getReference();
        var hot=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        var bar=hot.getInventory();
        short slot=hot.getActiveSlot();
        var original=bar.getItemStack(slot);
        var key=new ItemStack("Lattice_Wireless_Crafting_Terminal");
        p.stand(x+11.5,y+1,z+.5);
        var supply=at(11).networkEnergy();
        check(at(0).status().startsWith("Generating") && at(9).status().equals("Standby")
            && at(11).online(),"access point uses the elected generator");
        supply.extract(Long.MAX_VALUE,false);
        check(supply.insert(200,false)==200,"leave a short reserve");
        bar.setItemStackForSlot(slot,key,false);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+11,y,z)));
        test.later(6,()->p.click("Hotbar",slot,false));
        test.later(13,()->{
            var empty=bar.getItemStack(slot);
            check(p.text("Reply").contains("Charge") && ItemEnergy.get(empty)==0 && supply.getAmount()>150
                && Handheld.link(world,empty,x+11.5,y+1,z+.5)==at(11),"pair without taking a partial charge "+p.text("Reply"));
            check(supply.insert(800,false)==800,"add reserve");
            p.click("Hotbar",slot,false);
        });
        test.later(21,()->{
            check(ItemEnergy.get(bar.getItemStack(slot))==0 && supply.getAmount()>950,"no free charge on re-pair");
            bar.setItemStackForSlot(slot,key,false);
        });
        test.later(26,()->{
            bar.setGlobalFilter(FilterType.DENY_ALL);
            p.click("Hotbar",slot,false);
        });
        test.later(34,()->{
            bar.setGlobalFilter(FilterType.ALLOW_ALL);
            check(p.text("Reply").contains("slot") && key.equals(bar.getItemStack(slot)) && supply.getAmount()>950,
                "a denied inventory swap returns the full charge "+p.text("Reply"));
        });
        long[] balance=new long[2];
        var paired=bar.registerChangeEvent(event->{
            if (ItemEnergy.get(bar.getItemStack(slot))==400) balance[1]=supply.getAmount();
        });
        test.later(41,()->{
            balance[0]=supply.getAmount();
            p.click("Hotbar",slot,false);
        });
        test.later(48,()->{
            paired.unregister();
            // Page events run asynchronously. Sample when the slot actually
            // changes and allow one intervening generation and routing step.
            long paid=balance[0]-balance[1];
            check(p.text("Reply").equals("Terminal paired") && ItemEnergy.get(bar.getItemStack(slot))==400
                && paid>=398 && paid<=402,"full 400 E start "+p.text("Reply")+" (net "+paid+" E)");
            // Check the same charging path synchronously, between grid steps.
            long before=supply.getAmount();
            var probe=Handheld.pair(at(11),key);
            check(probe!=null && ItemEnergy.get(probe)==400 && before-supply.getAmount()==400,
                "pairing debits exactly 400 E from "+before);
            supply.insert(400,false);
            p.dismiss();
            p.stand(x+22.5,y+1,z+.5);
        });
        test.later(56,()->{
            var session=Handheld.open(p.ref(),bar,slot);
            check(session!=null && ItemEnergy.get(bar.getItemStack(slot))==180,"paid session leaves 180");
            if (session==null) {
                bar.setItemStackForSlot(slot,original,false);
                done.run();
                return;
            }
            var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
            var saved=bag.getItemStack((short)0);
            var copper=new ItemStack("Ingredient_Bar_Copper",3);
            long started;
            try(var tx=at(11).beginCellTransaction()) { started=tx.count(copper); }
            bag.setItemStackForSlot((short)0,copper,false);
            p.open(session);
            test.later(4,()->{
                bar.setGlobalFilter(FilterType.DENY_ALL);
                p.click("Storage",0,false);
            });
            test.later(9,()->{
                bar.setGlobalFilter(FilterType.ALLOW_ALL);
                try(var tx=at(11).beginCellTransaction()) {
                    check(copper.equals(bag.getItemStack((short)0)) && ItemEnergy.get(bar.getItemStack(slot))==180
                        && tx.count(copper)==started,"rejected hotbar payment leaves inventory, battery and grid intact");
                }
                p.click("Storage",0,false);
            });
            test.later(15,()->{
                try(var tx=at(11).beginCellTransaction()) {
                    check(ItemStack.isEmpty(bag.getItemStack((short)0)) && ItemEnergy.get(bar.getItemStack(slot))==177
                        && tx.count(copper)==started+3 && tx.extract(copper,3)==3 && tx.commit(),
                        "deposit consumes exactly three E from the paired terminal");
                }
                p.dismiss();
                bag.setItemStackForSlot((short)0,saved,false);
                bar.setItemStackForSlot(slot,original,false);
                test.later(3,done);
            });
        });
    }
}
