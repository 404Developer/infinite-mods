package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Monitor;
import java.util.List;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticeChestFaceTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack COPPER=new ItemStack("Ingredient_Bar_Copper");
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private CellContents cell(int i) { return CellContents.read(at(i).bays().getItemStack((short)0)); }
    private void check(boolean ok,String msg) { test.expect(ok,"Lattice mounted terminal • "+msg); }
    private void fit(String kind) {
        for (int i:new int[]{0,2}) {
            at(i).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_"+kind+"_Cell_1K"),false);
            at(i).changed();
        }
    }
    void run(Runnable done) {
        var p=new PretendPlayer(57);
        p.join();
        test.when(p::hasJoined,60*world.getTps(),()->{
            if (!test.expect(p.hasJoined(),"Lattice mounted terminal • owner joined")) {done.run();return;}
            p.keepUp(true);
            test.later(2*world.getTps(),()->{
                visit(p,done);
            });
        });
    }
    private void visit(PretendPlayer p,Runnable done) {
        test.place(x,y,z,"Lattice_Cell_Chest",UP);
        test.place(x+1,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x+2,y,z,"Lattice_Drive",UP);
        var q=new PretendPlayer(56);
        q.join();
        test.when(()->q.hasJoined() && at(0)!=null && at(0).online() && at(2).online(),60*world.getTps(),()->{
            if (!test.expect(q.hasJoined() && at(0).online() && at(2).online(),"Lattice mounted terminal • second visitor joined")) {done.run();return;}
            q.keepUp(true);
            p.stand(x+.5,y+1,z+1.5);
            q.stand(x-.5,y+1,z+1.5);
            fit("Item");
            test.later(world.getTps(),()->items(p,q,done));
        });
    }
    private void items(PretendPlayer p,PretendPlayer q,Runnable done) {
        var pipe=at(0).port(UP);
        check(pipe.canInsert() && !pipe.canExtract() && pipe.insert(IRON.withQuantity(7),false)==7
            && ItemStack.isEmpty(pipe.extract(1,IRON::isStackableWith,false))
            && cell(0).count(IRON)==7 && cell(2).count(IRON)==0,"new chest accepts inbound stock without exposing the cell to a pipe");
        at(0).configure(UP,null,0,0);
        try (var tx=at(0).beginCellTransaction()) {
            check(tx.insert(at(2),0,IRON,13)==13
                && tx.insert(at(2),0,COPPER,3)==3 && tx.commit(),"seed 7 local and 13 remote bars");
        }
        var actor=p.ref().getReference();
        var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var storage=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.clear();
        var here=new Vector3i(x,y,z);
        check(Monitor.use(p.ref(),world,here,UP,false) && Monitor.use(q.ref(),world,here,NORTH,false),"open top and side together");
        test.later(9,()->{
            check("MOUNTED CELL".equals(p.text("BayTitle")) && p.slots("Index").contains("7 "+IRON.getItemId())
                && !p.slots("Index").contains("3 "+COPPER.getItemId()),"top sees just the mounted seven "+p.slots("Index"));
            check("CELL    WAITING".equals(q.text("BayTitle")) && q.slots("Index").contains("20 "+IRON.getItemId())
                && q.slots("Index").contains("3 "+COPPER.getItemId()),"side still sees both cartridges "+q.slots("Index"));
            p.click("Mode");
        });
        test.later(16,()->{
            check(pipe.canExtract() && IRON.withQuantity(20).equals(pipe.extract(32,IRON::isStackableWith,true)),"hidden mode cannot change pipe access");
            q.click("Mode");
        });
        test.later(23,()->{
            check(IRON.withQuantity(7).equals(pipe.extract(32,IRON::isStackableWith,true)),"side can select local access");
            q.click("Mode");
        });
        test.later(28,()->{
            check(q.text("ModeText").equals("Cell inlet only") && !pipe.canExtract() && ItemStack.isEmpty(pipe.extract(1,s->true,true)),
                "a pipe rechecks the current policy without reconnecting");
            q.click("Mode");
        });
        test.later(36,()->p.click("Index",0,false));
        test.later(42,()->{
            check(Containers.stacks(bag).equals(List.of(IRON.withQuantity(7))) && cell(0).count(IRON)==0
                && cell(2).count(IRON)==13,"take only local bars after a second visitor cycled all three policies");
            bag.clear();
            storage.setItemStackForSlot((short)1,COPPER.withQuantity(4),false);
        });
        test.later(54,()->{
            check(p.slots("Storage").get(1).equals("4 "+COPPER.getItemId()),"new slot reached the visitor before deposit");
            p.click("Storage",1,false);
        });
        test.later(66,()->{
            check(cell(0).count(COPPER)==4 && cell(2).count(COPPER)==3 && bag.isEmpty(),"return copper to the mounted cell only "+cell(0).count(COPPER)+"/"+cell(2).count(COPPER)+" held "+Containers.stacks(bag)+" reply "+p.text("Reply"));
            p.click("Options");
        });
        test.later(76,()->p.click("Scope"));
        test.later(82,()->p.click("Start"));
        test.later(88,()->p.click("Start"));
        test.later(95,()->{
            check(p.text("ViewText").equals("Mounted cell") && p.text("StartText").equals("Liquids"),
                "lid has independent stock settings "+p.text("ViewText")+" "+p.text("StartText"));
            p.click("Save");
        });
        test.later(108,()->{
            check(p.text("BayTitle").equals("MOUNTED CELL") && p.text("SourceText").contains("Liquids")
                && q.text("BayTitle").equals("CELL    WAITING"),"settings return to the right face "+p.text("SourceText"));
            p.dismiss();
            q.dismiss();
            test.later(5,()->fluids(p,done));
        });
    }
    private void fluids(PretendPlayer p,Runnable done) {
        var here=new Vector3i(x,y,z);
        var actor=p.ref().getReference();
        var storage=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
        fit("Fluid");
        at(2).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Item_Cell_1K"),false);
        at(2).changed();
        var empty=new ItemStack(FluidContainers.EMPTY);
        var water=FluidContainers.fill(new ItemStack(FluidContainers.EMPTY),"Water");
        storage.setItemStackForSlot((short)1,water,false);
        test.later(10,()->{
            try (var tx=at(0).beginCellTransaction()) {
                check(tx.fill(at(2),0,"Water",3000)==3000 && tx.insert(at(2),1,empty,1)==1 && tx.commit(),"seed remote water and a spare vessel");
            }
            var drain=at(0).fluidPort(UP);
            check(drain.canExtract() && drain.extract("Water",100,true)==100,"network outlet starts available");
            at(0).configure(UP,null,0,2);
            check(!drain.canExtract() && drain.extract("Water",100,false)==0 && drain.insert("Water",100,true)==100,
                "cached tank inlet stops exports");
            check(Monitor.use(p.ref(),world,here,UP,false),"open mounted tank");
        });
        test.later(18,()->check(p.text("SourceText").contains("Liquids"),"reopen directly on liquids"));
        test.later(26,()->p.click("Storage",1,false));
        test.later(36,()->{
            check(cell(0).volume("Water")==1000 && cell(2).volume("Water")==3000,"pour locally beside a stocked drive "+cell(0).volume("Water"));
            check(at(0).fluidPort(UP).extract("Water",100,false)==0,"filled inlet cannot be drained by pipe");
            at(0).configure(UP,null,0,0);
            p.click("Index",0,false);
        });
        test.later(45,()->{
            check(CellContents.read(at(2).bays().getItemStack((short)1)).count(empty)==1
                && cell(2).volume("Water")==3000 && cell(0).volume("Water")==1000,"selection cannot consume a vessel on the grid");
            p.click("Storage",1,false);
        });
        test.later(56,()->{
            check(water.equals(storage.getItemStack((short)1)) && cell(2).volume("Water")==3000
                && cell(0).volume("Water")==0,"draw water from the mounted cell alone");
            p.dismiss();
            check(Monitor.use(p.ref(),world,here,UP,true),"crouch at the lid");
        });
        test.later(65,()->{
            check("CELL    WAITING".equals(p.text("BayTitle")),"crouch opens management");
            p.dismiss();
            at(0).bays().setItemStackForSlot((short)0,ItemStack.EMPTY,false);
            at(0).changed();
            check(Monitor.use(p.ref(),world,here,UP,false),"open an empty chest");
        });
        test.later(73,()->{
            check("CELL    WAITING".equals(p.text("BayTitle")),"empty lid offers cartridge fitting");
            p.dismiss();
            done.run();
        });
    }
}
