package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.lattice.Device;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticeRegulatorTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack SAMPLE=new ItemStack("Rock_Stone_Cobble");
    private void check(boolean ok,String name) { test.expect(ok,"Lattice regulator • "+name); }
    private Device at(int i,int j,int k) { return Device.at(world,x+i,y+j,z+k); }
    private Device cutter() { return at(1,0,0); }
    private Device stock() { return at(1,0,2); }
    private Device emitter() { return at(0,1,0).part(DOWN); }
    private int count() {
        var stack=stock().port(UP).extract(99,SAMPLE::isStackableWith,true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }
    private String state(int i) {
        var f=Fluids.fluid(world,x+2,y,z+i);
        return f==null ? Blocks.type(world,x+2,y,z+i).getId() : f.getId();
    }
    private String diag() {
        return " "+count()+" cobble "+emitter().signal()+"/"+SignalInputs.level(world,x,y,z)
            +" cutter "+cutter().networkStatus()+" "+cutter().status()+" basin "
            +state(-2)+"/"+state(-1)+"/"+state(0)+"/"+state(1)+"/"+state(2);
    }
    private void put(int i,int j,int k,String kind) { test.place(x+i,y+j,z+k,"Lattice_"+kind,UP); }
    void run(boolean resume) {
        if (resume) {
            test.later(55,()->{
                check(settled(),"restored regulator"+diag());
                draw();
            });
            return;
        }
        put(-2,0,0,"Creative_Energy_Cell");
        put(-1,0,0,"Power_Fibre");
        put(0,0,0,"Toggle_Bus");
        put(1,0,0,"Annihilation_Plane");
        put(1,0,1,"Storage_Bus");
        put(1,0,2,"Interface");
        put(0,0,2,"Drive");
        put(-1,0,2,"Glass_Cable");
        put(-2,0,2,"Glass_Cable");
        put(-2,0,1,"Glass_Cable");
        for(int i=-2;i<=0;i++) put(i,1,0,"Smart_Cable");
        for(int i=-3;i<=3;i++) {
            test.place(x+2,y-1,z+i,"Rock_Stone",UP);
            test.place(x+3,y,z+i,"Rock_Stone",UP);
            if(i<0 || i>2)test.place(x+1,y,z+i,"Rock_Stone",UP);
            if(i==-3 || i==3)test.place(x+2,y,z+i,"Rock_Stone",UP);
        }
        for (int i:new int[]{-1,1}) {
            put(2,1,i,"Formation_Plane");
            put(3,1,i,"Interface");
            put(4,1,i,"Creative_Energy_Cell");
        }
        test.later(15,this::wire);
    }
    private void wire() {
        var drive=at(0,0,2);
        drive.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        drive.changed();
        for (int i:new int[]{-1,1}) at(2,1,i).configure(DOWN,null,0,0);
        cutter().configure(EAST,null,0,0);
        at(1,0,1).configure(SOUTH,null,0,0);
        var host=at(0,1,0);
        host.bays().setItemStackForSlot((short)DOWN.ordinal(),new ItemStack("Lattice_Level_Emitter"),false);
        host.changed();
        emitter().configure(DOWN,SAMPLE,3,1);
        test.when(()->cutter().online() && stock().online(),80,()->{
            check(cutter().online() && stock().online() && count()==0 && emitter().signal()>0,"empty drive starts the plane"+diag());
            var denied=new java.util.concurrent.atomic.AtomicBoolean();
            var guard=MachinePermissions.register(c->{
                if (c.world()==world && c.x()==x+2 && c.y()==y && c.z()==z
                    && c.action().equals("Lattice_Annihilation_Plane") && c.kind()==MachinePermissions.Kind.PLACE) {
                    denied.set(true);
                    return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            });
            check(at(3,1,1).fluidPort(UP).insert("Water",1000,false)==1000
                && at(3,1,-1).fluidPort(UP).insert("Lava",1000,false)==1000 && springs(),
                "form both springs automatically beside the working space");
            test.when(denied::get,100,()->{
                guard.close();
                check(denied.get() && count()==0 && state(0).equals("Lava") && springs(),
                    "claim blocks cooling and preserves both springs"+diag());
                test.when(this::settled,320,()->{
                    check(settled(),"three cobble stopped"+diag());
                    test.later(32,()->{
                        check(settled() && !state(0).equals(SAMPLE.getItemId()),"plane stays off while stocked"+diag());
                        draw();
                    });
                });
            });
        });
    }
    private boolean springs() {
        return state(-1).equals("Lava_Source") && state(1).equals("Water_Source");
    }
    private boolean settled() {
        return springs() && stock().online() && !cutter().online() && count()==3
            && emitter().signal()==0 && SignalInputs.level(world,x,y,z)==0;
    }
    private void draw() {
        var view=stock().network();
        var key=stock().port(UP).extract(99,SAMPLE::isStackableWith,false);
        check(SAMPLE.withQuantity(3).equals(key) && count()==0,"take exactly three from the main network");
        test.when(()->cutter().online(),100,()->check(cutter().online() && emitter().signal()>0
            && stock().network()==view && view.online(),"resume power on the subnet only"+diag()));
        test.when(this::settled,360,()->check(settled() && stock().network()==view
            && view.online(),"refilled and off"+diag()));
    }
}
