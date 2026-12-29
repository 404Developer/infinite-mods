package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Three to seven tick combustion. Both chambers use the same registered fuel. */
record LatticeBurnClockTests(SelfTest test,World world,int x,int y,int z) {
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private long amount(int i) { return EnergyLookup.find(world,x+i,y,z,UP).getAmount(); }
    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice burn clock • "+what); }

    void run(Runnable done) {
        for (int i:new int[]{0,2}) test.place(x+i,y,z,"Lattice_Vibration_Chamber",UP);
        test.later(12,()->{
            check(EnergyLookup.find(world,x+2,y,z,UP).insert(16000,false)==16000,"fill one socket");
            check(at(2).networkEnergy().insert(100,false)==41,"fill the configured 41 E node before testing overflow");
            for (int i:new int[]{0,2}) check(at(i).port(UP).insert(new ItemStack("Ingredient_Charcoal"),false)==1,"fuel "+i);
            test.when(()->amount(0)>0,world.getTps(),()->{
                check(amount(0)==15 && at(0).fuelRemaining()==7985 && at(0).transferPeriod()==3,
                    "three ticks produce 15 E, got "+amount(0));
                check(at(2).fuelRemaining()==7985 && at(2).transferPeriod()==4,
                    "full socket spends the same heat and backs off one tick");
                test.when(()->amount(0)>54,world.getTps(),()->{
                    // At ticks 3, 6, 9 and 12, 15 + 18.24 + 21.48 + 24.72 E.
                    check(amount(0)==79 && at(0).fuelRemaining()==7921,"odd intervals retain fractions, stored "+amount(0));
                    test.when(()->at(2).transferPeriod()==7,world.getTps(),()->release(done));
                });
            });
        });
    }

    private void release(Runnable done) {
        check(amount(2)==16000 && at(2).fuelRemaining()==7925 && at(2).transferPeriod()==7,
            "overflow at three, four, five and six ticks consumes 75 E, remaining "+at(2).fuelRemaining());
        check(at(2).networkEnergy().extract(1000,false)==1000,"make room on the full network");
        test.when(()->amount(2)>15000,world.getTps(),()->{
            check(amount(2)==15028 && at(2).transferPeriod()==5 && at(2).fuelRemaining()==7897,
                "seven ticks at the minimum produce 28 E and shorten the interval by two, got "+amount(2));
            test.when(()->at(2).transferPeriod()==3,world.getTps(),()->{
                check(at(2).transferPeriod()==3 && amount(2)+at(2).fuelRemaining()==22925,
                    "back at minimum, only the original 75 E of overflow is lost");
                done.run();
            });
        });
    }
}
