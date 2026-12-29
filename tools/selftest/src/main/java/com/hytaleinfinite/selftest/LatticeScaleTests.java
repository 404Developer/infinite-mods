package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.LatticeProgress;
import com.hytaleinfinite.lattice.Milestone;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.UP;

/** 16 by 8 terminals on each of 16 floors. Use a dedicated disposable world
 * so channel settings, character progress and mass placement stay isolated. */
record LatticeScaleTests(SelfTest test,World world,int x,int y,int z) {
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice scale • "+label); }
    private Device at(int i) { return Device.at(world,x+i%16,y+i/128,z+i/16%8); }

    void run(Runnable done) {
        new LatticePlaneTests(test,world,x+2,y+16,z+21,3,13,false).build();
        new LatticePaidHeadTests(test,world,x+20,y+16,z+8).split(()->
            new LatticePollingTests(test,world,x+2,y+16,z+12).run(()->
                new LatticeMachineClockTests(test,world,x+2,y+16,z+15).run(true,()->
                    new LatticeInterfaceClockTests(test,world,x+2,y+16,z+18).run(()->
                        new LatticeBurnClockTests(test,world,x+18,y+16,z+18).run(()->
                            new LatticeLightClockTests(test,world,x+2,y+16,z+24).run(()->join(done)))))));
    }

    private void join(Runnable done) {
        var owner=new PretendPlayer();
        var visitor=new PretendPlayer(82);
        owner.join();
        visitor.join();
        test.when(()->owner.hasJoined() & visitor.hasJoined(),60*world.getTps(),()->{
            if (!check(owner.hasJoined() && visitor.hasJoined(),"both players joined")) { done.run(); return; }
            owner.keepUp(true);
            visitor.keepUp(true);
            owner.stand(x+.5,y+1,z-2.5);
            visitor.stand(x+2.5,y+1,z-2.5);
            test.later(12,()->new LatticeAnchorTickTests(test,world,x+1024,y,z).run(visitor,()->
                new LatticePowerPanelTests(test,world,x+10,y+24,z+8).run(visitor,true,()->
                    new LatticePreviewTests(test,world,x+2,y+27,z+2).run(owner,visitor,()->
                        new LatticeCatalogTests(test).run(owner,true,.5f,()->tips(owner,visitor,done))))));
        });
    }

    private void tips(PretendPlayer owner,PretendPlayer visitor,Runnable done) {
        new LatticeTooltipTests(test,world,x+16,y+24,z+1).run(owner,visitor,false,()->{
            owner.stand(x+.5,y+1,z-2.5);
            visitor.stand(x+2.5,y+1,z-2.5);
            new LatticeOverrideTests(test,world,x,y,z+16).run(()->start(owner,visitor,done));
        });
    }

    private void start(PretendPlayer owner,PretendPlayer visitor,Runnable done) {
        test.place(x-1,y,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x,y-1,z,"Rock_Stone",UP);
        var placed=PretendPlayer.place(owner.ref(),new ItemStack("Lattice_Terminal"),new Vector3i(x,y,z),RotationTuple.NONE);
        if (!check(placed && at(0)!=null && owner.ref().getUuid().equals(at(0).builder()),"owned terminal")) {
            done.run();
            return;
        }
        advance(owner,visitor,1,0,done);
    }

    /** Allocate all 128 channels in one routing pass on a separate floor.
     * The builder earns only the range entered, including on a later drop. */
    private void jump(PretendPlayer visitor,Runnable done) {
        int level=y+19;
        visitor.stand(x+.5,level+1,z-2.5);
        test.place(x-1,level,z,"Lattice_Creative_Energy_Cell",UP);
        test.place(x,level-1,z,"Rock_Stone",UP);
        boolean placed=PretendPlayer.place(visitor.ref(),new ItemStack("Lattice_Terminal"),new Vector3i(x,level,z),RotationTuple.NONE);
        if (!check(placed,"second builder places first terminal")) {done.run();return;}
        for (int i=1;i<128;i++) test.place(x+i%16,level,z+i/16,"Lattice_Terminal",UP);
        test.later(20,()->{
            var state=LatticeProgress.of(visitor.ref());
            var terminal=Device.at(world,x,level,z);
            check(terminal!=null && terminal.channels()==128 && state.has(Milestone.MEDIUM)
                && !state.has(Milestone.SMALL) && !state.has(Milestone.LARGE)
                && visitor.progressNotices.equals(java.util.List.of("lattice.progress.medium")),
                "direct jump to 128 awards only the entered range "+visitor.progressNotices);
            test.place(x+15,level,z+7,"air",UP);
            test.later(20,()->{
                check(terminal!=null && terminal.channels()==127 && state.has(Milestone.SMALL)
                    && visitor.progressNotices.equals(java.util.List.of("lattice.progress.medium","lattice.progress.small")),
                    "return to 127 enters the lower range "+visitor.progressNotices);
                done.run();
            });
        });
    }

    private static final int[] LOAD={7,8,127,128,2047,2048};
    private void advance(PretendPlayer owner,PretendPlayer visitor,int first,int stage,Runnable done) {
        int target=LOAD[stage];
        for (int i=first;i<target;i++)
            test.place(x+i%16,y+i/128,z+i/16%8,"Lattice_Terminal",UP);
        if (target==2047) test.place(x-1,y+1,z,"Lattice_Controller",UP);
        test.later(18,()->{
            var root=target>=2047 ? Device.at(world,x-1,y+1,z) : at(0);
            int active=0;
            for (int i=0;i<target;i++) if (at(i)!=null && at(i).online()) active++;
            check(active==target && root.channels()==target,"routed "+root.channels()+" and active "+active+" of "+target);
            var builder=LatticeProgress.of(owner.ref());
            var guest=LatticeProgress.of(visitor.ref());
            check(builder.has(Milestone.SMALL)==(target>=8) && builder.has(Milestone.MEDIUM)==(target>=128)
                && builder.has(Milestone.LARGE)==(target>=2048),"builder credit at "+target);
            check(!guest.has(Milestone.SMALL) && !guest.has(Milestone.MEDIUM) && !guest.has(Milestone.LARGE),
                "bystander gets no credit at "+target);
            if (stage+1<LOAD.length) advance(owner,visitor,target,stage+1,done);
            else {
                check(owner.progressNotices.size()==3 && visitor.progressNotices.isEmpty(),
                    "one notification per threshold "+owner.progressNotices);
                jump(visitor,()->new LatticeFinishTests(test,world,x+2,y+22,z+4).visit(visitor,()->
                    new LatticeViewerTests(test,world,x+6,y+22,z+12).run(owner,visitor,()->
                        new LatticeVolumeTests(test,world,x+256,181,z+256).run(done))));
            }
        });
    }
}
