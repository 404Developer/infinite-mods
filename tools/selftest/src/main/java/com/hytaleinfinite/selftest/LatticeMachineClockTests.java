package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Scale-world settings use 1.5× gear intake, half work prices, Charger
 * intervals of 6–14 and Inscriber intervals of 2–6 game ticks. */
record LatticeMachineClockTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private boolean check(boolean pass,String what) { return test.expect(pass,"Lattice machine timing • "+what); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private long energy(int i) { return EnergyLookup.find(world,x+i,y,z,UP).getAmount(); }
    private long charge() { return ItemEnergy.get(at(0).bays().getItemStack(SLOT)); }
    private void put(int i,String id) { test.place(x+i,y,z,"Lattice_"+id,UP); }

    void run(boolean half,Runnable done) {
        put(0,"Charger");
        put(2,"Inscriber");
        put(4,"Inscriber");
        put(6,"Charger");
        put(7,"Crank");
        test.later(15,()->{
            for (int i:new int[]{0,2,4}) {
                var socket=EnergyLookup.find(world,x+i,y,z,UP);
                if (!check(socket!=null && socket.insert(4000,false)==4000,"independent supply "+i)) {
                    done.run();
                    return;
                }
            }
            check(at(6).networkEnergy().insert(1600,false)==1600,"prepare one finite recipe reserve");
            test.when(()->at(0).online() && at(2).online() && at(4).online() && at(6).online() && energy(6)==1600,160,()->{
                check(energy(6)==1600 && at(6).networkEnergy().getAmount()==0,"idle intake is independent of work price");
                check(at(0).port(UP).insert(new ItemStack("Lattice_Charged_Staff"),false)==1,"accept an empty staff");
                check(at(6).port(UP).insert(new ItemStack("Lattice_Prism"),false)==1,"accept one crystal");
                check(String.join(" ",com.hytaleinfinite.api.inspect.Inspector.inspect(world,x,y,z))
                    .contains("Input   /   Charged Staff"),"inspect the staff while charging");
                check(String.join(" ",com.hytaleinfinite.api.inspect.Inspector.inspect(world,x+6,y,z))
                    .contains("Input   /   Prism"),"inspect the crystal before conversion");
                test.when(()->charge()>0,world.getTps(),()->{
                    check(charge()==480 && energy(0)==3520 && paidOnceOrPending(half),
                        "first ten ticks, tool "+charge()+" E and recipe reserve "+energy(6)+" E");
                    test.when(()->charge()>480,world.getTps(),()->{
                        check(charge()==864 && energy(0)==3136 && paidOnceOrPending(half),
                            "next eight ticks, tool "+charge()+" E and recipe reserve "+energy(6)+" E");
                        test.when(()->charge()>864,world.getTps(),()->{
                            check(charge()==1152 && energy(0)==2848,"six-tick minimum, stored "+charge()+" E");
                            test.when(()->!at(6).result().isEmpty(),60*world.getTps(),()->{
                                check(!at(6).result().isEmpty() && paidOnceOrPending(half),"one exact payment with no network refill");
                                press(half ? 1250 : 2500,done);
                            });
                        });
                    });
                });
            });
        });
    }

    private boolean paidOnceOrPending(boolean half) {
        if (at(6).result().isEmpty()) return !at(6).bays().isEmpty() && energy(6)==1600;
        return at(6).bays().isEmpty() && new ItemStack("Lattice_Charged_Prism").equals(at(6).result().getItemStack(SLOT))
            && energy(6)==(half ? 800 : 0);
    }

    private void press(int cost,Runnable done) {
        var d=at(2);
        LatticePressTests.speed(d,4);
        d.configure(DOWN,null,0,1);
        check(d.port(UP).insert(new ItemStack("Lattice_Silicon_Press"),false)==1
            && d.port(EAST).insert(new ItemStack("Lattice_Silicon"),false)==1,"press loaded");
        test.when(()->d.pressStroke()>0,world.getTps()*2,()->{
            check(d.pressStroke()==1 && energy(4)-energy(2)==cost && d.result().isEmpty(),
                "five work pulses cost "+cost+" E and start the stroke, paid "+(energy(4)-energy(2)));
            test.later(world.getTps()*3/5,()->{
                check(d.pressStroke()==7 && d.result().isEmpty(),"six phases in 12 game ticks before contact, phase "+d.pressStroke());
                test.when(()->d.pressStroke()>=9,world.getTps(),()->{
                    var print=new ItemStack("Lattice_Silicon_Print");
                    check(d.pressStroke()==9 && print.equals(d.result().getItemStack(SLOT)) && ItemStack.isEmpty(d.port(UP).extract(1,s->true,true)),
                        "one print at contact with the die locked");
                    test.when(()->d.pressStroke()==0,2*world.getTps(),()->{
                        check(d.pressStroke()==0 && print.equals(d.result().getItemStack(SLOT))
                            && !Blocks.state(world,x+2,y,z).equals("Pressing") && energy(4)-energy(2)==cost,
                            "one result and no further work payment after retraction");
                        d.eject(true);
                        test.when(()->d.transferPeriod()==6,2*world.getTps(),()->{
                            check(d.transferPeriod()==6 && print.equals(d.result().getItemStack(SLOT)),
                                "blocked automatic output reaches the six-tick retry limit with a die still installed");
                            check(d.port(EAST).insert(new ItemStack("Lattice_Silicon"),false)==1
                                && d.transferPeriod()==0,"fresh stock wakes the press");
                            test.when(()->d.processingSteps()>0,world.getTps(),()->{
                                check(d.processingSteps()==50 && print.equals(d.result().getItemStack(SLOT)),
                                    "new work starts without losing the first print");
                                done.run();
                            });
                        });
                    });
                });
            });
        });
    }
}
