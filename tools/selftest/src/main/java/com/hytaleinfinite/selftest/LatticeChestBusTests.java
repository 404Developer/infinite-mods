package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

/** One item cartridge and one tank, reachable directly and through an Interface. */
record LatticeChestBusTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron"),COPPER=new ItemStack("Ingredient_Bar_Copper");
    private void check(boolean ok,String msg) { test.expect(ok,"Lattice chest bus • "+msg); }
    private Device at(int i,int j) { return Device.at(world,x+i,y,z+j); }
    private void place(int i,int j,String id) { test.place(x+i,y,z+j,"Lattice_"+id,UP); }
    private CellContents cell(int i) { return CellContents.read(at(i,1).bays().getItemStack((short)0)); }
    private void mount(int i,int j,String type) {
        var rack=at(i,j);
        rack.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_"+type+"_Cell_1K"),false);
        rack.changed();
    }

    void run(boolean again) {
        if (!again) {
            for (int i:new int[]{0,2,4}) place(i,0,"Storage_Bus");
            place(1,0,"Interface");
            place(3,0,"Creative_Energy_Cell");
            place(0,1,"Cell_Chest");
            place(2,1,"Interface");
            place(4,1,"Cell_Chest");
            for (int i:new int[]{0,3,4}) place(i,2,"Smart_Cable");
            place(1,2,"Drive");
            place(2,2,"Creative_Energy_Cell");
            test.later(8,()->{
                for (int i:new int[]{0,2,4}) at(i,0).configure(SOUTH,i==2 ? IRON : null,0,0);
                for (int i:new int[]{0,4}) {
                    at(i,0).priority(50);
                    at(i,1).configure(DOWN,null,0,0);
                }
                mount(0,1,"Item");
                mount(4,1,"Fluid");
                mount(1,2,"Item");
            });
        }
        test.later(23,()->test.when(()->at(1,0).online() && at(0,1).online() && at(4,1).online(),75,()->verify(again)));
    }

    private void verify(boolean again) {
        var source=at(1,0);
        var port=source.port(UP);
        var tank=source.fluidPort(UP);
        var link=at(2,0);
        check(source.online() && source.network()!=at(2,1).network(),"two independent networks");
        check(at(0,0).transferPeriod()>=5 && at(0,0).transferPeriod()<=60 && at(4,0).transferPeriod()>=5
            && at(4,0).transferPeriod()<=60,"both external media have live observation clocks");
        if (again) {
            check(cell(0).count(COPPER)==8128 && tank.amount()==1000 && tank.extract("Water",2000,true)==1000,
                "both restored paths expose the same water only once");
            check(port.insert(COPPER,false)==0 && tank.extract("Water",2000,false)==1000 && cell(4).volume("Water")==0,
                "full item chest refuses more and a single drain empties the liquid cell");
            return;
        }
        try (var tx=at(1,2).beginCellTransaction()) {
            check(tx.insert(at(1,2),0,IRON,8128)==8128 && tx.commit(),"separate Drive is full");
        }
        link.configure(SOUTH,COPPER,0,0);
        check(!ItemStack.isEmpty(at(0,1).port(UP).extract(1,IRON::isStackableWith,true))
            && ItemStack.isEmpty(port.extract(1,IRON::isStackableWith,true)),
            "a chest in Network mode cannot leak iron through a restricted Interface");
        link.configure(SOUTH,IRON,0,0);
        check(port.insert(COPPER.withQuantity(8064),false)==8064 && cell(0).count(COPPER)==8064,
            "item bus fills only the fitted cartridge");
        check(tank.insert("Water",1000,false)==1000 && cell(4).volume("Water")==1000,
            "liquid bus reaches the fitted fluid cartridge");
        var original=Blocks.rotation(world,x+4,y,z+1);
        var north=java.util.Arrays.stream(RotationTuple.VALUES).filter(r->
            Direction.of(Blocks.rotate(r,0,1,0))==UP && Direction.of(Blocks.rotate(r,0,0,1))==NORTH).findFirst().orElseThrow();
        check(Blocks.reorient(world,x+4,y,z+1,north) && tank.amount()==0 && tank.insert("Water",1,false)==0,
            "turning the physical front towards the bus hides its contents");
        check(Blocks.reorient(world,x+4,y,z+1,original) && tank.amount()==1000,"turning it back reconnects the cartridge");
        link.configure(SOUTH,null,0,0);
        check(tank.amount()==1000 && tank.extract("Water",2000,true)==1000,"parallel routes still see one bucket");
        var half=COPPER.withQuantity(32);
        check(port.canInsertAll(List.of(half,half)) && !port.canInsertAll(List.of(half,COPPER.withQuantity(33))),
            "only 64 spaces for a split shipment through two routes");
        check(port.insert(COPPER.withQuantity(128),true)==64 && cell(0).count(COPPER)==8064
            && port.insert(COPPER.withQuantity(128),false)==64 && cell(0).count(COPPER)==8128,
            "preview and commit agree on the final 64 spaces");
    }
}
