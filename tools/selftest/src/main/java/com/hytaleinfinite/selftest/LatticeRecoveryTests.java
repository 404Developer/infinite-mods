package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.IndexEntry;
import org.bson.BsonString;

import static com.hytaleinfinite.api.world.Direction.UP;

/** A cartridge from another installation still has one usable key.
 * Restart with the missing keys installed, then register the missing liquid. */
record LatticeRecoveryTests(SelfTest test,World world,int x,int y,int z) {
    private static final String LIQUID="RecoveryTest_VioletInk";
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack COPPER=new ItemStack("Ingredient_Bar_Copper").withMetadata("Lot",Codec.INTEGER,473);
    private static final ItemStack LOST=new ItemStack("RecoveryTest_Alloy").withMetadata("Lot",Codec.INTEGER,473);
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice recovery • "+msg); }
    private ItemStack bay(int i) { return at(0).bays().getItemStack((short)i); }
    private void mount(int i,ItemStack stack) {
        at(0).bays().setItemStackForSlot((short)i,stack,false);
        at(0).changed();
    }
    void run(boolean resume) {
        if (!resume) {
            String[] blocks={"Drive","Interface","Creative_Energy_Cell","IO_Port"};
            for (int i=0;i<blocks.length;i++) test.place(x+i,y,z,"Lattice_"+blocks[i],UP);
        }
        test.later(16,()->test.when(()->at(1)!=null && at(1).online() && at(3)!=null && at(3).online(),75,()->{
            if (!check(at(1)!=null && at(1).online() && at(3)!=null && at(3).online(),"energized drive and port")) return;
            if (resume) recover();
            else seed();
        }));
    }

    @SuppressWarnings("deprecation")
    private void rename(int i,boolean fluid,String id) {
        var stack=bay(i);
        var data=stack.getMetadata().clone();
        var contents=data.getDocument("LatticeCell");
        if (fluid) contents.getArray("Fluids").set(0,new BsonString(id));
        else contents.getArray("Items").get(0).asDocument().put("Id",new BsonString(id));
        mount(i,stack.withMetadata(data));
    }

    private void seed() {
        mount(0,new ItemStack("Lattice_Portable_Item_Cell_1K"));
        mount(1,new ItemStack("Lattice_Portable_Fluid_Cell_1K"));
        try (var tx=at(1).beginCellTransaction()) {
            if (!check(tx.insert(COPPER,37)==37 && tx.insert(IRON,9)==9 && tx.fill("Lava",2000)==2000
                && tx.fill("Water",5000)==5000 && tx.commit(),"start with two item types and two fluids")) return;
        }
        rename(0,false,LOST.getItemId());
        rename(1,true,LIQUID);
        if (!inspect()) return;
        var drive=at(0).bays();
        at(3).access(0,false); // Release known stock and return both unavailable entries.
        var io=at(3).bays();
        if (!check(Containers.move(drive,(short)0,io,(short)0,1)==1 && Containers.move(drive,(short)1,io,(short)1,1)==1,
            "send both cartridges to the I/O Port")) return;
        mount(2,new ItemStack("Lattice_Item_Cell_1K"));
        mount(3,new ItemStack("Lattice_Fluid_Cell_1K"));
        at(3).changed();
        test.when(()->Containers.stacks(at(3).result()).size()==2,90,()->{
            var out=at(3).result();
            if (!check(Containers.move(out,(short)0,drive,(short)0,1)==1 && Containers.move(out,(short)1,drive,(short)1,1)==1,
                "return cartridges after unloading the accessible contents")) return;
            at(3).changed();
            at(0).changed();
            retained();
        });
    }

    private boolean inspect() {
        var items=CellContents.read(bay(0));
        var liquids=CellContents.read(bay(1));
        if (!check(items!=null && liquids!=null && items.count(LOST)==37 && liquids.volume(LIQUID)==2000
            && !FluidContainers.supported(LIQUID),"retain the missing keys, amounts and item metadata")) return false;
        check(IndexEntry.item(LOST,37).icon().getItemId().equals("Lattice_Unavailable_Entry")
            && IndexEntry.fluid(LIQUID,2000).icon().getItemId().equals("Lattice_Unavailable_Entry"),
            "both missing keys have safe display entries");
        var itemsPort=at(1).port(UP);
        var tank=FluidLookup.find(world,x+1,y,z,UP);
        check(IRON.withQuantity(9).equals(itemsPort.extract(99,s->true,true)) && itemsPort.insert(LOST,true)==0
            && ItemStack.isEmpty(itemsPort.extract(37,LOST::isStackableWith,false)),
            "items behind the missing type are still visible to pipes");
        check(tank!=null && tank.fluid().equals("Water") && tank.amount()==5000 && tank.extract("Water",1000,true)==1000
            && tank.insert(LIQUID,1,true)==0 && tank.extract(LIQUID,1,true)==0 && tank.insert(LIQUID,1,false)==0
            && tank.extract(LIQUID,1,false)==0 && tank.insert("",1,false)==0 && tank.extract(null,1,true)==0,
            "unfiltered tank serves Water and refuses missing or empty ids");
        try (var tx=at(1).beginCellTransaction()) {
            var counts=tx.balances();
            check(counts.count(LOST)==37 && counts.volume(LIQUID)==2000 && tx.count(IRON)==9 && tx.volume("Water")==5000
                && tx.extract(LOST,1)==0 && tx.drain(LIQUID,1)==0 && tx.insert(LOST,1)==0 && tx.fill(LIQUID,1)==0,
                "read-only reporting includes missing types without permitting transfers");
        }
        return true;
    }

    private boolean retained() {
        if (!inspect()) return false;
        var items=CellContents.read(bay(2));
        var fluids=CellContents.read(bay(3));
        return check(CellContents.read(bay(0)).types()==1 && CellContents.read(bay(1)).types()==1
            && items!=null && items.types()==1 && items.count(IRON)==9
            && fluids!=null && fluids.types()==1 && fluids.volume("Water")==5000,
            "check saved stock and original location of every key");
    }

    private void recover() {
        if (!retained()) return;
        // Hytale item assets are fixed in this test. Rebind only the item's saved ID.
        // The liquid registration is real and uses the same ID without editing the cell.
        rename(0,false,COPPER.getItemId());
        FluidContainers.register(LIQUID,"Violet Ink");
        var items=at(1).port(UP);
        var tank=FluidLookup.find(world,x+1,y,z,UP);
        check(tank!=null && tank.fluid().equals(LIQUID) && tank.amount()==2000 && tank.extract(LIQUID,9999,false)==2000
            && tank.extract(LIQUID,1,false)==0 && tank.fluid().equals("Water") && tank.amount()==5000,
            "registered liquid recovered exactly once");
        check(COPPER.withQuantity(37).equals(items.extract(99,COPPER::isStackableWith,false))
            && ItemStack.isEmpty(items.extract(1,COPPER::isStackableWith,false))
            && IRON.withQuantity(9).equals(items.extract(99,s->true,true))
            && CellContents.read(bay(0)).types()==0 && CellContents.read(bay(1)).types()==0,
            "item lot recovered exactly once");
    }
}
