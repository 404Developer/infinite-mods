package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.PatternDispatch;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.lattice.PatternDispatch.Result.*;

/** A fractional debit stays with the provider through a save. Previewing and
 * failing the next delivery must leave that credit and its materials alone. */
record LatticePatternPriceTests(SelfTest test, World world, int x, int y, int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private static final short ZERO=0;

    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private Device target() { return Device.at(world,x+3,y,z+1); }
    private boolean check(boolean ok,String description) { return test.expect(ok,"Pattern price • "+description); }

    void run(boolean resume,Runnable done) {
        if (!resume) {
            String[] row={"Controller","Drive","Pattern_Terminal","Pattern_Provider"};
            for (int i=0;i<row.length;i++) test.place(x+i,y,z,"Lattice_"+row[i],UP);
            test.place(x+2,y,z+1,"Lattice_Glass_Cable",UP);
            test.place(x+3,y,z+1,"Lattice_Interface",UP);
        }
        test.later(21,()->{
            if (!resume) {
                at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
                at(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_4K"),false);
                at(1).changed();
                at(3).access(1,false);
                at(3).configure(SOUTH,null,0,0);
                target().configure(UP,null,0,1);
            }
            // Changing the provider's facing invalidates its original grid.
            test.when(()->at(0).networkEnergy().canInsert(),120,()->power(resume,done));
        });
    }

    private void power(boolean resume,Runnable done) {
        at(0).networkEnergy().insert(5000,false);
        test.when(()->at(3).online() && target().online() && at(2).online(),160,()->{
            if (check(at(3).online() && target().online() && at(2).online(),"powered provider and receiving Interface "+resume)) {
                if (!resume) deliver(0,2,126,4);
                else check(deliver(1,3,124,3) && deliver(2,1,1,2) && deliver(3,1,124,1),
                    "seven bars and 375 mB paid ten E");
            }
            done.run();
        });
    }

    private boolean deliver(int bay,int bars,int water,long due) {
        var terminal=at(2);
        var provider=at(3);
        var network=at(0).networkEnergy();
        var bag=target().stockSlot(0);
        var tank=target().fluidPort(UP);
        var bar=IRON.withQuantity(bars);
        String inputsLabel=bars+(bars==1 ? " bar and " : " bars and ")+water+" mB";
        var inputs=List.of(bar,Crafting.fluidSample("Water",water));
        var product=new ItemStack("Ingredient_Bar_Copper",bay+1);
        try (var cells=at(1).beginCellTransaction()) {
            if (!check(cells.insert(IRON,bars)==bars && cells.fill("Water",water)==water && cells.commit(),
                "fund "+inputsLabel)) return false;
        }
        terminal.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
        if (!check(Crafting.encodeProcess(terminal,inputs,List.of(product))
                && Containers.move(terminal.result(),ZERO,provider.bays(),(short)bay,1)==1,"encode order "+bay)) return false;
        provider.changed();
        // Stay on the world thread for this entire debit so no upkeep intervenes.
        long start=network.getAmount();
        long held=network.extract(start-due+1,false);
        try {
            if (!check(network.getAmount()==due-1 && PatternDispatch.send(provider,bay,true)==NO_ENERGY
                    && PatternDispatch.send(provider,bay,false)==NO_ENERGY && network.getAmount()==due-1,
                    "one E short leaves energy untouched "+bay)) return false;
            try (var cells=at(1).beginCellTransaction()) {
                if (!check(cells.count(IRON)==bars && cells.volume("Water")==water && tank.extract("Water",water,true)==0,
                        "failed dispatch kept all inputs "+bay)) return false;
            }
            held-=network.insert(1,false);
            if (!check(PatternDispatch.send(provider,bay,true)==READY && network.getAmount()==due
                    && PatternDispatch.send(provider,bay,false)==SENT && network.getAmount()==0,
                    "exact "+due+" E for "+inputsLabel)) return false;
            return check(bar.equals(bag.extract(100,s->true,false)) && tank.extract("Water",water+1,false)==water,
                    "received one exact delivery "+bay);
        } finally { network.insert(held,false); }
    }
}
