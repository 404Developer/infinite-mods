package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;

/** Measure the same real power step in three isolated networks. The last
 * chest has no grid supply and must pay the whole bill from its socket. */
record LatticeUpkeepTests(SelfTest test,World world,int x,int y,int z) {
    private static final int[] TIERS={1,4,16,64,256};
    private Device rack(int i) { return Device.at(world,x+2*i,y,z); }
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice cell upkeep • "+label); }
    private long stored(int i) {
        return i==2 ? EnergyLookup.find(world,x+4,y,z,Direction.DOWN).getAmount() : rack(i).networkEnergy().getAmount();
    }
    private void load(int i,int slot,String name) {
        rack(i).bays().setItemStackForSlot((short)slot,new ItemStack("Lattice_"+name),false);
    }

    void run(boolean resume) {
        if (!resume) for (int i=0;i<3;i++) {
            test.place(x+2*i,y,z,i==0 ? "Lattice_Drive":"Lattice_Cell_Chest",Direction.UP);
            if (i!=2) test.place(x+2*i,y,z+1,"Lattice_Energy_Cell",Direction.UP);
        }
        test.when(()->rack(0)!=null && rack(1)!=null && rack(2)!=null && rack(0).networkEnergy().getCapacity()>2000
            && rack(1).networkEnergy().getCapacity()>2000,90,()->{
            for (int i=0;i<2;i++) {
                var bank=rack(i).networkEnergy();
                bank.extract(Long.MAX_VALUE,false);
                if (!check(bank.insert(2000,false)==2000,"isolated bank "+i)) return;
            }
            var socket=EnergyLookup.find(world,x+4,y,z,Direction.DOWN);
            if (!check(socket.insert(500,false)==500,"feed only the last chest directly")) return;
            step(0);
        });
    }

    private void step(int phase) {
        for (int i=0;i<3;i++) rack(i).bays().clear();
        int drive=0, chest=0;
        String label;
        if (phase<5) {
            String suffix="_Cell_"+TIERS[phase]+"K";
            load(0,0,"Item"+suffix);
            load(0,9,"Fluid"+suffix);
            load(1,0,"Fluid"+suffix);
            load(2,0,"Item"+suffix);
            chest=2*(phase+1);
            drive=chest*2;
            label=TIERS[phase]+"K item and fluid";
        } else if (phase==5) {
            for (int i=0;i<5;i++) {
                load(0,i,"Portable_Item_Cell_"+TIERS[i]+"K");
                load(0,i+5,"Portable_Fluid_Cell_"+TIERS[i]+"K");
            }
            load(1,0,"Portable_Item_Cell_256K");
            load(2,0,"Portable_Fluid_Cell_256K");
            drive=20;
            chest=2;
            label="ten portable cells";
        } else if (phase==6) {
            load(0,0,"Matter_Cannon");
            load(0,9,"Colour_Applicator");
            for (int i=0;i<3;i++) load(i,i==0 ? 1 : 0,"Creative_Cell");
            drive=4;
            label="both magazines and Creative media";
        } else label="removing every cartridge";
        for (int i=0;i<3;i++) rack(i).changed();
        long a=stored(0), b=stored(1), c=stored(2);
        long driveCost=8+drive, gridChestCost=4+chest, localCost=4+chest;
        test.when(()->stored(0)<a,40,()->{
            long da=a-stored(0), db=b-stored(1), dc=c-stored(2);
            check(rack(0).online() && rack(1).online() && rack(2).online()
                && rack(2).networkStatus().startsWith("Local power") && da==driveCost && db==gridChestCost && dc==localCost,
                label+" drew "+da+"/"+db+"/"+dc+" E in Drive/grid Chest/local Chest");
            if (phase<7) step(phase+1);
        });
    }
}
