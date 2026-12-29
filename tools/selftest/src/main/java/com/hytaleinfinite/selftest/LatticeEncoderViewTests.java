package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hytaleinfinite.api.world.Blocks;
import org.joml.Vector3i;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeEncoderViewTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final String IRON="Ingredient_Bar_Iron",COPPER="Ingredient_Bar_Copper",VIEW="Lattice_View_Cell";
    private void check(boolean ok,String label) { test.expect(ok,"Lattice encoder views • "+label); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private void open(PretendPlayer p) {
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
    }

    void visit(PretendPlayer p,Runnable done) {
        String[] line={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Cell_Workbench"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],UP);
        p.stand(x+3.5,y+1,z+2.5);
        test.when(()->at(3)!=null && at(3).online(),160,()->{
            at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
            at(1).changed();
            test.later(8,()->prepare(p,done));
        });
    }
    void resume(PretendPlayer p,Runnable done) {
        p.stand(x+3.5,y+1,z+2.5);
        test.when(()->at(3)!=null && at(3).online(),160,()->{
            var ref=p.ref().getReference();
            var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
            bag.clear();
            open(p);
            test.later(8,()->{
                boolean full=true;
                for (int i=5;i<10;i++) full&=p.slots("Bay"+i).contains("1 "+VIEW);
                check(full && !at(3).result().isEmpty(),"five views and the output card persisted");
                p.click("Source");
            });
            test.later(14,()->p.click("Source"));
            test.later(20,()->{
                check(p.slots("Index").contains("5 "+COPPER) && !p.slots("Index").contains("7 "+IRON),
                    "saved filters apply after restart "+p.text("SourceText")+" "+p.slots("Index"));
                p.click("Bay7",0,false);
            });
            test.later(27,()->{
                check(p.slots("Bay7").getFirst().isEmpty() && p.slots("Bay8").contains("1 "+VIEW),"remove only the middle filter");
                p.dismiss();
                test.later(7,()->harvest(done));
            });
        });
    }

    private void harvest(Runnable done) {
        int a=x+3;
        var type=Blocks.type(world,a,y,z);
        var drops=type.getGathering().getBreaking();
        var store=world.getEntityStore().getStore();
        var encoded=at(3).result().getItemStack(ZERO);
        BlockHarvestUtils.naturallyRemoveBlock(new Vector3i(a,y,z),type,0,drops.getQuantity(),drops.getItemId(),
            drops.getDropListId(),0,Blocks.sectionRef(world,a,y,z),store,world.getChunkStore().getStore());
        // ScatterOnBreak queues the contents. Capture those entities before gravity
        // can carry them out of the test area during a long frame.
        var spawned=new LinkedHashMap<Ref<EntityStore>,ItemStack>();
        world.execute(()->recordDrops(spawned));
        test.later(2,()->{ verifyDrops(spawned,encoded); done.run(); });
    }
    private void recordDrops(Map<Ref<EntityStore>,ItemStack> spawned) {
        int a=x+3;
        var store=world.getEntityStore().getStore();
        var items=ItemComponent.getComponentType();
        var transforms=TransformComponent.getComponentType();
        store.forEachChunk(Query.and(items,transforms),(chunk,buffer)->{
            for (int i=0;i<chunk.size();i++) {
                var pos=chunk.getComponent(i,transforms).getPosition();
                if (Math.abs(pos.x-a-.5)<.9 && Math.abs(pos.z-z-.5)<.9 && Math.abs(pos.y-y)<1.5)
                    spawned.putIfAbsent(chunk.getReferenceTo(i),chunk.getComponent(i,items).getItemStack());
            }
        });
    }
    private void verifyDrops(Map<Ref<EntityStore>,ItemStack> spawned,ItemStack encoded) {
        recordDrops(spawned); // Include late arrivals, without counting the same drop twice.
        var store=world.getEntityStore().getStore();
        boolean intact=spawned.entrySet().stream().allMatch(entry->{
            var ref=entry.getKey();
            var item=ref.isValid() ? store.getComponent(ref,ItemComponent.getComponentType()) : null;
            return item!=null && entry.getValue().equals(item.getItemStack());
        });
        var held=spawned.values();
        check(intact && held.stream().filter(s->VIEW.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum()==4
            && held.stream().filter(s->"Lattice_Pattern_Terminal".equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum()==1
            && java.util.Collections.frequency(held,encoded)==1 && at(3)==null,
            "harvest returns all four filters and the pattern once "+held.stream().map(ItemStack::getItemId).toList());
    }

    private void prepare(PretendPlayer p,Runnable done) {
        var ref=p.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.clear();
        var bench=at(4);
        boolean loaded=true;
        for (short i=0;i<6;i++) {
            bench.bays().setItemStackForSlot(ZERO,new ItemStack(VIEW),false);
            bench.configure(UP,new ItemStack(COPPER),0,0);
            loaded&=CellWorkbench.apply(bench).startsWith("1 filter")
                && Containers.move(bench.bays(),ZERO,bag,i,1)==1;
        }
        var port=at(2).port(UP);
        check(loaded && port.insert(new ItemStack(IRON,7),false)==7 && port.insert(new ItemStack(COPPER,5),false)==5
            && port.insert(new ItemStack("Lattice_Blank_Pattern"),false)==1,"six paid views, two materials and one blank");
        open(p);
        test.later(10,()->p.click("Tab6"));
        test.later(35,()->{
            check(p.slots("Index").contains("7 "+IRON) && p.slots("Index").contains("5 "+COPPER),"all stock initially visible "+p.text("SourceText")+" "+p.slots("Index"));
            p.click("Storage",0,false);
        });
        test.later(42,()->{
            check(!p.slots("Index").contains("7 "+IRON) && p.slots("Index").contains("5 "+COPPER)
                && p.seen().contains("#Bay5") && p.slots("Bay5").contains("1 "+VIEW),"View Cell filters the encoder "+p.text("Reply")+" "+p.slots("Index"));
        });
        for (int i=1;i<6;i++) {
            int slot=i;
            test.later(42+5*i,()->p.click("Storage",slot,false));
        }
        test.later(74,()->{
            check(p.seen().contains("#Bay9") && p.slots("Bay9").contains("1 "+VIEW) && Containers.stacks(bag).size()==1
                && at(3).bays().isEmpty() && p.text("Reply").contains("full"),"five accepted, extra cell stays in hand "+p.text("Reply"));
            p.dismiss();
            test.later(6,()->{
                check(Crafting.encodeProcess(at(3),List.of(new ItemStack(IRON)),List.of(new ItemStack(COPPER)))
                    && !at(3).result().isEmpty() && at(3).bays().isEmpty(),"automatic refill still uses a hidden blank");
                open(p);
                test.later(8,()->{
                    check(p.text("SourceText").equals("Custom") && p.slots("Bay5").contains("1 "+VIEW) && p.slots("Bay9").contains("1 "+VIEW)
                        && p.seen().contains("#Bay9"),"all five alongside the new processing pattern "+p.text("SourceText"));
                    p.dismiss();
                    test.later(6,done);
                });
            });
        });
    }
}
