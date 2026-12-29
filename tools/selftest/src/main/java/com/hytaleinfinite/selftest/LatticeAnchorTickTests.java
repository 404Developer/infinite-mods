package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.NetworkAnchors;
import static com.hytaleinfinite.api.world.Direction.UP;

/** The scale server disables unattended random ticks. Use a distant section
 * without the permanent tick tickets used by the rest of the test yard. */
record LatticeAnchorTickTests(SelfTest test,World world,int x,int y,int z) {
    private boolean check(boolean ok,String text) { return test.expect(ok,"Lattice anchor ticks • "+text); }
    private Device anchor() { return Device.at(world,x,y,z); }
    private boolean paused() { return NetworkAnchors.randomTicksPaused(world,x,y,z); }

    void run(PretendPlayer visitor,Runnable done) {
        var ready=world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x,y,z);
        test.when(ready::isDone,450,()->{
            var ref=ready.getNow(null);
            if (!check(ref!=null && ref.isValid(),"load unattended section")) { done.run(); return; }
            var store=ref.getStore();
            var sleeping=ChunkStore.REGISTRY.getNonTickingComponentType();
            var section=store.getComponent(ref,ChunkSection.getComponentType());
            section.resetActiveTimer();
            store.tryRemoveComponent(ref,sleeping);
            test.place(x,y,z,"Lattice_Spatial_Anchor",UP);
            test.place(x+1,y,z,"Lattice_Energy_Cell",UP);
            test.place(x+2,y,z,"Lattice_Interface",UP);
            test.later(12,()->{
                if (!check(anchor()!=null && anchor().networkEnergy().insert(100000,false)==100000,
                    "charge a finite supply")) { done.run(); return; }
                test.when(()->paused() && NetworkAnchors.held(world)==10,100,()->{
                    check(paused() && NetworkAnchors.held(world)==10
                        && NetworkAnchors.randomTicksPaused(world,x,0,z)
                        && NetworkAnchors.randomTicksPaused(world,x,319,z)
                        && !NetworkAnchors.randomTicksPaused(world,x-32,y,z),
                        "natural updates pause from floor to ceiling only in the held column");
                    long before=anchor().networkEnergy().getAmount();
                    test.later(60,()->{
                        var device=anchor();
                        long after=device==null ? -1 : device.networkEnergy().getAmount();
                        check(paused() && section.shouldKeepLoaded() && store.getComponent(ref,sleeping)==null
                            && device!=null && device.online() && after>0 && after<before
                            && Device.at(world,x+2,y,z).online(),"anchor and Interface stay powered "+before+" to "+after);
                        visitor.stand(x+.5,y+1,z+.5);
                        test.when(()->!paused(),60,()->{
                            check(!paused() && NetworkAnchors.held(world)>0,"visitor restores natural ticks without losing the pin");
                            visitor.stand(x-1024+2.5,y+1,z-2.5);
                            test.when(this::paused,180,()->{
                                check(paused(),"pause again when the player leaves");
                                test.place(x,y,z,"air",UP);
                                test.later(12,()->{
                                    check(!paused() && NetworkAnchors.held(world)==0,"unpin releases the restriction");
                                    done.run();
                                });
                            });
                        });
                    });
                });
            });
        });
    }
}
