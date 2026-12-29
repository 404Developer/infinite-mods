package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;

record LatticeEmitterTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack SAMPLE=new ItemStack("Lattice_Prism");
    private static final ItemStack WRONG=SAMPLE.withMetadata("Other",Codec.INTEGER,1);
    private static final short ZERO=0;
    private void check(boolean ok,String label) { test.expect(ok,"Lattice emitter • "+label); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private Device farm() { return at(3).part(Direction.UP); }
    private Device watcher() { return at(3).part(Direction.SOUTH); }
    private Device cpu() { return at(4); }
    private ItemPort port() { return at(2).port(Direction.UP); }

    private int count(ItemStack sample) {
        var s=port().extract(100,sample::isStackableWith,true);
        return ItemStack.isEmpty(s) ? 0 : s.getQuantity();
    }

    private int line(Direction face) {
        var source=SignalOutputs.source(Blocks.type(world,x+3,y,z));
        return source==null ? -1 : source.sample(world,x+3,y,z).toward(face);
    }

    void build() {
        String[] row={"Creative_Energy_Cell","Drive","Interface","Smart_Cable","Crafting_Storage_1K","Terminal",
            "Level_Emitter","Energy_Emitter","Interface","Interface","Interface","Interface"};
        for (int i=0;i<row.length;i++) test.place(x+i,y,z,"Lattice_"+row[i],Direction.UP);
        test.place(x+6,y+1,z,"Lattice_Storage_Monitor",Direction.UP);
        test.later(6,()->{
            for (var side:new Direction[]{Direction.UP,Direction.SOUTH})
                at(3).bays().setItemStackForSlot((short)side.ordinal(),new ItemStack("Lattice_Level_Emitter"),false);
            at(3).changed();
        });
    }

    void start() {
        check(at(11).online() && at(11).channels()==8 && farm()!=null && watcher()!=null && at(7).online(),
            "two standalone and two mounted emitters leave all eight channels free for storage and terminals");
        at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        at(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
        at(1).changed();
        for (var part:new Device[]{farm(),watcher()}) part.card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Crafting_Card"),false);
        farm().configure(Direction.UP,SAMPLE,0,1);
        watcher().configure(Direction.SOUTH,SAMPLE,0,0);
        at(6).configure(Direction.UP,SAMPLE,4,1);
        at(7).configure(Direction.UP,null,1,0);
        var monitor=Device.at(world,x+6,y+1,z);
        monitor.configure(Direction.UP,SAMPLE,0,0);
        var four=SAMPLE.withQuantity(4);
        check(at(6).signal()==15 && port().insert(four,true)==4 && at(6).signal()==15 && monitor.status().startsWith("0 items"),
            "a preview leaves the reading and threshold unchanged");
        check(port().insert(four,false)==4 && at(6).signal()==0 && monitor.status().startsWith("4 items"),
            "insert reaches the monitor and cuts the signal in the same call");
        var display=String.join(" ",com.hytaleinfinite.api.inspect.Inspector.inspect(world,x+6,y+1,z));
        check(display.contains("Watching   /   Prism") && display.contains("4 items"),"probe identifies the displayed sample and amount "+display);
        check(four.equals(port().extract(4,SAMPLE::isStackableWith,false)) && at(6).signal()==15 && monitor.status().startsWith("0 items"),
            "withdraw reopens the line before the next transfer in the same tick");
        var water=new ItemStack(FluidContainers.WATER);
        at(6).configure(Direction.UP,water,751,0);
        var tank=at(2).fluidPort(Direction.UP);
        check(tank.insert("Water",750,false)==750 && at(6).signal()==0 && tank.insert("Water",1,false)==1
            && at(6).signal()==15 && tank.extract("Water",751,false)==751 && at(6).signal()==0,
            "one mB crosses the threshold and withdrawal clears it immediately");
        at(6).configure(Direction.UP,SAMPLE,4,1);
        check(line(Direction.UP)==0 && line(Direction.SOUTH)==0,"switching from threshold to order mode clears old signals immediately");
        check(port().insert(SAMPLE.withQuantity(3),false)==3 && Crafting.request(at(5),Crafting.emitterOrder(farm()),6).startsWith("Queued"),
            "order six additional units with no assembler or provider");
        test.when(()->line(Direction.UP)==15 && line(Direction.SOUTH)==15,60,()->{
            check(line(Direction.UP)==15 && line(Direction.SOUTH)==15 && line(Direction.NORTH)==0
                && at(6).signal()==15 && at(7).signal()==15 && count(SAMPLE)==3,
                "signal only on the two fitted faces and keep existing stock out of the order");
            check(port().insert(SAMPLE.withQuantity(9),true)==9 && cpu().reserved(SAMPLE)==0
                && port().insert(WRONG,false)==1 && count(WRONG)==1 && cpu().reserved(SAMPLE)==0,
                "simulations and mismatched metadata do not satisfy the farm");
            int moved=port().insert(SAMPLE.withQuantity(2),false);
            int held=cpu().reserved(SAMPLE), stock=count(SAMPLE);
            check(moved==2 && held==2 && stock==3,
                "a real delivery leaves a partial farm receipt in the CPU (accepted "+moved+", held "+held+", stored "+stock+", "+cpu().status()+")");
        });
    }

    void restart() {
        check(cpu().reserved(SAMPLE)==2 && line(Direction.UP)==15 && line(Direction.SOUTH)==15,
            "mounted signals and partial deliveries resume without a pattern item");
        check(port().insert(SAMPLE.withQuantity(8),false)==8 && cpu().pending()==0 && cpu().reserved(SAMPLE)==6 && count(SAMPLE)==7 && line(Direction.UP)==0,
            "four finish the original order, four excess units go directly to storage");
        test.later(62,()->{
            check(count(SAMPLE)==13 && line(Direction.UP)==0 && line(Direction.SOUTH)==0 && at(6).signal()==0,
                "signals stop and all thirteen real items are available ("+count(SAMPLE)+")");
            var can=new ItemStack(FluidContainers.WATER);
            farm().configure(Direction.UP,can,0,1);
            check(Crafting.request(at(5),Crafting.emitterOrder(farm()),2).startsWith("Queued"),"signal for two buckets");
        });
        test.when(()->line(Direction.UP)==15 && line(Direction.SOUTH)==0 && cpu().pending()==2,160,()->{
            var liquids=at(2).fluidPort(Direction.UP);
            check(line(Direction.UP)==15 && line(Direction.SOUTH)==0 && liquids.insert("Water",1350,false)==1350
                && cpu().reserved(Crafting.fluidSample("Water",1))==1350 && liquids.amount()==0,
                "fluid supply counts mB while the item watcher stays low");
            check(Crafting.cancelJob(cpu()) && cpu().pending()==0 && line(Direction.UP)==0 && liquids.extract("Water",9999,true)==1350,
                "cancelling a farm immediately releases partial liquid");
            test.later(19,()->check(line(Direction.UP)==0 && liquids.extract("Water",9999,true)==1350,
                "cancellation shuts off the supply signal with no duplicate"));
        });
    }
}
