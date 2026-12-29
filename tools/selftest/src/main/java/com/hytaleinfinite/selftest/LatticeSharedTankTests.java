package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** A pass-through tunnel and a direct bus offer the same free slots. */
record LatticeSharedTankTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Iron");
    private void check(boolean pass,String text) { test.expect(pass,"Lattice shared capacity • "+text); }
    private Device node(int i,int j) { return Device.at(world,x+i,y,z+j); }
    private void put(int i,int j,String id) { test.place(x+i,y,z+j,"Lattice_"+id,UP); }
    void visit(Runnable done) {
        for (int i=-2;i<=2;i++) put(i,-2,"Covered_Cable");
        put(-2,-1,"Covered_Cable");
        for (int j=-1;j<=1;j++) put(2,j,"Covered_Cable");
        put(-2,0,"Creative_Energy_Cell");
        put(-2,1,"Interface");
        test.place(x,y-1,z,"Lattice_Creative_Energy_Cell",UP);
        for (int j=0;j<6;j++) {
            put(0,j,j%2==0 ? "Item_Tunnel" : "Fluid_Tunnel");
            if (j<2) put(-1,j,"Storage_Bus");
            else {
                put(1,j,j%2==0?"Sky_Stone_Chest":"Sky_Stone_Tank");
                if (j<4) put(2,j,"Storage_Bus");
            }
        }
        test.later(8,()->{
            for (int j=0;j<6;j++) {
                var tunnel=node(0,j);
                tunnel.configure(j<2?WEST:EAST,null,71,j<2?0:1);
                tunnel.eject(true);
                if (j>=4) continue;
                var bus=node(j<2?-1:2,j);
                bus.configure(j<2?EAST:WEST,null,0,0);
                bus.access(1,false);
                if (j<2) bus.priority(5);
            }
            test.later(25,()->{ verify();done.run(); });
        });
    }
    private void verify() {
        var access=node(-2,1);
        var port=access.port(UP);
        var fill=access.fluidPort(UP);
        var chest=ItemLookup.find(world,x+1,y,z+2,null);
        var tank=FluidLookup.find(world,x+1,y,z+3,null);
        check(access.online() && node(0,0).online() && node(0,3).online(),"online "+access.status()+" "+node(0,0).status());
        int size=chest.insert(BAR.withQuantity(99999),true);
        check(size>10 && chest.insert(BAR.withQuantity(size-7),false)==size-7 && tank.insert("Water",15993,false)==15993,"leave seven units of each capacity "+size);
        var other=ItemLookup.find(world,x+1,y,z+4,null);
        var water=FluidLookup.find(world,x+1,y,z+5,null);
        check(other.insert(BAR.withQuantity(size-5),false)==size-5 && water.insert("Water",15995,false)==15995,
            "five units in the second destination");
        var extra=BAR.withQuantity(20);
        for (int priority:new int[]{5,-5}) {
            node(-1,0).priority(priority);
            node(-1,1).priority(priority);
            var items=port.insert(extra,true);
            int liquid=fill.insert("Water",20,true);
            check(items==12 && liquid==12,"count once from either bus "+items+" items, "+liquid+" mB");
            check(!port.canInsertAll(java.util.List.of(BAR.withQuantity(12),BAR)), "thirteen items cannot reserve room for twelve");
            check(port.canInsertAll(java.util.List.of(BAR.withQuantity(7),BAR.withQuantity(5))),"twelve items in two parts fit");
        }
        check(chest.insert(extra,true)==7 && tank.amount()==15993,"previews do not transfer stock");
        check(port.insert(extra,false)==12 && fill.insert("Water",20,false)==12,"aligned remaining capacity");
        check(chest.insert(extra,true)==0 && tank.amount()==16000 && other.insert(extra,true)==0 && water.amount()==16000,"both physical destinations are full");
    }
}
