package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.signals.SignalPlacement;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Measure the battery itself, including the thresholds between the four case lights. */
record LatticeCellGaugeTests(SelfTest test,World world,int x,int y,int z) {
    // Include one unit above empty and one below full, and all four lamp boundaries.
    private static final int[] PERCENT={0,-1,8,15,22,24,29,36,43,49,50,58,65,74,79,86,93,99,-2,100};
    private static final int[] LEVEL={0,1,2,3,4,4,5,6,7,7,8,9,10,11,12,13,14,14,14,15};
    private void check(boolean ok,String name) { test.expect(ok,"Lattice cell gauge • "+name); }
    private EnergyStorage cell(int dx) { return EnergyLookup.find(world,x+dx,y,z,UP); }
    private int wire(int dx) { return SignalInputs.level(world,x+dx,y,z+2); }
    private long goal(int dx,int index) {
        long cap=dx==0 ? 200000 : 1600000;
        int p=PERCENT[index];
        return p==-1 ? 1 : p==-2 ? cap-1 : p*cap/100;
    }

    void run(Runnable done) {
        for (int dx:new int[]{0,4}) {
            for (int i=0;i<3;i++) test.place(x+dx,y-1,z+i,"Rock_Stone",UP);
            test.place(x+dx,y,z,dx==0 ? "Lattice_Energy_Cell" : "Lattice_Dense_Energy_Cell",UP);
            check(Blocks.place(world,x+dx,y,z+1,"Signals_Comparator",SignalPlacement.along(0,1)),"place comparator "+dx);
            test.place(x+dx,y,z+2,"Signals_Display",UP);
            test.place(x+dx+1,y,z,"Signals_Display",UP);
        }
        test.later(30,()->sweep(0,done));
    }
    private void sweep(int index,Runnable done) {
        for (int dx:new int[]{0,4}) {
            var battery=cell(dx);
            long q=goal(dx,index)-battery.getAmount();
            if (q>0) check(battery.insert(q,false)==q,"store "+q+" E at "+dx);
        }
        test.later(14,()->{
            for (int dx:new int[]{0,4}) {
                var reading=SignalReadings.read(world,x+dx,y,z,SignalReadings.Kind.AUTO);
                int expected=LEVEL[index];
                long target=goal(dx,index);
                int bars=target*100>=cell(dx).getCapacity()*99 ? 4 : target*100>=cell(dx).getCapacity()*74 ? 3
                    : target*100>=cell(dx).getCapacity()*49 ? 2 : target*100>=cell(dx).getCapacity()*24 ? 1 : 0;
                var label=Blocks.state(world,x+dx,y,z);
                check(reading!=null && reading.kind()==SignalReadings.Kind.ENERGY && reading.amount()==target
                    && reading.capacity()==(dx==0 ? 200000 : 1600000) && reading.level()==expected && wire(dx)==expected
                    && SignalInputs.level(world,x+dx+1,y,z)==0 && label.equals(bars==0 ? Blocks.DEFAULT_STATE : "Charge"+bars),
                    dx+" at "+target+" E expects "+expected+" wire "+wire(dx)+" "+label+" "+reading);
            }
            if (index+1<PERCENT.length) sweep(index+1,done);
            else {
                for (int dx:new int[]{0,4}) Device.at(world,x+dx,y,z).networkEnergy().extract(Long.MAX_VALUE,false);
                test.later(18,()->{
                    check(wire(0)==0 && wire(4)==0,"draining both reserves clears both displays");
                    done.run();
                });
            }
        });
    }
}
