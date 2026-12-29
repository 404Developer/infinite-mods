package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;

/** One order needs two distinct machine recipes. Neither depends on the other. */
record LatticeParallelInputsTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack A=new ItemStack("Lattice_Survey_Compass").withMetadata("Lot",Codec.INTEGER,705);
    private static final ItemStack B=new ItemStack("Lattice_Survey_Compass").withMetadata("Lot",Codec.INTEGER,706);
    private static final ItemStack X=new ItemStack("Ingredient_Bar_Iron").withMetadata("Lot",Codec.INTEGER,701);
    private static final ItemStack Y=new ItemStack("Ingredient_Bar_Copper").withMetadata("Lot",Codec.INTEGER,702);
    private static final ItemStack PRODUCT=new ItemStack("Lattice_Prism_Dust");
    private static final short ZERO=0;
    private boolean check(boolean ok,String msg) {return test.expect(ok,"Lattice parallel inputs • "+msg);}
    private Device at(int dx) {return Device.at(world,x+dx,y,z);}
    private Device supplier(int n) {return Device.at(world,x+n-1,y,z+1);}
    private ItemContainer box(int n) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,x+n-1,y,z+2).getItemContainer();
    }
    private boolean put(int dx,int dz,String kind) {
        return Blocks.place(world,x+dx,y,z+dz,"Lattice_"+kind,UP);
    }
    private long count(ItemStack item) {
        try (var cells=at(-1).beginCellTransaction()) {return cells.count(item);}
    }
    private boolean has(int n,ItemStack item) {return Containers.stacks(box(n)).equals(List.of(item));}
    private String install(int n,List<ItemStack> inputs,ItemStack product) {
        return install(n,inputs,List.of(product));
    }
    private String install(int n,List<ItemStack> inputs,List<ItemStack> outputs) {
        at(2).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
        if (!Crafting.encodeProcess(at(2),inputs,outputs)) throw new IllegalStateException("encode "+n);
        var card=at(2).result().getItemStack(ZERO);
        at(2).result().clear();
        at(2).changed();
        supplier(n).bays().setItemStackForSlot(ZERO,card,false);
        supplier(n).changed();
        return card.getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
    }
    private boolean start(String id) {
        var port=at(1).port(UP);
        return check(port.insert(A,false)==1 && port.insert(B,false)==1,"fund both tagged inputs")
            && check(Crafting.request(at(2),id,1).startsWith("Queued"),"one complete order");
    }
    private boolean ready() {
        return has(0,A) && has(1,B) && box(2).isEmpty() && at(0).awaiting(X)==1 && at(0).awaiting(Y)==1
            && at(0).reserved(A)==0 && at(0).reserved(B)==0 && count(A)==0 && count(B)==0;
    }
    private boolean build() {
        boolean built=put(-2,0,"Creative_Energy_Cell") && put(-1,0,"Drive") && put(0,0,"Crafting_Storage_4K")
            && put(1,0,"Interface") && put(2,0,"Pattern_Terminal");
        for (int i=-1;i<=1;i++) built&=put(i,1,"Pattern_Provider") && put(i,2,"Sky_Stone_Chest");
        if (!check(built,"three receivers")) return false;
        at(-1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_4K"),false);
        at(-1).changed();
        at(1).configure(UP,null,0,0);
        for (int i=0;i<3;i++) {
            supplier(i).configure(SOUTH,null,0,0);
            supplier(i).priority(3-i);
        }
        return true;
    }

    void run(boolean resume,Runnable done) {
        if (resume) { test.when(()->at(0)!=null && at(0).online(),200,()->restart(done)); return; }
        if (!build()) {done.run();return;}
        test.when(()->at(2).online() && supplier(2).online(),220,()->{
            install(0,List.of(A),X);
            install(1,List.of(B),Y);
            var id=install(2,List.of(X,Y),PRODUCT);
            if (!start(id)) {done.run();return;}
            test.when(this::ready,130,()->{
                if (check(ready(),"both distinct inputs sent before any return / A "+has(0,A)+" B "+has(1,B)
                        +" reserved "+at(0).reserved(A)+"+"+at(0).reserved(B)+" / "+at(0).status())) {
                    check(Crafting.suspendJob(at(0),true),"suspend both branches");
                }
                done.run();
            });
        });
    }

    private void restart(Runnable done) {
        if (!check(ready() && at(0).jobSuspended(),"both independent payments restored")) {done.run();return;}
        check(Crafting.suspendJob(at(0),false),"resume one job");
        finish(true,()->{
            if (!check(at(0).pending()==0 && count(PRODUCT)==1,"one result after reload")) {done.run();return;}
            blocked(done);
        });
    }
    private void finish(boolean secondFirst,Runnable done) {
        int first=secondFirst?1:0;
        var out=secondFirst?Y:X;
        var remaining=secondFirst?X:Y;
        box(first).clear();
        box(first).setItemStackForSlot(ZERO,out,false);
        test.when(()->at(0).awaiting(out)==0,150,()->{
            if (!check(at(0).reserved(out)==1 && at(0).awaiting(remaining)==1 && box(first).isEmpty() && box(2).isEmpty(),
                    "collect one branch while the other is pending / "+out.getItemId())) {done.run();return;}
            box(1-first).clear();
            var port=at(1).port(UP);
            if (!check(port.insert(remaining,true)==1 && port.insert(remaining,false)==1,"other product through Interface")) {done.run();return;}
            test.when(()->!box(2).isEmpty(),180,()->{
                var list=Containers.stacks(box(2));
                if (!check(list.size()==2 && list.containsAll(List.of(X,Y)) && at(0).awaiting(PRODUCT)==1,
                        "parent gets exactly one of each")) {done.run();return;}
                box(2).clear();
                check(supplier(2).port(UP).insert(PRODUCT,false)==1,"final product returned");
                test.when(()->at(0).pending()==0 && count(PRODUCT)==(secondFirst?1:2),180,done);
            });
        });
    }
    private void blocked(Runnable done) {
        supplier(0).configure(SOUTH,null,1,0);
        String id=supplier(2).bays().getItemStack(ZERO).getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
        if (!start(id)) {done.run();return;}
        test.when(()->has(1,B),150,()->{
            if (!check(has(1,B) && box(0).isEmpty() && at(0).reserved(A)==1 && at(0).reserved(B)==0,
                    "blocked first branch leaves second machine free / "+at(0).status())) {done.run();return;}
            supplier(0).configure(SOUTH,null,0,0);
            test.when(this::ready,150,()->{
                if (!check(ready(),"first machine catches up before second returns")) {done.run();return;}
                finish(false,()->cancel(id,done));
            });
        });
    }
    private void cancel(String id,Runnable done) {
        if (!check(count(PRODUCT)==2 && at(0).pending()==0,"two independent orders") || !start(id)) {done.run();return;}
        test.when(this::ready,150,()->{
            if (!check(ready() && Crafting.cancelJob(at(0)),"cancel both branches in flight")) {done.run();return;}
            for (int i=0;i<=1;i++) {
                box(i).clear();
                check(supplier(i).port(UP).insert(i==0?X:Y,false)==1,"late product "+i);
            }
            test.later(35,()->{
                check(at(0).pending()==0 && count(A)==0 && count(B)==0 && count(PRODUCT)==2 && count(X)==1 && count(Y)==1
                    && box(0).isEmpty() && box(1).isEmpty() && box(2).isEmpty(),"two late parts, no extra product or input");
                done.run();
            });
        });
    }

    private boolean held() {
        return has(0,A) && has(1,A) && at(0).awaiting(X)==2 && at(0).reserved(A)==1;
    }

    void strict(boolean resume,Runnable done) {
        if (resume) { test.when(()->at(0)!=null && at(0).online(),200,()->unlock(done)); return; }
        if (!build()) {done.run();return;}
        test.when(()->at(2).online() && supplier(1).online(),220,()->{
            for (int i=0;i<2;i++) supplier(i).configure(SOUTH,null,4,0);
            var id=install(0,List.of(A),X);
            install(1,List.of(A),X);
            for (int i=0;i<3;i++) check(at(1).port(UP).insert(A,false)==1,"fund one strict delivery");
            if (!check(Crafting.request(at(2),id,3).startsWith("Queued"),"order three on two strict providers")) {
                done.run();return;
            }
            test.when(this::held,150,()->test.later(15,()->{
                if (check(held(),"two independent locks, one input remains reserved / "+at(0).status()))
                    check(Crafting.suspendJob(at(0),true),"suspend two strict deliveries");
                done.run();
            }));
        });
    }

    private void unlock(Runnable done) {
        if (!check(held() && at(0).jobSuspended() && Crafting.suspendJob(at(0),false),"both locks survive reload")) {
            done.run();return;
        }
        // Even a matching product must not pay either bill through the Interface.
        box(1).clear();
        box(1).setItemStackForSlot(ZERO,X,false);
        check(at(1).port(UP).insert(X,false)==1,"ordinary deposit");
        test.later(22,()->{
            if (!check(count(X)==1 && has(1,X) && at(0).awaiting(X)==2 && at(0).reserved(A)==1,
                    "wrong route and auto-collection cannot unlock either port")) {done.run();return;}
            try (var c=at(-1).beginCellTransaction()) {
                check(c.extract(X,1)==1 && c.commit(),"take back test deposit");
            }
            box(1).clear();
            check(supplier(1).port(UP).insert(X,false)==1,"pay second provider");
            test.when(()->has(1,A),180,()->{
                if (!check(has(0,A) && has(1,A) && at(0).reserved(A)==0 && at(0).reserved(X)==1
                        && at(0).awaiting(X)==2,"third batch reuses only the released provider")) {done.run();return;}
                for (int n=1;n>=0;n--) {
                    box(n).clear();
                    check(supplier(n).port(UP).insert(X,false)==1,"settle strict receipt "+n);
                }
                test.when(()->at(0).pending()==0 && count(X)==3,180,()->{
                    check(count(A)==0 && count(X)==3 && at(0).pending()==0 && at(0).awaiting(X)==0,
                            "three exact products, both providers free");
                    done.run();
                });
            });
        });
    }

    private static final ItemStack DUST=new ItemStack("Rock_Stone").withMetadata("Lot",Codec.INTEGER,984);

    void byproduct(boolean resume,Runnable done) {
        if (resume) { test.when(()->at(0)!=null && at(0).online(),200,()->takeBoth(done)); return; }
        if (!build()) {done.run();return;}
        test.when(()->at(2).online() && supplier(2).online(),220,()->sharedProduct(done));
    }

    private void sharedProduct(Runnable done) {
        install(0,List.of(A),List.of(X,DUST));
        install(1,List.of(B),List.of(Y,DUST));
        var id=install(2,List.of(X,Y),PRODUCT);
        if (!start(id)) {done.run();return;}
        test.when(this::ready,160,()->{
            if (!check(ready() && at(0).awaiting(DUST)==2,"two distinct processes owe the same byproduct")) {done.run();return;}
            box(1).clear();
            var inlet=at(1).port(UP);
            check(inlet.insert(Y,false)==1 && inlet.insert(DUST,false)==1,"return second batch without a machine address");
            // This extra bar did not come from a pattern on machine B.
            box(1).setItemStackForSlot(ZERO,X,false);
            test.later(25,()->{
                if (check(at(0).awaiting(X)==1 && has(1,X),"unrelated item stays in the other machine"))
                    check(at(0).reserved(DUST)==1 && at(0).awaiting(DUST)==1 && Crafting.suspendJob(at(0),true),
                            "save one of two shared byproducts");
                done.run();
            });
        });
    }

    private void takeBoth(Runnable done) {
        if (!check(at(0).jobSuspended() && has(0,A) && has(1,X) && at(0).reserved(Y)==1 && at(0).reserved(DUST)==1
                && at(0).awaiting(DUST)==1 && at(0).awaiting(X)==1 && Crafting.suspendJob(at(0),false),
                "resume the partial byproduct return")) {done.run();return;}
        box(1).clear();
        box(0).clear();
        box(0).setItemStackForSlot(ZERO,X,false);
        box(0).setItemStackForSlot((short)1,DUST,false);
        test.when(()->!box(2).isEmpty(),180,()->{
            var parts=Containers.stacks(box(2));
            if (!check(box(0).isEmpty() && at(0).reserved(DUST)==2 && parts.size()==2 && parts.containsAll(List.of(X,Y)),
                    "both byproducts recovered once / "+at(0).status())) {done.run();return;}
            box(2).clear();
            check(supplier(2).port(UP).insert(PRODUCT,false)==1,"one assembly from the two parts");
            test.when(()->count(PRODUCT)==1 && count(DUST)==2 && at(0).pending()==0,160,()->{
                check(count(PRODUCT)==1 && count(DUST)==2 && count(A)+count(B)+count(X)+count(Y)==0
                        && at(0).pending()==0,"both byproducts and one final item in storage");
                done.run();
            });
        });
    }

    void competing(Runnable done) {
        if (!build() || !put(3,0,"Crafting_Storage_4K")) {done.run();return;}
        test.when(()->at(2).online() && supplier(1).online() && at(3).online(),240,()->{
            if (!check(at(0).online() && at(3).online(),"two independent processors")) {done.run();return;}
            var left=install(0,List.of(A),X);
            var right=install(1,List.of(B),X);
            supplier(1).configure(SOUTH,null,4,0);
            step(0,left,right,done);
        });
    }
    private void step(int round,String left,String right,Runnable done) {
        if (round==2) {
            check(count(A)==0 && count(B)==0 && count(X)==4,"four returns and no active orders");
            done.run();
            return;
        }
        var input=at(1).port(UP);
        if (!check(input.insert(A,false)==1 && input.insert(B,false)==1,"fund one of each")) {done.run();return;}
        if (!check(Crafting.request(at(2),round==0?left:right,1).startsWith("Queued"),"first order "+round)) {done.run();return;}
        test.when(()->at(0).awaiting(X)+at(3).awaiting(X)==1,150,()->{
            Device first=at(0).awaiting(X)==1?at(0):at(3);
            Device next=first==at(0)?at(3):at(0);
            Device strict=round==0?next:first;
            Device open=strict==next?first:next;
            if (!check(Crafting.request(at(2),round==0?right:left,1).startsWith("Queued"),"second order "+round)) {done.run();return;}
            test.when(()->first.awaiting(X)==1 && next.awaiting(X)==1,150,()->{
                if (!check(has(0,A) && has(1,B) && first.awaiting(X)==1 && next.awaiting(X)==1,"both machines started")) {done.run();return;}
                box(1).clear();
                var port=supplier(1).port(UP);
                if (!check(port.insert(X,true)==1 && strict.awaiting(X)==1 && port.insert(X,false)==1
                        && strict.awaiting(X)==0 && open.awaiting(X)==1,
                        "strict CPU paid before ordinary CPU "+round+" / strict still owes "+strict.awaiting(X))) {done.run();return;}
                // Do not release the ordinary product until the strict
                // one has definitely moved from its CPU to storage.
                test.when(()->count(X)==2*round+1,100,()->{
                    if (!check(count(X)==2*round+1 && strict.pending()==0 && open.awaiting(X)==1 && has(0,A),
                            "publishing one result cannot pay the other job "+round)) {done.run();return;}
                    box(0).clear();
                    box(0).setItemStackForSlot(ZERO,X,false);
                    test.when(()->first.pending()==0 && next.pending()==0 && count(X)==2*(round+1),200,()->{
                        if (!check(first.pending()==0 && next.pending()==0 && count(X)==2*(round+1) && box(0).isEmpty(),
                                "two results "+round+" / stored "+count(X))) {done.run();return;}
                        test.later(22,()->step(round+1,left,right,done));
                    });
                });
            });
        });
    }
}
