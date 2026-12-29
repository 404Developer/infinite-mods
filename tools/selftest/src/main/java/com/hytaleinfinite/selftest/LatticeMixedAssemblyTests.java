package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.BenchType;
import com.hytaleinfinite.api.recipe.MachineRecipes;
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

/** One craft needs both an Assembler and a processing machine. */
record LatticeMixedAssemblyTests(SelfTest test,World world,int x,int y,int z,boolean shared) {
    private static final ItemStack A=new ItemStack("Lattice_Survey_Compass").withMetadata("Lot",Codec.INTEGER,705);
    private static final ItemStack X=new ItemStack("Ingredient_Bar_Iron").withMetadata("Lot",Codec.INTEGER,701);
    private static final ItemStack PRISM=new ItemStack("Lattice_Prism"), COPPER=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack FIBRE=new ItemStack("Lattice_Glass_Fibre");
    private static final ItemStack PRODUCT=new ItemStack("Lattice_Prism_Dust");
    private static final short ZERO=0;
    private boolean check(boolean ok,String msg) {return test.expect(ok,"Mixed work • "+msg);}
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
    private boolean build() {
        boolean built=put(-2,0,shared?"Energy_Cell":"Creative_Energy_Cell") && put(-1,0,"Drive") && put(0,0,"Crafting_Storage_4K")
            && put(1,0,"Interface") && put(2,0,"Pattern_Terminal");
        for (int i=-1;i<=1;i++) built&=put(i,1,"Pattern_Provider") && put(i,2,i==0?"Assembler":"Sky_Stone_Chest");
        if (!shared) built&=put(0,3,"Energy_Cell");
        if (!check(built,"one Assembler and two chests")) return false;
        at(-1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_4K"),false);
        at(-1).changed();
        at(1).configure(UP,null,0,0);
        for (int i=0;i<3;i++) {
            supplier(i).configure(shared&&i==1?null:SOUTH,null,0,0);
            supplier(i).priority(3-i);
        }
        return true;
    }
    private Device head() {return Device.at(world,x,y,z+2);}
    private Device battery() {return shared ? at(-2) : Device.at(world,x,y,z+3);}

    void run(boolean resume,Runnable done) {
        if (!resume && !build()) {done.run();return;}
        test.later(32,()->{
            if (resume && !check(saved(),"restored both parts at 30% "+shared)) {done.run();return;}
            battery().networkEnergy().insert(100000,false);
            test.when(()->at(2).online() && supplier(2).online() && head().online(),200,()->{
                if (resume) {
                    if (!check(Crafting.suspendJob(at(0),false),"resume mixed order "+shared)) {done.run();return;}
                    collect(0,done);
                } else installPatterns(done);
            });
        });
    }
    private void installPatterns(Runnable done) {
        if (!check(at(0).online() && head().online(),"CPU and Assembler online "+shared)) {done.run();return;}
        String recipe=MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null
            && FIBRE.getItemId().equals(r.getPrimaryOutput().getItemId()) && !r.getId().contains("Unpack_"))
            .findFirst().orElseThrow().getId();
        var writer=at(2);
        writer.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
        if (!check(Crafting.encode(writer,recipe),"encode Glass Fibre")) {done.run();return;}
        var paper=writer.result().getItemStack(ZERO);
        writer.result().clear();
        writer.changed();
        supplier(1).bays().setItemStackForSlot(ZERO,paper,false);
        supplier(1).changed();
        install(0,List.of(A),X);
        round(0,done);
    }

    private void round(int n,Runnable done) {
        if (n==4) {
            if (!check(count(PRODUCT)==n && count(PRISM)==0 && count(COPPER)==0 && count(FIBRE)==0 && count(A)==0
                    && count(X)==0 && at(0).pending()==0,"four completed orders and no spare inputs "+shared)) {done.run();return;}
            cancel(done);
            return;
        }
        String label=(shared?"shared ":"isolated ")+n;
        var input=at(1).port(UP);
        boolean machineFirst=n%2==0;
        boolean locked=n>=2;
        supplier(0).configure(SOUTH,null,machineFirst && locked?1:0,0);
        supplier(1).configure(shared?null:SOUTH,null,!machineFirst && locked?1:0,0);
        var fibre=FIBRE.withQuantity(4);
        var id=install(2,machineFirst?List.of(X,fibre):List.of(fibre,X),PRODUCT);
        if (!check(input.insert(A,false)==1 && input.insert(PRISM,false)==1 && input.insert(COPPER,false)==1,
                "fund both parts "+label)) {done.run();return;}
        String order=Crafting.request(at(2),id,1);
        if (!check(order.startsWith("Queued"),"request "+label+" / "+order)) {done.run();return;}
        if (n==0) {
            test.when(()->head().processingSteps()>=30,150,()->{
                if (!check(head().processingSteps()==30 && has(0,A) && Crafting.suspendJob(at(0),true),
                        "suspend with two active parts "+shared+" / "+at(0).status())) {done.run();return;}
                battery().networkEnergy().extract(Long.MAX_VALUE,false);
                test.later(30,()->{
                    check(saved(),"save both parts at 30% "+shared+" / "+head().processingSteps()+" / "+at(0).status());
                    done.run();
                });
            });
            return;
        }
        collect(n,done);
    }
    private boolean saved() {
        int held=shared?1:0;
        return !head().online() && head().processingSteps()==30 && at(0).jobSuspended() && at(0).pending()==1
            && at(0).awaiting(X)==1 && at(0).awaiting(FIBRE)==(shared?0:4) && has(0,A)
            && at(0).reserved(PRISM)==held && at(0).reserved(COPPER)==held && at(0).reserved(FIBRE)==0;
    }
    private void collect(int n,Runnable done) {
        String label=(shared?"shared ":"isolated ")+n;
        boolean machineFirst=n%2==0;
        boolean locked=n>=2;
        var fibre=FIBRE.withQuantity(4);
        test.when(()->machineFirst ? at(0).reserved(FIBRE)==4 : has(0,A),150,()->{
            if (!check(machineFirst ? at(0).reserved(FIBRE)==4 && (!locked || at(0).reserved(A)==1)
                    : has(0,A) && at(0).reserved(FIBRE)==0 && (!locked || at(0).reserved(PRISM)==1),
                    "independent second part started "+label+" / "+at(0).status()+" glass "+at(0).reserved(FIBRE)
                    +" machine "+has(0,A)+" head "+head().status())) {done.run();return;}
            supplier(0).configure(SOUTH,null,0,0);
            supplier(1).configure(shared?null:SOUTH,null,0,0);
            test.when(()->has(0,A) && at(0).reserved(FIBRE)==4,150,()->{
                if (!check(has(0,A) && at(0).awaiting(X)==1 && at(0).reserved(FIBRE)==4 && box(2).isEmpty()
                        && at(0).reserved(PRISM)==0 && at(0).reserved(COPPER)==0,
                        "all four fibres ready while tagged bar is outstanding "+label+" / "+at(0).status())) {done.run();return;}
                box(0).clear();
                if (!check(supplier(0).port(UP).insert(X,false)==1,"machine returns tagged bar "+label)) {done.run();return;}
                test.when(()->at(0).awaiting(PRODUCT)==1,150,()->{
                    var parts=Containers.stacks(box(2));
                    if (!check(parts.equals(machineFirst?List.of(X,fibre):List.of(fibre,X)) && at(0).reserved(FIBRE)==0,
                            "four fibres and one tagged bar in pattern order "+label)) {done.run();return;}
                    box(2).clear();
                    if (!check(supplier(2).port(UP).insert(PRODUCT,false)==1,"one final return "+label)) {done.run();return;}
                    test.when(()->at(0).pending()==0 && count(PRODUCT)==n+1,150,()->{
                        if (!check(at(0).pending()==0 && count(PRODUCT)==n+1,"balanced "+label)) {done.run();return;}
                        test.later(12,()->round(n+1,done));
                    });
                });
            });
        });
    }

    private void cancel(Runnable done) {
        var input=at(1).port(UP);
        var id=install(2,List.of(X,FIBRE.withQuantity(4)),PRODUCT);
        if (!check(input.insert(A,false)==1 && input.insert(PRISM,false)==1 && input.insert(COPPER,false)==1
                && Crafting.request(at(2),id,1).startsWith("Queued"),"fund cancellation "+shared)) {done.run();return;}
        test.when(()->head().processingSteps()>=20,150,()->{
            if (!check(head().processingSteps()==20 && has(0,A) && Crafting.cancelJob(at(0)),
                    "cancel with both parts active "+shared)) {done.run();return;}
            box(0).clear();
            check(supplier(0).port(UP).insert(X,false)==1,"late machine return "+shared);
            test.when(()->head().processingSteps()==0 && count(FIBRE)==(shared?0:4),160,()->{
                int held=shared?1:0;
                check(at(0).pending()==0 && count(PRISM)==held && count(COPPER)==held && count(X)==1
                        && count(A)==0 && count(FIBRE)==(shared?0:4) && count(PRODUCT)==4
                        && head().processingSteps()==0 && box(2).isEmpty(),"only unspent ingredients refunded "+shared);
                done.run();
            });
        });
    }
}
