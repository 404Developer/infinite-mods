package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;

record LatticeRoutingTests(SelfTest test,World world,int x,int y,int z) {
    private static final String IRON="Ingredient_Bar_Iron", COPPER="Ingredient_Bar_Copper";
    private void check(boolean pass,String label) { test.expect(pass,"Lattice routing • "+label); }
    private Device node(int n) { return Device.at(world,x+n,y,z); }
    private ItemPort items(int n,int h) { return ItemLookup.find(world,x+n,y+h,z,null); }
    private FluidPort fluids(int n,int h) { return FluidLookup.find(world,x+n,y+h,z,null); }
    private int stock(int n,int h,String id) {
        var got=items(n,h).extract(100,s->s.getItemId().equals(id),true);
        return ItemStack.isEmpty(got) ? 0 : got.getQuantity();
    }
    private void put(int n,int h,String id) { test.place(x+n,y+h,z,"Lattice_"+id,Direction.UP); }
    private void fit(Device d,int i,String id) {
        d.bays().setItemStackForSlot((short)i,new ItemStack("Lattice_"+id),false);
        d.changed();
    }
    void build() {
        String[] top={"Creative_Energy_Cell","Drive","Interface","Storage_Bus","Storage_Bus","IO_Port","Storage_Bus"};
        for (int i=0;i<top.length;i++) put(i,0,top[i]);
        put(3,-1,"Sky_Stone_Chest");
        put(4,-1,"Sky_Stone_Tank");
        put(6,-1,"Interface");
        put(7,-1,"Drive");
        put(8,-1,"Creative_Energy_Cell");
        test.later(9,()->{
            fit(node(1),0,"Item_Cell_1K");
            fit(node(1),1,"Fluid_Cell_1K");
            var reserve=Device.at(world,x+7,y-1,z);
            fit(reserve,0,"Item_Cell_1K");
            fit(reserve,1,"Fluid_Cell_1K");
            node(3).configure(Direction.DOWN,new ItemStack(IRON),0,0);
            node(4).priority(60);
            node(6).configure(Direction.DOWN,new ItemStack(COPPER),0,0);
            node(6).priority(100);
        });
    }

    void exercise() {
        var main=items(2,0);
        var iron=new ItemStack(IRON,9);
        check(node(2).channels()==6 && Device.at(world,x+6,y-1,z).channels()==2,"the face of a storage bus isolates the subnet");
        check(main.insert(iron,true)==9 && stock(3,-1,IRON)==0 && main.insert(iron,false)==9 && stock(3,-1,IRON)==9,
            "a filtered chest wins a tie with an empty cell, including simulation");
        node(3).access(1,false);
        check(stock(2,0,IRON)==0 && main.insert(iron,false)==9 && stock(3,-1,IRON)==18,
            "insert-only store is hidden from extraction");
        node(3).access(2,false);
        check(main.insert(iron,false)==9 && stock(3,-1,IRON)==18,"extract-only sends deposits to another store");
        node(3).access(0,false);
        node(3).priority(-20);
        var taken=main.extract(4,iron::isStackableWith,false);
        check(!ItemStack.isEmpty(taken) && taken.getQuantity()==4 && stock(3,-1,IRON)==14,"withdrawal drains the lowest priority first");
        node(3).priority(30);
        check(main.insert(iron,false)==9 && stock(3,-1,IRON)==23 && main.extract(5,iron::isStackableWith,false).getQuantity()==5
            && stock(3,-1,IRON)==23,"highest priority wins insertion and retains stock when withdrawing");
        check(main.insert(new ItemStack(COPPER,13),false)==13 && stock(6,-1,COPPER)==13
            && stock(6,-1,IRON)==0 && stock(2,0,COPPER)==13,"the unconfigured Interface exposes only matching subnet stock");
        items(3,-1).insert(new ItemStack(COPPER,7),false);
        node(3).access(0,true);
        node(6).access(1,false);
        check(stock(2,0,COPPER)==7,"insertion filters can allow unfiltered withdrawal");
        node(3).access(0,false);
        node(6).access(0,false);
        var pipe=fluids(2,0);
        var tank=fluids(4,-1);
        check(pipe.insert("Water",16731,true)==16731 && tank.amount()==0 && pipe.insert("Water",16731,false)==16731
            && tank.amount()==16000 && pipe.amount()==16731,"high priority tank fills first and cells take the remainder");
        check(pipe.extract("Water",1750,true)==1750 && tank.amount()==16000 && pipe.extract("Water",1750,false)==1750
            && tank.amount()==14981 && pipe.amount()==14981,"withdrawal spans a fluid cell and the external tank");
        node(5).access(0,false); // Release the partial 14,981 mB fill when the tank runs dry.
        node(5).configure(Direction.UP,null,0,1);
        fit(node(5),0,"Fluid_Cell_1K");
    }

    void restart() {
        var full=node(5).result().getItemStack((short)0);
        check(!ItemStack.isEmpty(full) && fluids(4,-1).amount()==0 && fluids(2,0).amount()==0,
            "IO port filled the cartridge and removed water from the tank");
        if (!ItemStack.isEmpty(full)) {
            node(5).result().clear();
            node(5).changed();
            node(1).bays().setItemStackForSlot((short)2,full,false);
            node(1).changed();
            check(fluids(2,0).amount()==14981,"the reinserted cartridge contains exactly the withdrawn water");
        }
        check(items(2,0).insert(new ItemStack(IRON,1),false)==1 && stock(3,-1,IRON)==24
            && stock(2,0,COPPER)==13,"priority and filtered subnetwork access persist");
    }

    void visit(PretendPlayer player,Runnable done) {
        var actor=player.ref().getReference();
        var storage=actor.getStore().getComponent(actor,com.hypixel.hytale.server.core.inventory.InventoryComponent.Storage.getComponentType()).getInventory();
        var water=FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),"Water");
        storage.setItemStackForSlot((short)7,water,false);
        player.stand(x+4.5,y+1,z+.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+4,y,z)));
        test.later(4,()->{
            check(player.text("Value").endsWith("60"),"bus priority is visible");
            player.click("Storage",7,true);
        });
        test.later(8,()->{
            check(player.text("Detail").contains("Water") && water.equals(storage.getItemStack((short)7)),
                "right-click samples the liquid without consuming the container");
            var pipe=fluids(2,0);
            check(pipe.insert("Lava",275,false)==275 && fluids(4,-1).amount()==0
                && pipe.insert("Water",500,false)==500 && fluids(4,-1).amount()==500,
                "only matching fluids can fill the external tank");
            player.click("Traffic");
        });
        test.later(12,()->{
            check(player.text("TrafficText").contains("Insert only") && fluids(2,0).extract("Water",17000,true)==14981,
                "insert-only tank no longer supplies the network");
            player.dismiss();
            test.later(4,done);
        });
    }
}
