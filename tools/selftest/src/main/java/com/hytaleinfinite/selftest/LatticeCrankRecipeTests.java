package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeCrankRecipeTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String name) { test.expect(ok,"Lattice crank recipe • "+name); }
    private Device charger(int dx) { return Device.at(world,x+dx,y,z); }
    private EnergyStorage socket(int dx) { return EnergyLookup.find(world,x+dx,y,z,UP); }
    private boolean moving() { return "Turning".equals(Blocks.state(world,x+1,y,z)); }
    private boolean turn() { return MachineControls.at(Blocks.type(world,x+1,y,z)).press(world,x+1,y,z); }
    private boolean pending(int dx,long amount) {
        var d=charger(dx);
        return d.result().isEmpty() && d.networkEnergy().getAmount()==0 && socket(dx).getAmount()==amount
            && new ItemStack("Lattice_Prism").equals(d.bays().getItemStack((short)0));
    }
    private boolean finished(int dx) {
        var d=charger(dx);
        return d.bays().isEmpty() && d.networkEnergy().getAmount()==0 && socket(dx).getAmount()==0
            && new ItemStack("Lattice_Charged_Prism").equals(d.result().getItemStack((short)0));
    }
    void run(boolean resume,Runnable done) {
        if (resume) {
            test.later(15,()->{
                check(!moving(),"turn animation is not saved as permanent work");
                check(finished(0) && finished(4),"both products still in their trays after restart");
                check(pending(7,1440),"partial charge preserved through restart");
                check(socket(7).insert(160,false)==160,"last 160 E after restart");
                test.when(()->!charger(7).result().isEmpty(),70*world.getTps(),()->{
                    check(finished(7),"saved partial payment counted exactly once");
                    done.run();
                });
            });
            return;
        }
        for (int dx:new int[]{0,4,7}) test.place(x+dx,y,z,"Lattice_Charger",UP);
        test.place(x+1,y,z,"Lattice_Crank",UP);
        test.later(15,()->{
            for (int dx:new int[]{0,4,7}) check(charger(dx).port(UP).insert(new ItemStack("Lattice_Prism"),false)==1,"load "+dx);
            check(socket(7).insert(1440,false)==1440,"set aside nine turns for restart");
            check(socket(4).insert(1598,false)==1598,"direct power one unit below the conversion threshold");
            for (int i=1;i<=9;i++) check(turn() && charger(0).networkEnergy().getAmount()==160*i,"turn "+i);
            check(moving(),"successful Kinetic turns spin the handle");
            test.when(()->socket(0).getAmount()>0,3*world.getTps(),()->{
                check(socket(0).getAmount()==800 && charger(0).networkEnergy().getAmount()==640,"first draw capped at 800 E");
                test.later(3*world.getTps(),()->{
                    check(!moving(),"burst of turns returns to rest");
                    check(pending(0,1440),"nine turns held in the socket, balance "+socket(0).getAmount());
                    check(pending(4,1598),"no idle drain, balance "+socket(4).getAmount());
                    check(turn() && moving() && socket(4).insert(1,false)==1,"ten turns or the exact 1599 E threshold");
                    test.when(()->!charger(0).result().isEmpty() && !charger(4).result().isEmpty(),70*world.getTps(),()->{
                        check(finished(0),"ten turns make exactly one charged prism");
                        check(finished(4),"a 1599 E direct payment produces one result with no remainder");
                        var supply=charger(0).networkEnergy();
                        supply.insert(Long.MAX_VALUE,false);
                        check(!moving() && !turn() && !moving(),"full bank refuses further motion");
                        supply.extract(Long.MAX_VALUE,false);
                        done.run();
                    });
                });
            });
        });
    }
}
