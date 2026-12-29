package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Non-default polling ranges in the scale world. Keep active import,
 * export and continuous cell traffic on three independent grids. */
record LatticePollingTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice polling • "+label); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private ItemPort port(int i) { return ItemLookup.find(world,x+i,y,z,UP); }
    private int drain(int i) {
        var result=port(i).extract(64,IRON::isStackableWith,false);
        return ItemStack.isEmpty(result) ? 0 : result.getQuantity();
    }
    private void put(int i,String id) { test.place(x+i,y,z,"Lattice_"+id,UP); }

    void run(Runnable done) {
        for (int i:new int[]{0,5,10}) {
            put(i,"Creative_Energy_Cell");
            put(i+1,"Drive");
            if (i==10) put(i+2,"IO_Port");
            else {
                put(i+2,"Interface");
                put(i+3,i==0 ? "Import_Bus" : "Export_Bus");
                put(i+4,"Sky_Stone_Chest");
            }
        }
        test.when(()->at(3)!=null && at(3).online() && at(8)!=null && at(8).online()
                && at(12)!=null && at(12).online(),160,()->{
            if (!check(at(3)!=null && at(3).online() && at(8)!=null && at(8).online()
                    && at(12)!=null && at(12).online(),"both buses and reader are online")) { done.run(); return; }
            for (int i:new int[]{1,6,11}) {
                at(i).bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_4K"),false);
                at(i).changed();
            }
            for (int i:new int[]{3,8}) {
                at(i).adaptiveTransfers(false);
                at(i).configure(EAST,IRON,0,0);
                at(i).adaptiveTransfers(true);
            }
            test.when(()->at(3).transferPeriod()>0 && at(8).transferPeriod()>0,40,()->{
                check(at(3).transferPeriod()==5 && at(8).transferPeriod()==8,"start at the midpoints of 2–8 and 4–12");
                test.when(()->at(3).transferPeriod()==8 && at(8).transferPeriod()==12 && at(12).transferPeriod()==9,
                    world.getTps()*6,()->supply(done));
            });
        });
    }

    private void supply(Runnable done) {
        check(at(3).transferPeriod()==8 && at(8).transferPeriod()==12 && at(12).transferPeriod()==9,
            "idle import, export and I/O intervals "+at(3).transferPeriod()+"/"+at(8).transferPeriod()+"/"+at(12).transferPeriod());
        check(port(4).insert(IRON.withQuantity(64),false)==64 && port(7).insert(IRON.withQuantity(64),false)==64,
            "independent continuous supply");
        test.when(()->at(3).transferPeriod()==2 && at(8).transferPeriod()==4,world.getTps()*5,()->{
            check(at(3).transferPeriod()==2 && at(8).transferPeriod()==4,"both buses reach their own active limits");
            drain(2);
            drain(9);
            test.later(world.getTps()*2,()->{
                int input=drain(2),output=drain(9);
                check(input==20 && output==10,"in two seconds imported "+input+" and exported "+output);
                fill(done);
            });
        });
    }

    private int loaded() {
        var cell=CellContents.read(at(12).bays().getItemStack(SLOT));
        return cell==null ? 0 : cell.count(IRON);
    }
    private void fill(Runnable done) {
        try (var tx=at(11).beginCellTransaction()) {
            check(tx.insert(IRON,4096)==4096 && tx.commit(),"fund the reader");
        }
        var io=at(12);
        io.configure(UP,null,0,1);
        io.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_1K"),false);
        io.changed();
        test.when(()->io.transferPeriod()==3,world.getTps(),()->{
            check(loaded()==256 && io.transferPeriod()==3,"first fill keeps the 256-item allowance");
            test.later(world.getTps()*3/5,()->{
                int stored=loaded();
                check(stored==1280,"four more transfers in 12 game ticks, stored "+stored);
                io.card().setItemStackForSlot(SLOT,new ItemStack("Lattice_Signal_Card"),false);
                io.configure(UP,null,3,1);
                test.later(world.getTps(),()->pulse(stored,done));
            });
        });
    }

    private void pulse(int before,Runnable done) {
        check(at(12).transferPeriod()==0 && loaded()==before,"pulse mode has no recurring transfer");
        var receiver=SignalInputs.receiver(Blocks.type(world,x+12,y,z));
        receiver.changed(world,x+12,y,z,0,15);
        receiver.changed(world,x+12,y,z,15,0);
        test.later(world.getTps(),()->{
            check(loaded()==before+256 && at(12).transferPeriod()==0,"one pulse adds exactly one batch");
            done.run();
        });
    }
}
