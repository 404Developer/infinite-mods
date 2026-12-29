package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;

import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeChargerLightsTests(SelfTest test,World world,int x,int y,int z,Runnable done) {
    private Device node() { return Device.at(world,x,y,z); }
    private boolean state(String name) { return name.equals(Blocks.state(world,x,y,z)); }
    private void check(boolean ok,String text) { test.expect(ok,"Lattice charging light • "+text); }
    private boolean tool() {
        var item=node().result().getItemStack((short)0);
        return !ItemStack.isEmpty(item) && item.getItemId().equals("Lattice_Charged_Staff") && ItemEnergy.get(item)==8000;
    }
    void run(boolean resume) {
        if (resume) {
            test.later(15,()->{
                check(node()!=null && tool() && state("Ready"),"waiting output after restart");
                done.run();
            });
            return;
        }
        test.place(x,y,z,"Lattice_Charger",UP);
        test.later(12,()->{
            var original=node();
            var input=original.port(UP);
            check(input.insert(new ItemStack("Lattice_Prism"),false)==1 && state(Blocks.DEFAULT_STATE),
                "a crystal waiting for power is still");
            var socket=EnergyLookup.find(world,x,y,z,UP);
            check(socket.insert(1440,false)==1440,"nine turns of power");
            test.later(world.getTps(),()->{
                check(state(Blocks.DEFAULT_STATE) && socket.getAmount()==1440,"still while underpowered");
                check(socket.insert(160,false)==160,"one final turn");
                test.when(()->state("Charging"),40,()->{
                    check(state("Charging") && socket.getAmount()==1600,"working field retains the full payment");
                    test.when(()->state("Ready"),70*world.getTps(),()->{
                        check(state("Ready") && original==node() && socket.getAmount()==0
                            && new ItemStack("Lattice_Charged_Prism").equals(input.extract(1,s->true,false)),
                            "green rings around the charged crystal");
                        test.when(()->state(Blocks.DEFAULT_STATE),30,()->{
                            check(state(Blocks.DEFAULT_STATE) && input.insert(ItemEnergy.with(
                                new ItemStack("Lattice_Charged_Staff"),7400,8000),false)==1 && socket.insert(128,false)==128,"cleared between jobs");
                            test.when(()->state("Charging"),40,()->{
                                check(state("Charging") && !tool(),"equipment transfer lights the same field");
                                socket.insert(472,false);
                                test.when(()->state("Ready"),60,()->{
                                    check(original==node() && state("Ready") && tool(),"charged tool has a green ring");
                                    done.run();
                                });
                            });
                        });
                    });
                });
            });
        });
    }
}
