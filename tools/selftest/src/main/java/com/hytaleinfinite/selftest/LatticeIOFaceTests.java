package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import java.util.Collections;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticeIOFaceTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack CELL=new ItemStack("Lattice_Item_Cell_1K");
    private static final ItemStack FILLED=new ItemStack("Lattice_Fluid_Cell_1K");
    private LatticeCreativeIOTests creative() { return new LatticeCreativeIOTests(test,world,x,y,z+2); }
    private LatticeIOQueueTests queue() { return new LatticeIOQueueTests(test,world,x,y,z+5); }
    private LatticeFluidFilterTests filters() { return new LatticeFluidFilterTests(test,world,x,y+3,z+5); }
    private LatticeVesselFilterTests vessels() { return new LatticeVesselFilterTests(test,world,x,y+3,z+5); }
    private Device at(int dx,int dy) { return Device.at(world,x+dx,y+dy,z); }
    private void put(int dx,int dy,String type) { test.place(x+dx,y+dy,z,"Lattice_"+type,UP); }
    private void check(boolean ok,String name) { test.expect(ok,"Lattice sided cells • "+name); }
    void run(boolean restart,Runnable done) {
        var p=new PretendPlayer(55);
        p.join();
        test.when(p::hasJoined,60*world.getTps(),()->{
            if (!test.expect(p.hasJoined(),"Lattice sided cells • owner joined")) {done.run();return;}
            p.keepUp(true);
            test.later(2*world.getTps(),()->{
                if (restart) resume(p,done);
                else visit(p,done);
            });
        });
    }
    private void visit(PretendPlayer p,Runnable done) {
        put(-1,0,"Interface");
        put(0,0,"Creative_Energy_Cell");
        put(1,0,"Storage_Bus");
        put(2,0,"IO_Port");
        test.place(x+3,y,z,"Lattice_IO_Port",EAST);
        for (int dy:new int[]{1,-1}) {
            put(1,dy,"Glass_Cable");
            put(2,dy,"Storage_Bus");
        }
        test.later(8,()->{
            at(1,0).configure(EAST,null,0,0);
            at(2,1).configure(DOWN,null,0,0);
            at(2,-1).configure(UP,null,0,0);
            var port=at(2,0);
            port.card().setItemStackForSlot((short)0,new ItemStack("Lattice_Signal_Card"),false);
            port.configure(UP,null,1,0);
            test.when(()->at(-1,0).online() && at(2,1).online() && at(2,-1).online(),200,
                ()->test.later(8,()->checkFaces(p,done)));
        });
    }
    private void checkFaces(PretendPlayer p,Runnable done) {
        var upright=at(2,0);
        var other=at(3,0);
        var top=ItemLookup.find(world,x+2,y,z,UP);
        var bottom=ItemLookup.find(world,x+2,y,z,DOWN);
        var side=ItemLookup.find(world,x+2,y,z,NORTH);
        var net=at(-1,0).port(UP);
        check(top.canInsert() && bottom.canInsert() && !top.canExtract() && !bottom.canExtract(),"both end caps accept cells only");
        check(!side.canInsert() && !side.canInsertAll(java.util.List.of(CELL))
            && side.insert(CELL,true)==0 && side.canExtract(),"wall connection cannot feed the queue");
        check(other.port(EAST).canInsert() && other.port(WEST).canInsert() && !other.port(UP).canInsert()
            && other.port(UP).canExtract() && !other.port(EAST).canExtract(),"follow the rotated top axis");
        check(net.canInsertAll(Collections.nCopies(6,CELL)) && !net.canInsertAll(Collections.nCopies(7,CELL))
            && upright.bays().isEmpty(),"two storage buses still reserve one six-slot queue");
        check(top.insert(CELL,false)==1 && bottom.insert(CELL,false)==1 && net.insert(CELL,false)==1
            && Containers.stacks(upright.bays()).size()==3,"both ends and a network connection deliver once");
        upright.result().setItemStackForSlot((short)0,FILLED,false);
        upright.changed();
        check(ItemStack.isEmpty(top.extract(1,s->true,false)) && FILLED.equals(side.extract(1,s->true,true))
            && FILLED.equals(net.extract(1,s->true,true)),"sides expose finished stock only");
        p.stand(x+2.5,y+1,z+2.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+2,y,z)));
        test.later(8,()->{
            check(p.text("IOFacesText").equals("Sided"),"new port starts sided "+p.text("IOFacesText"));
            p.click("IOFaces");
        });
        test.later(16,()->{
            check(p.text("IOFacesText").equals("Any face") && side.canInsert() && top.canExtract()
                && side.insert(CELL,true)==1 && FILLED.equals(top.extract(1,s->true,true)),"cached pipe handles see the new policy");
            p.click("IOFaces");
        });
        test.later(24,()->{
            check(!side.canInsert() && !top.canExtract() && FILLED.equals(net.extract(1,s->true,false))
                && Containers.stacks(upright.bays()).size()==3 && upright.result().isEmpty(),"back to sided, no leakage or lost cells");
            p.click("IOFaces");
        });
        test.later(32,()->{
            p.dismiss();
            test.later(5,()->queue().visit(p,()->creative().visit(p,()->
                filters().visit(p,()->vessels().exercise(p,done)))));
        });
    }
    void resume(PretendPlayer p,Runnable done) {
        test.when(()->at(2,0)!=null && at(3,0)!=null,200,()->{
            var d=at(2,0);
            var rotated=at(3,0);
            check(d.port(NORTH).canInsert() && d.port(UP).canExtract() && Containers.stacks(d.bays()).size()==3,
                "restored all-side override and three cells");
            check(rotated.port(EAST).canInsert() && !rotated.port(UP).canInsert() && rotated.port(UP).canExtract(),
                "restored sided port and rotated axis");
            queue().resume(p,()->creative().resume(p,()->filters().resume(()->vessels().resume(done))));
        });
    }
}
