package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.PatternDispatch;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.lattice.PatternDispatch.Lock.*;
import static com.hytaleinfinite.lattice.PatternDispatch.Result.*;

/** A machine with single-item slots, first empty, then freeing one slot per visit.
 * Two variants share a base ID. The last input must stay behind the third one. */
record LatticeOrderedInputsTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack A=new ItemStack("Lattice_Survey_Compass").withMetadata("Lot",Codec.INTEGER,21);
    private static final ItemStack B=new ItemStack("Lattice_Survey_Compass").withMetadata("Lot",Codec.INTEGER,22);
    private static final List<ItemStack> ORDER=List.of(A,A,B,A);
    private static final ItemStack PRODUCT=new ItemStack("Lattice_Prism_Dust"), STOP=new ItemStack("Rock_Stone");
    private static final short ZERO=0;

    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice ordered inputs • "+label); }
    private Device at(int dx) { return Device.at(world,x+dx,y,z); }
    private ItemContainer chest() {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,x+3,y,z+1).getItemContainer();
    }
    private boolean paid() {
        try (var stock=at(1).beginCellTransaction()) { return stock.count(A)==0 && stock.count(B)==0; }
    }
    private long products() {
        try (var stock=at(1).beginCellTransaction()) { return stock.count(PRODUCT); }
    }
    private boolean stock() {
        try (var stock=at(1).beginCellTransaction()) {
            return stock.insert(A,3)==3 && stock.insert(B,1)==1 && stock.commit();
        }
    }
    private String slots() {
        var items=chest();
        StringBuilder result=new StringBuilder();
        for (short i=0;i<4;i++) {
            var stack=items.getItemStack(i);
            result.append(A.equals(stack) ? 'A' : B.equals(stack) ? 'B' : STOP.equals(stack) ? '#' : ItemStack.isEmpty(stack) ? '-' : '?');
        }
        return result.toString();
    }

    void run(boolean resume,Runnable done) {
        if (!resume) {
            String[] line={"Creative_Energy_Cell","Drive","Pattern_Terminal","Pattern_Provider","Crafting_Storage_4K","Crafting_Terminal"};
            for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],UP);
            test.place(x+3,y,z+1,"Lattice_Sky_Stone_Chest",UP);
        }
        test.when(()->at(5)!=null && at(5).online() && at(3)!=null && at(3).online(),120,()->{
            if (!check(at(5)!=null && at(5).online() && at(3)!=null && at(3).online(),"provider and CPU loaded")) done.run();
            else if (resume) release(true,1,done);
            else start(done);
        });
    }

    private void start(Runnable done) {
        at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_4K"),false);
        at(1).changed();
        var writer=at(2);
        var provider=at(3);
        provider.access(1,false);
        provider.configure(SOUTH,null,0,0);
        writer.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
        if (!check(A.getItem().getMaxStack()==1 && Crafting.encodeProcess(writer,ORDER,List.of(PRODUCT))
                && Containers.move(writer.result(),ZERO,provider.bays(),ZERO,1)==1,"encode A A B A for one result")) {
            done.run();
            return;
        }
        provider.changed();
        check(stock() && PatternDispatch.send(provider,0,true)==READY && chest().isEmpty() && !paid(),
            "preview leaves all four inputs in storage");
        check(PatternDispatch.send(provider,0,false)==SENT && slots().equals("AABA") && paid()
            && PatternDispatch.lock(provider)==OPEN,"one open chest receives A A B A, saw "+slots());
        chest().clear();
        for (short i=1;i<chest().getCapacity();i++) chest().setItemStackForSlot(i,STOP,false);
        // One counted input can also span multiple physical stacks. Open all
        // three slots at once and check the tail stays behind both remaining A.
        writer.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
        check(Crafting.encodeProcess(writer,List.of(A.withQuantity(3),B),List.of(PRODUCT))
            && Containers.move(writer.result(),ZERO,provider.bays(),(short)1,1)==1,"encode 3A then B");
        provider.changed();
        if (!check(stock() && PatternDispatch.send(provider,1,false)==SENT && slots().equals("A###") && paid(),
                "counted input fills only one slot")) { done.run(); return; }
        for (short i=1;i<4;i++) chest().removeItemStackFromSlot(i);
        test.when(()->PatternDispatch.lock(provider)==OPEN,100,()->{
            check(slots().equals("AAAB") && paid(),"counted input expected AAAB, saw "+slots());
            provider.bays().removeItemStackFromSlot((short)1);
            provider.changed();
            for (short i=1;i<4;i++) chest().setItemStackForSlot(i,STOP,false);
            chest().removeItemStackFromSlot(ZERO);
            partial(done);
        });
    }

    private void partial(Runnable done) {
        if (!check(stock() && PatternDispatch.send(at(3),0,false)==SENT && slots().equals("A###") && paid(),
                "one free slot takes only the first input, saw "+slots())) { done.run(); return; }
        release(false,1,done);
    }

    private void release(boolean cpu,int next,Runnable done) {
        String mode=cpu ? "CPU" : "direct";
        var provider=at(3);
        check(PatternDispatch.lock(provider)==DELIVERING && PatternDispatch.send(provider,0,true)==LOCKED && paid()
            && (!cpu || at(4).awaiting(PRODUCT)==1),mode+" holds the paid shipment before slot "+(next+1));
        chest().removeItemStackFromSlot((short)next);
        test.when(()->!ItemStack.isEmpty(chest().getItemStack((short)next)),100,()->{
            var expected="AABA".substring(0,next+1)+"#".repeat(3-next);
            check(slots().equals(expected),mode+" expected "+expected+", saw "+slots());
            if (next<3) { release(cpu,next+1,done); return; }
            check(PatternDispatch.lock(provider)==OPEN && paid() && products()==0
                && Containers.stacks(chest()).size()==chest().getCapacity(),mode+" unlocks after the fourth item with no output yet");
            chest().clear();
            if (cpu) {
                check(provider.port(UP).insert(PRODUCT,false)==1,"machine returns one product");
                test.when(()->at(4).pending()==0 && products()==1,100,()->{
                    check(products()==1 && at(4).pending()==0 && paid() && chest().isEmpty(),"exactly one receipt and no duplicate input");
                    localBuffer(done);
                });
            } else {
                for (short i=1;i<chest().getCapacity();i++) chest().setItemStackForSlot(i,STOP,false);
                var id=provider.bays().getItemStack(ZERO).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
                check(stock() && Crafting.request(at(5),id,1).startsWith("Queued"),"ask the CPU for the same recipe");
                test.when(()->at(4).awaiting(PRODUCT)>0,120,()->{
                    check(at(4).awaiting(PRODUCT)==1 && slots().equals("A###") && paid() && PatternDispatch.lock(provider)==DELIVERING,
                        "leave the CPU waiting after the first item, saw "+slots());
                    done.run();
                });
            }
        });
    }

    private void localBuffer(Runnable done) {
        var provider=at(3);
        provider.access(1,true);
        test.place(x+3,y,z+1,"air",UP);
        test.place(x+3,y,z+1,"Lattice_Interface",UP);
        test.when(()->buffer()!=null && buffer().online() && provider.online(),120,()->{
            var target=buffer();
            if (!check(target!=null && target.online() && target.network()==provider.network(),"Interface shares the provider's grid")) {
                done.run();
                return;
            }
            target.configure(UP,null,0,1);
            for (int i=1;i<9;i++) target.stockSlot(i).insert(STOP,false);
            var out=stock() ? PatternDispatch.send(provider,0,false) : null;
            if (!check(out==SENT && PatternDispatch.lock(provider)==DELIVERING && paid()
                    && A.equals(target.stockSlot(0).extract(1,s->true,true)),"send to a local-only Interface, saw "+out)) {
                done.run();
                return;
            }
            // Empty the slots first. A serviced Interface can return its own contents to storage.
            for (int i=0;i<9;i++) target.stockSlot(i).extract(1,s->true,false);
            target.configure(UP,null,0,0);
            test.later(24,()->{
                check(paid() && PatternDispatch.lock(provider)==DELIVERING,"switching to direct storage cannot feed the provider's own cells");
                target.configure(UP,null,0,1);
                test.when(()->PatternDispatch.lock(provider)==OPEN,80,()->{
                    boolean exact=PatternDispatch.lock(provider)==OPEN && paid();
                    for (int i=0;i<9;i++) {
                        var actual=target.stockSlot(i).extract(1,s->true,true);
                        exact&=i<3 ? ORDER.get(i+1).equals(actual) : ItemStack.isEmpty(actual);
                    }
                    if (check(exact,"local-only Interface accepts remaining A B A and releases the provider")) mixed(done);
                    else done.run();
                });
            });
        });
    }

    private void mixed(Runnable done) {
        var target=buffer();
        for (int i=0;i<9;i++) {
            target.stockSlot(i).extract(1,s->true,false);
            if (i>=2) target.stockSlot(i).insert(STOP,false);
        }
        var drive=at(1);
        drive.bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_64K"),false);
        drive.changed();
        var writer=at(2);
        var provider=at(3);
        writer.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
        check(Crafting.encodeProcess(writer,List.of(A,Crafting.fluidSample("Water",12000),Crafting.fluidSample("Water",8250)),
            List.of(PRODUCT)) && Containers.move(writer.result(),ZERO,provider.bays(),(short)1,1)==1,"encode one item and two water inputs");
        provider.changed();
        try (var stock=drive.beginCellTransaction()) {
            check(stock.insert(A,1)==1 && stock.fill("Water",20250)==20250 && stock.commit(),"fund one item and 20,250 mB");
        }
        var result=PatternDispatch.send(provider,1,false);
        check(result==SENT && PatternDispatch.lock(provider)==DELIVERING && paid()
            && A.equals(target.stockSlot(0).extract(1,s->true,true)) && target.fluidPort(UP).extract("Water",30000,true)==16000,
            "one item and 16,000 mB fill the two free slots, saw "+result);
        target.stockSlot(2).extract(1,s->true,false);
        test.when(()->PatternDispatch.lock(provider)==OPEN,100,()->{
            try (var stock=drive.beginCellTransaction()) {
                check(PatternDispatch.lock(provider)==OPEN && stock.volume("Water")==0 && stock.count(A)==0
                    && target.fluidPort(UP).extract("Water",30000,false)==20250
                    && A.equals(target.stockSlot(0).extract(1,s->true,true)),"only the remaining 4,250 mB go to the next slot");
            }
            done.run();
        });
    }

    private Device buffer() { return Device.at(world,x+3,y,z+1); }
}
