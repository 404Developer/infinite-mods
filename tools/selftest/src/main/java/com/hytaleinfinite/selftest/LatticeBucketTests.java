package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.signals.ControlInteraction;
import com.hytaleinfinite.signals.Controls;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** One paid mixed order goes to an Interface on a separate network. A
 * formation plane owns the liquid side and a dispenser owns the real bucket. */
record LatticeBucketTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack EMPTY=new ItemStack(LiquidMeasure.BUCKET), WATER=new ItemStack(LiquidMeasure.WATER);
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice buckets • "+msg); }
    private Device at(int i,int j,int k) { return Device.at(world,x+i,y+j,z+k); }
    private Device cpu() { return at(-1,0,-3); }
    private Device provider() { return at(0,0,-3).part(SOUTH); }
    private ItemPort stock() { return at(-3,0,-3).port(UP); }
    private boolean wet() { return Fluids.isSource(Fluids.fluid(world,x+1,y,z)); }
    private boolean full() { return WATER.equals(stock().extract(8,WATER::isStackableWith,true)); }
    private void put(int i,int j,int k,String kind) { test.place(x+i,y+j,z+k,"Lattice_"+kind,UP); }

    void run(boolean resume) {
        if (!resume) {
            String[] line={"Smart_Cable","Crafting_Storage_1K","Pattern_Terminal","Interface","Drive","Creative_Energy_Cell"};
            for (int i=0;i<line.length;i++) put(-i,0,-3,line[i]);
            put(0,0,-2,"Smart_Cable");
            put(0,1,-2,"Creative_Energy_Cell");
            put(0,0,-1,"Storage_Bus");
            put(1,0,-1,"Formation_Plane");
            put(0,-1,-1,"Glass_Cable");
            put(0,-1,0,"Storage_Bus");
            // A comparator sees both supply and return slots. A repeater
            // raises the single bucket reading to carry it around the bend.
            for (int i=-3;i<=0;i++) for (int k=0;k<=2;k++) {
                if (i==0 && k==0 || k==1 && i!=-3 && i!=0) continue;
                test.place(x+i,y-1,z+k,"Rock_Stone",UP);
                if (k!=0 || i==-3) test.place(x+i,y,z+k,"Signals_Wire",UP);
            }
            check(Blocks.place(world,x-1,y,z,"Signals_Comparator",SignalPlacement.along(-1,0))
                && Blocks.place(world,x-2,y,z,"Signals_Repeater",SignalPlacement.along(-1,0))
                && Blocks.place(world,x,y,z,Controls.DISPENSER,SignalPlacement.along(1,0)),"wire the dispenser back to its own item comparator");
            for (var side:List.of(UP,DOWN,EAST,SOUTH)) test.place(x+1+side.dx,y+side.dy,z+side.dz,"Rock_Stone",UP);
            put(1,0,3,"Sky_Stone_Tank");
            test.later(7,this::assemble);
        }
        test.later(14,()->test.when(()->cpu()!=null && cpu().online() && provider()!=null && provider().online()
            && at(1,0,-1).online(),120,()->{
            if (!check(cpu()!=null && cpu().online() && cpu().channels()==5 && at(0,0,-2).channels()==4,
                "five CPU channels and four on the subnet ("+cpu().channels()+"/"+at(0,0,-2).channels()+")")) return;
            if (resume) restore();
            else order();
        }));
    }
    private void mount(int k,com.hytaleinfinite.api.world.Direction side,String name) {
        var hub=at(0,0,k);
        hub.bays().setItemStackForSlot((short)side.ordinal(),new ItemStack("Lattice_"+name),false);
        hub.changed();
    }

    private void assemble() {
        mount(-3,SOUTH,"Pattern_Provider");
        mount(-2,NORTH,"Interface");
        at(0,0,-2).part(NORTH).configure(NORTH,null,0,0);
        at(0,0,-1).configure(SOUTH,EMPTY,0,0);
        at(0,0,-1).access(1,false);
        at(0,-1,0).configure(UP,null,0,0);
        at(0,-1,0).access(2,false);
        at(1,0,-1).configure(SOUTH,new ItemStack(FluidContainers.WATER).withMetadata("LatticeFluidKey",Codec.STRING,"Water"),0,0);
        var drive=at(-4,0,-3);
        drive.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        drive.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
        drive.changed();
        String mode="";
        for (int i=0;i<6;i++) mode=ControlInteraction.adjust(world,BlockPos.pack(x,y,z),true);
        check(mode.equals("program6"),"select Use");
    }

    private void order() {
        var inlet=at(0,0,-2).part(NORTH);
        check(inlet.port(NORTH).insert(EMPTY,true)==1 && !wet(),"subnet previews the physical empty bucket");
        check(inlet.fluidPort(NORTH).insert("Water",1000,true)==1000 && !wet(),"subnet previews the separate fluid key without placing it");
        var encoder=at(-2,0,-3);
        encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"),false);
        encoder.changed();
        if (!check(Crafting.encodeProcess(encoder,List.of(EMPTY,Crafting.fluidSample("Water",1000)),List.of(WATER)),
            "encode bucket plus 1000 mB water as one processing job")) return;
        var id=encoder.result().getItemStack(ZERO).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        check(Containers.move(encoder.result(),ZERO,provider().bays(),ZERO,1)==1,"install on the mounted provider");
        provider().changed();
        encoder.changed();
        if (!check(stock().insert(EMPTY,false)==1 && at(-3,0,-3).fluidPort(UP).insert("Water",1000,false)==1000
            && Crafting.request(encoder,id,1).startsWith("Queued"),"reserve one real bucket and the water")) return;
        test.when(this::wet,100,()->{
            var held=ItemLookup.find(world,x,y,z,null).extract(1,s->true,true);
            if (!check(wet() && EMPTY.equals(held) && !full() && cpu().pending()==1,
                "both ingredients reach different outlets before the pulse ("+cpu().status()+", "+at(1,0,-1).status()+", "+held+")")) return;
            test.when(this::full,100,()->check(full() && !wet() && cpu().pending()==0 && ItemStack.isEmpty(ItemLookup.find(world,x,y,z,null).extract(1,s->true,true))
                && at(-3,0,-3).fluidPort(UP).extract("Water",2000,true)==0,
                "one automatic pulse returns one water bucket through the bottom bus ("+cpu().status()+", "+wet()+", "+SignalInputs.level(world,x,y,z)+")"));
        });
    }

    private void restore() {
        if (!check(full() && !wet() && cpu().pending()==0,"one filled bucket after restart with nothing paid twice")) return;
        check(SignalInputs.level(world,x,y,z)==0,"the empty dispenser resets the comparator");
        at(0,0,-1).configure(SOUTH,WATER,0,0);
        put(1,0,-1,"Annihilation_Plane");
        put(1,1,-1,"Drive");
        test.later(12,()->test.when(()->at(1,0,-1)!=null && at(1,0,-1).online() && cpu().online(),100,this::reverse));
    }

    private void reverse() {
        var plane=at(1,0,-1);
        plane.configure(SOUTH,null,0,0);
        plane.access(2,false);
        var encoder=at(-2,0,-3);
        encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"),false);
        encoder.changed();
        if (!check(Crafting.encodeProcess(encoder,List.of(WATER),List.of(EMPTY,Crafting.fluidSample("Water",1000))),
            "reverse the order with two separate products")) return;
        var id=encoder.result().getItemStack(ZERO).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        check(Containers.move(encoder.result(),ZERO,provider().bays(),(short)1,1)==1,"install the reverse pattern alongside the first");
        provider().changed();
        encoder.changed();
        check(Crafting.request(encoder,id,1).startsWith("Queued"),"request the original empty container");
        var dispenser=ItemLookup.find(world,x,y,z,null);
        test.when(()->WATER.equals(dispenser.extract(1,s->true,true)),80,()->{
            if (!check(!full() && WATER.equals(dispenser.extract(1,s->true,true)),
                "send the original water bucket for automatic draining ("+cpu().status()+")")) return;
            test.when(()->wet() && cpu().reserved(EMPTY)==1,100,()->{
                check(wet() && cpu().reserved(EMPTY)==1 && cpu().pending()==1 && !full(),
                    "storage shortage leaves one world source intact and the empty bucket in the CPU ("+cpu().status()+")");
                var drive=at(1,1,-1);
                drive.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Fluid_Cell_1K"),false);
                drive.changed();
                test.when(()->cpu().pending()==0,100,this::recover);
            });
        });
    }

    private void recover() {
        var fluid=at(-3,0,-3).fluidPort(UP);
        if (!check(!wet() && !full() && cpu().pending()==0 && fluid.extract("Water",2000,true)==1000
            && EMPTY.equals(stock().extract(10,EMPTY::isStackableWith,false)),
            "the new fluid cell lets the plane and CPU finish both returns ("+cpu().status()+", "+at(1,0,-1).status()+", wet="+wet()+")")) return;
        var slots=new SimpleItemContainer((short)9);
        slots.setItemStackForSlot(ZERO,EMPTY,false);
        BlockMotion.activeStorage(Controls.DISPENSER).pass(world,BlockPos.pack(x-4,y,z-3),EAST,6,slots);
        if (!check(WATER.equals(slots.getItemStack((short)6)) && fluid.extract("Water",1000,true)==0,
            "the travelling version draws exactly one measure from the main interface")) return;
        travel();
    }

    @SuppressWarnings("try")
    private void travel() {
        var program=BlockMotion.activeStorage(Controls.DISPENSER);
        var slots=new SimpleItemContainer((short)9);
        long start=BlockPos.pack(x,y,z);
        slots.setItemStackForSlot(ZERO,WATER,false);
        for (short i=6;i<9;i++) slots.setItemStackForSlot(i,new ItemStack("Ingredient_Bar_Iron",100),false);
        program.pass(world,start,EAST,6,slots);
        check(WATER.equals(slots.getItemStack(ZERO)) && !wet(),"a full return tray leaves the bucket and outlet alone");
        slots.clear();
        slots.setItemStackForSlot(ZERO,WATER,false);
        try (var deny=MachinePermissions.register(c->c.world()==world && c.x()==x+1 && c.y()==y && c.z()==z
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
            program.pass(world,start,EAST,6,slots);
            check(WATER.equals(slots.getItemStack(ZERO)) && !wet(),"a denied pour keeps the water in the bucket");
        }
        program.pass(world,start,EAST,6,slots);
        if (!check(EMPTY.equals(slots.getItemStack((short)6)) && wet() && ItemStack.isEmpty(slots.getItemStack(ZERO)),
            "pour exactly one source and return the bucket")) return;
        check(Fluids.level(world,x+1,y,z)==Fluids.fluid(world,x+1,y,z).getMaxFluidLevel(),"pour at the level of a natural source");
        slots.clear();
        slots.setItemStackForSlot(ZERO,new ItemStack(LiquidMeasure.TANKARD),false);
        program.pass(world,start,EAST,6,slots);
        check(wet() && !ItemStack.isEmpty(slots.getItemStack(ZERO)) && ItemStack.isEmpty(slots.getItemStack((short)6)),
            "a quarter-bucket vessel cannot consume a source");
        slots.setItemStackForSlot(ZERO,EMPTY,false);
        program.pass(world,start,EAST,6,slots);
        check(!wet() && WATER.equals(slots.getItemStack((short)6)) && ItemStack.isEmpty(slots.getItemStack(ZERO)),
            "recover the intact bucket at the outlet");
        // With nothing to collect below, one bucket pours and scoops in turn.
        at(0,-1,0).access(1,false);
        slots.clear();
        slots.setItemStackForSlot(ZERO,WATER,false);
        program.pass(world,start,EAST,6,slots);
        check(wet() && EMPTY.equals(slots.getItemStack(ZERO)) && ItemStack.isEmpty(slots.getItemStack((short)6)),
            "a bus that only stores leaves the empty bucket among the supplies");
        program.pass(world,start,EAST,6,slots);
        check(!wet() && WATER.equals(slots.getItemStack(ZERO)) && ItemStack.isEmpty(slots.getItemStack((short)6)),
            "the same bucket takes its water back");
        at(0,-1,0).access(2,false);
        slots.clear();
        slots.setItemStackForSlot(ZERO,WATER,false);
        long tap=BlockPos.pack(x,y,z+3);
        var tank=FluidLookup.find(world,x+1,y,z+3,WEST);
        program.pass(world,tap,EAST,6,slots);
        check(tank.amount()==1000 && EMPTY.equals(slots.getItemStack((short)6)),"empty a bucket into a Sky Stone Tank");
        slots.clear();
        slots.setItemStackForSlot(ZERO,new ItemStack(LiquidMeasure.TANKARD),false);
        program.pass(world,tap,EAST,6,slots);
        check(tank.amount()==750 && new ItemStack(LiquidMeasure.MUG).equals(slots.getItemStack((short)6)),
            "the same tankard takes exactly 250 mB from a metered tank");
        slots.clear();
        slots.setItemStackForSlot(ZERO,EMPTY,false);
        program.pass(world,tap,EAST,6,slots);
        check(tank.amount()==750 && EMPTY.equals(slots.getItemStack(ZERO)) && ItemStack.isEmpty(slots.getItemStack((short)6)),
            "a short tank cannot fill a whole bucket");
    }
}
