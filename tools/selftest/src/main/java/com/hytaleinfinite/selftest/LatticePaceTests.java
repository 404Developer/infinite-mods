package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

/** One independent network per tier and direction. Count both ends of
 * each transfer after the wiring callbacks and several normal grid steps. */
record LatticePaceTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack WATER=new ItemStack(LiquidMeasure.WATER).withMetadata("LatticeFluidKey",Codec.STRING,"Water");
    private static final ItemStack LAVA=new ItemStack(FluidContainers.LAVA).withMetadata("LatticeFluidKey",Codec.STRING,"Lava");
    private static final int[] EXPECTED={1,8,32,64,96};

    private boolean check(boolean pass,String message) { return test.expect(pass,"Lattice pace • "+message); }
    private void put(int i,int j,String id) { test.place(x+i,y+j,z,"Lattice_"+id,UP); }
    private Device at(int i,int j) { return Device.at(world,x+i,y+j,z); }
    private void fit(int i,int j,short slot,String item) {
        at(i,j).bays().setItemStackForSlot(slot,new ItemStack("Lattice_"+item),false);
        at(i,j).changed();
    }
    private void rack(int i,int j) {
        fit(i,j,(short)0,"Item_Cell_4K");
        fit(i,j,(short)1,"Fluid_Cell_4K");
    }
    private Device bus(int i,int j) {
        return at(i+3,j).kind().equals("Smart_Cable") ? at(i+3,j).part(EAST) : at(i+3,j);
    }
    private void pulse(int i,int j) {
        int a=x+i+3,b=y+j;
        var receiver=SignalInputs.receiver(Blocks.type(world,a,b,z));
        receiver.changed(world,a,b,z,0,15);
        receiver.changed(world,a,b,z,15,0);
    }
    private int drain(ItemPort port) {
        int total=0;
        while (total<=192) {
            var stack=port.extract(64,BAR::isStackableWith,false);
            if (ItemStack.isEmpty(stack)) break;
            total+=stack.getQuantity();
        }
        return total;
    }
    private void arm(Device d,int speed,ItemStack sample) {
        for (short i=0;i<speed;i++) d.card().setItemStackForSlot(i,new ItemStack("Lattice_Speed_Card"),false);
        d.card().setItemStackForSlot((short)4,new ItemStack("Lattice_Signal_Card"),false);
        d.configure(EAST,sample,0,3);
    }
    private void build(int i,int j,boolean mounted,String kind,String target) {
        put(i,j,"Creative_Energy_Cell");
        put(i+1,j,"Drive");
        put(i+2,j,"Interface");
        put(i+3,j,mounted ? "Smart_Cable" : kind);
        put(i+4,j,target);
    }
    void run(boolean resume) {
        if (resume) {
            test.later(19,()->check(!bus(0,0).adaptiveTransfers() && !bus(5,0).adaptiveTransfers()
                && bus(10,0).adaptiveTransfers() && bus(15,0).adaptiveTransfers(),
                "rapid and adaptive settings persist on blocks and fittings"));
            return;
        }
        for (int h=0;h<4;h++) for (int s=0;s<5;s++)
            build(5*s,2*h,(s&1)!=0,h%2==0 ? "Import_Bus" : "Export_Bus",h<2 ? "Sky_Stone_Chest" : "Sky_Stone_Tank");
        build(0,8,true,"Export_Bus","Interface");
        put(5,8,"Drive");
        put(6,8,"Creative_Energy_Cell");
        build(8,8,true,"Export_Bus","Interface");
        put(13,8,"Drive");
        put(14,8,"Creative_Energy_Cell");
        put(16,8,"Creative_Energy_Cell");
        put(17,8,"Drive");
        put(18,8,"IO_Port");
        for (int i:new int[]{0,5}) build(i,10,false,i==0 ? "Import_Bus" : "Export_Bus","Sky_Stone_Chest");
        test.later(10,()->{
            for (int h=0;h<4;h++) for (int s=0;s<5;s++) {
                int i=5*s,j=2*h;
                rack(i+1,j);
                if (s%2==1) fit(i+3,j,(short)EAST.ordinal(),h%2==0 ? "Import_Bus" : "Export_Bus");
                arm(bus(i,j),s,h>=2 ? WATER : BAR);
            }
            rack(1,8);
            rack(5,8);
            fit(3,8,(short)EAST.ordinal(),"Export_Bus");
            arm(bus(0,8),1,BAR);
            check(bus(0,8).addSample(WATER),"iron and water on one outlet");
            rack(9,8);
            rack(13,8);
            rack(17,8);
            fit(11,8,(short)EAST.ordinal(),"Export_Bus");
            arm(bus(8,8),1,WATER);
            check(bus(8,8).addSample(LAVA),"two liquids on one outlet");
            var io=at(18,8);
            io.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Signal_Card"),false);
            io.configure(UP,null,3,0);
            test.later(17,this::send);
        });
    }
    private void send() {
        for (int h=0;h<4;h++) for (int s=0;s<5;s++) {
            int i=5*s,j=2*h;
            boolean out=h%2==1;
            int a=x+i+(out ? 2 : 4);
            var device=bus(i,j);
            boolean ready=device.online() && device.adaptiveTransfers();
            if (h<2) {
                var port=ItemLookup.find(world,a,y+j,z,UP);
                ready &= port.insert(BAR.withQuantity(64),false)==64 && port.insert(BAR.withQuantity(32),false)==32;
            } else ready &= FluidLookup.find(world,a,y+j,z,UP).insert("Water",12000,false)==12000;
            check(ready,"loaded "+h+"/"+s);
            pulse(i,j);
        }
        var store=at(2,8);
        check(store.port(UP).insert(BAR.withQuantity(3),false)==3 && store.fluidPort(UP).insert("Water",1000,false)==1000,
            "one grid has three bars and a bucket");
        pulse(0,8);
        // A partial second unit must not leave a whole extra unit for the next key.
        for (int i:new int[]{9,17}) try (var tx=at(i,8).beginCellTransaction()) {
            int n=i==9 ? 1000 : 32000;
            check(tx.fill("Water",249)==249 && tx.fill("Lava",n)==n && tx.commit(),"load 249 mB then "+n+" mB");
        }
        check(Containers.move(at(17,8).bays(),(short)1,at(18,8).bays(),(short)0,1)==1,"stage mixed cell");
        fit(17,8,(short)1,"Fluid_Cell_4K");
        pulse(8,8);
        pulse(15,8);
        test.later(24,this::verify);
        for (int i:new int[]{0,5}) {
            rack(i+1,10);
            bus(i,10).configure(EAST,BAR,0,0);
            track(i);
        }
    }
    private void verify() {
        for (int h=0;h<4;h++) for (int s=0;s<5;s++) {
            int i=5*s,j=2*h;
            boolean out=h%2==1;
            int a=x+i+(out ? 2 : 4),b=x+i+(out ? 4 : 2);
            int expected=EXPECTED[s]*(h<2 ? 1 : 125);
            int start=h<2 ? 96 : 12000;
            int from=h<2 ? drain(ItemLookup.find(world,a,y+j,z,UP)) : FluidLookup.find(world,a,y+j,z,UP).amount();
            int to=h<2 ? drain(ItemLookup.find(world,b,y+j,z,UP)) : FluidLookup.find(world,b,y+j,z,UP).amount();
            check(to==expected && from==start-expected,
                (out ? "export " : "import ")+s+" cards moved "+to+(h<2 ? " items" : " mB")+" and left "+from);
        }
        check(drain(at(4,8).port(UP))==3 && at(4,8).fluidPort(UP).amount()==625
            && drain(at(2,8).port(UP))==0 && at(2,8).fluidPort(UP).amount()==375,
            "one mixed operation moves three items and 625 mB without a second allowance");
        split(13,249,751,"adaptive pulse");
        split(9,0,249,"adaptive remainder");
        split(17,249,31751,"I/O pulse");
        var left=CellContents.read(at(18,8).bays().getItemStack((short)0));
        check(left!=null && left.volume("Water")==0 && left.volume("Lava")==249,"I/O remainder");
        pulse(8,8);
        pulse(15,8);
        test.later(18,()->{
            split(13,249,1000,"second adaptive pulse");
            split(9,0,0,"source empty");
            split(17,249,32000,"second I/O pulse");
            var finished=CellContents.read(at(18,8).result().getItemStack((short)0));
            check(finished!=null && finished.types()==0,"I/O returns the empty cell");
        });
        bus(0,0).adaptiveTransfers(false);
        bus(5,0).adaptiveTransfers(false);
    }
    private void split(int i,int water,int lava,String label) {
        try (var tx=at(i,8).beginCellTransaction()) {
            check(tx.volume("Water")==water && tx.volume("Lava")==lava,
                label+" ("+tx.volume("Water")+" mB Water, "+tx.volume("Lava")+" mB Lava)");
        }
    }
    private void track(int i) {
        var bus=bus(i,10);
        int initial=i==0 ? 22 : 32;
        String label=i==0 ? "inlet" : "outlet";
        int a=x+i+(i==0 ? 4 : 2),b=x+i+(i==0 ? 2 : 4);
        test.when(()->bus.transferPeriod()>initial,world.getTps()*4,()->{
            check(bus.transferPeriod()==initial+1,label+" slows by one step when idle ("+bus.transferPeriod()+")");
            var dest=ItemLookup.find(world,b,y+10,z,UP);
            check(ItemLookup.find(world,a,y+10,z,UP).insert(BAR.withQuantity(64),false)==64,label+" continuous supply");
            test.when(()->bus.transferPeriod()==initial-1,world.getTps()*3,()->{
                check(drain(dest)==1 && bus.transferPeriod()==initial-1,label+" accelerates by two steps after success");
                test.when(()->bus.transferPeriod()==5,world.getTps()*20,()->{
                    drain(dest);
                    test.later(world.getTps()*2,()->{
                        int sent=drain(dest);
                        check(bus.transferPeriod()==5 && sent==8,label+" moved "+sent+" items in two seconds at full speed");
                    });
                });
            });
        });
    }
}
