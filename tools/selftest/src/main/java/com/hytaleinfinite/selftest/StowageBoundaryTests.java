package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.ResourceStack;
import com.hytaleinfinite.stowage.Cabinet;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;

/** A real saved drawer behind a section boundary, far away from every player's view distance. */
final class StowageBoundaryTests {
    private static final int X = 4104, Y = 202, Z = 4096;
    private final ItemStack sample = new ItemStack("Ore_Copper");
    private final World world;
    private final boolean reload;
    private final BiConsumer<Boolean,String> check;
    private final CompletableFuture<Ref<ChunkStore>> near;
    private CompletableFuture<Ref<ChunkStore>> far;
    private ChunkSection pinned;
    private ItemPort old;
    private int age;
    private boolean done;

    StowageBoundaryTests(World world, boolean reload, BiConsumer<Boolean,String> check) {
        this.world=world;
        this.reload=reload;
        this.check=check;
        near=load(-1);
        far=load(0);
    }

    boolean done() { return done; }
    private CompletableFuture<Ref<ChunkStore>> load(int offset) {
        return world.getChunkStore().getChunkSectionReferenceAtBlockAsync(X,Y,Z+offset);
    }

    private void test(boolean ok, String title) { check.accept(ok,"A07 " + title); }
    private void put(int dx, int dz, String kind) {
        test(Blocks.place(world,X+dx,Y,Z+dz,kind,Direction.UP),"Place " + kind);
    }
    private ItemPort inlet() { return ItemLookup.find(world,X,Y,Z-1,Direction.NORTH); }
    private Device bus() { return Device.at(world,X,Y,Z-2); }

    void tick() {
        if (done || !near.isDone() || !far.isDone()) return;
        var store = world.getChunkStore().getStore();
        var ref = near.join();
        if (pinned==null) {
            test(ref!=null && ref.isValid() && far.join()!=null && far.join().isValid() && far.join()!=ref,
                "Independent section at the seam");
            pinned=store.getComponent(ref,ChunkSection.getComponentType());
            pinned.addKeepLoaded();
            world.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(X,Z-1),WorldChunk.getComponentType()).addKeepLoaded();
        }
        pinned.resetActiveTimer();
        var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
        if (store.getComponent(ref,sleeping)!=null) store.tryRemoveComponent(ref,sleeping);
        int step = age++;
        if (far.join()!=null && far.join().isValid() && (step<80 || step>145)) {
            var target = store.getComponent(far.join(),ChunkSection.getComponentType());
            if (step==0 && !reload) {
                target.addKeepLoaded();
                world.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(X,Z),WorldChunk.getComponentType()).addKeepLoaded();
            }
            target.resetActiveTimer();
            if (store.getComponent(far.join(),sleeping)!=null) store.tryRemoveComponent(far.join(),sleeping);
        }
        if (step==6 && !reload) {
            put(0,0,Cabinet.DRAWER);
            put(0,-1,Cabinet.CONTROLLER);
            put(0,-2,"Lattice_Storage_Bus");
            put(1,-2,"Lattice_Creative_Energy_Cell");
        }
        if (step==16 && !reload) {
            bus().configure(Direction.SOUTH,null,0,0);
            var drawer=ItemLookup.find(world,X,Y,Z,Direction.NORTH);
            test(drawer!=null && drawer.canInsert(),"The remote drawer is really loaded");
            int n=inlet().insert(sample.withQuantity(19),false);
            test(n==19, "Put 19 copper across the seam, got " + n + " via " + inlet().stockSources().size()
                + " / " + drawer.insert(sample.withQuantity(19),true));
        }
        if (step==80) {
            test(bus().online() && bus().network().stored(sample)==19,"The network reads all 19 copper");
            if (!reload) { done=true; return; }
            old=inlet().stockSources().getFirst();
            var remote=far.join();
            var target=store.getComponent(remote,ChunkSection.getComponentType());
            test(target!=null && !target.shouldKeepLoaded(),"Unload only the private unpinned test section");
            // The second boot has not touched the remote inventory. All 19 bars are in the first boot's save.
            world.getChunkStore().removeSection(remote,RemoveReason.UNLOAD);
            test(Blocks.sectionRef(world,X,Y,Z)==null,"The remote inventory really unloaded");
        }
        if (step==83 || step==144) {
            var request=ResourceStack.item(sample,19);
            var net=bus().network();
            test(bus().online() && net.stored(sample)==0 && net.transfer(bus(),request,false,false)==0
                && net.transfer(bus(),request,true,false)==0,"No remote reads or writes through the bus");
            test(!old.canExtract() && old.extractStock(sample,1,false)==0 && inlet().stockSources().isEmpty(),
                "Retained source expires across unload");
            test(Blocks.sectionRef(world,X,Y,Z)==null,"Queries cannot bring a remote section back");
        }
        if (step==145) far=load(0);
        if (step==190) {
            test(far.join()!=null && far.join().isValid() && bus().network().stored(sample)==19,"Explicit reload restores all stock");
            test(old.extractStock(sample,1,false)==0 && bus().network().stored(sample)==19,"Old handle cannot revive on reload");
            test(bus().network().transfer(bus(),ResourceStack.item(sample,19),false,false)==19
                && bus().network().stored(sample)==0, "New route withdraws exactly once");
            done=true;
        }
    }
}
