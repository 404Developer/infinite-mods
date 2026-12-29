package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.ArrayList;
import java.util.List;

/** Two adjacent machines are eligible on alternating faces. Shut down between their turns. */
record LatticeDeliveryTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack GATE=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack RESULT=new ItemStack("Ingredient_Bar_Gold");
    private static final ItemStack OTHER=new ItemStack("Ingredient_Crystal_Cyan");
    private static final KeyedCodec<String> RECIPE=new KeyedCodec<>("LatticeRecipe",Codec.STRING);

    private void check(boolean pass,String what) { test.expect(pass,"Lattice delivery • "+what); }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private ItemPort stock() { return node(2).port(Direction.UP); }
    private ItemPort chest(int k) { return ItemLookup.find(world,x+4,y,z+k,Direction.UP); }
    private int count(int k,ItemStack item,boolean take) {
        var found=chest(k).extract(99,s->s.getItemId().equals(item.getItemId()),!take);
        return ItemStack.isEmpty(found) ? 0 : found.getQuantity();
    }
    private String pattern(int slot,ItemStack input,ItemStack output) {
        var encoder=node(3);
        encoder.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
        check(Crafting.encodeProcess(encoder,List.of(input),List.of(output))
            && Containers.move(encoder.result(),ZERO,node(4).bays(),(short)slot,1)==1,"fit processing pattern "+slot);
        node(4).changed();
        return node(4).bays().getItemStack((short)slot).getFromMetadataOrNull(RECIPE);
    }

    void build() {
        String[] line={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Pattern_Provider",
            "Crafting_Storage_1K","Crafting_Terminal"};
        for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],Direction.UP);
        test.place(x+5,y+1,z,"Lattice_Crafting_Accelerator",Direction.UP);
        test.place(x+5,y+2,z,"Lattice_Crafting_Storage_4K",Direction.UP);
        for (int k:new int[]{-1,1}) test.place(x+4,y,z+k,"Lattice_Sky_Stone_Chest",Direction.UP);
        test.later(51,this::issue);
    }

    private void issue() {
        node(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"));
        node(1).changed();
        node(4).access(2,true);
        String id=pattern(0,BAR,RESULT);
        pattern(1,GATE,OTHER);
        check(chest(-1).insert(GATE.withMetadata("Lot",Codec.INTEGER,3),false)==1 && chest(1).insert(BAR,false)==1
            && stock().insert(BAR.withQuantity(2),false)==2 && Crafting.request(node(6),id,2).startsWith("Queued"),
            "queue at a provider facing two busy machines");
        test.later(25,()->{
            check(node(5).reserved(BAR)==2 && count(-1,BAR,false)==0 && count(1,BAR,true)==1 && count(-1,GATE,true)==1,
                "both a current input and a tagged input from another installed pattern block delivery");
            chest(-1).insert(OTHER,false);
            chest(1).insert(OTHER,false);
        });
        test.later(51,()->check(count(-1,BAR,true)==1 && count(1,BAR,false)==1 && node(5).reserved(BAR)==0
            && count(-1,OTHER,false)==1,"unrelated contents remain while north and south take one batch each"));
    }

    void restart() {
        check(node(5).pending()==2 && node(5).reserved(BAR)==0 && node(4).port(Direction.UP).insert(RESULT,false)==1,
            "return the first batch after restart");
        test.later(25,()->{
            check(count(1,BAR,true)==1 && count(-1,BAR,false)==0 && count(-1,OTHER,false)==1 && count(1,OTHER,false)==1,
                "both destinations survive shutdown without a second debit");
            node(4).port(Direction.UP).insert(RESULT,false);
        });
        test.later(47,()->{
            var got=stock().extract(3,RESULT::isStackableWith,false);
            check(RESULT.withQuantity(2).equals(got) && node(5).pending()==0,"both real results release once");
            String id=node(4).bays().getItemStack(ZERO).getFromMetadataOrNull(RECIPE);
            node(4).configure(Direction.SOUTH,null,1,0);
            check(stock().insert(BAR.withQuantity(5),false)==5 && Crafting.request(node(6),id,5).startsWith("Queued")
                && node(5).reserved(BAR)==5,"five inputs are held inside a multi-block CPU");
            test.place(x,y,z,"air",Direction.UP);
        });
        test.later(70,()->{
            check(!node(5).online() && node(5).reserved(BAR)==5,"take the CPU offline with all five items reserved");
            var returned=new ArrayList<ItemStack>();
            boolean removed=true;
            for (int j:new int[]{1,2,0}) {
                int height=y+j;
                removed&=ScatterOnBreak.collect(world,BlockPos.pack(x+5,height,z),
                    ()->Blocks.place(world,x+5,height,z,"air",Direction.UP),returned::add);
            }
            check(removed && returned.stream().mapToInt(ItemStack::getQuantity).sum()==5
                && returned.stream().allMatch(BAR::isStackableWith),"breaking all three offline CPU blocks returns the reservation only once");
        });
    }
}
