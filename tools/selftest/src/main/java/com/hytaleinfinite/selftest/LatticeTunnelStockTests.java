package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Two readers of each store, then separate write-only destinations, all on
 * a carrier with no storage of its own. One receiver of each pair is mounted. */
record LatticeTunnelStockTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack SAMPLE=new ItemStack("Ingredient_Bar_Iron").withMetadata("Owner",Codec.INTEGER,991);
    private void check(boolean pass,String text) { test.expect(pass,"Lattice bus tunnels • "+text); }
    private Device node(int i,int j) { return Device.at(world,x+i,y,z+j); }
    private void put(int i,int j,String id) { test.place(x+i,y,z+j,"Lattice_"+id,UP); }
    private Device access() { return node(3,4); }
    private boolean amount(ItemStack stack,int count) {
        return !ItemStack.isEmpty(stack) && SAMPLE.isStackableWith(stack) && stack.getQuantity()==count;
    }
    private void end(int i,int j,Direction side,int frequency,boolean output) {
        var d=node(i,j);
        if (j==1 || j==3) {
            var medium=j==1 ? "Item" : "Fluid";
            d.bays().setItemStackForSlot((short)side.ordinal(),new ItemStack("Lattice_"+medium+"_Tunnel"),false);
            d.changed();
            d=d.part(side);
        }
        d.configure(side,null,frequency,output ? 1 : 0);
        d.eject(true);
    }
    void build() {
        put(-1,0,"Sky_Stone_Chest");
        put(-1,2,"Sky_Stone_Tank");
        put(0,0,"Item_Tunnel");
        put(0,2,"Fluid_Tunnel");
        put(0,5,"Sky_Stone_Chest");
        put(0,7,"Sky_Stone_Tank");
        test.place(x+1,y-1,z+1,"Lattice_Creative_Energy_Cell",UP);
        for (int j=2;j<=4;j++) test.place(x+1,y-1,z+j,"Lattice_Controller",UP);
        String[] line={"Item_Tunnel","Glass_Cable","Fluid_Tunnel","Smart_Cable","Item_Tunnel",
            "Item_Tunnel","Fluid_Tunnel","Fluid_Tunnel"};
        for (int j=0;j<line.length;j++) put(1,j,line[j]);
        for (int j=0;j<=6;j++) {
            if (j!=5) put(2,j,"Storage_Bus");
            put(3,j,j==6 ? "Creative_Energy_Cell" : j==4 ? "Interface" : "Covered_Cable");
        }
        put(4,0,"Level_Emitter");
        test.later(8,()->{
            end(0,0,WEST,60,false);
            end(0,2,WEST,60,false);
            for (int j=0;j<4;j++) end(1,j,EAST,60,true);
            for (int j=4;j<8;j++) end(1,j,j%2==0 ? EAST : WEST,61,j%2==1);
            for (int j=0;j<7;j++) if (j!=5) {
                node(2,j).configure(WEST,null,0,0);
                node(2,j).access(j<4 ? 2 : 1,false);
            }
            node(4,0).configure(EAST,SAMPLE,13,0);
            check(ItemLookup.find(world,x-1,y,z,null).insert(SAMPLE.withQuantity(12),false)==12
                && FluidLookup.find(world,x-1,y,z+2,null).insert("Water",4093,false)==4093,"stock the two backing stores");
        });
    }
    void verify() {
        var display=node(4,0);
        var carrier=java.util.stream.IntStream.range(0,8).mapToObj(j->j==1 || j==3 ? node(1,j).part(EAST) : node(1,j)).toList();
        check(node(0,0).online() && node(0,2).online() && access().online() && carrier.stream().allMatch(Device::online),
            "all ten tunnel endpoints and the separate storage network have channels ("+
            carrier.stream().map(Device::status).toList()+")");
        check(display.signal()==0 && display.status().startsWith("12 measured") && access().fluidPort(UP).amount()==4093,
            "two receivers each count the backing items and fluid once ("+display.status()+", "+access().fluidPort(UP).amount()+")");
        var take=access().port(UP).extract(5,SAMPLE::isStackableWith,false);
        check(amount(take,5) && access().fluidPort(UP).extract("Water",103,false)==103,"extract items and fluid through a storage bus");
        check(!ItemStack.isEmpty(take) && access().port(UP).insert(take,false)==5 && access().fluidPort(UP).insert("Water",103,false)==103,
            "an insert-only bus reaches the other stores through separate sending faces");
    }
    void restart() {
        check(node(4,0).status().startsWith("7 measured") && access().fluidPort(UP).amount()==3990
            && amount(ItemLookup.find(world,x,y,z+5,null).extract(99,s->true,true),5)
            && FluidLookup.find(world,x,y,z+7,null).amount()==103,"all four inventories and both filters survive a world reload");
    }
}
