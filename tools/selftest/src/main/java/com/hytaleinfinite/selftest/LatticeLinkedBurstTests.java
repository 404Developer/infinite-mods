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
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import java.util.UUID;
import static com.hytaleinfinite.api.world.Direction.NORTH;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.WEST;

/** Two worlds must receive separate inputs for one order before either
 * product returns. Save the claims while both machines still owe output. */
record LatticeLinkedBurstTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack A=new ItemStack("Lattice_Survey_Compass").withMetadata("Lot",Codec.INTEGER,813);
    private static final ItemStack P=new ItemStack("Ingredient_Bar_Iron").withMetadata("Lot",Codec.INTEGER,814);
    private static final short ZERO=0;

    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice linked burst • "+msg); }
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
                else if (resume) verify(true,done);
                else install(done);
            });
        });
    }

    private void install(Runnable done) {
        var paper=encode(A,P);
        mount(world,paper);
        PeerWorld.await(test,peer(),150,()->{
            mount(peer(),paper);
            return true;
        },ok->{
            if (!check(ok,"two identical patterns on different worlds")) {done.run();return;}
            test.later(24,()->{
                if (!fund(id(paper),2)) {done.run();return;}
                test.when(()->cpu().awaiting(P)==2,240,()->verify(false,done));
            });
        });
    }
    private void mount(World w,ItemStack paper) {
        provider(w).bays().setItemStackForSlot(ZERO,paper,false);
        provider(w).configure(WEST,null,0,0);
        provider(w).access(0,false);
    }
    private boolean fund(String recipe,int jobs) {
        var port=node(world,2,0).port(UP);
        for (int i=0;i<jobs;i++) if (!check(port.insert(A,false)==1,"supply one tagged input")) return false;
        return check(Crafting.request(writer(),recipe,jobs).startsWith("Queued"),"reserve "+jobs+" batches");
    }
    private boolean paid(World w) {
        return com.hytaleinfinite.api.item.Containers.stacks(chest(w)).equals(List.of(A));
    }
    private void verify(boolean resume,Runnable done) {
        PeerWorld.await(test,peer(),200,()->paid(peer())?true:null,far->{
            var label=resume?"restored":"saving";
            if (!check(far && paid(world) && cpu().awaiting(P)==2 && cpu().reserved(A)==0
                    && count(P)==0 && count(A)==0,label+" both paid, two products owed")) {done.run();return;}
            if (!resume) {
                check(Crafting.suspendJob(cpu(),true),"suspend two live deliveries");
                done.run();
                return;
            }
            if (!check(cpu().jobSuspended() && Crafting.suspendJob(cpu(),false),"resume both deliveries")) {done.run();return;}
            PeerWorld.await(test,peer(),160,()->finish(peer()),ok->{
                if (!check(ok,"linked return accepted after restart")) {done.run();return;}
                test.when(()->cpu().awaiting(P)==1,180,()->{
                    if (!check(cpu().awaiting(P)==1 && paid(world) && cpu().reserved(P)==1,
                            "one product received, one still due")) {done.run();return;}
                    check(finish(world),"home return accepted after restart");
                    test.when(()->cpu().pending()==0 && count(P)==2,240,()->cancel(done));
                });
            });
        });
    }
    private boolean finish(World w) {
        if (!paid(w)) return false;
        chest(w).clear();
        return provider(w).port(UP).insert(P,false)==1;
    }
    private void cancel(Runnable done) {
        if (!check(cpu().pending()==0 && count(P)==2 && count(A)==0,"exactly two products after reload")) {done.run();return;}
        provider(world).configure(WEST,null,1,0);
        if (!fund(id(provider(world).bays().getItemStack(ZERO)),3)) {done.run();return;}
        PeerWorld.await(test,peer(),180,()->paid(peer())?true:null,other->{
            if (!check(other && chest(world).isEmpty(),"linked machine starts first")) {done.run();return;}
            provider(world).configure(WEST,null,0,0);
            test.when(()->paid(world) && cpu().awaiting(P)>=2,240,()->{
                if (!check(paid(world) && cpu().awaiting(P)>=2,"second paid machine before cancellation")) {done.run();return;}
                check(Crafting.cancelJob(cpu()),"cancel while two deliveries are out");
                test.when(()->count(A)==1 && cpu().pending()==0,200,()->{
                    check(count(A)==1 && count(P)==2,"refund only the single unsent ingredient");
                    check(finish(world),"home late product");
                    PeerWorld.await(test,peer(),200,()->finish(peer()),ok->{
                        check(ok,"linked late product");
                        test.later(26,()->{
                            check(cpu().pending()==0 && count(P)==4 && count(A)==1 && cpu().awaiting(P)==0,
                                "four real products, one unspent input, no outstanding claims");
                            addMachine(done);
                        });
                    });
                });
            });
        });
    }

    private void addMachine(Runnable done) {
        provider(world).configure(WEST,null,1,0);
        if (!check(put(world,0,2,0,"Controller"),"add channels for a second linked machine")) {done.run();return;}
        var pattern=provider(world).bays().getItemStack(ZERO);
        PeerWorld.await(test,peer(),180,()->{
            if (!put(peer(),0,0,-2,"Pattern_Provider") || !put(peer(),0,0,-3,"Sky_Stone_Chest")) return false;
            var second=node(peer(),0,-2);
            second.bays().setItemStackForSlot(ZERO,pattern,false);
            second.configure(NORTH,null,0,0);
            second.access(0,false);
            provider(peer()).priority(2);
            second.priority(1);
            return true;
        },ok->{
            if (!check(ok,"two linked machines and a locked home provider")) {done.run();return;}
            test.when(()->linked() && cpu().online(),300,()->test.later(28,()->mix(id(pattern),false,done)));
        });
    }
    private void mix(String recipe,boolean throughInterface,Runnable done) {
        if (!fund(recipe,2)) {done.run();return;}
        var name=throughInterface?"Interface":"provider";
        PeerWorld.await(test,peer(),240,()->{
            var second=BlockModule.getComponent(ItemContainerBlock.getComponentType(),peer(),x,y,z-3).getItemContainer();
            if (!paid(peer()) || !A.equals(second.getItemStack(ZERO))) return null;
            // Return the second machine's product before the first is ready.
            // It must still be possible to collect the first automatically.
            second.clear();
            var port=(throughInterface ? node(peer(),2,0) : node(peer(),0,-2)).port(UP);
            if (port.insert(P,true)!=1 || port.insert(P,false)!=1) return false;
            chest(peer()).clear();
            chest(peer()).setItemStackForSlot(ZERO,P,false);
            return true;
        },ok->{
            if (!check(ok && chest(world).isEmpty(),"second product first through "+name)) {done.run();return;}
            test.when(()->cpu().pending()==0,240,()->{
                if (!check(cpu().pending()==0 && count(P)==(throughInterface?8:6) && count(A)==1,
                        "automatic collection after "+name+" return / "+cpu().status())) {done.run();return;}
                if (throughInterface) done.run();
                else test.later(15,()->mix(recipe,true,done));
            });
        });
    }
}
