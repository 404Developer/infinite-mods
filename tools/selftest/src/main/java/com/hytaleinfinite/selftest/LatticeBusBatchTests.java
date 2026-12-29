package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Each outlet receives exactly one pulse. Every pattern produces four Prisms. */
record LatticeBusBatchTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack CYAN=new ItemStack("Ingredient_Crystal_Cyan"),BLUE=new ItemStack("Ingredient_Crystal_Blue"),
        PRISM=new ItemStack("Lattice_Prism");
    private static final int[] STOCK={5,1,3,5};
    private static final String[] LINE={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Pattern_Provider",
        "Assembler","Crafting_Storage_1K","Export_Bus","Sky_Stone_Chest"};
    private int a(int n) { return x+9*(n%2); }
    private int b(int n) { return y+2*(n/2); }
    private Device at(int n,int slot) { return Device.at(world,a(n)+slot,b(n),z); }
    private ItemPort box(int n) { return ItemLookup.find(world,a(n)+8,b(n),z,WEST); }
    private ItemPort stock(int n) { return at(n,2).port(UP); }
    private void check(boolean ok,String label) { test.expect(ok,"Lattice batch bus • "+label); }
    private int count(ItemPort p,ItemStack key) {
        var stack=p.extract(99,key::isStackableWith,true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }

    void run(boolean resume) {
        if (resume) {
            test.later(30,()->{
                verify("reloaded");
                checkWater(0,"reloaded");
                checkWater(1,"reloaded");
            });
            return;
        }
        for (int n=0;n<4;n++) for (int slot=0;slot<LINE.length;slot++) test.place(a(n)+slot,b(n),z,"Lattice_"+LINE[slot],UP);
        test.later(18,()->{
            var pattern=MachineRecipes.automatic(BenchType.Crafting).stream()
                .filter(r->r.getPrimaryOutput()!=null && PRISM.getItemId().equals(r.getPrimaryOutput().getItemId())
                    && !r.getId().contains("Unpack_")).findFirst().orElseThrow().getId();
            for (int n=0;n<4;n++) start(n,pattern);
            test.later(4*world.getTps(),()->{
                verify("one pulse");
                for (int n=0;n<2;n++) {
                    test.place(a(n)+1,b(n),z+1,"Lattice_Level_Emitter",UP);
                    test.place(a(n)+7,b(n)-1,z,"Lattice_Sky_Stone_Tank",UP);
                }
                test.later(20,()->{ water(0); water(1); });
            });
        });
    }

    private void start(int n,String pattern) {
        var encoder=at(n,3);
        at(n,1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        at(n,1).changed();
        encoder.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Blank_Pattern"),false);
        check(Crafting.encode(encoder,pattern) && Containers.move(encoder.result(),(short)0,at(n,4).bays(),(short)0,1)==1,
            "encode four prisms for outlet "+n);
        at(n,4).changed();
        var bus=at(n,7);
        String[] cards={"Signal","Crafting","Speed","Speed"};
        for (short i=0;i<(n==3 ? 4 : 3);i++) bus.card().setItemStackForSlot(i,new ItemStack("Lattice_"+cards[i]+"_Card"),false);
        bus.eject(n==3);
        bus.configure(EAST,PRISM,0,3);
        check(bus.online() && bus.adaptiveTransfers() && stock(n).insert(CYAN.withQuantity(STOCK[n]),false)==STOCK[n]
            && stock(n).insert(BLUE.withQuantity(STOCK[n]),false)==STOCK[n],"supply outlet "+n);
        if (n==2) {
            var stack=PRISM.withQuantity(PRISM.getItem().getMaxStack());
            for (int i=0;i<128 && box(n).insert(stack,false)>0;i++) { }
            check(box(n).insert(PRISM,true)==0 && box(n).extract(3,PRISM::isStackableWith,false).getQuantity()==3,
                "room for three prisms only");
        }
        if (n==3) check(stock(n).insert(PRISM.withQuantity(11),false)==11,"reserve eleven old prisms for craft only");
        pulse(n);
    }

    private void pulse(int n) {
        var receiver=SignalInputs.receiver(Blocks.type(world,a(n)+7,b(n),z));
        receiver.changed(world,a(n)+7,b(n),z,0,15);
        receiver.changed(world,a(n)+7,b(n),z,15,0);
    }

    private void water(int n) {
        var emitter=Device.at(world,a(n)+1,b(n),z+1);
        emitter.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Crafting_Card"),false);
        emitter.configure(UP,new ItemStack(FluidContainers.WATER),0,1);
        at(n,1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_4K"),false);
        at(n,1).changed();
        var bus=at(n,7);
        if (n==0) bus.card().setItemStackForSlot((short)3,new ItemStack("Lattice_Speed_Card"),false);
        else bus.card().setItemStackForSlot((short)2,ItemStack.EMPTY,false);
        bus.configure(DOWN,new ItemStack(FluidContainers.WATER).withMetadata("LatticeFluidKey",
            com.hypixel.hytale.codec.Codec.STRING,"Water"),0,3);
        pulse(n);
        test.when(()->emitter.signal()>0,3*world.getTps(),()->{
            var cpu=at(n,6);
            int lots=n==0 ? 4 : 1;
            check(emitter.signal()>0 && cpu.pending()==lots && cpu.status().contains("Awaiting farm"),
                "one pulse requests "+lots+(lots==1 ? " bucket (" : " buckets (")+cpu.pending()+", "+cpu.status()+")");
            check(at(n,2).fluidPort(UP).insert("Water",lots*1000,false)==lots*1000,"pay water for "+n);
            test.later(18,()->checkWater(n,"one pulse"));
        });
    }

    private void checkWater(int n,String phase) {
        var tank=FluidLookup.find(world,a(n)+7,b(n)-1,z,UP);
        var stored=at(n,2).fluidPort(UP);
        var cpu=at(n,6);
        check(tank!=null && tank.fluid().equals("Water") && tank.amount()==(n==0 ? 4000 : 125)
            && stored.extract("Water",5000,true)==(n==0 ? 0 : 875)
            && cpu.pending()==0 && cpu.reserved(Crafting.fluidSample("Water",1))==0,
            phase+" water outlet "+n+" sent "+(tank==null ? -1 : tank.amount())+" mB leaving "+stored.amount()+" mB");
    }

    private void verify(String phase) {
        int[] left={3,0,2,0},stored={0,0,1,11},sent={8,4,3,20};
        for (int n=0;n<4;n++) {
            var cpu=at(n,6);
            int c=count(stock(n),CYAN),d=count(stock(n),BLUE),p=count(stock(n),PRISM);
            int delivered=n==2 ? 3-box(n).insert(PRISM.withQuantity(3),true) : count(box(n),PRISM);
            check(cpu.pending()==0 && cpu.reserved(PRISM)==0 && delivered==sent[n] && c==left[n] && d==left[n] && p==stored[n],
                phase+" outlet "+n+" sent "+delivered+" with "+p+" stored and "+c+"/"+d+" inputs left ("+cpu.status()+")");
        }
    }
}
