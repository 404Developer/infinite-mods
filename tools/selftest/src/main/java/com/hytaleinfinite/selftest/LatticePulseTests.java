package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.Arrays;

record LatticePulseTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron"),COPPER=new ItemStack("Ingredient_Bar_Copper");
    private static final String BOX="Sky_Stone_Chest";
    private void check(boolean ok,String what) { test.expect(ok,"Lattice transfers • "+what); }
    private Device node(int i,int row) { return Device.at(world,x+i,y,z+row); }
    private void put(int i,int h,int row,String id) { test.place(x+i,y+h,z+row,"Lattice_"+id,Direction.UP); }
    private void mount(int dx,int row,Direction face,String id) {
        var d=node(dx,row);
        d.bays().setItemStackForSlot((short)face.ordinal(),new ItemStack("Lattice_"+id),false);
        d.changed();
    }
    private int count(int i,int row,ItemStack key) {
        var port=ItemLookup.find(world,x+i,y,z+row,Direction.UP);
        if (port==null) return -1;
        var sample=port.extract(100,key::isStackableWith,true);
        return ItemStack.isEmpty(sample) ? 0 : sample.getQuantity();
    }

    void run(boolean resume) {
        if (resume) {
            test.when(()->node(5,5)!=null && node(5,5).online() && node(5,0).online(),80,()->{
                for (int row:new int[]{0,5}) restart(row);
                check(count(0,1,IRON)==64 && count(0,-1,IRON)==0,"the wide chest transfer stays paid after restart");
            });
            return;
        }
        test.place(x,y,z-1,"Furniture_Crude_Chest_Large",Direction.UP);
        long base=BlockPos.pack(x,y,z-1);
        long far=Arrays.stream(Blocks.spaces(world,x,y,z-1)).filter(p->p!=base && BlockPos.y(p)==y).findFirst().orElse(base);
        if (!test.expect(far!=base && BlockPos.z(far)==z-1,"Lattice transfers • two halves of the native chest")) return;
        int dx=BlockPos.x(far)-x;
        put(0,0,0,"Smart_Cable");
        put(dx,0,0,"Smart_Cable");
        put(0,-1,0,"Creative_Energy_Cell");
        put(0,1,0,"Level_Emitter");
        put(dx,1,0,"Interface");
        put(0,0,1,BOX);
        for (int row:new int[]{0,5}) {
            put(5,0,row,row==0 ? "Smart_Cable" : "Import_Bus");
            put(5,-1,row,"Creative_Energy_Cell");
            put(5,0,row-1,BOX);
            if (row!=0) put(5,0,row+1,"Storage_Bus");
            put(5,0,target(row),BOX);
            test.place(x+6,y-1,z+row,"Rock_Stone",Direction.UP);
            check(Blocks.place(world,x+6,y,z+row,"Signals_Lever",SignalPlacement.along(0,1)),"install lever at row "+row);
        }
        test.later(9,()->{
            mount(0,0,Direction.NORTH,"Storage_Bus");
            mount(0,0,Direction.SOUTH,"Export_Bus");
            mount(5,0,Direction.NORTH,"Import_Bus");
            mount(5,0,Direction.SOUTH,"Storage_Bus");
            node(5,6).configure(Direction.SOUTH,null,0,0);
            for (int row:new int[]{0,5}) {
                var bus=row==0 ? node(5,row).part(Direction.NORTH) : node(5,row);
                bus.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Signal_Card"),false);
                bus.card().setItemStackForSlot((short)1,new ItemStack("Lattice_Inverter_Card"),false);
                if (row==0) bus.adaptiveTransfers(false);
                else bus.card().setItemStackForSlot((short)2,new ItemStack("Lattice_Speed_Card"),false);
                bus.configure(Direction.NORTH,COPPER,0,3);
                var feed=ItemLookup.find(world,x+5,y,z+row-1,Direction.UP);
                check(feed.insert(COPPER.withQuantity(5),false)==5 && feed.insert(IRON.withQuantity(33),false)==33,
                    "two input types for row "+row);
            }
            var lamp=Device.at(world,x,y+1,z);
            lamp.configure(Direction.UP,IRON,65,0);
            var chest=BlockEntities.get(ItemContainerBlock.getComponentType(),world,x,y,z-1).getItemContainer();
            chest.setItemStackForSlot((short)0,IRON);
            chest.setItemStackForSlot((short)(chest.getCapacity()-1),IRON);
            test.later(23,()->{
                check(lamp.online() && lamp.status().startsWith("2 measured") && node(dx,0).part(Direction.NORTH)==null,
                    "one bus reads both ends of the wide chest as two bars ("+lamp.status()+")");
                chest.clear();
                mount(dx,0,Direction.NORTH,"Storage_Bus");
                check(ItemLookup.find(world,x+dx,y,z-1,Direction.UP).insert(IRON.withQuantity(64),false)==64,
                    "load 64 through the filler block");
                test.later(26,()->send(lamp,dx));
            });
        });
    }

    private void send(Device lamp,int dx) {
        check(lamp.online() && lamp.signal()==0 && lamp.status().contains("64 measured")
            && count(0,-1,IRON)==64 && count(dx,-1,IRON)==64,"two buses measure one physical lot ("+lamp.status()+")");
        var stock=Device.at(world,x+dx,y+1,z);
        check(stock.requestStock(0,IRON,false,64) && stock.requestStock(1,IRON,false,64),
            "request two stacks from the two sides of one chest");
        test.later(20,()->{
            int total=0;
            for (int i=0;i<9;i++) {
                var held=stock.stockSlot(i).extract(100,IRON::isStackableWith,true);
                if (!ItemStack.isEmpty(held)) total+=held.getQuantity();
            }
            check(count(0,-1,IRON)==0 && count(dx,-1,IRON)==0 && total==64,
                "both halves empty and exactly 64 bars across both requested slots ("+total+")");
            stock.requestStock(0,null,false,0);
            stock.requestStock(1,null,false,0);
            test.when(()->count(0,-1,IRON)==64,60,()->export(lamp,dx));
        });
    }

    private void export(Device lamp,int dx) {
        var bus=node(0,0).part(Direction.SOUTH);
        for (short i=0;i<4;i++) bus.card().setItemStackForSlot(i,new ItemStack("Lattice_Speed_Card"),false);
        bus.configure(Direction.SOUTH,IRON,0,0);
        test.when(()->count(0,1,IRON)==64 && lamp.status().contains("0 measured"),3*world.getTps(),()->check(count(0,-1,IRON)==0 && count(dx,-1,IRON)==0 && count(0,1,IRON)==64
            && lamp.status().contains("0 measured"),"four speed cards export the 64 bars exactly once"));
        for (int row:new int[]{0,5}) {
            int p=x+5,q=z+row;
            var receiver=SignalInputs.receiver(Blocks.type(world,p,y,q));
            receiver.changed(world,p,y,q,0,4);
            receiver.changed(world,p,y,q,4,9);
            receiver.changed(world,p,y,q,9,0);
            receiver.changed(world,p,y,q,0,15);
            receiver.changed(world,p,y,q,15,0);
            expect(row,0,"no transaction inside the wiring callback");
            test.later(30,()->{
                expect(row,16,"two short rising edges only");
                toggle(row);
                expect(row,16,"a real lever also defers its work");
            });
            test.later(55,()->expect(row,24,"steady high does not repeat"));
        }
    }

    private static int target(int row) { return row==0 ? 1 : row+2; }
    private void toggle(int row) { check(LeverInteraction.use(world,x+6,y,z+row),"toggle row "+row); }
    private void expect(int row,int sent,String what) {
        int in=count(5,row-1,IRON),out=count(5,target(row),IRON);
        check(in==33-sent && out==sent && count(5,row-1,COPPER)==5 && count(5,target(row),COPPER)==0,
            (row==0 ? "mounted " : "block ")+what+" ("+in+" in, "+out+" out)");
    }
    private void restart(int row) {
        test.later(25,()->{
            expect(row,24,"restored high remains spent");
            toggle(row);
        });
        test.later(46,()->{
            expect(row,24,"falling edge does not move anything");
            toggle(row);
        });
        test.later(69,()->expect(row,32,"one fresh edge moves eight bars and skips copper"));
    }
}
