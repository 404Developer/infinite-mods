package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Read both output routes in one world callback, before any machine can poll. */
record LatticeEnergyEmitterTests(SelfTest test,World world,int x,int y,int z) {
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice energy threshold • "+label); }
    private Device at(int dx) { return Device.at(world,x+dx,y,z); }
    private Device mounted() { return at(1).part(UP); }
    private int output(int dx,Direction face) {
        var source=SignalOutputs.source(Blocks.type(world,x+dx,y,z));
        return source==null ? -1 : source.sample(world,x+dx,y,z).toward(face);
    }
    private boolean ready() {
        return at(1)!=null && mounted()!=null && mounted().online() && at(2)!=null && at(2).online()
            && at(2).networkEnergy().getAmount()>100;
    }

    void run(boolean resume,Runnable done) {
        if (!resume) {
            test.place(x,y,z,"Lattice_Energy_Cell",UP);
            test.place(x+1,y,z,"Lattice_Smart_Cable",UP);
            test.place(x+2,y,z,"Lattice_Energy_Emitter",UP);
            check(EnergyLookup.find(world,x,y,z,UP).insert(50000,false)==50000,"seed finite battery");
            at(1).bays().setItemStackForSlot((short)UP.ordinal(),new ItemStack("Lattice_Energy_Emitter"),false);
            at(1).changed();
        }
        test.when(this::ready,4*world.getTps(),()->{
            if (!check(ready(),"powered block and cable face")) { done.run(); return; }
            exercise(resume);
            at(2).configure(UP,null,10000,0);
            mounted().configure(UP,null,10000,1);
            test.later(world.getTps(),()->{
                settled();
                done.run();
            });
        });
    }

    private void expectSignals(long amount,int block,String step) {
        int bare=output(2,Direction.SOUTH), face=output(1,UP);
        check(bare==block && face==15-block && output(1,Direction.DOWN)==0,
            step+" sensed "+bare+"/"+face);
        check(at(2).status().startsWith(amount+" measured") && mounted().status().startsWith(amount+" measured"),
            step+" readings "+at(2).status()+" and "+mounted().status());
    }

    /** Also cross a stable threshold without touching either emitter. */
    private void settled() {
        var supply=at(2).networkEnergy();
        long start=supply.getAmount();
        if (!check(start>10000 && output(2,Direction.SOUTH)==15 && output(1,UP)==0,
            "settled pair above 10000 E")) return;
        long debit=start-9999;
        check(supply.extract(debit,false)==debit,"draw to 9999 E");
        expectSignals(9999,0,"settled pair after network draw");
        check(EnergyLookup.find(world,x,y,z,UP).insert(1,false)==1,"replace one E at the battery");
        expectSignals(10000,15,"settled pair exactly 10000 E");
        check(supply.insert(debit-1,false)==debit-1 && supply.getAmount()==start,"restore settled supply");
        expectSignals(start,15,"settled pair restored");
    }

    private void exercise(boolean resume) {
        var supply=at(2).networkEnergy();
        var port=EnergyLookup.find(world,x,y,z,UP);
        long start=supply.getAmount(), goal=start+1;
        if (resume) check(at(2).threshold()>100 && mounted().threshold()==at(2).threshold(),
            "both thresholds survived restart");
        at(2).configure(UP,null,goal,0);
        mounted().configure(UP,null,goal,1);
        expectSignals(start,0,"one E short");
        check(port.insert(1,true)==1 && supply.getAmount()==start,"socket preview is free");
        expectSignals(start,0,"simulated fill");
        check(port.insert(1,false)==1 && supply.getAmount()==goal,"socket deposits one E");
        expectSignals(goal,15,"at equality");
        check(supply.extract(1,true)==1 && supply.getAmount()==goal,"network preview is free");
        expectSignals(goal,15,"simulated draw");
        check(supply.extract(1,false)==1 && supply.getAmount()==start,"network draws one E");
        expectSignals(start,0,"after draw");
        check(supply.insert(7,false)==7 && at(2).status().startsWith((start+7)+" measured"),
            "status updates before any signal read");
        expectSignals(start+7,15,"six E above");
        check(supply.extract(7,false)==7 && supply.getAmount()==start,"restore the original charge");
        expectSignals(start,0,"after round trip");
    }
}
