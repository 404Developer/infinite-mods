package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

/** No idle draw in these circuits. Each E must be in the fuel, on the grid or genuine overflow. */
record LatticeGeneratorTests(SelfTest test,World world,int x,int y,int z) {
    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice generator • "+what); }
    private Device at(int dx) { return Device.at(world,x+dx,y,z); }
    private EnergyStorage port(int dx) { return EnergyLookup.find(world,x+dx,y,z,UP); }
    private long grid(int dx) { return at(dx).networkEnergy().getAmount(); }
    private void place(int dx,String id) { test.place(x+dx,y,z,"Lattice_"+id,UP); }

    private boolean ready() {
        return at(0)!=null && at(0).networkEnergy().getCapacity()==24050
            && at(3)!=null && at(3).networkEnergy().getCapacity()>=24050
            && at(7)!=null && at(7).networkEnergy().getCapacity()==16025
            && at(9)!=null && at(9).networkEnergy().getCapacity()==12050;
    }

    void run(boolean resume,Runnable done) {
        if (!resume) {
            place(0,"Vibration_Chamber");
            place(1,"Energy_Acceptor");
            place(3,"Vibration_Chamber");
            place(4,"Power_Fibre");
            place(5,"Energy_Acceptor");
            place(7,"Vibration_Chamber");
            place(9,"Resonance_Generator");
            place(10,"Energy_Acceptor");
        }
        test.when(this::ready,3*world.getTps(),()->{
            if (!check(ready(),"finite generation circuits loaded")) {
                done.run();
                return;
            }
            if (resume) {
                account("after restart");
                check(grid(7)==16025 && grid(9)==12050,"both the isolated node and resonance grid saved full");
                done.run();
            } else start(done);
        });
    }

    private void start(Runnable done) {
        for (int i:new int[]{0,3,7}) {
            long fill=i==0 ? 15993 : 16000;
            check(port(i).insert(fill,false)==fill && port(i).insert(100,true)==16000-fill,
                "physical socket stays local at "+i);
            check(at(i).port(UP).insert(new ItemStack("Ingredient_Charcoal"),false)==1,"one charcoal at "+i);
        }
        long available=port(9).getCapacity()-port(9).getAmount();
        check(port(9).insert(available,false)==available && port(9).getAmount()==4000 && port(9).insert(1,true)==0,
            "preload the elected generator without opening an external bypass");
        long initial=grid(9);
        test.when(()->grid(9)>initial,world.getTps(),()->{
            long added=grid(9)-initial;
            check(added==80 && port(10).getAmount()==80,"first resonance pulse reaches adjacent reserve once, got "+added);
            test.later(world.getTps(),()->{
                account("while burning");
                check(at(0).burnOutput()>20 && at(3).burnOutput()==at(0).burnOutput(),
                    "both chambers ramp up while other buffers have room");
                check(grid(7)==16025 && at(7).burnOutput()==16 && at(7).fuelRemaining()<7975,
                    "isolated chamber fills its last 25 E and only then throttles, stored "+grid(7));
                check(grid(9)>initial+80 && (grid(9)-initial)%80==0 && port(10).getAmount()==grid(9)-initial,
                    "successive pulses still reach the reserve in multiples of 80 E");
                done.run();
            });
        });
    }

    private void account(String phase) {
        for (int i:new int[]{0,3}) {
            int other=i==0 ? 1 : 5;
            long total=grid(i)+at(i).fuelRemaining();
            check(port(i).getAmount()==16000 && port(other).getAmount()>0
                && grid(i)==16000+port(other).getAmount() && total==(i==0 ? 23993 : 24000),
                (i==0 ? "split pulse" : "fibre supply")+" preserves every E "+phase+", total "+total);
        }
    }
}
