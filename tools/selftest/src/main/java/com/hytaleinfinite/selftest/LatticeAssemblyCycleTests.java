package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Nine isolated fitted assemblers and a reference machine with the same idle demand. */
record LatticeAssemblyCycleTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack COPPER=new ItemStack("Ingredient_Bar_Copper"), PRISM=new ItemStack("Lattice_Prism");
    private static final ItemStack FIBRE=new ItemStack("Lattice_Glass_Fibre",4);
    private static final int[] SPEED={10,13,17,20,25,50}, COST={1000,1352,1734,2000,2500,5000};

    private Device at(int i) { return Device.at(world,x+2*i,y,z); }
    private long energy(int i) { return at(i).networkEnergy().getAmount(); }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice assembly time • "+msg); }
    private boolean ready(int i) { return FIBRE.equals(at(i).result().getItemStack(ZERO)); }

    void run(boolean resume) {
        if (!resume) for (int i=0;i<10;i++) {
            test.place(x+2*i,y,z,"Lattice_Assembler",UP);
            test.place(x+2*i,y+1,z,"Lattice_Pattern_Terminal",UP);
            test.place(x+2*i,y-1,z,"Lattice_Energy_Cell",UP);
        }
        test.later(28,()->{
            if (resume) { restore(); return; }
            boolean charged=true;
            for (int i=0;i<10;i++) charged &= at(i).networkEnergy().insert(16000,false)==16000;
            if (check(charged,"ten independent 16000 E supplies")) test.later(16,this::start);
        });
    }

    private void start() {
        var recipe=MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
            && FIBRE.getItemId().equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
            .findFirst().orElseThrow().getId();
        for (int i=0;i<10;i++) {
            var encoder=Device.at(world,x+2*i,y+1,z);
            var d=at(i);
            d.configure(DOWN,null,0,1);
            encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
            if (!check(Crafting.encode(encoder,recipe) && Containers.move(encoder.result(),ZERO,d.bays(),ZERO,1)==1,
                    "fit the same Glass Fibre pattern "+i)) return;
            if (i<6) for (short n=0;n<i;n++) d.card().setItemStackForSlot(n,new ItemStack("Lattice_Speed_Card"),false);
            if (i==9) for (short n=0;n<9;n++) d.result().setItemStackForSlot(n,COPPER,false);
            d.changed();
            if (i!=6 && !check(d.port(NORTH).insert(PRISM,false)==1 && d.port(EAST).insert(COPPER,false)==1,
                    "supply exactly one batch "+i)) return;
        }
        test.when(()->at(0).processingSteps()>0 || ready(0),25,this::first);
        test.when(()->at(7).processingSteps()>=30 || ready(7),30,this::pause);
        test.later(32,()->{
            for (int i=0;i<6;i++) {
                long spent=energy(6)-energy(i);
                check(ready(i) && at(i).processingSteps()==0 && at(i).craftingGrid().isEmpty() && spent==COST[i],
                    i+" upgrades produced four fibre for "+spent+" E");
            }
            check(at(9).processingSteps()==0 && energy(9)==energy(6) && !at(9).craftingGrid().isEmpty(),
                "blocked products consume no ingredients or energy");
            at(9).result().clear();
            at(9).changed();
            test.later(32,()->check(ready(9) && energy(6)-energy(9)==1000,"resuming a clear tray bills once"));
        });
    }

    private void first() {
        for (int i=0;i<6;i++) {
            int n=at(i).processingSteps();
            check(n==SPEED[i] && at(i).result().isEmpty() && Containers.stacks(at(i).craftingGrid()).size()==2,
                i+" upgrades advance "+n+" percent before consuming either input");
        }
        var d=at(8);
        check(d.processingSteps()==10 && d.port(UP).insert(COPPER,true)==1 && d.processingSteps()==10,
            "simulated delivery preserves progress");
        d.craftingGrid().clear();
        d.changed();
        check(d.processingSteps()==0 && d.result().isEmpty(),"removing an ingredient clears paid progress");
    }

    private void pause() {
        var d=at(7);
        d.networkEnergy().extract(Long.MAX_VALUE,false);
        // The idle control must stop at the same moment. Otherwise the still
        // powered grid carries a different fractional channel cost on restart.
        at(8).networkEnergy().extract(Long.MAX_VALUE,false);
        test.later(20,()->check(d.processingSteps()==30 && !d.online() && d.result().isEmpty()
            && Containers.stacks(d.craftingGrid()).size()==2,"hold a partial craft while offline"));
    }

    private void restore() {
        var d=at(7);
        check(!d.online() && d.processingSteps()==30 && d.result().isEmpty() && !d.craftingGrid().isEmpty(),
            "restore the paid 30 percent and both ingredients");
        check(!at(8).online() && energy(8)==0 && energy(7)==0,"both reference and working grid start empty");
        test.later(12,()->{
            long received=d.networkEnergy().insert(16000,false);
            long idle=at(8).networkEnergy().insert(16000,false);
            test.later(32,()->check(received==16000 && idle==16000 && ready(7)
                && d.craftingGrid().isEmpty() && d.processingSteps()==0 && energy(8)-energy(7)==700,
                "resume the exact remaining seven work pulses once (paid "+idle+"/"+received
                +", left "+energy(8)+"/"+energy(7)+", progress "+d.processingSteps()+"%, "+d.status()+")"));
        });
    }
}
