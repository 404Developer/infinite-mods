package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;

record LatticeSubnetTests(SelfTest test, World world, int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack GOLD=new ItemStack("Ingredient_Bar_Gold"),IRON=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack PRODUCT=new ItemStack("Ingredient_Crystal_Cyan");
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice subnet • "+msg); }
    private Device at(int i,int k) { return Device.at(world,x+i,y,z+k); }
    private Device cpu() { return at(0,0); }
    private Device encoder() { return at(1,-1); }
    private Device provider() { return at(2,0).part(Direction.EAST); }
    private ItemPort stock() { return at(0,-1).port(Direction.UP); }
    private ItemPort entry() { return ItemLookup.find(world,x+3,y,z,Direction.WEST); }
    private ItemPort box() { return ItemLookup.find(world,x+4,y,z,Direction.WEST); }
    private static int count(ItemPort port,ItemStack key) {
        var held=port.extract(100,key::isStackableWith,true);
        return ItemStack.isEmpty(held) ? 0 : held.getQuantity();
    }
    private void put(int i,int j,int k,String kind) { test.place(x+i,y+j,z+k,"Lattice_"+kind,Direction.UP); }
    private void mount(int i,Direction face,String kind) {
        at(i,0).bays().setItemStackForSlot((short)face.ordinal(),new ItemStack("Lattice_"+kind),false);
        at(i,0).changed();
    }

    void run(boolean resume) {
        if (!resume) {
            for (int i=0;i<2;i++) for (int j=0;j<2;j++) for (int k=0;k<2;k++)
                put(i,j,k,i+j+k==0 ? "Crafting_Storage_64K" : "Crafting_Accelerator");
            put(0,-1,0,"Creative_Energy_Cell");
            put(-1,0,0,"Terminal");
            put(0,0,-1,"Interface");
            put(1,0,-1,"Pattern_Terminal");
            put(2,0,-1,"Drive");
            put(2,0,0,"Smart_Cable");
            put(3,0,0,"Smart_Cable");
            put(3,-1,0,"Creative_Energy_Cell");
            put(4,0,0,"Sky_Stone_Chest");
            put(3,0,1,"Drive");
            test.later(6,()->{
                mount(2,Direction.EAST,"Pattern_Provider");
                mount(3,Direction.WEST,"Interface");
                at(3,0).part(Direction.WEST).configure(Direction.WEST,null,0,0);
                mount(3,Direction.EAST,"Storage_Bus");
            });
        }
        test.later(12,()->test.when(()->cpu()!=null && cpu().online() && provider()!=null && provider().online()
            && at(3,0).part(Direction.WEST)!=null && at(3,0).part(Direction.WEST).online(),100,()->{
            if (!check(cpu()!=null && cpu().craftingThreads()==8 && cpu().online() && provider()!=null && provider().online()
                && cpu().channels()==6 && at(3,0).channels()==3,"eight processors and two independent channel budgets ("
                    +cpu().channels()+"/"+at(3,0).channels()+")")) return;
            if (resume) collect();
            else prepare();
        }));
    }

    private String encode(short slot,List<ItemStack> items) {
        if (!Crafting.encodeProcess(encoder(),items,List.of(PRODUCT))) return "";
        var id=encoder().result().getItemStack(ZERO).getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
        if (Containers.move(encoder().result(),ZERO,provider().bays(),slot,1)!=1) return "";
        encoder().changed();
        provider().changed();
        return id;
    }
    private void prepare() {
        var wall=IRON.withQuantity(IRON.getItem().getMaxStack());
        int before=0;
        for (int i=0;i<128 && box().insert(wall,false)>0;i++) before++;
        box().extract(wall.getQuantity(),IRON::isStackableWith,false);
        var other=new ItemStack("Ingredient_Bar_Copper");
        check(before>=2 && entry().insert(GOLD,true)==1 && entry().insert(other,true)==1
            && !entry().canInsertAll(List.of(GOLD,other)) && count(box(),GOLD)==0,
            "one free slot cannot fit two types through a remote storage bus");
        box().extract(wall.getQuantity(),IRON::isStackableWith,false);
        check(entry().canInsertAll(List.of(GOLD,other)) && count(box(),GOLD)==0 && count(box(),other)==0,
            "two free slots pass a read-only preview");
        mixed(wall,other);
        for (int i=1;i<before;i++) box().extract(wall.getQuantity(),IRON::isStackableWith,false);
        at(2,-1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_64K"),false);
        at(2,-1).changed();
        provider().access(0,false);
        encoder().bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern",2),false);
        encoder().changed();
        var id=encode(ZERO,List.of(GOLD));
        String result=stock().insert(GOLD.withQuantity(64),false)==64 ? Crafting.request(at(-1,0),id,64) : "Missing stock";
        if (!check(!id.isEmpty() && result.startsWith("Queued") && cpu().reserved(GOLD)==64,"reserve 64 gold ("+result+")")) return;
        test.when(()->count(box(),GOLD)>0,90,()->test.later(20,()->check(cpu().pending()==64 && cpu().reserved(GOLD)==63
            && cpu().awaiting(PRODUCT)==1 && count(box(),GOLD)==1 && count(stock(),GOLD)==0
            && Crafting.suspendJob(cpu(),true) && cpu().jobSuspended(),
            "one payment and one request despite seven accelerators ("+cpu().status()+")")));
    }
    private void mixed(ItemStack wall,ItemStack other) {
        var spare=at(3,1);
        spare.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        spare.priority(10);
        boolean filled=true;
        for (int i=0;i<62;i++) filled &= entry().insert(other.withMetadata("Sample",Codec.INTEGER,i),false)==1;
        at(3,0).part(Direction.EAST).priority(20);
        check(filled && box().insert(wall,false)==wall.getQuantity(),"leave one free type on a cell and one empty chest slot");
        var original=spare.bays().getItemStack(ZERO);
        check(!entry().canInsertAll(List.of(GOLD,other,PRODUCT)) && entry().canInsertAll(List.of(GOLD,other))
            && original==spare.bays().getItemStack(ZERO) && count(box(),GOLD)==0,
            "mixed preview accounts for the last external slot and cell type exactly once");
        check(entry().insert(GOLD,false)==1 && entry().insert(other,false)==1 && count(box(),GOLD)==1 && count(box(),other)==0
            && count(entry(),other)==1 && !entry().canInsertAll(List.of(GOLD,PRODUCT)),
            "higher priority chest takes the first key and lower priority drive takes the other");
        check(entry().extract(1,other::isStackableWith,false)!=null && count(entry(),other)==0
            && entry().canInsertAll(List.of(GOLD.withQuantity(80),GOLD.withQuantity(40)))
            && !entry().canInsertAll(List.of(GOLD.withQuantity(80),GOLD.withQuantity(40),other)),
            "an oversized batch spills into the final type and cannot also fit a new key");
        check(entry().insert(GOLD.withQuantity(80),false)==80 && entry().insert(GOLD.withQuantity(40),false)==40
            && count(box(),GOLD)==100 && GOLD.withQuantity(21).equals(entry().extract(21,GOLD::isStackableWith,false))
            && GOLD.withQuantity(100).equals(box().extract(100,GOLD::isStackableWith,false)),
            "commit the 121 bars as 100 in the chest and 21 in the drive");
        spare.bays().clear();
        spare.changed();
    }

    private void collect() {
        if (!check(count(box(),GOLD)==1 && cpu().awaiting(PRODUCT)==1 && cpu().reserved(GOLD)==63,
            "one paid batch across restart")) return;
        check(cpu().jobSuspended() && Crafting.suspendJob(cpu(),false) && !cpu().jobSuspended(),
            "suspension survives restart with one active receipt");
        check(Crafting.cancelJob(cpu()) && cpu().pending()==0 && cpu().awaiting(PRODUCT)==0 && box().extract(1,GOLD::isStackableWith,false)!=null
            && box().insert(PRODUCT.withQuantity(5),false)==5,"cancel the other 63 and leave unrelated items in the machine");
        test.later(20,()->{
            check(count(stock(),PRODUCT)==0 && count(box(),PRODUCT)==5,"cancelled job no longer extracts from the machine");
            if (!check(PRODUCT.withQuantity(5).equals(box().extract(5,PRODUCT::isStackableWith,false))
                    && provider().port(Direction.EAST).insert(PRODUCT,false)==1,"pipe a late product back through the provider")) return;
        });
        test.when(()->count(stock(),GOLD)==63 && count(stock(),PRODUCT)==1,90,()->{
            if (!check(cpu().pending()==0 && count(stock(),GOLD)==63 && count(stock(),PRODUCT)==1 && count(box(),GOLD)==0,
                "refund exactly 63 and collect one product")) return;
            var id=encode((short)1,List.of(GOLD,IRON));
            check(!id.isEmpty() && stock().insert(IRON,false)==1 && Crafting.request(at(-1,0),id,1).startsWith("Queued"),
                "reserve two different inputs");
            test.when(()->count(box(),IRON)==1,70,()->{
                check(count(box(),IRON)==1 && count(box(),GOLD)==1 && cpu().awaiting(PRODUCT)==1,
                    "dispatch both ingredients through a single storage bus ("+cpu().status()+")");
                box().extract(1,GOLD::isStackableWith,false);
                box().extract(1,IRON::isStackableWith,false);
                box().insert(PRODUCT,false);
                test.when(()->count(stock(),PRODUCT)==2,75,()->check(count(stock(),PRODUCT)==2 && count(stock(),GOLD)==62
                    && cpu().pending()==0,"collect the second product without spending another bar"));
            });
        });
    }

    void visit(PretendPlayer player,Runnable done) {
        var stored=provider().bays().getItemStack(ZERO);
        var recipe=stored.getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
        encoder().bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern",2),false);
        encoder().changed();
        player.stand(x+1.5,y+1,z-1.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+1,y,z-1)));
        test.later(8,()->player.click("Tab5"));
        test.later(24,()->{
            check(player.text("SourceText").equals("Library") && player.text("Page").startsWith("2 results"),
                "the library lists both installed processes ("+player.text("Page")+")");
            player.type("Search",recipe);
        });
        test.later(28,()->player.click("Index",0,false));
        test.later(32,()->{
            check(player.text("SourceText").equals("Custom") && player.slots("Targets").contains("1 "+GOLD.getItemId())
                && !player.slots("Targets").contains("1 "+IRON.getItemId()),"copy the single-input recipe from its provider");
            player.click("Action");
        });
        test.later(36,()->check(stored.equals(encoder().result().getItemStack(ZERO))
            && stored.equals(provider().bays().getItemStack(ZERO)) && encoder().bays().getItemStack(ZERO).getQuantity()==1,
            "spend one blank for the identical copy and leave the working pattern in place"));
        for (int i=1;i<=5;i++) test.later(36+4*i,()->player.click("Source"));
        test.later(60,()->{
            check(player.text("SourceText").equals("Patterns") && player.text("ActionText").equals("Request batches"),
                "a separate pattern list starts orders");
            player.type("Search",recipe);
        });
        test.later(64,()->player.click("Index",0,false));
        test.later(68,()->player.type("Amount","=3+6"));
        test.later(72,()->player.click("Set"));
        test.later(76,()->player.click("Traffic"));
        test.later(80,()->{
            check(player.text("Summary").startsWith("7 operations") && player.slots("Index").contains("7 "+GOLD.getItemId()),
                "target nine counts two stored products and reviews seven batches ("+player.text("Summary")+")");
            player.click("Action");
        });
        test.later(85,()->{
            check(cpu().pending()==7 && stored.equals(encoder().result().getItemStack(ZERO))
                && encoder().bays().getItemStack(ZERO).getQuantity()==1,"request seven batches without editing either slot");
            player.click("Source");
        });
        test.later(90,()->{
            check(player.text("SourceText").equals("Jobs") && player.text("ResetText").contains("Cancel"),
                "the pattern terminal also sees CPU jobs");
            player.click("Reset");
        });
        test.later(98,()->{
            player.dismiss();
            if (count(box(),GOLD)==1) {
                box().extract(1,GOLD::isStackableWith,false);
                check(provider().port(Direction.EAST).insert(PRODUCT,false)==1,"a late product arrives via pipe after the encoder cancel");
            }
            test.when(()->cpu().pending()==0 && cpu().reserved(GOLD)==0 && count(stock(),GOLD)+count(stock(),PRODUCT)==64,80,()->{
                check(cpu().pending()==0 && cpu().reserved(GOLD)==0 && count(stock(),GOLD)+count(stock(),PRODUCT)==64
                    && stored.equals(provider().bays().getItemStack(ZERO)) && stored.equals(encoder().result().getItemStack(ZERO)),
                    "cancelling from the encoder conserves all paid items, both patterns and the leftover blank");
                done.run();
            });
        });
    }
}
