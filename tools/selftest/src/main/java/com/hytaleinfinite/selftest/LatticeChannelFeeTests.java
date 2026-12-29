package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Two equal paths to a saturated cable. Each powered step sends eight
 * channels along six cables, then eight through one down the Interface row. */
record LatticeChannelFeeTests(SelfTest test,World world,int x,int y,int z) {
    private void check(boolean ok,String message) { test.expect(ok,"Lattice route cost • "+message); }
    private void put(int i,int k,String kind) { test.place(x+i,y,z+k,"Lattice_"+kind,UP); }
    private Device at(int i,int k) { return Device.at(world,x+i,y,z+k); }
    private long energy() { return at(0,1).networkEnergy().getAmount(); }
    private void power(long e) { at(0,1).networkEnergy().insert(e,false); }

    void visit(Runnable done) {
        for (int i=-1;i<=14;i++) for (int k=-1;k<=3;k++) for (int j=-1;j<=1;j++) {
            var neighbor=Device.at(world,x+i,y+j,z+k);
            if (neighbor!=null) {
                check(false,"another fixture at "+i+","+j+","+k+" "+neighbor.kind());
                done.run();
                return;
            }
        }
        put(0,1,"Controller");
        for (int k:new int[]{0,2}) for (int i=0;i<=4;i++) put(i,k,"Smart_Cable");
        put(4,1,"Smart_Cable");
        for (int i=5;i<=13;i++) put(i,1,"Interface");
        test.later(24,()->{
            check(energy()==0,"start empty");
            // Four steps cost 4*(12 + 9*4) standby and 4*(48+36)*2/32 traffic.
            power(212);
        });
        test.later(62,()->{
            check(energy()==53 && !at(0,1).online(),"one short of four steps leaves 53 E after three, got "+energy());
            power(1);
            test.when(()->at(0,1).online(),12,()->{
                int first=at(0,0).channelLoad()>0 ? 0 : 2;
                check(at(0,1).online() && energy()==0,"fractional routing charge settles on the fourth step, got "+energy());
                check(at(0,1).channelsTo(at(0,first))==8 && at(0,1).channelsTo(at(0,2-first))==0
                        && at(4,1).channelsTo(at(4,first))==8 && at(4,1).channelsTo(at(4,2-first))==0
                        && at(12,1).online() && !at(13,1).online(),"only the selected equal-length branch carries all eight channels");
                test.later(8,()->detour(first,done));
            });
        });
    }

    private void detour(int first,Runnable done) {
        Blocks.place(world,x+2,y,z+first,"air",UP);
        test.later(17,()->{
            power(213);
            test.when(()->at(0,1).online(),12,()->{
                check(energy()==160 && at(0,1).channelsTo(at(0,first))==0 && at(0,1).channelsTo(at(0,2-first))==8
                    && at(4,1).channelsTo(at(4,2-first))==8 && at(12,1).online() && !at(13,1).online(),
                    "the intact second branch takes over at the same price, got "+energy());
                test.later(34,()->{
                    check(!at(0,1).online() && energy()==0,"213 E exhausted on the rerouted grid, got "+energy());
                    for (int i=0;i<=13;i++) for (int k=0;k<=2;k++) {
                        if (k==1 ? i==0 || i>=4 : i<=4) Blocks.place(world,x+i,y,z+k,"air",UP);
                    }
                    done.run();
                });
            });
        });
    }
}
