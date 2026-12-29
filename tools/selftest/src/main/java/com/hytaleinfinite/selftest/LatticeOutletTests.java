package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** Two outlets share the same farm. A third CPU exposes duplicate requests. */
record LatticeOutletTests(SelfTest test,World world,int x,int y,int z,boolean water) {
    private static final ItemStack SAMPLE=new ItemStack("Lattice_Prism");
    private void put(int a,int b,String kind) { test.place(x+a,y,z+b,"Lattice_"+kind,UP); }
    private Device at(int a,int b) { return Device.at(world,x+a,y,z+b); }
    private Device farm() { return at(1,0); }
    private ItemPort stock() { return at(3,0).port(UP); }
    private ItemPort box(int outlet) { return ItemLookup.find(world,x+outlet,y,z+3,NORTH); }
    private int count(ItemPort port) {
        var item=port.extract(99,SAMPLE::isStackableWith,true);
        return ItemStack.isEmpty(item) ? 0 : item.getQuantity();
    }
    private FluidPort tank(int i) { return FluidLookup.find(world,x+i,y,z+3,NORTH); }
    private int supplied(int n) {
        return water ? at(3,0).fluidPort(UP).insert("Water",n,false) : stock().insert(SAMPLE.withQuantity(n),false);
    }
    private int stored() { return water ? at(3,0).fluidPort(UP).extract("Water",20000,true) : count(stock()); }
    private int delivered(int i) { return water ? tank(i).amount() : count(box(i)); }
    private int unit() { return water ? 125 : 1; }
    private int first() { return water ? 1 : 8; }
    private int initial() { return water ? 11000 : 11; }
    private int pending() { return at(0,1).pending()+at(4,1).pending()+at(2,3).pending(); }
    private int reserved() {
        var key=water ? Crafting.fluidSample("Water",1) : SAMPLE;
        return at(0,1).reserved(key)+at(4,1).reserved(key)+at(2,3).reserved(key);
    }
    private void pulse(int outlet) {
        var listener=SignalInputs.receiver(Blocks.type(world,x+outlet,y,z+2));
        listener.changed(world,x+outlet,y,z+2,0,15);
        listener.changed(world,x+outlet,y,z+2,15,0);
    }
    private void check(boolean ok,String name) {
        test.expect(ok,"Lattice outlets • "+(water ? "water " : "prism ")+name+" pending "+pending()+" held "+reserved()+" farm "+farm().signal()
            +" outlets "+at(1,2).status()+" / "+at(3,2).status());
    }
    void run(boolean resume) {
        if (resume) {
            test.later(45,this::restore);
            return;
        }
        put(1,0,"Level_Emitter");
        put(2,0,"Creative_Energy_Cell");
        put(3,0,"Interface");
        put(0,1,"Crafting_Storage_1K");
        for (int i=1;i<=3;i++) put(i,1,"Glass_Cable");
        put(4,1,"Crafting_Storage_1K");
        put(2,2,"Drive");
        put(2,3,"Crafting_Storage_1K");
        for (int i:new int[]{1,3}) {
            put(i,2,"Export_Bus");
            put(i,3,water ? "Sky_Stone_Tank" : "Sky_Stone_Chest");
        }
        test.later(20,this::start);
    }
    private void start() {
        at(2,2).bays().setItemStackForSlot((short)0,new ItemStack(water ? "Lattice_Fluid_Cell_4K" : "Lattice_Item_Cell_1K"),false);
        at(2,2).changed();
        farm().card().setItemStackForSlot((short)0,new ItemStack("Lattice_Crafting_Card"),false);
        var sample=water ? new ItemStack(FluidContainers.WATER) : SAMPLE;
        farm().configure(NORTH,sample,0,1);
        if (water) sample=sample.withMetadata("LatticeFluidKey",com.hypixel.hytale.codec.Codec.STRING,"Water");
        for (int i:new int[]{1,3}) {
            var bus=at(i,2);
            bus.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Signal_Card"),false);
            bus.card().setItemStackForSlot((short)1,new ItemStack("Lattice_Crafting_Card"),false);
            if (i==1) bus.card().setItemStackForSlot((short)2,new ItemStack("Lattice_Speed_Card"),false);
            bus.eject(true);
            bus.configure(SOUTH,sample,0,3);
        }
        check(at(2,3).online() && farm().online() && supplied(initial())==initial(),"keep existing stock");
        pulse(1);
        pulse(1);
        test.later(20,()->{
            check(pending()==first(),"repeat pulse does not order twice");
            pulse(3);
            test.later(28,()->check(pending()==first()+1 && farm().signal()>0 && stored()==initial(),"both outlets requested"));
        });
    }
    private void restore() {
        check(pending()==first()+1 && farm().signal()>0 && stored()==initial(),"resumed two outlets");
        pulse(1);
        pulse(3);
        test.later(20,this::fill);
    }
    private void fill() {
        check(pending()==first()+1,"third processor stays free");
        at(1,2).card().setItemStackForSlot((short)2,ItemStack.EMPTY,false);
        at(1,2).changed();
        boolean full;
        if (water) {
            var target=tank(1);
            full=target.insert("Water",target.capacity(),false)==target.capacity();
        } else {
            var filler=new ItemStack("Rock_Stone");
            filler=filler.withQuantity(filler.getItem().getMaxStack());
            for (int i=0;i<128 && box(1).insert(filler,false)>0;i++) { }
            full=box(1).insert(SAMPLE,true)==0;
        }
        int n=water ? 2000 : 9;
        check(full && supplied(n)==n,"farm supplies the pair with one outlet full");
        test.later(20,this::release);
    }
    private void release() {
        int left=initial()+(water ? 875 : 0);
        check(delivered(3)==unit() && stored()==left && reserved()==8*unit() && pending()==0 && farm().signal()==0,
            "one delivered and eight held");
        if (water) tank(1).extract("Water",tank(1).capacity(),false);
        else box(1).extract(999,s->s.getItemId().equals("Rock_Stone"),false);
        check(water ? tank(1).amount()==0 : box(1).insert(SAMPLE,true)==1,"make room");
        pulse(1);
        test.later(10,()->check(pending()==0 && reserved()>0 && delivered(1)>0,"undelivered shipment owns its slot"));
        test.later(75,()->check(delivered(1)==8*unit() && delivered(3)==unit() && stored()==left && reserved()==0
            && pending()==0 && farm().signal()==0,"deliveries "+delivered(1)+" and "+delivered(3)+" stored "+stored()));
    }
}
