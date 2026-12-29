package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;

record LatticeChannelTests(SelfTest test,World world,int x,int y,int z) {
    private void put(int i,int j,int k,String id) { test.place(x+i,y+j,z+k,"Lattice_"+id,Direction.UP); }
    private Device at(int i,int j,int k) { return Device.at(world,x+i,y+j,z+k); }
    private void check(boolean ok,String message) { test.expect(ok,"Lattice routing • "+message); }

    void build() {
        for (int base:new int[]{0,13}) {
            String bypass=base==0 ? "Smart_Dense_Cable" : "Smart_Cable";
            put(base,0,0,"Controller");
            put(base,1,0,"Creative_Energy_Cell");
            put(base,0,1,bypass);
            put(base+10,0,1,bypass);
            for (int i=0;i<=10;i++) {
                put(base+i,0,2,bypass);
                if (i>0) put(base+i,0,0,"Smart_Cable");
                if (i>=2) put(base+i,1,0,"Interface");
            }
        }
        put(3,0,4,"Creative_Energy_Cell");
        put(4,0,4,"Smart_Cable");
        put(5,0,4,"Interface");
        put(6,0,4,"Drive");
        test.later(42,this::paths);
    }

    void paths() {
        int near=at(1,0,0).channels();
        int far=at(0,0,1).channels();
        check(near>0 && far>0 && near+far==9 && at(10,1,0).online(),
            "standard branches attach to the dense backbone before crossing a long loop ("+near+" plus "+far+")");
        check(at(14,0,0).channels()==8 && at(13,0,1).channels()==0 && !at(23,1,0).online(),
            "the same layout without a backbone saturates its shortest route");
        check(at(4,0,4).channels()==2 && at(6,0,4).channels()==2,"a controller-free grid reports network-wide usage");
    }

    boolean standard(int channels,int lights,boolean last) {
        var d=at(14,0,0);
        return d.channels()==channels && d.displayedChannels()==lights && at(23,1,0).online()==last;
    }

    void readouts(PretendPlayer player,Runnable done) {
        player.stand(x+10.5,y+2,z+1.5);
        test.later(14,()->{
            check(at(14,0,0).displayedChannels()==8 && at(13,0,1).displayedChannels()==0,
                "full and idle smart sockets have distinct live displays");
            check(at(0,0,1).displayedChannels()==at(0,0,1).channels() && at(4,0,4).displayedChannels()==2,
                "dense and controller-free displays match their actual loads");
            var fork=at(15,0,0);
            check(fork.displayedChannels()==8 && fork.displayedChannels(Direction.WEST)==8
                && fork.displayedChannels(Direction.UP)==1 && fork.displayedChannels(Direction.EAST)==7
                && fork.displayedChannels(Direction.DOWN)==-1,"independent west, up and east banks show 8, 1 and 7 with nothing below");
            var trunk=at(0,0,1);
            check(trunk.displayedChannels(Direction.NORTH)==trunk.channelsTo(at(0,0,0))
                && trunk.displayedChannels(Direction.SOUTH)==trunk.channelsTo(at(0,0,2))
                && trunk.displayedChannels(Direction.WEST)==-1,"dense arms report the controller and bypass links");
            check(at(13,0,1).displayedChannels(Direction.SOUTH)==0
                && at(4,0,4).displayedChannels(Direction.EAST)==2,"idle branch shows zero and controller-free arms show global usage");
            put(7,0,4,"Terminal");
        });
        test.later(28,()->{
            check(at(4,0,4).displayedChannels()==3 && at(4,0,4).displayedChannels(Direction.EAST)==3,"adding a device refreshes the readout");
            player.stand(x+.5,y+40,z+.5);
        });
        test.later(45,()->{
            check(at(0,0,1).displayedChannels()==-1 && at(4,0,4).displayedChannels()==-1,
                "readouts leave the entity store beyond viewing range");
            player.stand(x+10.5,y+2,z+1.5);
            new LatticeCommandTests(test).verify(this,done);
        });
    }
}
