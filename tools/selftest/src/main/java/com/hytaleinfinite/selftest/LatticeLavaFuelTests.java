package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeLavaFuelTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String text) { test.expect(ok,"Lattice lava fuel • "+text); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private long paid(int i) { return EnergyLookup.find(world,x+i,y,z,UP).getAmount()+at(i).fuelRemaining(); }
    private ItemStack fuel(int n) { return new ItemStack(FluidContainers.LAVA,n); }
    private ItemStack empty() { return new ItemStack(FluidContainers.EMPTY); }
    private ItemStack input(int i) { return at(i).bays().getItemStack((short)0); }
    private ItemStack tray(int i) { return at(i).result().getItemStack((short)0); }

    void run(Runnable done) {
        for (int i:new int[]{0,3,6}) test.place(x+i,y,z,"Lattice_Vibration_Chamber",UP);
        test.later(15,()->{
            var full=empty().withQuantity(empty().getItem().getMaxStack());
            at(3).result().setItemStackForSlot((short)0,full,false);
            var port=at(0).port(UP);
            check(port.insert(new ItemStack(FluidContainers.WATER),true)==0 && port.insert(empty(),true)==0,
                "reject water and empty containers");
            check(port.insert(fuel(2),true)==2 && at(0).bays().isEmpty() && at(0).result().isEmpty(),"preview leaves both slots alone");
            for (int i:new int[]{0,3,6}) check(at(i).port(UP).insert(fuel(2),false)==2,"queue two canisters "+i);
            var listener=at(6).bays().registerChangeEvent(e->{
                if (fuel(1).equals(input(6))) at(6).result().setItemStackForSlot((short)0,full,false);
            });
            test.later(world.getTps(),()->{
                listener.unregister();
                check(paid(0)==100000 && fuel(1).equals(input(0)) && empty().equals(tray(0)),
                    "one full measure yields one empty and 100000 E, including "+at(0).fuelRemaining()+" E unspent");
                check(fuel(2).equals(input(3)) && full.equals(tray(3)) && paid(3)==0,"blocked return keeps all fuel");
                check(fuel(2).equals(input(6)) && full.equals(tray(6)) && paid(6)==0,"return slot race refunds the original fuel");
                check(empty().equals(port.extract(1,s->true,true)) && empty().equals(tray(0))
                    && empty().equals(port.extract(1,s->true,false)) && ItemStack.isEmpty(port.extract(1,s->true,false)),
                    "pipe can only extract the empty canister once");
                check(full.equals(at(3).port(UP).extract(100,s->true,false)),"clear blocked tray");
                test.when(()->paid(3)>0,world.getTps(),()->{
                    check(paid(3)==100000 && fuel(1).equals(input(3)) && empty().equals(tray(3)),"open tray resumes ignition");
                    done.run();
                });
            });
        });
    }

    private void open(PretendPlayer player,int dx) {
        player.stand(x+dx+.5,y+1,z+2.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+dx,y,z)));
    }
    void inspect(PretendPlayer player,Runnable done) {
        check(fuel(2).equals(input(6)) && paid(6)==0,"unspent fuel still waiting behind a full tray");
        open(player,6);
        test.later(7,()->{
            check(player.text("Detail").equals("Collect empty canisters"),"explain a blocked tray");
            check(player.text("WorkStatus").equals("Output full") && player.seen().contains("#WorkTrack")
                && player.seen().contains("#FuelTrack") && !player.seen().contains("#WorkFill")
                && !player.seen().contains("#FuelFill"),"blocked lava shows both empty meters");
            player.dismiss();
            test.later(4,()->{
                open(player,3);
                test.later(9,()->{
                    check(player.text("SlotsText").equals("Result"),"return tray in the console");
                    check(player.text("WorkStatus").equals("Generating") && player.seen().contains("#FuelFill")
                        && player.seen().contains("#WorkFill"),"fuel and output both visible after ignition");
                    check(player.slots("Output").contains("1 "+FluidContainers.EMPTY),"only the empty canister is offered in the tray");
                    check(player.text("Summary").contains("%") && player.text("Detail").contains("/800 E/s")
                        && player.text("Detail").contains("100% yield"),"fuel readout "+player.text("Summary")+" "+player.text("Detail"));
                    player.click("Output",0,false);
                    test.later(5,()->{
                        check(at(3).result().isEmpty() && fuel(1).equals(input(3)) && paid(3)>0 && paid(3)<=100000,
                            "take the return from the console without affecting queued fuel");
                        player.dismiss();
                        test.later(5,()->upgrades(player,done));
                    });
                });
            });
        });
    }
    private void upgrades(PretendPlayer player,Runnable done) {
        var chamber=at(3);
        long heat=chamber.fuelRemaining();
        chamber.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Energy_Card"),false);
        chamber.card().setItemStackForSlot((short)1,new ItemStack("Lattice_Speed_Card"),false);
        chamber.changed();
        check(Math.abs(chamber.fuelRemaining()-heat*3/2)<=1,"energy upgrade scales unspent heat");
        open(player,3);
        test.later(8,()->{
            check(player.text("Detail").contains("/1200 E/s") && player.text("Detail").contains("150% yield"),
                "both cards shown "+player.text("Detail"));
            player.dismiss();
            test.later(5,done);
        });
    }
}
