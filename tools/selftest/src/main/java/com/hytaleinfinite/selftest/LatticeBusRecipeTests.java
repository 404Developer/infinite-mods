package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Power;
import static com.hytaleinfinite.api.world.Direction.*;

/** The same recipe, bill and output whether the ingredients are in a drive or a connected chest. */
record LatticeBusRecipeTests(SelfTest test,World world,int x,int y,int z) {
    private static final String RECIPE="Lattice_Cut_Facade_Rock_Stone";
    private static final ItemStack ANCHOR=new ItemStack("Lattice_Cable_Anchor"),STONE=new ItemStack("Rock_Stone"),
        COVER=new ItemStack("Lattice_Facade_Tile_Rock_Stone");
    private static final short ZERO=0;
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private Device other() { return Device.at(world,x+5,y,z+1); }
    private ItemPort chest() { return ItemLookup.find(world,x+4,y,z+1,UP); }
    private int stock(ItemStack item) {
        var seen=chest().extract(64,item::isStackableWith,true);
        return ItemStack.isEmpty(seen) ? 0 : seen.getQuantity();
    }
    private void check(boolean pass,String what) { test.expect(pass,"Lattice bus recipes • "+what); }
    void visit(PretendPlayer p,Runnable done) {
        var types=new String[]{"Energy_Cell","Drive","Crafting_Terminal","Interface","Storage_Bus","Smart_Cable"};
        for(int i=0;i<types.length;i++) test.place(x+i,y,z,"Lattice_"+types[i],UP);
        test.place(x+1,y,z+1,"Lattice_Wireless_Access_Point",UP);
        test.place(x+4,y,z+1,"Lattice_Sky_Stone_Chest",UP);
        test.place(x+5,y,z+1,"Lattice_Storage_Bus",UP);
        test.later(12,()->{
            EnergyLookup.find(world,x,y,z,UP).insert(25000,false);
            at(4).configure(SOUTH,null,0,0);
            other().configure(WEST,null,0,0);
            test.when(()->at(2).online() && at(4).online() && other().online(),150,()->browse(p,done));
        });
    }
    private void browse(PretendPlayer p,Runnable done) {
        check(at(2).online() && at(4).online() && other().online() && at(1).bays().isEmpty(),"two buses, one chest and no fitted cell");
        check(chest().insert(ANCHOR.withQuantity(8),false)==8 && chest().insert(STONE.withQuantity(2),false)==2,"supply two batches");
        p.stand(x+2.5,y+1,z+2.5);
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+2,y,z)));
        test.later(8,()->p.click("ChooseRecipe"));
        test.later(16,()->p.type("Search","Stone Facade"));
        test.later(24,()->p.click("ReadyFilter"));
        test.later(32,()->{
            check(p.text("RecipeName0").equals("Stone Facade") && p.text("RecipeCount0").contains("Ready"),"browser lists the chest recipe as ready");
            p.click("Pick0");
        });
        test.later(40,()->{
            check(p.text("Have0").equals("8 / 4") && p.text("Have1").equals("2 / 1")
                && p.text("ActionText").equals("Craft once"),"bill counts each stack once "+p.text("Have0")+" "+p.text("Have1"));
            p.click("Action");
        });
        test.later(48,()->{
            check(p.text("BrowseStockText").equals("Show in storage") && stock(COVER)==4
                && stock(ANCHOR)==4 && stock(STONE)==1,"pay for one batch in the external chest "+p.text("Reply"));
            p.click("BrowseStock");
        });
        test.later(56,()->{
            check(p.slots("Index").contains("4 "+COVER.getItemId()),"show the four chest results in storage");
            p.dismiss();
            test.later(6,()->exercise(p,done));
        });
    }
    private ItemContainer inventory() {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,x+4,y,z+1).getItemContainer();
    }
    private void access(int mode) { at(4).access(mode,false); other().access(mode,false); }
    private long energy() { return at(2).network().power().stored(); }
    private int drive(ItemStack key) { return CellContents.read(at(1).bays().getItemStack(ZERO)).count(key); }
    private void exercise(PretendPlayer p,Runnable done) {
        var box=inventory();
        box.clear();
        box.setItemStackForSlot(ZERO,ANCHOR.withQuantity(4),false);
        box.setItemStackForSlot((short)1,STONE,false);
        long before=energy();
        access(1);
        check(!Crafting.craft(at(2),RECIPE).isEmpty() && stock(ANCHOR)==4 && stock(STONE)==1
            && stock(COVER)==0 && energy()==before,"insert-only chest supplies nothing and costs nothing");
        access(2);
        check(!Crafting.craft(at(2),RECIPE).isEmpty() && stock(ANCHOR)==4 && stock(STONE)==1
            && stock(COVER)==0 && energy()==before,"extract-only chest needs an output destination");
        access(0);
        at(4).configure(SOUTH,ANCHOR,0,0);
        other().configure(WEST,ANCHOR,0,0);
        check(!Crafting.craft(at(2),RECIPE).isEmpty() && stock(ANCHOR)==4 && stock(STONE)==1
            && stock(COVER)==0 && energy()==before,"filtered-out Stone cannot be spent");
        at(4).configure(SOUTH,null,0,0);
        other().configure(WEST,null,0,0);
        box.setItemStackForSlot(ZERO,ANCHOR.withQuantity(5),false);
        box.setItemStackForSlot((short)1,STONE.withQuantity(2),false);
        for (short i=2;i<box.getCapacity();i++) box.setItemStackForSlot(i,new ItemStack("Ingredient_Bar_Iron"),false);
        int[] writes={0};
        var listener=box.registerChangeEvent(event->writes[0]++);
        String blocked=Crafting.craft(at(2),RECIPE);
        listener.unregister();
        check(!blocked.isEmpty() && stock(ANCHOR)==5 && stock(STONE)==2 && stock(COVER)==0
            && writes[0]==0 && energy()==before,"full chest rejects before changing any stack or power "+blocked);
        box.setItemStackForSlot(ZERO,ANCHOR.withQuantity(4),false);
        String result=Crafting.craft(at(2),RECIPE);
        check(result.isEmpty() && stock(COVER)==4 && stock(ANCHOR)==0 && stock(STONE)==1
            && before-energy()==Power.operatingCost(20),"last ingredient frees a slot for the product, one fee "+(before-energy())+" "+result);
        box.clear();
        var log=new ItemStack("Wood_Oak_Trunk");
        var bench=new ItemStack("Bench_WorkBench");
        var recipe=MachineRecipes.automatic(BenchType.Crafting).stream()
            .filter(r->r.getOutputs()!=null && r.getOutputs().length>0 && bench.getItemId().equals(r.getOutputs()[0].getItemId()))
            .findFirst().orElseThrow();
        chest().insert(log.withQuantity(4),false);
        chest().insert(STONE.withQuantity(4),false);
        var built=Crafting.craft(at(2),recipe.getId());
        check(built.isEmpty() && stock(log)==0 && stock(STONE)==1 && stock(bench)==1,
            "native Workbench uses four Oak Trunks and three Stone "+built+" "+stock(log)+"/"+stock(STONE)+"/"+stock(bench));
        box.clear();
        box.setItemStackForSlot(ZERO,ANCHOR.withQuantity(8),false);
        box.setItemStackForSlot((short)1,STONE.withQuantity(2),false);
        interrupted(p,done);
    }
    private void interrupted(PretendPlayer p,Runnable done) {
        var actor=p.ref().getReference();
        var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var saved=new ItemStack[bag.getCapacity()];
        for (short i=0;i<saved.length;i++) saved[i]=bag.getItemStack(i);
        bag.clear();
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+2,y,z)));
        test.later(8,()->p.click("ChooseRecipe"));
        test.later(16,()->p.type("Search","Stone Facade"));
        test.later(24,()->p.click("Pick0"));
        test.later(32,()->{
            long[] charged={-1};
            long[] returnedAt={-1};
            var refund=bag.registerChangeEvent(event->{ if (returnedAt[0]<0) returnedAt[0]=energy(); });
            var listener=inventory().registerChangeEvent(event->{
                if (charged[0]<0) { charged[0]=energy(); access(1); }
            });
            p.click("Action");
            test.later(6,()->{
                listener.unregister();
                access(0);
                refund.unregister();
                check(charged[0]>=0 && stock(ANCHOR)==4 && stock(STONE)==2 && stock(COVER)==0
                    && Containers.stacks(bag).equals(java.util.List.of(ANCHOR.withQuantity(4))) && p.text("Reply").contains("pack"),
                    "lost access mid-payment returns just the paid anchors "+p.text("Reply"));
                check(charged[0]>=0 && returnedAt[0]-charged[0]==Power.operatingCost(20),
                    "interrupted craft refunds one fee "+(returnedAt[0]-charged[0]));
                bag.clear();
                partial(p,bag,saved,done);
            });
        });
    }
    private void partial(PretendPlayer p,ItemContainer bag,ItemStack[] saved,Runnable done) {
        // Let the chest take two, then detach the overflow cell before the
        // transaction can commit the other two. Inputs must stay spent.
        var box=inventory();
        int cap=COVER.getItem().getMaxStack();
        box.setItemStackForSlot(ZERO,ANCHOR.withQuantity(8),false);
        box.setItemStackForSlot((short)1,STONE.withQuantity(2),false);
        box.setItemStackForSlot((short)2,COVER.withQuantity(cap-2),false);
        for (short i=3;i<box.getCapacity();i++) box.setItemStackForSlot(i,new ItemStack("Ingredient_Bar_Iron"),false);
        at(1).priority(-10);
        at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        var listener=box.registerChangeEvent(event->{
            if (box.getItemStack((short)2).getQuantity()==cap) at(1).bays().clear();
        });
        p.click("Action");
        test.later(8,()->{
            listener.unregister();
            check(at(1).bays().isEmpty() && box.getItemStack((short)2).getQuantity()==cap && stock(ANCHOR)==4 && stock(STONE)==1
                && Containers.stacks(bag).equals(java.util.List.of(COVER.withQuantity(2))) && p.text("Reply").contains("pack"),
                "partial output sends only the two remaining covers to the pack "+p.text("Reply"));
            p.dismiss();
            test.later(6,()->gridReturns(p,bag,()->{
                bag.clear();
                for (short i=0;i<saved.length;i++) if (!ItemStack.isEmpty(saved[i])) bag.setItemStackForSlot(i,saved[i],false);
                mixed(done);
            }));
        });
    }

    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron"),FILLER=new ItemStack("Lattice_Item_Cell_1K");
    private int count(ItemContainer container,ItemStack key) {
        return Containers.stacks(container).stream().filter(key::isStackableWith).mapToInt(ItemStack::getQuantity).sum();
    }
    private void resetGrid(ItemContainer bag,boolean full) {
        bag.clear();
        if (full) for (short i=0;i<bag.getCapacity();i++) bag.setItemStackForSlot(i,FILLER,false);
        at(1).bays().clear();
        inventory().clear();
        access(0);
        var tray=at(2).craftingGrid();
        tray.clear();
        tray.setItemStackForSlot((short)8,IRON.withQuantity(6),false);
        at(2).changed();
        chest().insert(ANCHOR.withQuantity(8),false);
        chest().insert(STONE.withQuantity(2),false);
    }
    // Re-select the recipe for each trial. A tray containing only iron
    // can itself preview another recipe before the scheduled click arrives.
    private void fill(PretendPlayer p,ItemContainer bag,int trial,boolean full,Runnable setup,Runnable verify) {
        int start=trial*44;
        test.later(start+3,()->{
            resetGrid(bag,full);
            setup.run();
            p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+2,y,z)));
        });
        test.later(start+9,()->p.click("ChooseRecipe"));
        test.later(start+15,()->p.type("Search","Stone Facade"));
        test.later(start+21,()->p.click("Pick0"));
        test.later(start+27,()->p.click("ExtraTools"));
        test.later(start+33,()->{
            check(p.text("TrafficText").equals("Fill crafting grid"),"select recipe from full controls "+trial);
            p.click("Traffic");
        });
        test.later(start+39,()->{
            verify.run();
            p.dismiss();
        });
    }

    private void gridReturns(PretendPlayer p,ItemContainer bag,Runnable done) {
        var tray=at(2).craftingGrid();
        var box=inventory();
        fill(p,bag,0,true,()->{},()->
            check(stock(IRON)==6 && stock(ANCHOR)==4 && stock(STONE)==1 && count(tray,IRON)==0
                && count(tray,ANCHOR)==4 && count(tray,STONE)==1 && count(bag,FILLER)==bag.getCapacity(),
                "unused grid stack goes to the only chest with a full pack "+p.text("Reply")));
        fill(p,bag,1,false,()->{
            int cap=IRON.getItem().getMaxStack();
            box.setItemStackForSlot((short)2,IRON.withQuantity(cap-2),false);
            for (short i=3;i<box.getCapacity();i++) box.setItemStackForSlot(i,FILLER,false);
        },()->check(count(box,IRON)==IRON.getItem().getMaxStack() && count(bag,IRON)==4 && count(tray,IRON)==0
                && count(tray,ANCHOR)==4 && stock(ANCHOR)==4 && stock(STONE)==1,
                "two buses share two free places and only four leftovers go to the pack "+p.text("Reply")));
        fill(p,bag,2,true,()->{
            box.setItemStackForSlot(ZERO,ANCHOR.withQuantity(4),false);
            for (short i=2;i<box.getCapacity();i++) box.setItemStackForSlot(i,FILLER,false);
        },()->check(stock(IRON)==6 && stock(ANCHOR)==0 && stock(STONE)==1 && count(tray,ANCHOR)==4 && count(tray,STONE)==1,
                "paying the last four anchors frees the only slot for the displaced stack "+p.text("Reply")));
        fill(p,bag,3,false,()->{
            at(1).priority(-10);
            at(1).bays().setItemStackForSlot(ZERO,FILLER,false);
        },()->check(drive(IRON)==0 && stock(IRON)==6 && count(bag,IRON)==0 && count(tray,IRON)==0,
                "higher priority bus receives grid returns before a Drive"));
        fill(p,bag,4,false,()->access(2),()->check(stock(IRON)==0 && count(bag,IRON)==6
                && count(tray,ANCHOR)==4 && count(tray,STONE)==1,"extract-only bus supplies materials but rejects returns"));
        int[] writes={0};
        Runnable[] unlink={null};
        fill(p,bag,5,true,()->{
            access(2);
            unlink[0]=box.registerChangeEvent(e->writes[0]++)::unregister;
        },()->{
            unlink[0].run();
            check(writes[0]==0 && stock(IRON)==0 && stock(ANCHOR)==8 && stock(STONE)==2 && count(tray,IRON)==6
                && count(tray,ANCHOR)==0 && count(tray,STONE)==0 && p.text("Reply").contains("room"),
                "no return destination refuses before touching the external inventory "+writes[0]+" writes");
        });
        fill(p,bag,6,false,()->{
            unlink[0]=box.registerChangeEvent(e->access(2))::unregister;
        },()->{
            unlink[0].run();
            check(stock(IRON)==0 && count(bag,IRON)==6 && count(tray,ANCHOR)==4 && count(tray,STONE)==1
                && stock(ANCHOR)==4 && stock(STONE)==1,"bus closes for returns after payment, player receives all six");
        });
        test.later(7*44,()->{
            tray.clear();
            at(2).changed();
            done.run();
        });
    }
    private void mixed(Runnable done) {
        inventory().clear();
        access(1);
        at(1).priority(10);
        at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        var bank=at(3).port(UP);
        check(bank.insert(ANCHOR.withQuantity(6),false)==6 && bank.insert(STONE.withQuantity(2),false)==2
            && drive(ANCHOR)==6 && drive(STONE)==2,"stock the higher-priority cell");
        access(0);
        at(4).priority(-10);
        other().priority(-10);
        chest().insert(ANCHOR.withQuantity(2),false);
        chest().insert(STONE,false);
        long before=energy();
        String result=Crafting.craft(at(2),RECIPE);
        check(result.isEmpty() && stock(ANCHOR)==0 && stock(STONE)==0 && stock(COVER)==0 && drive(COVER)==4
            && drive(ANCHOR)==4 && drive(STONE)==2 && before-energy()==Power.operatingCost(20),
            "split payment empties lower priority first and stores in the Drive "+result);
        var wireless=Device.at(world,x+1,y,z+1);
        access(2);
        chest().insert(ANCHOR.withQuantity(4),false);
        chest().insert(STONE,false);
        check(wireless.online() && Crafting.craft(wireless,RECIPE).isEmpty() && stock(ANCHOR)==0 && stock(STONE)==0
            && stock(COVER)==0 && drive(ANCHOR)==4 && drive(STONE)==2 && drive(COVER)==8,
            "wireless endpoint can spend from an extract-only chest with a writable Drive");
        inventory().clear();
        at(1).bays().clear();
        Blocks.place(world,x+1,y,z+1,"air",UP);
        for(int i=0;i<6;i++) Blocks.place(world,x+i,y,z,"air",UP);
        Blocks.place(world,x+4,y,z+1,"air",UP);
        Blocks.place(world,x+5,y,z+1,"air",UP);
        test.later(6,done);
    }
}
