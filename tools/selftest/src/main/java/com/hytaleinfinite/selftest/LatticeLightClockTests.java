package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.LightReading;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Two output housings must see one light sample and clear it together. */
record LatticeLightClockTests(SelfTest test,World world,int x,int y,int z) {
    private static final int FREQUENCY=703;
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice light clock • "+text); }
    private boolean linked() { return node(3).signal()==15 && node(6).signal()==15; }

    void run(Runnable done) {
        var glass=new com.hypixel.hytale.server.core.inventory.ItemStack("Lattice_Glass_Cable");
        check("Block_Secondary".equals(glass.getItem().getInteractions().get(com.hypixel.hytale.protocol.InteractionType.Secondary)),
            "held Glass Cable retains native block placement");
        for (int i=0;i<=6;i++) {
            String block=i%3==0 ? "Light_Tunnel" : i==1 ? "Creative_Energy_Cell" : "Glass_Cable";
            test.place(x+i,y,z,"Lattice_"+block,UP);
        }
        test.place(x,y+1,z,"Lattice_Radiant_Glass",UP);
        test.later(12,()->{
            node(0).configure(UP,null,FREQUENCY,0);
            node(3).configure(UP,null,FREQUENCY,1);
            node(6).configure(UP,null,FREQUENCY,1);
            test.when(this::linked,world.getTps()*2,()->{
                check(linked() && "Glow15".equals(Blocks.state(world,x+3,y,z))
                    && "Glow15".equals(Blocks.state(world,x+6,y,z)),"one source lights two remote housings");
                check(node(3).transferPeriod()==0 && node(6).transferPeriod()==0,
                    "receivers own no independent sampler");
                test.when(()->node(0).transferPeriod()==12,world.getTps()*6,()->change(done));
            });
        });
    }

    private void change(Runnable done) {
        check(node(0).transferPeriod()==12 && linked(),"steady light reaches twelve ticks");
        test.place(x,y+1,z,"Rock_Calcite_Brick",UP);
        check(LightReading.at(world,x,y+1,z).level()==0,
            "a solid cap blocks propagated light immediately, including the old lamp's light");
        test.when(()->node(0).transferPeriod()==3,world.getTps()/3,()->{
            check(node(0).transferPeriod()==3 && node(3).signal()==node(6).signal(),
                "changing the source wakes both receivers at three ticks");
            // Propagation can finish after the block update. Check the actual
            // ambient value again after the sender's next scheduled reading.
            test.when(()->settled(),world.getTps()/2,()->{
                check(settled(),"both housings follow the propagated field, current "
                    +LightReading.at(world,x,y+1,z).level()+" sent "+node(3).signal()+"/"+node(6).signal());
                test.place(x,y+1,z,"Lattice_Radiant_Glass",UP);
                test.when(this::linked,world.getTps(),()->conflict(done));
            });
        });
    }

    private boolean settled() {
        int level=LightReading.at(world,x,y+1,z).level();
        String state=level==0 ? "Receive_Light_Tunnel" : "Glow"+level;
        return level<15 && node(3).signal()==level && node(6).signal()==level
            && state.equals(Blocks.state(world,x+3,y,z)) && state.equals(Blocks.state(world,x+6,y,z));
    }

    private void conflict(Runnable done) {
        check(linked(),"both receivers regain full light");
        node(3).configure(UP,null,FREQUENCY,0);
        test.later(world.getTps(),()->{
            int measured=LightReading.at(world,x+3,y+1,z).level();
            check(node(0).transferPeriod()==0 && node(3).transferPeriod()>0 && node(6).signal()==measured
                && ("Received   /   "+measured+" light").equals(node(6).status()),
                "a second sender takes over light sampling, source "+measured+" destination "+node(6).status());
            node(3).configure(UP,null,FREQUENCY,1);
            test.when(this::linked,world.getTps(),()->{
                check(linked() && node(0).transferPeriod()>0,"pairing restored with a fresh sample");
                node(0).configure(UP,null,FREQUENCY+1,0);
                test.later(world.getTps(),()->{
                    check(node(0).transferPeriod()==0 && node(3).signal()==0 && node(6).signal()==0,
                        "retuning the source leaves no stale glow");
                    done.run();
                });
            });
        });
    }
}
