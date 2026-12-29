package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import org.joml.Vector3i;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.*;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Remove a bridge key after the first energy payment. Check retained progress,
 * expired reservations and a cancellation when the only drive is unreachable. */
record LatticeLinkLossTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final ItemStack PRISM=new ItemStack("Lattice_Prism"),BAR=new ItemStack("Ingredient_Bar_Copper"),
        FIBRE=new ItemStack("Lattice_Glass_Fibre");
    private boolean check(boolean ok,String msg) {return test.expect(ok,"Lattice link loss • "+msg);}
    private Device station(World w,int dz) {return Device.at(w,x-1,y,z-dz);}
    private boolean put(World w,int dz,String type) {return Blocks.place(w,x-1,y,z-dz,"Lattice_"+type,UP);}
    private Device link(){return Device.at(world,x,y,z);}
    private int count(ItemStack key) {
        var match=Device.at(world,x+2,y,z).port(UP).extract(32,key::isStackableWith,true);
        return ItemStack.isEmpty(match)?0:match.getQuantity();
    }
    void run(Runnable done) {
        var peer=Universe.get().getWorld("farshore");
        var ring=new LatticeWorldTests(test,world,x,y,z,null);
        var key=new ItemStack("Lattice_Entangled_Singularity").withMetadata("LatticePair",Codec.STRING,java.util.UUID.randomUUID().toString());
        check(ring.build(world) && put(world,1,"Pattern_Terminal") && put(world,2,"Pattern_Provider")
            && put(world,3,"Crafting_Storage_4K"),"home CPU, provider, encoder");
        var second=new LatticeWorldTests(test,world,x,y,z+5,null);
        var otherKey=new ItemStack("Lattice_Entangled_Singularity").withMetadata("LatticePair",Codec.STRING,java.util.UUID.randomUUID().toString());
        check(second.build(world) && Blocks.place(world,x+3,y,z+5,"Lattice_Drive",UP),"build an independent bank");
        var ready=PeerWorld.prepare(peer,x,y,z,()->ring.build(peer) && put(peer,1,"Assembler") && ring.install(peer,key));
        // The first request may need to generate the peer's entire section.
        // Keep that setup wait independent of the link and job timeouts.
        test.when(ready::isDone,60*world.getTps(),()->{
            if (!check(ready.isDone() && !ready.isCompletedExceptionally() && ready.getNow(false)
                    && link().port(UP).insert(key,false)==1,
                    !ready.isDone() ? "farshore section preparation timed out" : "paired rings")) {
                done.run();
                return;
            }
            check(Device.at(world,x,y,z+5).port(UP).insert(otherKey,false)==1,"independent bank has a different key");
            test.when(()->link().status().equals("Linked across worlds") && station(world,1).online(),180,()->{
                var encoder=station(world,1);
                var provider=station(world,2);
                var id=MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
                    && FIBRE.getItemId().equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
                    .findFirst().orElseThrow().getId();
                encoder.bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Blank_Pattern"),false);
                check(Crafting.encode(encoder,id) && Containers.move(encoder.result(),SLOT,provider.bays(),SLOT,1)==1,"provider loaded");
                provider.changed();
                var port=Device.at(world,x+2,y,z).port(UP);
                check(port.insert(PRISM.withQuantity(3),false)==3 && port.insert(BAR.withQuantity(3),false)==3,"pay three pairs");
                // Harvest runs the inventory callback synchronously. Removing a
                // different Drive must not withdraw this pair's published workshop.
                int a=x+3,b=z+5;
                var type=Blocks.type(world,a,y,b);
                var drops=type.getGathering().getBreaking();
                BlockHarvestUtils.naturallyRemoveBlock(new Vector3i(a,y,b),type,0,drops.getQuantity(),drops.getItemId(),
                    drops.getDropListId(),0,Blocks.sectionRef(world,a,y,b),world.getEntityStore().getStore(),world.getChunkStore().getStore());
                check(Device.at(world,a,y,b)==null,"mine the independent Drive before the order");
                testOrder(peer,id,1,done);
            });
        });
    }

    private void testOrder(World peer,String id,int trial,Runnable done) {
        var cpu=station(world,3);
        var order=Crafting.request(station(world,1),id,1);
        check(order.startsWith("Queued"),"queue trial "+trial+" "+order);
        PeerWorld.await(test,peer,90,()->station(peer,1).processingSteps()>0 ? true : null,active->{
            var key=link().port(UP).extract(1,s->true,false);
            check(active && cpu.pending()==1 && !ItemStack.isEmpty(key),"separate after actual payment "+trial);
            test.later(34,()->{
                check(cpu.pending()==1 && cpu.reserved(BAR)==1 && cpu.reserved(PRISM)==1,"hold both ingredients on the isolated CPU");
                PeerWorld.await(test,peer,70,()->{
                    var m=station(peer,1);
                    return m.online() && m.processingSteps()>0 && m.status().equals("Waiting for processor link") ? true : null;
                },paused->{
                    check(paused,"hold a paid stroke during the grace period");
                    if (trial==1) { rejoin(peer,id,trial,key,done); return; }
                    if (trial==3) check(Crafting.cancelJob(cpu),"cancel with link absent "+cpu.status());
                    // The 200-pulse lease runs in the remote world. A busy
                    // peer can execute fewer ticks than the caller during a
                    // concurrent world save. Keep the actual 340-tick bound.
                    long[] clock={-1,0};
                    PeerWorld.await(test,peer,680,()->{
                        long now=peer.getTick();
                        if (clock[0]<0) clock[0]=now;
                        clock[1]=now-clock[0];
                        if (clock[1]>340) return false;
                        if (station(peer,1).processingSteps()==0) return true;
                        return null;
                    },freed->{
                        check(freed,"release stale work on the isolated machine after "+clock[1]+" peer ticks");
                        rejoin(peer,id,trial,key,done);
                    });
                });
            });
        });
    }
    private void rejoin(World peer,String id,int trial,ItemStack key,Runnable done) {
        var cpu=station(world,3);
        check(link().port(UP).insert(key,false)==1,"restore the original link");
        int total=Math.min(trial,2);
        test.when(()->link().status().equals("Linked across worlds") && cpu.pending()==0 && count(FIBRE)==4*total && count(BAR)==3-total,180,()->{
            check(count(FIBRE)==4*total && count(BAR)==3-total && count(PRISM)==3-total,"paid across worlds "+trial+" stock "+
                count(BAR)+"/"+count(PRISM)+"/"+count(FIBRE)+" "+cpu.status());
            if (trial<3) test.later(12,()->testOrder(peer,id,trial+1,done));
            else {
                link().port(UP).extract(1,s->true,false);
                done.run();
            }
        });
    }
}
