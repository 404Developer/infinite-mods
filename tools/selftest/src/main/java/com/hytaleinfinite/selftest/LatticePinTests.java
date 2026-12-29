package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hytaleinfinite.api.world.Blocks;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import java.util.HashSet;

record LatticePinTests(SelfTest test,World world,int x,int y,int z) {
    private static final String IRON="Ingredient_Bar_Iron";
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice pins • "+label); }
    private Device at(int dx) { return Device.at(world,x+dx,y,z); }
    private static ItemStack bar(int i) { return new ItemStack(IRON,i).withMetadata("Variant",Codec.INTEGER,i); }
    private CellContents stored() { return CellContents.read(at(1).bays().getItemStack((short)0)); }
    private void open(PretendPlayer player,int dx) {
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+dx,y,z)));
    }

    void visit(PretendPlayer player,Runnable done) {
        // Stand on the terminal. Two blocks south the cost rig's Interface
        // occupies head height and can kill the visitor during a long session.
        check(Blocks.type(world,x+3,y+1,z)==BlockType.EMPTY && Blocks.type(world,x+3,y+2,z)==BlockType.EMPTY,
            "standing space above the terminal is clear at feet and head height");
        player.stand(x+3.5,y+1,z+.5);
        var parts=new String[]{"Creative_Energy_Cell","Drive","Interface","Terminal","Crafting_Terminal","Storage_Bus","Storage_Bus"};
        for (int i=0;i<parts.length;i++) test.place(x+i,y,z,"Lattice_"+parts[i],Direction.UP);
        test.place(x+5,y-1,z,"Lattice_Sky_Stone_Chest",Direction.UP);
        test.place(x+6,y-1,z,"Lattice_Sky_Stone_Tank",Direction.UP);
        test.later(8,()->{
            for (int i=5;i<=6;i++) {
                at(i).configure(Direction.DOWN,null,0,0);
                at(i).priority(-30);
                at(i).access(2,false);
            }
        });
        test.later(20,()->{
            if (!check(at(3)!=null && at(3).online(),"powered terminal")) { done.run(); return; }
            at(1).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            at(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
            at(1).changed();
            var port=at(2).port(Direction.UP);
            var tank=FluidLookup.find(world,x+2,y,z,Direction.UP);
            boolean filled=tank!=null && tank.insert("Water",3500,false)==3500;
            for (int i=1;i<=40;i++) filled&=port.insert(bar(i),false)==i;
            if (!check(filled,"forty variants and 3500 mB")) { done.run(); return; }
            open(player,5);
            test.later(5,()->{
                check(player.text("Detail").startsWith("Attached to ") && player.text("Detail").contains("Chest"),
                    "Storage Bus identifies the physical chest ("+player.text("Detail")+")");
                player.dismiss();
                test.later(4,()->{
                    open(player,3);
                    searchTabs(player,()->browse(player,()->tryPins(player,done)));
                });
            });
        });
    }

    private void searchTabs(PretendPlayer player,Runnable done) {
        String filter="*ingredient_bar_copper";
        test.later(6,()->player.type("Search",filter));
        test.later(12,()->player.click("Source"));
        test.later(18,()->{
            check(player.text("Search").isEmpty() && player.slots("Index").contains("3500 Infinite_Canister_Water"),
                "an item search never hides the reservoir");
            player.type("Search","water");
        });
        test.later(24,()->player.click("Tab0"));
        test.later(30,()->{
            check(filter.equals(player.text("Search")),"the item tab remembers Copper independently");
            player.type("Search","");
        });
        test.later(36,player::dismiss);
        test.later(42,()->open(player,4));
        test.later(48,()->{
            check(player.text("Search").isEmpty(),"cleared item filter stays cleared on a crafting terminal");
            player.click("Tab1");
        });
        test.later(54,()->{
            check(player.text("Search").equals("water") && player.slots("Index").contains("3500 Infinite_Canister_Water"),
                "only the liquid tab remembers Water");
            player.type("Search","");
        });
        test.later(60,player::dismiss);
        test.later(66,()->{open(player,3);done.run();});
    }

    private void browse(PretendPlayer player,Runnable done) {
        test.later(6,()->player.click("Options"));
        test.later(12,()->player.click("LargeCounts"));
        test.later(18,()->player.click("Save"));
        test.later(26,()->player.click("Expand"));
        test.later(32,()->{
            check(player.slots("Index").size()==45 && player.seen().contains("#Big39") && !player.seen().contains("#Pack")
                && player.text("Page").endsWith("1 of 1"),"forty variants with larger counts in one scroll area "+player.text("Page"));
            player.click("Pin");
        });
        test.later(35,()->player.click("Sort"));
        test.later(39,()->{
            check(player.text("Page").contains("0 / 9 pins"),"clear automatic order pins before selecting the last variant "+player.text("Page"));
            player.click("Index",39,false);
        });
        test.later(44,()->{
            check(player.seen().contains("#Pinned0") && player.text("Page").contains("1 / 9 pins"),
                "pin the last variant beyond the old 36 slots "+player.text("Page")+" "+player.text("Reply"));
            player.click("Pin");
        });
        test.later(50,()->player.click("Expand"));
        test.later(56,()->{
            check(player.slots("Index").size()==36 && !player.seen().contains("#Big39") && player.seen().contains("#Pack"),
                "collapse removes hidden badges and returns inventory");
            player.click("Options");
        });
        test.later(62,()->player.click("LargeCounts"));
        test.later(68,()->player.click("Save"));
        test.later(75,done);
    }

    private void tryPins(PretendPlayer player,Runnable done) {
        var ordinary=new HashSet<String>();
        String[] chosen={"",""};
        test.later(5,()->{
            check(player.text("PinText").equals("Edit pins"),"entry point on a standard terminal");
            player.click("Pin");
        });
        test.later(10,()->player.click("Sort"));
        test.later(15,()->{
            check(player.text("Page").contains("0 / 9 pins"),"clear existing pins on this connection");
            chosen[0]=player.slots("Index").get(7);
            player.click("Index",7,false);
        });
        test.later(20,()->{
            var slots=player.slots("Index");
            check(player.seen().contains("#Pinned0") && slots.getFirst().equals(chosen[0]),"move exact clicked variant to the first slot");
            chosen[1]=slots.get(18);
            player.click("Index",18,true);
        });
        test.later(25,()->{
            var slots=player.slots("Index");
            check(slots.get(0).equals(chosen[0]) && slots.get(1).equals(chosen[1]) && player.seen().contains("#Pinned1"),
                "two metadata variants in insertion order");
            ordinary.addAll(slots.subList(2,slots.size()));
            player.click("Next");
        });
        test.later(30,()->{
            var slots=player.slots("Index");
            ordinary.addAll(slots.subList(2,slots.size()));
            ordinary.remove("");
            check(slots.get(0).equals(chosen[0]) && slots.get(1).equals(chosen[1]) && ordinary.size()==38
                && !ordinary.contains(chosen[0]) && !ordinary.contains(chosen[1]),"repeated pins and 38 unique other results");
            player.type("Search","zz_nomatch");
        });
        test.later(35,()->{
            var slots=player.slots("Index");
            check(player.seen().contains("#Pinned0") && player.seen().contains("#Pinned1")
                    && slots.get(0).equals(chosen[0]) && slots.get(1).equals(chosen[1])
                    && slots.stream().skip(2).allMatch(String::isEmpty),"two exact pins survive a search matching nothing");
            player.type("Search","");
        });
        test.later(40,()->player.click("Source"));
        test.later(45,()->player.click("Pin"));
        test.later(50,()->player.click("Index",0,false));
        test.later(55,()->{
            check(player.seen().contains("#Pinned0") && player.text("Page").contains("3 / 9 pins"),"one fluid key");
            player.dismiss();
        });
        test.later(60,()->open(player,4));
        test.later(65,()->{
            var slots=player.slots("Index");
            check(slots.get(0).equals(chosen[0]) && slots.get(1).equals(chosen[1]) && !player.seen().contains("#Pinned2"),
                "follow the player to a crafting terminal and respect type tabs");
            var data=stored();
            boolean intact=data.types()==40;
            for (int i=1;i<=40;i++) intact&=data.count(bar(i))==i;
            check(intact && CellContents.read(at(1).bays().getItemStack((short)1)).volume("Water")==3500,
                "editing moved no items or fluid");
            player.click("Pin");
        });
        for (int j=0;j<7;j++) {
            int slot=10+j;
            test.later(70+4*j,()->player.click("Index",slot,false));
        }
        test.later(100,()->{
            var slots=player.slots("Index");
            check(player.text("Page").contains("9 / 9 pins") && slots.getFirst().equals(chosen[1])
                && player.text("Reply").equals("Replaced oldest pin"),"tenth pin evicts oldest across resource types");
            player.click("Index",0,false);
        });
        test.later(105,()->{
            check(player.text("Page").contains("8 / 9 pins") && player.text("Reply").equals("Unpinned"),"remove one pin");
            player.click("Sort");
        });
        test.later(110,()->{
            check(!player.seen().contains("#Pinned0") && player.text("Page").contains("0 / 9 pins"),"clear the rest");
            player.click("Pin");
            test.later(5,()->compareUnits(player,done));
        });
    }

    private void compareUnits(PretendPlayer player,Runnable done) {
        player.click("BackSource"); // Grid
        test.later(4,()->player.click("BackSource")); // All
        test.later(8,()->player.click("Sort"));
        test.later(12,()->{
            check(player.slots("Index").getFirst().equals("40 "+IRON),"one bucket sorts below forty bars");
            player.click("Next");
        });
        test.later(16,()->{
            var slots=player.slots("Index");
            check(slots.getFirst().equals("4 "+IRON) && !slots.get(1).isEmpty() && !slots.get(1).endsWith(IRON)
                && slots.get(2).equals("3 "+IRON),"3500 mB between four and three bars "+slots.subList(0,4));
            player.click("BackSort");
        });
        test.later(20,()->player.click("Source"));
        test.later(24,()->player.click("Source"));
        test.later(28,()->freeze(player,done));
    }

    private void freeze(PretendPlayer player,Runnable done) {
        var port=at(2).port(Direction.UP);
        player.click("Sort");
        test.later(5,()->{
            check(player.slots("Index").getFirst().equals("40 "+IRON),"forty on top before freezing");
            player.click("Freeze");
        });
        test.later(10,()->{
            var first=port.extract(40,bar(40)::isStackableWith,false);
            var second=port.extract(4,bar(39)::isStackableWith,false);
            check(first!=null && first.getQuantity()==40 && second!=null && second.getQuantity()==4
                && port.insert(bar(41),false)==41,"machine replaces the leading variant and draws four more");
            // No input here. A click would force a refresh and hide stale stock from automation.
        });
        test.later(16,()->{
            var slots=player.slots("Index");
            check(player.text("FreezeText").equals("Resume") && slots.get(0).isEmpty()
                && slots.get(1).equals("35 "+IRON) && slots.get(2).equals("38 "+IRON)
                && !slots.contains("41 "+IRON),"live counts, held positions and a safe empty slot "+slots.subList(0,3));
            player.click("Index",0,false);
        });
        test.later(21,()->{
            check(stored().count(bar(41))==41 && stored().count(bar(40))==0,"old slot cannot take the new arrival");
            player.middleClick("Index",1);
        });
        test.later(26,()->{
            check(player.text("Reply").equals("No matching pattern") && stored().count(bar(39))==35,
                "no fallback withdrawal on middle-click");
            check(port.insert(bar(40).withQuantity(6),false)==6,"same key comes back with a different count");
        });
        test.later(31,()->{
            check(player.slots("Index").get(0).equals("6 "+IRON),"returning key reuses the same position");
            player.click("Freeze");
        });
        test.later(36,()->{
            check(player.slots("Index").getFirst().equals("41 "+IRON),"resuming adopts current sort order");
            dropOnly(player,done);
        });
    }

    /** The server can receive a completed drop without any preceding
     * SlotClicking. The two bar variants even render identically. */
    private void dropOnly(PretendPlayer player,Runnable done) {
        var ref=player.ref().getReference();
        var inventory=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType()).getInventory();
        short target=7;
        var held=inventory.getItemStack(target);
        inventory.setItemStackForSlot(target,ItemStack.EMPTY,false);
        var port=at(2).port(Direction.UP);
        var original=bar(41);
        var other=bar(43).withQuantity(41);
        int start=player.dragSection(102);
        test.later(5,()->{
            var taken=port.extract(41,original::isStackableWith,false);
            check(!ItemStack.isEmpty(taken) && taken.getQuantity()==41 && port.insert(other,false)==41,
                "switch the hidden variant with no pickup event");
        });
        test.later(12,()->{
            check(player.slots("Index").getFirst().equals("41 "+IRON) && player.dragSection(102)!=start,
                "same public icon carries a new source section");
            check(player.releaseCaptured(start,0,"Hotbar",target,IRON,41),"drop-only binding at the old section");
        });
        test.later(17,()->{
            check(stored().count(other)==41 && ItemStack.isEmpty(inventory.getItemStack(target)),
                "drop without a press preserves the replacement");
            player.dragCaptured(start,0,"Hotbar",target,IRON,false,41);
        });
        test.later(23,()->{
            check(stored().count(other)==41 && ItemStack.isEmpty(inventory.getItemStack(target)),
                "stale completion from the old section is harmless");
            player.drag(102,0,"Hotbar",target,IRON,false,41);
        });
        test.later(29,()->{
            check(other.equals(inventory.getItemStack(target)) && stored().count(other)==0,
                "fresh drop-only drag takes the exact current variant");
            inventory.setItemStackForSlot(target,held,false);
            port.extract(41,other::isStackableWith,false);
            check(port.insert(original,false)==41,"restore the first variant after the drop-only drag");
            test.later(7,()->dragVariant(player,done));
        });
    }

    /** The client identifies both drags by the same item ID and slot. A
     * redraw must not turn an old pickup into a different named variant. */
    private void dragVariant(PretendPlayer player,Runnable done) {
        var ref=player.ref().getReference();
        var bar=ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType()).getInventory();
        short target=7;
        var held=bar.getItemStack(target);
        bar.setItemStackForSlot(target,ItemStack.EMPTY,false);
        var port=at(2).port(Direction.UP);
        var original=bar(41);
        var replacement=bar(42).withQuantity(41);
        test.later(5,()->player.plainClick("Index",0,false));
        test.later(10,()->{
            var taken=port.extract(41,original::isStackableWith,false);
            check(!ItemStack.isEmpty(taken) && taken.getQuantity()==41 && port.insert(replacement,false)==41,
                "same icon and count with a different variant during a drag");
        });
        test.later(16,()->check(player.release(102,0,"Hotbar",target,IRON,41),"original drag release is bound"));
        test.later(20,()->{
            check(stored().count(replacement)==41 && ItemStack.isEmpty(bar.getItemStack(target)),
                "the old drag cannot take a new variant");
            // A second completion event can arrive on another world tick.
            player.drag(102,0,"Hotbar",target,IRON,false,41);
        });
        test.later(25,()->{
            check(stored().count(replacement)==41 && ItemStack.isEmpty(bar.getItemStack(target)),
                "late completion cannot take the replacement");
            player.plainClick("Index",0,false);
        });
        test.later(30,()->{
            var taken=port.extract(2,replacement::isStackableWith,false);
            check(!ItemStack.isEmpty(taken) && taken.getQuantity()==2,"automation changes just the quantity");
        });
        test.later(36,()->player.drag(102,0,"Hotbar",target,IRON,false,41));
        test.later(42,()->{
            var stack=bar.getItemStack(target);
            check(!ItemStack.isEmpty(stack) && stack.getQuantity()==39 && stack.isStackableWith(replacement)
                && stored().count(replacement)==0,"fresh pickup moves the remaining 39 of the exact variant");
            bar.setItemStackForSlot(target,ItemStack.EMPTY,false);
            port.extract(41,replacement::isStackableWith,false);
            check(port.insert(original,false)==41,"restore variant after the drag test");
        });
        // Some drag sequences report only the drop after an earlier
        // pickup. A new ID distinguishes that drop from a late duplicate.
        var stone=new ItemStack("Rock_Stone",41);
        test.later(48,()->player.plainClick("Index",0,false));
        test.later(53,()->{
            var taken=port.extract(41,original::isStackableWith,false);
            check(!ItemStack.isEmpty(taken) && taken.getQuantity()==41 && port.insert(stone,false)==41,
                "replace the lifted bars with Stone");
        });
        test.later(59,()->player.release(102,0,"Hotbar",target,IRON,41));
        test.later(64,()->{
            check(stored().count(stone)==41 && ItemStack.isEmpty(bar.getItemStack(target)),
                "old Iron drop leaves Stone alone");
            player.drag(102,0,"Hotbar",target,stone.getItemId(),false,41);
        });
        test.later(70,()->{
            check(stone.equals(bar.getItemStack(target)) && stored().count(stone)==0,
                "new Stone drop without a second press reaches its slot");
            bar.setItemStackForSlot(target,held,false);
            port.extract(41,stone::isStackableWith,false);
            check(port.insert(original,false)==41,"restore bars for search");
            search(player,done);
        });
    }

    private void search(PretendPlayer player,Runnable done) {
        var port=at(2).port(Direction.UP);
        var hint=new ItemDisplayMetadata(Message.raw("Magenta Calcite"),Message.raw("West ").insert("Wing"));
        var labelled=new ItemStack(IRON,3).withMetadata(ItemDisplayMetadata.KEYED_CODEC,hint);
        String fibre="Lattice_Glass_Fibre";
        check(port.insert(labelled,false)==3 && port.insert(new ItemStack(fibre,7),false)==7,"two searchable samples");
        player.type("Search","*glass_fibre $cellhousings");
        test.later(5,()->{
            check(player.slots("Index").getFirst().equals("7 "+fibre) && player.text("Page").startsWith("1 result"),
                "item ID and a translated, space-insensitive tooltip term "+player.text("Page"));
            player.type("Search","$magentacalcite $westwing");
        });
        test.later(10,()->{
            check(player.slots("Index").getFirst().equals("3 "+IRON) && player.text("Page").startsWith("1 result"),
                "only the named variant matches both display name and composed description");
            player.type("Search","@lattice ^lattice_(glass|prism).*fibre$ | *bar_iron $westwing");
        });
        test.later(15,()->{
            var slots=player.slots("Index");
            check(slots.contains("7 "+fibre) && slots.contains("3 "+IRON) && player.text("Page").startsWith("2 results"),
                "top-level alternatives with distinct selectors and a nested regex bar");
            player.type("Search","*magentacalcite");
        });
        test.later(20,()->{
            check(player.slots("Index").stream().allMatch(String::isEmpty),"ID-only search does not match display text");
            player.type("Search","@missing_pack | *glass_fibre |");
        });
        test.later(25,()->{
            check(player.slots("Index").getFirst().equals("7 "+fibre) && player.text("Page").startsWith("1 result"),
                "ignore a trailing unfinished alternative");
            player.click("Action");
        });
        test.later(30,()->player.shiftClick("Index",0,true));
        test.later(35,()->{
            check(player.text("ActionText").contains("Half stack") && stored().count(new ItemStack(fibre))==6,
                "shift-right takes one even when half-stack mode is selected");
            player.click("Index",0,true);
        });
        test.later(40,()->{
            check(stored().count(new ItemStack(fibre))==3,"next plain right-click still takes half");
            player.click("Action");
        });
        test.later(45,()->{
            player.type("Search","");
            test.later(4,()->vessels(player,done));
        });
    }

    private void vessels(PretendPlayer player,Runnable done) {
        var actor=player.ref().getReference();
        var bag=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var saved=new ItemStack[bag.getCapacity()];
        for (short i=0;i<saved.length;i++) {
            saved[i]=bag.getItemStack(i);
            bag.setItemStackForSlot(i,new ItemStack("Rock_Stone"),false);
        }
        var plain=new ItemStack(LiquidMeasure.BUCKET);
        var named=plain.withMetadata("Variant",Codec.INTEGER,42);
        var can=new ItemStack(FluidContainers.EMPTY);
        var port=at(2).port(Direction.UP);
        var tank=FluidLookup.find(world,x+2,y,z,Direction.UP);
        check(port.insert(named,false)==1 && port.insert(plain,false)==1 && port.insert(can,false)==1,
            "plain and tagged buckets plus a canister in storage");
        player.click("Source");
        test.later(5,()->player.click("Index",0,false));
        test.later(10,()->{
            check(player.text("Reply").contains("Make room") && stored().count(plain)==1 && tank.amount()==3500,
                "full inventory spends nothing "+player.text("Reply"));
            bag.clear();
            tank.extract("Water",3000,false);
            player.click("Index",0,false);
        });
        test.later(15,()->{
            check(bag.isEmpty() && stored().count(plain)==1 && tank.amount()==500 && player.text("Reply").contains("1000 mB"),
                "a short drain rolls both inputs back");
            tank.insert("Water",3000,false);
            player.click("Index",0,true);
        });
        test.later(20,()->{
            check(bag.isEmpty() && stored().count(plain)==1 && tank.amount()==3500,"right click selects without payment");
            player.click("Index",0,false);
        });
        test.later(25,()->{
            check(stored().count(named)==1 && stored().count(plain)==0 && stored().count(can)==1 && tank.amount()==2500
                && com.hytaleinfinite.api.item.Containers.stacks(bag).equals(java.util.List.of(new ItemStack(LiquidMeasure.WATER))),
                "plain native bucket preferred, 1000 mB paid once");
            player.click("Index",0,false);
        });
        test.later(30,()->{
            check(stored().count(named)==1 && stored().count(can)==0 && tank.amount()==1500
                && com.hytaleinfinite.api.item.Containers.stacks(bag).contains(new ItemStack("Infinite_Canister_Water")),
                "matching canister fallback");
            player.click("Index",0,false);
        });
        test.later(35,()->{
            check(stored().count(named)==1 && tank.amount()==1500,"keep custom vessels");
            bag.clear();
            external(player,bag,saved,done);
        });
    }

    private void external(PretendPlayer player,ItemContainer bag,ItemStack[] saved,Runnable done) {
        var chest=ItemLookup.find(world,x+5,y-1,z,null);
        var inventory=BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,x+5,y-1,z).getItemContainer();
        var tank=FluidLookup.find(world,x+6,y-1,z,null);
        var port=at(2).port(Direction.UP);
        var pipe=FluidLookup.find(world,x+2,y,z,Direction.UP);
        var empty=new ItemStack(LiquidMeasure.BUCKET);
        var full=new ItemStack(LiquidMeasure.WATER);
        check(chest.insert(empty,false)==1 && tank.insert("Water",750,false)==750 && port.insert(empty,false)==1
            && stored().count(empty)==1 && pipe.amount()==2250,"lower-priority external supplies and a mounted reserve");
        player.click("Index",0,false);
        test.later(5,()->{
            check(Containers.stacks(bag).equals(java.util.List.of(full)) && inventory.isEmpty() && tank.amount()==0
                && stored().count(empty)==1 && pipe.amount()==1250,"chest first and 750 + 250 mB across tank and cell");
            bag.clear();
            check(pipe.extract("Water",1150,false)==1150 && empty.equals(port.extract(1,empty::isStackableWith,false))
                && chest.insert(empty,false)==1 && tank.insert("Water",1500,false)==1500,"refill only the external stores");
            at(5).access(1,false);
            player.click("Index",0,false);
        });
        test.later(10,()->{
            check(bag.isEmpty() && !inventory.isEmpty() && pipe.amount()==1600,"respect insert-only access on the chest");
            at(5).access(2,false);
            at(6).access(1,false);
            player.click("Index",0,false);
        });
        test.later(15,()->{
            check(bag.isEmpty() && !inventory.isEmpty() && tank.amount()==1500 && pipe.amount()==100
                && player.text("Reply").contains("1000 mB"),"hidden tank causes a short quote with no withdrawal");
            at(6).access(2,false);
            int[] other={0};
            var listener=inventory.registerChangeEvent(event->{
                if (inventory.isEmpty() && other[0]==0) other[0]=tank.extract("Water",1300,false);
            });
            player.click("Index",0,false);
            test.later(5,()->{
                listener.unregister();
                var receipts=Containers.stacks(bag);
                check(inventory.isEmpty() && other[0]==1300 && tank.amount()==0 && pipe.amount()==0 && receipts.size()==2
                    && receipts.contains(empty) && receipts.stream().anyMatch(s->s.getItemId().equals("Lattice_Fluid_Parcel")
                        && "Water".equals(s.getFromMetadataOrNull("LatticeLiquid",Codec.STRING))
                        && Integer.valueOf(300).equals(s.getFromMetadataOrNull("LatticeMillibuckets",Codec.INTEGER))),
                    "concurrent drain returns the empty bucket and exactly 300 mB in one sealed parcel "+player.text("Reply"));
                bag.clear();
                check(chest.insert(empty,false)==1 && tank.insert("Water",1000,false)==1000,"one final external payment");
                player.click("Mode");
            });
        });
        test.later(27,()->player.click("Index",0,false));
        test.later(33,()->{
            check(inventory.isEmpty() && pipe.amount()==0 && Containers.stacks(bag).equals(java.util.List.of(full)),
                "fill from two external stores without drawing on cells "+player.text("Reply"));
            bag.clear();
            player.dismiss();
            test.later(5,()->bulk(player,bag,saved,done));
        });
    }

    private String bulkStatus(PretendPlayer p,ItemStack sample) {
        var r=p.ref().getReference();
        var pos=r.getStore().getComponent(r,com.hypixel.hytale.server.core.modules.entity.component.TransformComponent.getComponentType()).getPosition();
        return "open="+p.hasPage()+" online="+at(3).online()+" distance="+pos.distance(x+3.5,y+.5,z+.5)
            +" stored="+stored().count(sample)+" tab="+p.text("SourceText")+" bulk="+p.text("BulkText")
            +" first="+p.slots("Index").stream().findFirst().orElse("-")+" reply="+p.text("Reply")
            +" sort="+p.text("SortText")+" filter="+p.text("TrafficText")+" search="+p.text("Search")
            +" worldTick="+world.getTick()+" node="+System.identityHashCode(at(3))+" pages="+p.pagesSent();
    }

    private void bulk(PretendPlayer player,ItemContainer bag,ItemStack[] saved,Runnable done) {
        var ref=player.ref().getReference();
        var pack=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        var copper=new ItemStack("Ingredient_Bar_Copper");
        var other=copper.withMetadata("Batch",Codec.INTEGER,92);
        int cap=copper.getItem().getMaxStack();
        pack.setItemStackForSlot((short)0,copper.withQuantity(cap),false);
        pack.setItemStackForSlot((short)1,copper.withQuantity(12),false);
        pack.setItemStackForSlot((short)2,other.withQuantity(5),false);
        open(player,3);
        test.later(6,()->{
            check(player.seen().contains("#Bulk") && player.seen().contains("#Deposit"),"bulk controls on stock page");
            player.click("Bulk");
        });
        test.later(10,()->player.click("Storage",0,false));
        test.later(15,()->{
            check(stored().count(copper)==cap+12 && stored().count(other)==0
                && Containers.stacks(bag).equals(java.util.List.of(other.withQuantity(5))),"move two exact stacks and retain the marked variant");
            player.type("Search","*ingredient_bar_copper");
        });
        test.later(20,()->{
            check(player.hasPage() && player.slots("Index").contains((cap+12)+" "+copper.getItemId()),
                "both Copper stacks visible after search "+bulkStatus(player,copper));
            player.click("Bulk");
        });
        test.later(24,()->{
            check(player.hasPage() && player.text("BulkText").equals("Cancel"),
                "bulk withdrawal armed before the click "+bulkStatus(player,copper));
            player.click("Index",0,false);
        });
        test.later(29,()->{
            check(stored().count(copper)==0 && Containers.stacks(bag).stream().filter(copper::isStackableWith)
                .mapToInt(ItemStack::getQuantity).sum()==cap+12,"withdraw two stacks into free slots "+bulkStatus(player,copper));
            player.click("Deposit");
        });
        test.later(34,()->{
            check(player.text("DepositText").equals("Confirm all") && stored().count(copper)==0
                && stored().count(other)==0,"first press leaves inventory intact");
            player.click("Deposit");
        });
        test.later(39,()->{
            check(bag.isEmpty() && stored().count(copper)==cap+12 && stored().count(other)==5,"second press stores both variants exactly once");
            com.hypixel.hytale.server.core.entity.entities.Player.setGameMode(ref,com.hypixel.hytale.protocol.GameMode.Creative,ref.getStore());
            player.middleClick("Index",0);
        });
        test.later(44,()->{
            com.hypixel.hytale.server.core.entity.entities.Player.setGameMode(ref,com.hypixel.hytale.protocol.GameMode.Adventure,ref.getStore());
            check(Containers.stacks(bag).stream().mapToInt(ItemStack::getQuantity).sum()==cap
                && stored().count(copper)==cap+12 && stored().count(other)==5,"creative copy preserves the source");
            player.click("Sort");
        });
        test.later(49,()->{
            test.log("Bulk after sort "+bulkStatus(player,copper));
            player.click("Traffic");
        });
        test.later(54,()->{
            test.log("Bulk before close "+bulkStatus(player,copper));
            player.dismiss();
        });
        test.later(59,()->open(player,3));
        test.later(65,()->{
            test.log("Bulk after reopen "+bulkStatus(player,copper));
            check(player.text("SortText").equals("Count -") && player.text("TrafficText").contains("Craftable")
                && player.text("Search").equals("*ingredient_bar_copper"),"direct layout changes and remembered search survive reopening");
            player.type("Search","");
        });
        test.later(70,()->{
            bag.clear();
            for (short i=0;i<saved.length;i++) if (!ItemStack.isEmpty(saved[i])) bag.setItemStackForSlot(i,saved[i],false);
            player.dismiss();
            test.later(5,done);
        });
    }
}
