package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import java.util.ArrayList;
import java.util.List;

/** A nine-channel trunk feeding an eight-channel branch, two CPUs and
 * seven leaves. Check both endpoints of each connection, including idle ones. */
record LatticeBranchTests(SelfTest test,World world,int x,int y,int z) {
    private record At(int i,int j,int k,int used) {
        boolean neighbor(At b) { return Math.abs(i-b.i)+Math.abs(j-b.j)+Math.abs(k-b.k)==1; }
    }
    private Device at(int i,int j,int k) { return Device.at(world,x+i,y+j,z+k); }
    private Device node(At p) { return at(p.i,p.j,p.k); }
    private void put(int i,int j,int k,String name) { test.place(x+i,y+j,z+k,"Lattice_"+name,Direction.UP); }
    private boolean check(boolean ok,String reason) { return test.expect(ok,"Lattice branch • "+reason); }
    void build() {
        for (int i=-1;i<=1;i++) put(i,0,0,"Controller");
        put(0,-1,0,"Creative_Energy_Cell");
        put(0,1,0,"Cell_Chest");
        for (int k=1;k<=3;k++) put(0,0,k,"Smart_Dense_Cable");
        put(0,0,4,"Pattern_Provider");
        for (int i=1;i<=9;i++) if (i!=3) put(i,0,3,"Smart_Cable");
        for (int j=0;j<=1;j++) for (int k=3;k<=4;k++) put(3,j,k,"Crafting_Storage_4K");
        for (int i:new int[]{5,7}) {
            put(i,-1,3,"Interface");
            put(i,0,2,"Interface");
            put(i,0,4,"Interface");
        }
        put(5,1,3,"Interface");
        put(10,0,3,"Crafting_Storage_256K");
        test.when(()->at(0,0,0)!=null && at(0,0,0).online() && at(7,0,2).online(),100,()->{
            if (!check(at(0,0,0)!=null && at(0,0,0).online(),"formed controller")) return;
            verify(false);
            // Move the active storage to the far side of the cluster.
            put(3,0,3,"Crafting_Accelerator");
            test.when(()->at(3,0,3)!=null && at(3,0,3).online() && at(3,0,3).craftingThreads()==2,75,()->verify(true));
        });
    }
    private void verify(boolean accelerated) {
        var devices=new ArrayList<At>();
        for (int i=-1;i<=1;i++) devices.add(new At(i,0,0,0));
        devices.add(new At(0,-1,0,0));
        devices.add(new At(0,1,0,1));
        for (int k=1;k<=3;k++) devices.add(new At(0,0,k,9));
        devices.add(new At(0,0,4,1));
        int[] counts={8,8,8,7,7,3,3,0,0,0};
        for (int i=1;i<=10;i++) devices.add(new At(i,0,3,counts[i-1]));
        devices.addAll(List.of(new At(3,1,3,1),new At(3,0,4,1),new At(3,1,4,1)));
        for (int i:new int[]{5,7}) {
            devices.add(new At(i,-1,3,1));
            devices.add(new At(i,0,2,1));
            devices.add(new At(i,0,4,1));
        }
        devices.add(new At(5,1,3,1));
        String tag=accelerated ? "accelerator at entrance" : "storage at entrance";
        var bad=new ArrayList<String>();
        for (var p:devices) {
            var d=node(p);
            if (d==null) { bad.add(p+" absent"); continue; }
            if (d.channelLoad()!=p.used || d.online()!=(p.i!=10)) bad.add(p+" got "+d.channelLoad()+"/"+d.online());
        }
        check(bad.isEmpty(),devices.size()+" channel loads, only the far CPU offline, "+tag+" "+bad);
        check(at(3,0,3).craftingMemory()==(accelerated ? 12 : 16)*1024 && at(3,1,4).craftingThreads()==(accelerated ? 2 : 1),
            "one shared channel through the cuboid, "+tag);
        bad.clear();
        int total=0;
        for (int i=0;i<devices.size();i++) for (int j=i+1;j<devices.size();j++) {
            var a=devices.get(i);
            var b=devices.get(j);
            if (!a.neighbor(b)) continue;
            int want=a.i==3 && b.i==3 ? 0 : b.used;
            int forward=node(a).channelsTo(node(b)),back=node(b).channelsTo(node(a));
            if (forward!=want || back!=want) bad.add(a+" to "+b+" got "+forward+"/"+back+" expected "+want);
            total++;
        }
        check(bad.isEmpty(),total+" connections in both directions, "+tag+" "+bad);
    }
}
