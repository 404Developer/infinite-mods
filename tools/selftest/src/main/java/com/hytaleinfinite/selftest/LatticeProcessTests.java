package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.lattice.Console;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;

/** The external process is a real, separate chest. Only returned stacks
 * count. Half a receipt is outstanding when the server stops. */
record LatticeProcessTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack INPUT=new ItemStack("Ingredient_Bar_Iron",3).withMetadata("Lot",Codec.INTEGER,45);
    private static final ItemStack PART=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack SECOND=new ItemStack("Ingredient_Crystal_Cyan");
    private static final short ZERO=0;
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private Device provider() { return node(4).part(Direction.SOUTH); }
    private ItemPort returns() { return node(4).port(Direction.SOUTH); }
    private ItemPort stock() { return node(2).port(Direction.UP); }
    private ItemPort chest() { return ItemLookup.find(world,x+4,y,z+1,Direction.UP); }
    private void check(boolean ok,String what) { test.expect(ok,"Lattice process • "+what); }
    private int count(ItemPort port,ItemStack sample) {
        var got=port.extract(99,sample::isStackableWith,true);
        return ItemStack.isEmpty(got) ? 0 : got.getQuantity();
    }
    void build() {
        String[] line={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Glass_Cable","Crafting_Storage_1K","Crafting_Terminal","Pattern_Provider"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],Direction.UP);
        test.place(x+4,y,z+1,"Lattice_Sky_Stone_Chest",Direction.UP);
        test.later(5,()->{
            node(4).bays().setItemStackForSlot((short)Direction.SOUTH.ordinal(),new ItemStack("Lattice_Pattern_Provider"),false);
            node(4).changed();
        });
    }
    void issue() {
        var encoder=node(3);
        encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"),false);
        encoder.changed();
        check(!Crafting.encodeProcess(encoder,List.of(),List.of(PART)) && !Crafting.encodeProcess(encoder,List.of(INPUT),List.of())
            && !encoder.bays().isEmpty(),"refuse incomplete contracts without spending a blank");
        if (!test.expect(Crafting.encodeProcess(encoder,List.of(INPUT),List.of(PART.withQuantity(2),SECOND)),
                "Lattice process • encode a tagged input and two outputs")) return;
        var recipe=encoder.result().getItemStack(ZERO).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        check(provider()!=null && provider().online() && Containers.move(encoder.result(),ZERO,provider().bays(),ZERO,1)==1,
            "install on the cable face pointing into the chest");
        provider().changed();
        encoder.changed();
        node(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        node(1).changed();
        stock().insert(new ItemStack("Ingredient_Bar_Iron",8),false);
        stock().insert(INPUT,false);
        check(Crafting.request(node(6),recipe,1).startsWith("Queued") && node(5).reserved(INPUT)==3
            && count(stock(),new ItemStack("Ingredient_Bar_Iron"))==8,"reserve only the requested variant with no assembler");
        test.when(()->count(chest(),INPUT)==3,100,()->{
            check(count(chest(),INPUT)==3 && count(stock(),PART)==0 && count(stock(),SECOND)==0,
                "pay all three marked bars and never synthesize the promised products");
            chest().extract(3,INPUT::isStackableWith,false);
            check(returns().insert(PART,true)==1 && node(5).reserved(PART)==0 && returns().insert(PART,false)==1
                && node(5).reserved(PART)==1 && count(stock(),PART)==0 && node(5).pending()==1,
                "a pipe returns one copper to the CPU and leaves the partial receipt open");
        });
    }
    void restart() {
        check(node(5).pending()==1 && count(chest(),INPUT)==0 && node(5).reserved(PART)==1 && count(stock(),PART)==0,
            "partial receipt survives a restart without repeating the payment");
        check(returns().insert(SECOND,false)==1 && node(5).reserved(SECOND)==1 && node(5).pending()==1,
            "the second product can arrive before the first is complete");
        check(chest().insert(PART,false)==1,"the physical machine also returns a stack on its own face");
        test.later(55,()->{
            check(node(5).pending()==0 && count(stock(),PART)==2 && count(stock(),SECOND)==1
                && count(chest(),PART)==0 && count(stock(),INPUT)==0,"release exactly the two actual products and no extra ingredients");
            locked();
        });
    }

    private void locked() {
        provider().configure(Direction.SOUTH,null,1,0);
        provider().access(0,false);
        var recipe=provider().bays().getItemStack(ZERO).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        stock().insert(INPUT,false);
        check(Crafting.request(node(6),recipe,1).startsWith("Queued"),"queue against a signal-locked provider");
        test.later(20,()->{
            check(count(chest(),INPUT)==0 && node(5).reserved(INPUT)==3,"no dispatch without a high signal");
            chest().insert(new ItemStack("Ingredient_Bar_Gold"),false);
            provider().configure(Direction.SOUTH,null,4,0);
        });
        test.later(45,()->{
            check(count(chest(),INPUT)==0 && node(5).reserved(INPUT)==3,"blocking mode holds the whole batch while a chest is occupied");
            chest().extract(1,s->s.getItemId().equals("Ingredient_Bar_Gold"),false);
        });
        test.later(65,()->{
            check(count(chest(),INPUT)==3 && node(5).reserved(INPUT)==0,"clearing the machine unlocks one dispatch");
            chest().extract(3,INPUT::isStackableWith,false);
            chest().insert(PART,false);
        });
        test.later(90,()->{
            check(count(chest(),PART)==1 && node(7).port(Direction.UP).insert(PART,false)==1 && node(5).reserved(PART)==0
                && node(5).pending()==1 && count(stock(),PART)==3,"only the sending provider can acknowledge a locked delivery");
            chest().extract(1,PART::isStackableWith,false);
            returns().insert(SECOND,false);
            returns().insert(PART.withQuantity(2),false);
        });
        test.later(115,()->check(node(5).pending()==0 && count(stock(),PART)==5 && count(stock(),SECOND)==2,
            "the issuing provider accepts exactly the outstanding products"));
    }

    void visit(PretendPlayer player,Runnable done) {
        player.stand(x+3.5,y+1,z+2.5);
        var ref=player.ref().getReference();
        var items=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        items.clear();
        items.setItemStackForSlot(ZERO,INPUT,false);
        items.setItemStackForSlot((short)1,PART,false);
        items.setItemStackForSlot((short)2,SECOND,false);
        items.setItemStackForSlot((short)3,new ItemStack("Lattice_Blank_Pattern"),false);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        test.later(8,()->player.click("Tab4"));
        test.later(20,()->{
            check(player.text("SourceText").equals("Custom") && player.text("ActionText").equals("Encode process"),
                "open the custom process editor");
            player.click("Storage",3,false);
        });
        test.later(24,()->player.click("Storage",0,false));
        test.later(28,()->player.click("OnHand",0,false));
        test.later(32,()->player.click("Storage",1,true));
        test.later(36,()->player.type("ProcessCount","2147483648"));
        test.later(40,()->player.click("Set"));
        test.later(44,()->{
            check(player.slots("OnHand").getFirst().equals("1 Ingredient_Bar_Copper")
                && player.text("Reply").startsWith("Use 1"),"refuse an oversized single-slot delivery");
            player.type("ProcessCount","2");
        });
        test.later(48,()->player.click("Set"));
        test.later(52,()->player.click("OnHand",1,false));
        test.later(56,()->player.click("Storage",2,false));
        test.later(60,()->{
            check(player.slots("Targets").getFirst().equals("3 Ingredient_Bar_Iron")
                && player.slots("OnHand").getFirst().equals("2 Ingredient_Bar_Copper")
                && player.slots("OnHand").get(1).equals("1 Ingredient_Crystal_Cyan"),
                "two output rows use exact stacks and the requested quantity");
            player.click("Action");
        });
        test.later(64,()->{
            var contract=node(3).result().getItemStack(ZERO);
            check(!ItemStack.isEmpty(contract) && contract.equals(provider().bays().getItemStack(ZERO))
                && Containers.stacks(items).equals(List.of(INPUT,PART,SECOND)) && node(3).bays().isEmpty(),
                "same instructions yield the same pattern and spend only the blank");
            player.click("Output",0,false);
        });
        test.later(68,()->player.click("Storage",3,false));
        test.later(72,()->player.click("Sort"));
        test.later(76,()->player.click("Face"));
        test.later(80,()->{
            check(player.text("Reply").equals("Loaded pattern") && player.slots("OnHand").getFirst().equals("2 Ingredient_Bar_Copper")
                && player.slots("Targets").getFirst().equals("3 Ingredient_Bar_Iron"),"read and edit the real pattern after clearing the draft");
            player.dismiss();
            test.later(4,done);
        });
    }
}
