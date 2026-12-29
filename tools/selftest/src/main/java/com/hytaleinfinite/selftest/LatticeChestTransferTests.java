package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.MachineTransaction;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticeChestTransferTests(SelfTest test,World world,int x,int y,int z) {
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private void check(boolean ok,String msg) { test.expect(ok,"Lattice chest feed • "+msg); }
    private Direction front(int i) { return Direction.of(Blocks.rotate(Blocks.rotation(world,x+i,y,z),0,0,1)); }
    private void mount(int i,String cell) {
        var slot=ItemLookup.find(world,x+i,y,z,front(i));
        check(slot.insert(new ItemStack("Lattice_"+cell),false)==1 && at(i).networkEnergy().getAmount()==0,
            "physical "+cell+" fits without charge");
    }
    void run(boolean again) {
        if (!again) for (int i:new int[]{0,2}) test.place(x+i,y,z,"Lattice_Cell_Chest",UP);
        test.later(15,()->{
            if (!again) {
                mount(0,"Item_Cell_1K");
                mount(2,"Fluid_Cell_1K");
                for (int i:new int[]{0,2}) at(i).configure(DOWN,null,0,0);
            }
            for (int i:new int[]{0,2}) at(i).networkEnergy().insert(25,false);
            test.when(()->at(0).online() && at(2).online(),60,()->verify(again));
        });
    }
    private void verify(boolean again) {
        for (int i:new int[]{0,2}) at(i).networkEnergy().extract(Long.MAX_VALUE,false);
        var feed=ItemLookup.find(world,x,y,z,UP);
        var pipe=FluidLookup.find(world,x+2,y,z,DOWN);
        var copper=new ItemStack("Ingredient_Bar_Copper");
        var iron=new ItemStack("Ingredient_Bar_Iron");
        var bank=at(0).networkEnergy();
        var socket=EnergyLookup.find(world,x,y,z,UP);
        var tank=at(2).networkEnergy();
        if (again) {
            check(copper.withQuantity(8).equals(feed.extract(64,copper::isStackableWith,true))
                && iron.withQuantity(2).equals(feed.extract(64,iron::isStackableWith,true)),"only committed stock survived");
            check(pipe.amount()==251 && pipe.insert("Water",1000,true)==124 && pipe.insert("Water",1000,false)==124
                && pipe.amount()==375 && pipe.insert("Water",1,false)==0 && tank.getAmount()==0,"the remaining 124 mB of prepaid capacity survives a restart");
            check(tank.insert(1,false)==1 && pipe.insert("Water",200,false)==125 && pipe.amount()==500 && tank.getAmount()==0,
                "one new E takes 125 mB");
            var chest=at(0);
            chest.configure(DOWN,null,0,1);
            var six=copper.withQuantity(6);
            var four=copper.withQuantity(4);
            check(socket.insert(2,false)==2 && feed.insert(six,true)==6 && socket.getAmount()==2 && chest.result().isEmpty()
                && feed.insert(six,false)==6 && four.equals(chest.result().getItemStack((short)0))
                && socket.getAmount()==0 && copper.withQuantity(10).equals(feed.extract(64,copper::isStackableWith,true)),
                "two E store two of six and the chest holds four");
            try (var tx=new MachineTransaction()) {
                check(socket.insert(80,false)==80 && tx.open(chest,UP).insert(iron)==0,
                    "a transaction cannot jump the queue while the input slot is occupied");
            }
            test.later(16,()->check(chest.result().isEmpty() && copper.withQuantity(14).equals(feed.extract(64,copper::isStackableWith,true)),
                "socket power files the four waiting bars once"));
            return;
        }
        check(feed.insert(copper,true)==0 && feed.insert(copper,false)==0 && pipe.insert("Water",10,false)==0,
            "empty reserves reject deposits");
        var three=copper.withQuantity(3);
        var two=iron.withQuantity(2);
        check(socket.insert(3,false)==3 && bank.insert(2,false)==2 && feed.insert(copper.withQuantity(7),true)==5
            && feed.canInsertAll(List.of(three,two)) && !feed.canInsertAll(List.of(three,three)) && socket.getAmount()==3 && bank.getAmount()==2,
            "two stacks share a single five E allowance in simulation");
        check(feed.insert(two,false)==2 && socket.getAmount()==1 && bank.getAmount()==2 && feed.insert(copper.withQuantity(9),false)==3
            && bank.getAmount()==0 && socket.getAmount()==0,"take private charge before grid power and accept only what is paid for");
        bank.insert(5,false);
        try (var tx=new MachineTransaction()) {
            var port=tx.open(at(0),UP);
            check(port.insert(three)==3 && port.insert(three)==2 && port.insert(copper)==0 && bank.getAmount()==5,
                "speculation shares a budget without consuming it");
            bank.extract(1,false);
            check(!tx.commit() && bank.getAmount()==4 && three.equals(feed.extract(64,copper::isStackableWith,true)),
                "a short payment cancels all staged stock");
        }
        try (var tx=new MachineTransaction()) {
            var port=tx.open(at(0),UP);
            check(port.insert(three)==3 && feed.insert(copper,false)==1 && !tx.commit() && bank.getAmount()==3,
                "stale order refunds a full payment");
        }
        try (var tx=new MachineTransaction()) {
            check(tx.open(at(0),UP).insert(three)==3 && tx.commit() && bank.getAmount()==0,
                "exact payment on commit");
        }
        check(bank.insert(1,false)==1 && feed.insert(copper,false)==1 && bank.getAmount()==0,"last unit pays for one bar");
        check(tank.insert(3,false)==3 && pipe.insert("Water",1000,true)==375 && pipe.amount()==0 && tank.getAmount()==3
            && pipe.insert("Water",251,false)==251 && pipe.amount()==251 && tank.getAmount()==0,
            "251 mB prepays 3 E and saves the change");
    }
}
