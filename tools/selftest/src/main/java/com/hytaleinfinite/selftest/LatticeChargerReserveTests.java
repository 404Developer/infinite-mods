package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

/** A private Charger reserve and a finite, separately measured network behind each station. */
record LatticeChargerReserveTests(SelfTest test,World world,int x,int y,int z) {
    private Device station(int lane) { return Device.at(world,x+lane*3,y,z); }
    private long bank(int lane) { return station(lane).networkEnergy().getAmount(); }
    private long local(int lane) { return EnergyLookup.find(world,x+lane*3,y,z,UP).getAmount(); }
    private boolean check(boolean ok,String note) { return test.expect(ok,"Lattice reserve • "+note); }
    private boolean prism(int lane) {
        return station(lane).bays().isEmpty()
            && new ItemStack("Lattice_Charged_Prism").equals(station(lane).result().getItemStack((short)0));
    }
    private void balances(int lane,long socket,long shared,String name) {
        long own=local(lane),network=bank(lane);
        check(socket==own && network==shared,name+" • socket "+own+" E, shared "+network+" E");
    }

    void run(boolean resumed,Runnable done) {
        if (resumed) {
            test.later(world.getTps()*2,()->{
                balances(0,0,0,"completed conversion still paid");
                balances(1,1600,0,"a waiting product keeps the second reserve");
                balances(2,1600,240,"charged tool still paid once");
                balances(3,960,0,"partial empty reserve survived the restart");
                check(prism(0) && prism(1),"one item in each result tray after restart");
                var port=EnergyLookup.find(world,x+9,y,z,UP);
                check(port.insert(640,false)==640,"direct input completes the saved reserve");
                load(3);
                test.when(()->prism(3),70*world.getTps(),()->{
                    check(prism(3),"saved partial reserve delivered one charged Prism");
                    balances(3,0,0,"resume spent only the saved and added power");
                    done.run();
                });
            });
            return;
        }
        for(int lane=0;lane<4;lane++) {
            test.place(x+lane*3,y,z,"Lattice_Charger",UP);
            test.place(x+lane*3+1,y,z,"Lattice_Crank",UP);
        }
        test.later(20,()->{
            check(EnergyLookup.find(world,x+9,y,z,UP).insert(350,false)==350,"seed a partly filled direct socket");
            long[] supply={2500,3200,2000,610};
            for(int lane=0;lane<supply.length;lane++)
                check(station(lane).networkEnergy().insert(supply[lane],false)==supply[lane],"finite grid "+lane);
            test.when(()->local(0)>0,2*world.getTps(),()->{
                balances(0,800,1700,"first idle intake is at most 800 E");
                test.later(world.getTps()*2,()->start(done));
            });
        });
    }

    private void load(int lane) {
        check(station(lane).port(UP).insert(new ItemStack("Lattice_Prism"),false)==1,"load lane "+lane);
    }

    private void start(Runnable done) {
        balances(0,1600,900,"two idle polls fill one reserve and leave the rest for the grid");
        balances(1,1600,1600,"one conversion waiting on each side of the socket");
        balances(2,1600,400,"one tool reserve");
        balances(3,960,0,"the grid can add a final partial pulse to direct power");
        check(Blocks.DEFAULT_STATE.equals(Blocks.state(world,x,y,z)) && station(0).bays().isEmpty()
            && station(0).result().isEmpty(),"idle refill starts no work or field");
        if (!check(local(0)==1600 && station(0).networkEnergy().extract(Long.MAX_VALUE,false)==900,
                "only the remaining 900 E can be reclaimed through the network")) { done.run(); return; }
        test.place(x+1,y,z,"air",UP);
        test.later(world.getTps(),()->{
            balances(0,1600,0,"reserve stays with the disconnected Charger");
            check(station(0).online(),"disconnected machine has local power");
            load(0);
            load(1);
            var tool=ItemEnergy.with(new ItemStack("Lattice_Charged_Staff"),7840,8000);
            check(station(2).port(UP).insert(tool,false)==1,"load a staff missing 160 E");
            test.when(()->!station(2).result().isEmpty(),3*world.getTps(),()->{
                var charged=station(2).result().getItemStack((short)0);
                check(!ItemStack.isEmpty(charged) && ItemEnergy.get(charged)==8000,"staff reached full charge");
                balances(2,1600,240,"the same poll replaces only the staff debit");
            });
            test.when(()->prism(1),70*world.getTps(),()->{
                check(prism(1),"grid Charger delivered one Prism");
                balances(1,800,800,"successful conversion immediately starts the next refill");
                test.later(world.getTps(),()->{
                    balances(1,1600,0,"waiting output does not block reserve refill");
                    test.when(()->prism(0),70*world.getTps(),()->{
                        check(prism(0),"disconnected Charger delivered one Prism");
                        balances(0,0,0,"isolated Charger spent its reserve exactly once");
                        done.run();
                    });
                });
            });
        });
    }
}
