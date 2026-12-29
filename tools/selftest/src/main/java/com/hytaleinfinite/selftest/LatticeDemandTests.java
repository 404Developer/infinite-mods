package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;

/** A crafting emitter switches on an importer. The CPU and two chests are
 * the only places to hold the requested item. There is no storage cell. */
record LatticeDemandTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack SAMPLE=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack BLOCKER=new ItemStack("Ingredient_Bar_Copper",100);
    private boolean check(boolean ok,String name) { return test.expect(ok,"Lattice demand • "+name); }
    private Device at(int dx,int dy,int dz) { return Device.at(world,x+dx,y+dy,z+dz); }
    private Device emitter() { return at(0,1,-1).part(Direction.DOWN); }
    private Device export() { return at(0,0,0).part(Direction.SOUTH); }
    private Device source() { return at(0,0,-1).part(Direction.NORTH); }
    private Device cpu() { return at(1,0,0); }
    private ItemPort box(int dz) { return ItemLookup.find(world,x,y,z+dz,Direction.UP); }
    private int count(int dz) {
        var key=box(dz).extract(100,SAMPLE::isStackableWith,true);
        return ItemStack.isEmpty(key) ? 0 : key.getQuantity();
    }
    private void put(int dx,int dy,int dz,String kind) { test.place(x+dx,y+dy,z+dz,"Lattice_"+kind,Direction.UP); }
    private void mount(int dy,int dz,Direction face,String kind) {
        var host=at(0,dy,dz);
        host.bays().setItemStackForSlot((short)face.ordinal(),new ItemStack("Lattice_"+kind),false);
        host.changed();
    }
    private String state() {
        return " ("+cpu().pending()+" pending, "+cpu().status()+", "+emitter().signal()+" out, "
            +SignalInputs.level(world,x,y,z-1)+" in, "+count(-2)+" source, "+count(1)+" target, "+cpu().reserved(SAMPLE)+" held)";
    }
    void run(boolean resume,int trial) {
        if (resume) {
            test.when(()->cpu()!=null && cpu().online() && export()!=null && export().online(),120,()->restore(trial));
            return;
        }
        put(-1,0,0,"Creative_Energy_Cell");
        put(1,0,0,"Crafting_Storage_1K");
        for (int dy=0;dy<2;dy++) for (int dz=-1;dz<=0;dz++) put(0,dy,dz,"Smart_Cable");
        put(0,0,-2,"Sky_Stone_Chest");
        put(0,0,1,"Sky_Stone_Chest");
        test.later(8,()->{
            mount(0,0,Direction.SOUTH,"Export_Bus");
            mount(0,-1,Direction.NORTH,"Import_Bus");
            mount(1,-1,Direction.DOWN,"Level_Emitter");
            source().card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Signal_Card"),false);
            source().configure(Direction.NORTH,null,0,1);
            emitter().card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Crafting_Card"),false);
            emitter().configure(Direction.DOWN,SAMPLE,0,1);
            export().card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Crafting_Card"),false);
            export().eject(trial==1);
            export().configure(Direction.SOUTH,SAMPLE,0,0);
            test.when(()->emitter().signal()>0 && SignalInputs.level(world,x,y,z-1)>0,100,()->issue(trial));
        });
    }
    private void issue(int trial) {
        if (!check(emitter().signal()>0 && cpu().pending()==1 && SignalInputs.level(world,x,y,z-1)>0
            && count(-2)==0 && count(1)==0,"a mounted emitter requests one item on row "+trial+state())) return;
        if (trial==2) {
            export().card().clear();
            export().changed();
            box(-2).insert(SAMPLE,false);
            test.later(26,()->check(cpu().pending()==0 && emitter().signal()==0 && count(-2)==1 && count(1)==0,
                "card removal cancels a waiting import before taking stock"+state()));
            return;
        }
        if (trial==1) {
            for (int i=0;i<128 && box(1).insert(BLOCKER,false)>0;i++) { }
            check(box(1).insert(SAMPLE,true)==0,"fill the target after a craft-only request");
        }
        check(box(-2).insert(SAMPLE,false)==1,"add one item at source "+trial);
        test.when(()->count(-2)==0,80,()->{
            if (trial==0) {
                check(count(1)==1 && cpu().reserved(SAMPLE)==0,
                    "stock first transfers through the CPU to the output in the same step"+state());
                export().card().clear();
                export().changed();
            } else check(count(1)==0 && cpu().reserved(SAMPLE)==1 && cpu().pending()==0,
                "keep the paid result on its CPU when the chest fills"+state());
        });
    }
    private void restore(int trial) {
        if (trial!=1) {
            check(cpu().pending()==0 && cpu().reserved(SAMPLE)==0 && count(-2)==(trial==0 ? 0 : 1)
                && count(1)==(trial==0 ? 1 : 0),"the single transfer or cancellation survives restart "+trial+state());
            return;
        }
        if (!check(cpu().reserved(SAMPLE)==1 && count(-2)==0 && count(1)==0 && !export().card().isEmpty(),
            "a blocked direct shipment survives restart"+state())) return;
        box(1).extract(100,BLOCKER::isStackableWith,false);
        test.when(()->count(1)==1,65,()->{
            check(cpu().reserved(SAMPLE)==0 && count(-2)==0 && count(1)==1,"retry the original destination once"+state());
            export().card().clear();
            export().changed();
            test.later(24,()->check(cpu().pending()==0 && count(1)==1 && emitter().signal()==0,
                "no duplicate delivery or dangling order"+state()));
        });
    }
}
