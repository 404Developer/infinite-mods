package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Identical active and control grids cancel the shared standby costs,
 * including rounding of channel hops and the mounted cells. */
record LatticeTransferCostTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Copper"), WATER=new ItemStack(FluidContainers.WATER);
    private static final String[] LINE={"Energy_Cell","Drive","Interface","Export_Bus","Fluid_Export_Bus","Sky_Stone_Tank"};
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private void check(boolean ok,String what) { test.expect(ok,"Lattice transfer • "+what); }
    private long difference() { return at(2).network().power().spent()-at(9).network().power().spent(); }
    private int bars() {
        var stack=ItemLookup.find(world,x+3,y,z-1,SOUTH).extract(99,BAR::isStackableWith,true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }
    private int water() { return FluidLookup.find(world,x+5,y,z,WEST).amount(); }

    void run(boolean resume) {
        if (!resume) for(int offset:new int[]{0,7}) {
            for(int i=0;i<LINE.length;i++) test.place(x+offset+i,y,z,"Lattice_"+LINE[i],UP);
            test.place(x+offset+3,y,z-1,"Lattice_Sky_Stone_Chest",UP);
        }
        test.later(25,()->{
            for(int i:new int[]{0,7}) EnergyLookup.find(world,x+i,y,z,UP).insert(100_000,false);
            test.when(()->at(3).online() && at(10).online(),50,()->{
                if (resume) {
                    check(bars()==30 && water()==1999,"both exported balances survive restart");
                    return;
                }
                stock();
            });
        });
    }

    private void stock() {
        for(int i:new int[]{1,8}) {
            at(i).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            at(i).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
            at(i).changed();
            try (var tx=at(i).beginCellTransaction()) {
                check(tx.insert(BAR,30)==30 && tx.fill("Water",1999)==1999 && tx.commit(),"fund grid "+i);
            }
        }
        var outlet=at(2);
        long base=difference();
        check(outlet.requestStock(0,BAR,false,18) && outlet.requestStock(1,WATER,true,750),"request both types");
        test.later(20,()->{
            check(difference()-base==24,"18 bars and 750 mB cost "+(difference()-base)+" E");
            outlet.requestStock(0,null,false,0);
            outlet.requestStock(1,null,false,0);
            test.later(20,()->{
                check(difference()-base==48,"return stock for another 24 E ("+(difference()-base)+")");
                at(3).adaptiveTransfers(false);
                at(3).configure(NORTH,BAR,0,0);
                at(4).configure(EAST,WATER,0,0);
                test.later(60,()->check(bars()==30 && water()==1999 && difference()-base==94,
                    "30 bars and 1999 mB cost 46 E including fractional carry, totals "+bars()+", "+water()+", "+(difference()-base)+" E"));
            });
        });
    }
}
