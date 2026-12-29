package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;

/** Distinct grids with one supply and no continuous generation. Inspect the
 * physical reservoirs before the next step uses any of the energy. */
record LatticeSupplyTests(SelfTest test,World world,int x,int y,int z) {
    private static final long DENSE=1600000, ORDINARY=200000, CRANK=4000, NODES=6*25, POWER=DENSE+ORDINARY+CRANK+NODES;
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private EnergyStorage socket(int i) { return EnergyLookup.find(world,x+i,y,z,null); }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice supply • "+msg); }
    private void put(int i,String id) { test.place(x+i,y,z,"Lattice_"+id,Direction.UP); }

    void run(boolean resume) {
        if (!resume) {
            put(0,"Crank");
            put(1,"Smart_Cable");
            put(2,"Power_Fibre");
            put(3,"Energy_Cell");
            put(4,"Power_Fibre");
            put(5,"Dense_Energy_Cell");
        }
        test.when(()->at(1)!=null && at(1).networkEnergy().getCapacity()==POWER,100,()->{
            if (!check(at(1)!=null && at(1).networkEnergy().getCapacity()==POWER,
                "three grids report one combined capacity, counted once")) return;
            if (resume) {
                long energy=at(1).networkEnergy().getAmount();
                check(energy==POWER && at(3).networkEnergy().getAmount()==energy
                    && energy==socket(0).getAmount()+socket(3).getAmount()+socket(5).getAmount()+NODES
                    && at(5).networkEnergy().getAmount()==energy,"all three passive grids retain the full charge after restart ("+energy+" E)");
            } else transfer();
        });
    }

    private void transfer() {
        var cable=at(1).networkEnergy();
        var regular=at(3).networkEnergy();
        var dense=at(5).networkEnergy();
        check(cable.insert(Long.MAX_VALUE,true)==POWER && regular.insert(-1,false)==0 && dense.getAmount()==0
            && !socket(5).canExtract(),"full preview without moving charge or allowing electrical backfeed");
        int n=0;
        for (var endpoint:new EnergyStorage[]{dense,regular,cable}) {
            n++;
            check(endpoint.insert(1,false)==1 && socket(5).getAmount()==n && socket(3).getAmount()==0 && socket(0).getAmount()==0,
                "deposit "+n+" prefers the largest bank");
        }
        for (var endpoint:new EnergyStorage[]{dense,regular,cable}) {
            check(endpoint.extract(9,true)==n && socket(5).getAmount()==n && endpoint.extract(1,false)==1
                && socket(5).getAmount()==n-1,"draw from "+n+" E shared by all three grids");
            n--;
        }
        var crank=MachineControls.at(Blocks.type(world,x,y,z));
        check(crank!=null && crank.press(world,x,y,z) && socket(5).getAmount()==160 && socket(0).getAmount()==0,
            "one Kinetic action sends all 160 E through both fibre links");
        check(regular.insert(DENSE-159,false)==DENSE-159 && socket(5).getAmount()==DENSE && socket(3).getAmount()==1
            && socket(0).getAmount()==0,"the first excess unit goes into the ordinary cell");
        check(cable.extract(Long.MAX_VALUE,false)==DENSE+1 && regular.getAmount()==0 && dense.insert(5000,false)==5000,
            "partial debit caps at actual charge and subsequent payment is visible");
        test.place(x+4,y,z,"air",Direction.UP);
        test.when(()->cable.getCapacity()==ORDINARY+CRANK+4*25,80,()->{
            check(cable.getCapacity()==ORDINARY+CRANK+4*25 && regular.getAmount()==0 && cable.extract(1,false)==0
                && dense.getCapacity()==DENSE+25 && dense.getAmount()>0,"old handles follow the split without drawing from the other side");
            check(cable.insert(200,false)==200 && socket(3).getAmount()==200,"smaller bank accepts deposits after isolation");
            put(4,"Power_Fibre");
            test.when(()->cable.getCapacity()==POWER,80,()->{
                long available=cable.getAmount();
                check(available==5200 && dense.getAmount()==available
                    && regular.insert(Long.MAX_VALUE,false)==POWER-available && cable.getAmount()==POWER
                    && !crank.press(world,x,y,z),"rejoin, fill to exact capacity and reject a turn when full");
            });
        });
    }
}
