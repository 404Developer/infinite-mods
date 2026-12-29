package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** A fitted bus pushes through a direct tunnel to two tanks, without an
 * inventory or another exporter on the carrier. */
record LatticePipeTests(SelfTest test,World world,int x,int y,int z) {
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private FluidPort tank(int i) { return FluidLookup.find(world,x+i,y,z-(i<0 ? 0 : 1),i<0 ? EAST : SOUTH); }
    private void put(int i,int j,int k,String name) { test.place(x+i,y+j,z+k,"Lattice_"+name,UP); }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice pipe • "+msg); }
    void run(boolean resume) {
        if (!resume) {
            put(-1,0,0,"Sky_Stone_Tank");
            put(0,0,0,"Smart_Cable");
            put(0,-1,0,"Creative_Energy_Cell");
            put(1,0,0,"Fluid_Tunnel");
            put(2,0,0,"Creative_Energy_Cell");
            for (int i=3;i<=4;i++) {
                put(i,0,0,"Fluid_Tunnel");
                put(i,0,-1,"Sky_Stone_Tank");
            }
            test.later(7,()->{
                node(0).bays().setItemStackForSlot((short)WEST.ordinal(),new ItemStack("Lattice_Storage_Bus"),false);
                node(0).bays().setItemStackForSlot((short)EAST.ordinal(),new ItemStack("Lattice_Fluid_Export_Bus"),false);
                node(0).changed();
                node(0).part(EAST).configure(EAST,new ItemStack(FluidContainers.WATER),0,0);
                for (int i:new int[]{1,3,4}) {
                    node(i).configure(i==1 ? WEST : NORTH,null,318,i==1 ? 0 : 1);
                    node(i).eject(true);
                }
            });
        }
        test.later(12,()->test.when(()->node(1)!=null && node(1).online() && node(0).part(EAST).online(),100,()->{
            if (!check(node(0).channels()==2 && node(1).channels()==3 && node(1).online(),"export and tunnel channels stay separate")) return;
            if (resume) verify();
            else {
                check(tank(-1).insert("Water",1753,false)==1753,"one source with a fractional last step");
                test.when(()->tank(-1).amount()<1753,80,()->{
                    check(tank(-1).amount()==1253 && tank(3).amount()==250 && tank(4).amount()==250,
                        "the first 500 mB export splits evenly between two receivers");
                    test.when(()->tank(-1).amount()==0,90,this::verify);
                });
            }
        }));
    }
    private void verify() {
        int a=tank(3).amount(), b=tank(4).amount();
        check(tank(-1).amount()==0 && a+b==1753 && Math.abs(a-b)==1
            && "Water".equals(tank(3).fluid()) && "Water".equals(tank(4).fluid()),"the last millibucket goes to one receiver ("+a+", "+b+")");
    }
}
