package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.signals.Tube;

import static com.hytaleinfinite.api.world.Direction.*;

/** A Signals hopper has a single inlet opposite its outlet. Feed from
 * above and put the import bus against the chest below the hopper. */
record LatticeLoopTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack LOG=new ItemStack("Wood_Oak_Trunk");
    private static final ItemStack GEM=new ItemStack("Ingredient_Crystal_Cyan");
    private Device device(int i,int j) { return Device.at(world,x+i,y+j,z); }
    private void put(int i,int j,String id) { test.place(x+i,y+j,z,"Lattice_"+id,UP); }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice loop • "+msg); }
    private Device importer() { return device(1,0).part(WEST); }
    private Device exporter() { return device(0,2).part(DOWN); }
    private ItemPort chest() { return ItemLookup.find(world,x,y,z,null); }
    // The hopper outlet permits only one item and is shut during cooldown.
    // Count the stored stack itself, including items waiting for the next step.
    private int held(ItemStack key) {
        return Tube.at(world,x,y+1,z).contents().stream().filter(key::isStackableWith).mapToInt(ItemStack::getQuantity).sum();
    }
    private ItemPort drive() { return device(2,1).port(EAST); }
    private void mount(int i,int j,Direction side,String kind) {
        var host=device(i,j);
        host.bays().setItemStackForSlot((short)side.ordinal(),new ItemStack("Lattice_"+kind),false);
        host.changed();
    }
    private int count(ItemPort port,ItemStack kind) {
        var held=port.extract(64,kind::isStackableWith,true);
        return ItemStack.isEmpty(held) ? 0 : held.getQuantity();
    }

    void run(boolean resume) {
        if (!resume) {
            put(0,0,"Sky_Stone_Chest");
            test.place(x,y+1,z,"Signals_Hopper",UP);
            put(0,2,"Smart_Cable");
            for (int j=0;j<3;j++) put(1,j,"Smart_Cable");
            put(1,-1,"Creative_Energy_Cell");
            put(2,0,"Drive");
            put(2,1,"Interface");
        }
        test.later(15,()->{
            if (!resume) {
                var store=device(2,0);
                store.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_64K"),false);
                store.changed();
                mount(1,0,WEST,"Import_Bus");
                mount(1,0,NORTH,"Terminal");
                mount(0,2,DOWN,"Export_Bus");
                exporter().configure(DOWN,GEM,0,0);
            }
            test.when(()->exporter()!=null && exporter().online() && importer().online() && device(2,1).online(),100,()->{
                if (!check(exporter().online() && importer().online() && device(1,0).part(NORTH).online(),
                    "both mounted buses and terminal are online")) return;
                if (!resume && !check(chest().insert(LOG.withQuantity(16),false)==16
                    && chest().insert(GEM.withQuantity(6),false)==6,"load 16 logs and six crystals into the same chest")) return;
                // Both buses have no Speed Cards. The first sixteen imports
                // collect logs while the idle crystal outlet slows down.
                test.when(()->count(drive(),LOG)==16 && held(GEM)>0,world.getTps()*20,()->pause(resume));
            });
        });
    }

    private void pause(boolean resume) {
        String counts=" (chest "+count(chest(),GEM)+", hopper "+held(GEM)+", drive "+count(drive(),GEM)+", logs "+count(drive(),LOG)+")";
        if (!check(count(drive(),LOG)==16 && held(LOG)==0 && count(chest(),LOG)==0
            && held(GEM)>0 && held(GEM)+count(chest(),GEM)+count(drive(),GEM)==6,
            "all logs stay in storage while six crystals circulate"+(resume ? " after restart" : "")+counts)) return;
        importer().configure(WEST,LOG,0,0);
        test.when(()->count(chest(),GEM)==6,world.getTps()*16,()->{
            if (!check(count(chest(),GEM)==6 && held(GEM)==0 && count(drive(),GEM)==0 && count(drive(),LOG)==16,
                "pause crystal imports and collect one exact batch below the hopper")) return;
            if (resume) exporter().configure(DOWN,null,0,0);
            importer().configure(WEST,null,0,0);
            test.when(()->resume ? count(drive(),GEM)==6 : held(GEM)>0,world.getTps()*12,()->check(
                resume ? count(drive(),GEM)==6 && count(drive(),LOG)==16 && count(chest(),GEM)+held(GEM)==0
                    : held(GEM)>0 && count(drive(),LOG)==16,
                resume ? "stop exports and retain all 22 items in storage" : "reopen the loop for the save"));
        });
    }
}
