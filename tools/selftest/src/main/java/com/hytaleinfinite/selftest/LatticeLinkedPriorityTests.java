package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.CraftingEstimate;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import java.util.UUID;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.WEST;

/** Resolve competing paid recipes across a Quantum Link, then save a shipment
 * while both copies of the chosen provider are locked. */
record LatticeLinkedPriorityTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack A=new ItemStack("Lattice_Survey_Compass").withMetadata("Lot",Codec.INTEGER,503);
    private static final ItemStack B=new ItemStack("Lattice_Survey_Compass").withMetadata("Lot",Codec.INTEGER,504);
    private static final ItemStack P=new ItemStack("Ingredient_Bar_Iron").withMetadata("Lot",Codec.INTEGER,505);
    private static final ItemStack D=new ItemStack("Ingredient_Bar_Copper");
    private static final short ZERO=0;

    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice linked priority • "+msg); }
    private World peer() { return Universe.get().getWorld("farshore"); }
    private boolean put(World w,int dx,int dy,int dz,String block) {
        return Blocks.place(w,x+dx,y+dy,z+dz,"Lattice_"+block,UP);
    }
    private Device node(World w,int dx,int dz) {return Device.at(w,x+dx,y,z+dz);}
    private Device provider(World w) {return node(w,-1,-2);}
    private Device writer() {return node(world,-1,-1);}
    private Device cpu() {return node(world,3,0);}
    private Device drive() {return node(world,4,0);}
    private ItemContainer chest(World w) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(),w,x-2,y,z-2).getItemContainer();
    }
    private boolean ring(World w) {
        for (int i=-1;i<=1;i++) for (int j=-1;j<=1;j++)
            if (!put(w,i,j,0,i==0 && j==0 ? "Quantum_Link" : "Quantum_Ring")) return false;
        if (!put(w,-2,0,0,"Creative_Energy_Cell") || !put(w,2,0,0,"Interface")) return false;
        node(w,2,0).configure(UP,null,0,0);
        return true;
    }
    private boolean linked() {return "Linked across worlds".equals(node(world,0,0).status());}
    private boolean base(World w) {
        if (!ring(w) || !put(w,-1,0,-1,"Pattern_Terminal") || !put(w,-1,0,-2,"Pattern_Provider")
                || !put(w,-2,0,-2,"Sky_Stone_Chest")) return false;
        provider(w).configure(WEST,null,1,0);
        return true;
    }
    private ItemStack encode(ItemStack from,ItemStack to) {
        writer().bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
        if (!Crafting.encodeProcess(writer(),List.of(from),List.of(to))) throw new IllegalStateException("encode");
        var paper=writer().result().getItemStack(ZERO);
        writer().result().clear();
        writer().changed();
        return paper;
    }
    private String id(ItemStack paper) {return paper.getFromMetadataOrNull("LatticeRecipe",Codec.STRING);}
    private long count(ItemStack s) {
        try (var cells=drive().beginCellTransaction()) {return cells.count(s);}
    }
    void run(boolean resume,Runnable done) {
        var key=new ItemStack("Lattice_Entangled_Singularity").withMetadata("LatticePair",Codec.STRING,UUID.randomUUID().toString());
        if (!resume) {
            if (!check(base(world) && put(world,3,0,0,"Crafting_Storage_4K") && put(world,4,0,0,"Drive"),"local workshop")) {
                done.run();
                return;
            }
            drive().bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_4K"),false);
            drive().changed();
        }
        var built=PeerWorld.prepare(peer(),x,y,z,()->resume || base(peer()) && node(peer(),0,0).port(UP).insert(key,false)==1);
        test.when(built::isDone,500,()->{
            if (!check(built.getNow(false) && (resume || node(world,0,0).port(UP).insert(key,false)==1),"both workshops loaded")) {
                done.run();
                return;
            }
            test.when(()->linked() && cpu().online() && writer().online() && provider(world).online(),400,()->{
                if (!check(linked() && cpu().online() && writer().online(),"CPU connected")) done.run();
                else if (resume) restore(done);
                else install(done);
            });
        });
    }

    private void install(Runnable done) {
        var local=encode(A,P);
        var far=encode(B,P);
        var parent=encode(P,D);
        var home=provider(world);
        home.bays().setItemStackForSlot(ZERO,local,false);
        home.bays().setItemStackForSlot((short)1,parent,false);
        home.priority(-5);
        var supply=node(world,2,0).port(UP);
        check(supply.insert(A,false)==1 && supply.insert(B,false)==1,"two independently tagged payments");
        PeerWorld.await(test,peer(),300,()->{
            var other=provider(peer());
            if (other==null || !other.online()) return null;
            other.bays().setItemStackForSlot(ZERO,far,false);
            other.priority(7);
            return true;
        },ready->{
            var ranked=List.of(id(far),id(local));
            test.when(()->Crafting.ordersFor(writer(),P).equals(ranked),220,()->{
                check(ready && Crafting.ordersFor(writer(),P).equals(ranked),"remote +7 before local -5");
                var quote=CraftingEstimate.preview(writer(),id(parent),1,false,0);
                check(quote!=null && quote.ready() && quote.patternRuns().containsKey(id(far))
                    && !quote.patternRuns().containsKey(id(local)) && count(A)==1 && count(B)==1,"remote child chosen without spending stock");
                share(local,done);
            });
        });
    }

    private void share(ItemStack local,Runnable done) {
        PeerWorld.await(test,peer(),200,()->{
            var other=provider(peer());
            other.bays().setItemStackForSlot((short)1,local,false);
            other.priority(-8);
            return true;
        },ready->{
            test.when(()->Crafting.ordersFor(writer(),P).indexOf(id(local))==0,220,()->{
                check(ready && Crafting.ordersFor(writer(),P).indexOf(id(local))==0,"updated priority reaches the CPU");
                var reply=Crafting.request(writer(),id(local),1);
                check(reply.startsWith("Queued") && cpu().reserved(A)==1,"explicit local recipe, both providers locked");
                test.when(()->cpu().awaiting(P)==1 && cpu().status().contains("locked"),200,()->{
                    check(cpu().awaiting(P)==1 && Crafting.suspendJob(cpu(),true) && count(A)==0 && count(B)==1
                        && chest(world).isEmpty(),"save one paid shipment without a destination");
                    PeerWorld.await(test,peer(),200,()->chest(peer()).isEmpty(),empty->{
                        check(empty,"no premature remote dispatch");
                        done.run();
                    });
                });
            });
        });
    }

    private void restore(Runnable done) {
        check(cpu().jobSuspended() && cpu().pending()==1 && cpu().awaiting(P)==1
            && count(A)==0 && count(B)==1 && count(P)==0,"saved order and exact funds restored");
        // Make the local provider available in strict return mode. The remote
        // must first check its receipt history for the outstanding ticket.
        provider(world).configure(WEST,null,4,0);
        test.later(30,()->{
            check(chest(world).isEmpty() && Crafting.suspendJob(cpu(),false),"no dispatch while suspended");
            test.when(()->!chest(world).isEmpty(),300,()->{
                check(A.equals(chest(world).getItemStack(ZERO)) && cpu().awaiting(P)==1,"reopened local machine receives the paid tag");
                chest(world).clear();
                check(provider(world).port(UP).insert(P,false)==1,"strict receipt at the local provider");
                test.when(()->cpu().pending()==0 && count(P)==1,220,()->{
                    PeerWorld.await(test,peer(),200,()->{
                        provider(peer()).configure(WEST,null,0,0);
                        return true;
                    },online->test.later(36,()->PeerWorld.await(test,peer(),150,()->chest(peer()).isEmpty(),empty->{
                        check(online && empty && chest(world).isEmpty() && count(A)==0 && count(B)==1 && count(P)==1
                            && cpu().pending()==0,"one receipt and no replay when the remote provider opens");
                        test.later(8,()->turn(2,done));
                    })));
                });
            });
        });
    }

    // The resumed shipment ran here. With both providers free the next
    // two payments for that same recipe must go to the peer and then home.
    private void turn(int product,Runnable done) {
        var recipe=id(provider(world).bays().getItemStack(ZERO));
        if (!check(node(world,2,0).port(UP).insert(A,false)==1 && Crafting.request(writer(),recipe,1).startsWith("Queued"),
                "fund delivery "+product)) {done.run();return;}
        Runnable paid=()->test.when(()->cpu().pending()==0 && count(P)==product,240,()->{
            check(cpu().pending()==0 && count(P)==product && count(B)==1 && count(A)==0,"exact stock after delivery "+product);
            if (product==2) test.later(20,()->turn(3,done));
            else done.run();
        });
        if (product==2) {
            PeerWorld.await(test,peer(),200,()->{
                if (!A.equals(chest(peer()).getItemStack(ZERO))) return null;
                chest(peer()).clear();
                return provider(peer()).port(UP).insert(P,false)==1;
            },arrived->{
                if (check(arrived && chest(world).isEmpty(),"remote takes the next turn")) paid.run();
                else done.run();
            });
        } else test.when(()->!chest(world).isEmpty(),200,()->{
            if (!check(A.equals(chest(world).getItemStack(ZERO)),"local takes the following turn")) {done.run();return;}
            chest(world).clear();
            check(provider(world).port(UP).insert(P,false)==1,"local strict return after rotation");
            paid.run();
        });
    }
}
