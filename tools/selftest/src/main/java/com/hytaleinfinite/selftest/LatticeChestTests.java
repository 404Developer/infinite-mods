package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Device;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import static com.hytaleinfinite.api.world.Direction.*;

/** Physical chests, one cell apiece. Exercise both limits and real automated inlets. */
record LatticeChestTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final ItemStack PAY=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack KEEP=new ItemStack("Rock_Stone_Cobble");
    private static final ItemStack WATER=new ItemStack(FluidContainers.WATER);
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice chest • "+label); }
    private void put(int i,int j,int k,String block) { test.place(x+i,y+j,z+k,"Lattice_"+block,UP); }
    private Device at(int i,int k) { return Device.at(world,x+i,y,z+k); }
    private CellContents cell(int i) { return CellContents.read(at(i,0).bays().getItemStack(SLOT)); }
    private ItemStack item(String kind) { return new ItemStack("Lattice_"+kind); }
    private void mount(int i,String kind) {
        var chest=at(i,0);
        chest.bays().setItemStackForSlot(SLOT,item(kind),false);
        chest.changed();
    }

    void run(boolean resume) {
        if (!resume) {
            for (int i:new int[]{0,3,6,9}) {
                put(i,0,0,"Cell_Chest");
                put(i,-1,0,"Creative_Energy_Cell");
            }
            put(6,0,-2,"Cell_Workbench");
            test.place(x+6,y+1,z,"Signals_Hopper",UP);
            put(10,0,0,"Smart_Cable");
            put(10,0,-1,"Drive");
            put(10,-1,-1,"Creative_Energy_Cell");
        }
        test.when(()->at(0,0)!=null && at(0,0).online() && at(3,0).online() && at(6,0).online()
            && at(9,0).online() && at(10,0).online(),100,()->{
            if (!check(at(0,0)!=null && at(0,0).online() && at(9,0).online(),"four powered single-cell chests")) return;
            if (resume) { inspect(true); return; }
            samples();
            automate();
        });
    }

    private void samples() {
        mount(0,"Item_Cell_1K");
        mount(3,"Fluid_Cell_1K");
        var items=at(0,0).port(UP);
        var ids=new java.util.ArrayList<>(Item.getAssetMap().getAssetMap().entrySet().stream()
            .filter(e->!e.getKey().startsWith("*") && !e.getValue().isVariant() && e.getValue()!=Item.UNKNOWN
                && e.getValue().getMaxStack()>=64 && !e.getKey().contains("Cell_"))
            .map(java.util.Map.Entry::getKey).sorted().toList());
        Collections.shuffle(ids,new Random(782));
        int paid=0;
        for (var id:ids.stream().limit(100).toList()) {
            var key=new ItemStack(id,64);
            if (items.insert(key,true)!=64) continue;
            if (items.insert(key,false)!=64) break;
            paid++;
        }
        check(paid==63 && items.insert(new ItemStack(ids.get(101),64),false)==0,
            "sixty-three different stacks of 64 fill the type table and refuse the next key ("+paid+")");
        var fluids=at(3,0).fluidPort(UP);
        var samples=new java.util.ArrayList<>(List.of("CrudeOil","HeavyOil","Naphtha","Diesel","Biofuel","Steam",
            "Poison","Slime","Slime_Red","Tar","Tar_Void","Chocolate","BuildersTea","Milk","MosshornMilk",
            "Potion_Health","Potion_Stamina","Water","Lava","Honey"));
        Collections.shuffle(samples,new Random(414));
        int stored=0;
        for (String id:samples) {
            if (fluids.insert(id,64000,false)!=64000) break;
            stored++;
        }
        check(stored==18 && fluids.insert(samples.getLast(),64000,false)==0,
            "eighteen different liquids accept 64 buckets each and reject a new type ("+stored+")");
    }

    private void program(Device target,String kind,ItemStack filter) {
        var bench=at(6,-2);
        bench.bays().setItemStackForSlot(SLOT,item(kind),false);
        bench.configure(DOWN,filter,0,0);
        check(CellWorkbench.apply(bench).endsWith("filters saved")
            && Containers.move(bench.bays(),SLOT,target.bays(),SLOT,1)==1,"fit programmed "+kind);
        bench.changed();
        target.changed();
    }

    private void automate() {
        mount(9,"Fluid_Cell_4K");
        program(at(6,0),"Item_Cell_1K",PAY);
        var hopper=ItemLookup.find(world,x+6,y+1,z,null);
        check(hopper.insert(KEEP,false)==1 && hopper.insert(PAY,false)==1,"offer excluded cobble before accepted copper");
        program(at(10,-1),"Creative_Cell",WATER);
        var wire=at(10,0);
        wire.bays().setItemStackForSlot((short)WEST.ordinal(),item("Export_Bus"),false);
        wire.changed();
        wire.part(WEST).configure(WEST,WATER.withMetadata("LatticeFluidKey",Codec.STRING,"Water"),0,0);
        test.when(()->cell(6).count(PAY)==1 && cell(9).volume("Water")>0,160,()->{
            check(wire.part(WEST).online() && at(9,0).network()!=wire.network(),"export across independent powered networks");
            wire.part(WEST).configure(WEST,null,0,0);
            inspect(false);
        });
    }

    private void inspect(boolean resume) {
        String phase=resume ? " restored" : " live";
        var inventory=cell(0);
        check(inventory.types()==63 && inventory.usedBytes()==1008 && inventory.items().values().stream().allMatch(n->n==64),
            "1K item chest contains 4032 items in 1008 bytes"+phase);
        var liquid=cell(3);
        check(liquid.types()==18 && liquid.usedBytes()==288 && liquid.fluids().values().stream().allMatch(n->n==64000),
            "1K liquid chest contains 1152 buckets in 288 bytes"+phase);
        // A successful transfer closes the output during cooldown. Count physical contents.
        var remaining=com.hytaleinfinite.signals.Tube.at(world,x+6,y+1,z).contents();
        check(cell(6).count(PAY)==1 && cell(6).count(KEEP)==0 && remaining.equals(List.of(KEEP)),
            "hopper retains the cobble and only the copper enters"+phase+" "+remaining);
        check(cell(9).types()==1 && cell(9).volume("Water")>0,"4K chest stores exported water"+phase);
    }
}
