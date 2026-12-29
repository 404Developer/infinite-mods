package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.ChannelMode;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.NetworkView;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeChannelRuleTests(SelfTest test,World world,int x,int y,int z) {
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice routing rule • "+text); }
    private Device at(int i,int k) { return Device.at(world,x+i,y,z+k); }
    private NetworkView view(int k) { return at(0,k).network(); }
    private void power(int k) {
        test.place(x,y,z+k,"Lattice_Creative_Energy_Cell",UP);
        for (int i=1;i<=9;i++) test.place(x+i,y,z+k,"Lattice_Interface",UP);
    }

    void run(boolean resume,Runnable done) {
        if (!resume) { power(0); power(2); }
        test.later(28,()->{
            var a=view(0);
            var b=view(2);
            if (!check(a!=null && b!=null && a!=b,"inspect both grids even when overloaded")) {
                done.run();
                return;
            }
            if (!resume) {
                check(a.channels().overLimit() && !a.online() && a.channels().assigned()==0 && a.channels().energyPerTick()==0,
                    "default nine-device grid has no traffic");
                a.forceChannelMode(ChannelMode.X2);
                b.forceChannelMode(ChannelMode.DEFAULT);
                test.later(21,()->{
                    var left=a.channels();
                    check(left.mode()==ChannelMode.X2 && left.localOverride()==ChannelMode.X2
                        && left.assigned()==9 && left.mode().standardCapacity()==16 && left.mode().denseCapacity()==64
                        && left.energyPerTick()==90/128.0 && a.online() && at(9,0).online(),
                        "save a double limit "+left);
                    check(b.channels().overLimit() && b.channels().localOverride()==ChannelMode.DEFAULT
                        && !at(9,2).online(),"neighbor retains its explicit eight-channel cap");
                    done.run();
                });
                return;
            }
            check(a.online() && a.channels().localOverride()==ChannelMode.X2 && b.channels().overLimit()
                && b.channels().localOverride()==ChannelMode.DEFAULT,"both separate rules survive restart");
            a.forceChannelMode(ChannelMode.X3);
            test.later(16,()->{
                test.place(x,y,z+1,"Lattice_Smart_Cable",UP);
                test.later(18,()->merge(a,b,done));
            });
        });
    }

    private void merge(NetworkView a,NetworkView b,Runnable done) {
        var joined=view(0);
        var reading=joined.channels();
        check(joined==view(2) && joined.online() && reading.assigned()==18
            && reading.mode()==ChannelMode.X3 && reading.localOverride()==ChannelMode.X3
            && reading.energyPerTick()==378/128.0,"merge takes the wider rule "+reading);
        boolean refused=false;
        try { (a.removed()?a:b).forceChannelMode(ChannelMode.INFINITE); }
        catch (IllegalStateException expected) { refused=true; }
        check(refused,"retired handle cannot alter the merged rule");
        Blocks.place(world,x,y,z+1,"air",UP);
        test.later(22,()->{
            var left=view(0);
            var right=view(2);
            check(left!=right && left.channels().localOverride()==ChannelMode.X3
                && right.channels().localOverride()==ChannelMode.X3 && left.online() && right.online(),
                "both surviving branches retain the merged mode");
            left.forceChannelMode(null);
            right.forceChannelMode(ChannelMode.INFINITE);
            test.later(22,()->{
                check(left.channels().localOverride()==null && left.channels().mode()==ChannelMode.DEFAULT
                    && left.channels().overLimit() && !left.online() && right.online()
                    && right.channels().mode()==ChannelMode.INFINITE && right.channels().assigned()==9,
                    "restore the server limit next to a network with no cap");
                for (int k:new int[]{0,2}) for (int i=0;i<=9;i++) Blocks.place(world,x+i,y,z+k,"air",UP);
                done.run();
            });
        });
    }
}
