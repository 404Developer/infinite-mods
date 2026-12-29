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
import com.hytaleinfinite.lattice.CraftingEstimate;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Two interleaved orders sharing one output. An idle machine must not win
 * every batch just because the previous batch finished before the next one. */
record LatticeProviderTurnTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack A=new ItemStack("Lattice_Survey_Compass").withMetadata("Lot",Codec.INTEGER,705);
    private static final ItemStack B=new ItemStack("Lattice_Survey_Compass").withMetadata("Lot",Codec.INTEGER,706);
    private static final ItemStack PRODUCT=new ItemStack("Lattice_Prism_Dust");
    private static final short ZERO=0;
    private boolean check(boolean ok,String msg) {return test.expect(ok,"Lattice provider turns • "+msg);}
    private Device at(int dx) {return Device.at(world,x+dx,y,z);}
    private Device supplier(int n) {return Device.at(world,x+n-1,y,z+1);}
    private ItemContainer box(int n) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,x+n-1,y,z+2).getItemContainer();
    }
    private boolean put(int dx,int dz,String kind) {
        return Blocks.place(world,x+dx,y,z+dz,"Lattice_"+kind,UP);
    }
    private boolean paid(int n) {
        try(var c=at(-1).beginCellTransaction()) {
            return c.count(PRODUCT)==n && c.count(A)==0 && c.count(B)==0;
        }
    }
    void run(Runnable done) {
        boolean built=put(-2,0,"Creative_Energy_Cell") && put(-1,0,"Drive") && put(0,0,"Crafting_Storage_4K")
            && put(1,0,"Interface") && put(2,0,"Pattern_Terminal");
        for (int i=-1;i<=1;i++) built&=put(i,1,"Pattern_Provider") && put(i,2,"Sky_Stone_Chest");
        if (!check(built,"three receivers")) {done.run();return;}
        at(-1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_4K"),false);
        at(-1).changed();
        at(1).configure(UP,null,0,0);
        for (int i=0;i<3;i++) {
            supplier(i).configure(SOUTH,null,4,0);
            supplier(i).priority(3-i);
        }
        test.when(()->at(2).online() && supplier(2).online(),220,()->{
            for (var tag:List.of(A,B)) {
                at(2).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
                if (!check(Crafting.encodeProcess(at(2),List.of(tag),List.of(PRODUCT)),"encode "+(tag==A?"A":"B"))) {done.run();return;}
                var card=at(2).result().getItemStack(ZERO);
                at(2).result().clear();
                at(2).changed();
                for(int i=0;i<3;i++) {
                    supplier(i).bays().setItemStackForSlot((short)(tag==A?0:1),card,false);
                    supplier(i).changed();
                }
            }
            var recipes=Crafting.ordersFor(at(2),PRODUCT);
            if (!check(recipes.size()==2,"six cards offer two recipes")) {done.run();return;}
            run(0,recipes,done);
        });
    }

    private void run(int i,List<String> recipes,Runnable done) {
        if (i==18) {
            check(paid(i) && at(0).pending()==0,"eighteen receipts, no extra stock");
            done.run();
            return;
        }
        // On the seventh A order, switch off the next provider. Switch it
        // back on in time for B, whose rotation must be unaffected.
        if (i==12) supplier(0).configure(SOUTH,null,1,0);
        if (i==13) supplier(0).configure(SOUTH,null,4,0);
        int variant=i%2;
        var key=variant==0?A:B;
        String id=recipes.get(variant);
        var outlet=at(1).port(UP);
        boolean ready=outlet.insert(key,false)==1;
        for (int j=0;j<=i%3;j++) {
            var preview=CraftingEstimate.preview(at(2),id,1,false,0);
            ready&=preview!=null && preview.ready();
        }
        if (!check(ready && Crafting.request(at(2),id,1).startsWith("Queued"),"fund one after previews "+i)) {done.run();return;}
        test.when(()->at(0).awaiting(PRODUCT)==1,160,()->{
            // Continue with 2 after skipping 0 and using 1. A newly available
            // provider does not get to jump back to the front.
            int n=variant==0 && i>=12 ? (i/2+1)%3 : i/2%3;
            var items=Containers.stacks(box(n));
            boolean exact=items.equals(List.of(key));
            for (int j=0;j<3;j++) if (j!=n) exact&=box(j).isEmpty();
            if (!check(exact,(key==A?"A":"B")+" handoff "+(i/2+1)+" to provider "+n)) {done.run();return;}
            box(n).clear();
            check(supplier(n).port(UP).insert(PRODUCT,false)==1,"strict return "+i);
            test.when(()->at(0).pending()==0 && paid(i+1),160,()->{
                if (!check(paid(i+1),"exact balance "+(i+1))) {done.run();return;}
                test.later(2,()->run(i+1,recipes,done));
            });
        });
    }
}
