package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Three independent lines reuse a frequency in series. The same two media also
 * face back into their own network across a second line without any storage. */
record LatticeTunnelPathTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String label) { test.expect(ok,"Lattice tunnel path • "+label); }
    private void put(int i,int k,String name) {
        test.place(x+i,y,z+k,name.startsWith("Circuitry_") ? name : "Lattice_"+name,UP);
    }
    private Device at(int i,int k) { return Device.at(world,x+i,y,z+k); }
    private FluidPort fluid(int i) { return FluidLookup.find(world,x+i,y,z,i==1 ? WEST : i==9 ? EAST : null); }
    private EnergyStorage power(int i) { return EnergyLookup.find(world,x+i,y,z+2,i==1 ? WEST : i==9 ? EAST : null); }
    private long bank(int i,int k) { return EnergyLookup.find(world,x+i,y,z+k,null).getAmount(); }
    private long[] balances(int k) { return new long[]{bank(2,k),bank(5,k),bank(8,k)}; }
    private boolean paid(int k,long[] before,int cost) {
        var now=balances(k);
        for (int i=0;i<3;i++) if (before[i]-now[i]!=cost) return false;
        return true;
    }

    void run(boolean resume) {
        if (!resume) {
            for (int k:new int[]{0,2}) {
                var type=k==0 ? "Fluid_Tunnel" : "Power_Tunnel";
                for (int i:new int[]{0,10}) put(i,k,k==0 ? "Sky_Stone_Tank" : "Circuitry_Battery");
                for (int i=1;i<10;i++) put(i,k,i%3==2 ? "Creative_Energy_Cell" : type);
                int row=4+k*2;
                for (int i:new int[]{1,4}) put(i,row,"Creative_Energy_Cell");
                for (int i=2;i<=3;i++) for (int j=0;j<2;j++) put(i,row+j,type);
            }
            test.later(12,()->{
                for (int k:new int[]{0,2}) {
                    for (int i=1;i<10;i+=3) {
                        at(i,k).configure(WEST,null,54,0);
                        at(i,k).eject(true);
                        at(i+2,k).configure(EAST,null,54,1);
                    }
                    int row=4+k*2;
                    for (int i=2;i<=3;i++) for (int j=0;j<2;j++) {
                        at(i,row+j).configure(i==2 ? EAST : WEST,null,54,(i+j)%2);
                        at(i,row+j).eject(true);
                    }
                }
            });
        }
        test.later(38,()->{
            for (int k:new int[]{0,2}) {
                check(at(1,k).online() && at(4,k).online() && at(7,k).online() &&
                    at(1,k).network()!=at(4,k).network() && at(4,k).network()!=at(7,k).network(),
                    "three independent carriers on row "+k);
            }
            cycle();
            if (resume) restore();
            else {
                liquid();
                charge();
            }
        });
    }

    private void cycle() {
        var fill=FluidLookup.find(world,x+2,y,z+4,EAST);
        var drain=FluidLookup.find(world,x+3,y,z+4,WEST);
        check(fill.canInsert() && drain.canExtract() && fill.capacity()==0 && drain.fluid().isEmpty()
            && drain.amount()==0 && drain.capacity()==0 && fill.insert("Water",1300,true)==0
            && fill.insert("Water",1300,false)==0 && drain.extract("Water",1300,false)==0,
            "closed loop returns no fluid, capacity or input");
        var in=EnergyLookup.find(world,x+2,y,z+8,EAST);
        var out=EnergyLookup.find(world,x+3,y,z+8,WEST);
        check(in.canInsert() && out.canExtract() && in.getAmount()==0 && in.getCapacity()==0
            && out.getAmount()==0 && out.getCapacity()==0 && in.insert(305,true)==0 && in.insert(305,false)==0
            && out.extract(305,false)==0 && in.receive(305,(n,deposit)->{ throw new AssertionError(); })==0,
            "closed loop returns no energy and requests no payment");
    }

    private void liquid() {
        var start=balances(0);
        var in=fluid(1);
        var out=fluid(9);
        check(fluid(0).insert("Water",7040,false)==7040 && out.amount()==7040 && out.capacity()==16000
            && out.fluid().equals("Water") && in.capacity()==16000 && out.extract("Water",5901,true)==5901
            && in.insert("Water",9999,true)==9999 && paid(0,start,0),"fluid previews do not bill any network");
        check(in.insert("Water",5999,false)==5999 && fluid(10).amount()==5999 && paid(0,start,1),
            "push through all three lines bills one whole E per line");
        check(out.extract("Water",5901,false)==5901 && fluid(0).amount()==1139 && paid(0,start,2),
            "withdrawal through all three bills the opposite endpoints");
        at(4,0).configure(WEST,null,55,0);
        check(in.insert("Water",500,false)==0 && out.extract("Water",500,false)==0 && paid(0,start,2),
            "both handles stop on a broken middle link");
        at(4,0).configure(WEST,null,54,0);
        check(in.insert("Water",4000,false)==4000 && fluid(10).amount()==9999 && paid(0,start,2),
            "repaired path retains fractional bill");
    }

    private void charge() {
        var start=balances(2);
        var source=Batteries.at(world,x,y,z+2);
        var target=Batteries.at(world,x+10,y,z+2);
        source.setEnergy(1250);
        var in=power(1);
        var out=power(9);
        check(out.getAmount()==1250 && out.extract(479,true)==0 && out.extract(479,false)==0
            && source.getAmount()==1250 && paid(2,start,0),"import face denies the remote withdrawal");
        check(BlockSides.setEnergy(world,x,y,z+2,EAST,SideMode.EXPORT),"open the source battery's east face");
        check(in.insert(479,true)==479 && out.getAmount()==1250 && out.extract(479,true)==479
            && in.receive(479,EnergyLookup.payment(source,()->false))==0 && target.getAmount()==0
            && source.getAmount()==1250 && paid(2,start,0),"preview and refused power payment are free");
        check(in.receive(479,EnergyLookup.payment(source,()->true))==479 && target.getAmount()==479
            && source.getAmount()==771 && paid(2,start,11),"479 E billed once at the source and 11 per carrier");
        check(out.extract(400,false)==400 && source.getAmount()==371 && paid(2,start,21),
            "withdraw 400 E through the three receivers");
        check(BlockSides.setEnergy(world,x,y,z+2,EAST,SideMode.IMPORT) && out.extract(10,false)==0,
            "close the face again without replacing the far handle");
    }

    private void restore() {
        var start=balances(0);
        check(fluid(9).amount()==1139 && fluid(10).amount()==9999 && fluid(1).insert("Water",1,false)==1
            && fluid(10).amount()==10000 && paid(0,start,1),"restored water, last mB pays each remainder");
        start=balances(2);
        check(power(9).getAmount()==371 && power(10).getAmount()==479 && power(1).insert(1,false)==1
            && power(10).getAmount()==480 && paid(2,start,1),"restored power, last E pays each remainder");
    }
}
