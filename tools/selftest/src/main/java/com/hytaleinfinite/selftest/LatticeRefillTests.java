package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.UP;

record LatticeRefillTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack BLANK=new ItemStack("Lattice_Blank_Pattern");
    private static final ItemStack COST=new ItemStack("Ingredient_Bar_Iron",4);
    private static final ItemStack FIRST=new ItemStack("Ingredient_Bar_Copper",2);
    private static final ItemStack SECOND=new ItemStack("Ingredient_Crystal_Cyan").withMetadata("Grade",Codec.INTEGER,8);
    private static final ItemStack THIRD=new ItemStack("Ingredient_Bar_Gold",3);

    private void check(boolean ok,String msg) {test.expect(ok,"Lattice blank supply • "+msg);}
    private Device device(int i) {return Device.at(world,x+i,y,z);}
    private ItemPort storage() {return device(2).port(UP);}
    private int count(ItemStack sample) {
        var held=storage().extract(50,sample::isStackableWith,true);
        return ItemStack.isEmpty(held) ? 0 : held.getQuantity();
    }
    private boolean encode() {return Crafting.encodeProcess(device(3),List.of(COST),List.of(FIRST,SECOND));}
    void visit(PretendPlayer p,Runnable done) {
        String[] blocks={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Pattern_Terminal"};
        for (int i=0;i<blocks.length;i++) test.place(x+i,y,z,"Lattice_"+blocks[i],UP);
        p.stand(x+3.5,y+1,z+2.5);
        test.when(()->device(4)!=null && device(4).online(),140,()->{
            device(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
            device(1).changed();
            test.later(8,()->prepare(p,done));
        });
    }
    private void prepare(PretendPlayer p,Runnable done) {
        var protectedBlank=BLANK.withMetadata("Grade",Codec.INTEGER,3);
        var encoder=device(3);
        check(storage().insert(protectedBlank,false)==1 && !encode() && count(protectedBlank)==1,"only ordinary network blanks are eligible");
        check(storage().insert(BLANK.withQuantity(4),false)==4 && !Crafting.encodeProcess(encoder,List.of(),List.of(FIRST))
            && count(BLANK)==4 && encoder.bays().isEmpty(),"invalid design never pulls from storage");
        check(encode() && BLANK.equals(encoder.bays().getItemStack(ZERO)) && count(BLANK)==2,"encode one from storage and stage a spare");
        check(!encode() && count(BLANK)==2,"occupied output prevents a second withdrawal");
        encoder.result().clear();
        check(encode() && BLANK.equals(encoder.bays().getItemStack(ZERO)) && count(BLANK)==1,"using the staged blank refills just one");
        encoder.result().setItemStackForSlot(ZERO,BLANK,false);
        check(encode() && count(BLANK)==1 && BLANK.equals(encoder.bays().getItemStack(ZERO)),"reuse an erased card in the output tray first");
        var ref=p.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.clear();
        short slot=0;
        for (var s:List.of(COST,FIRST,SECOND,THIRD)) bag.setItemStackForSlot(slot++,s,false);
        open(p);
        test.later(10,()->p.click("Tab4"));
        test.later(25,()->p.click("Storage",0,false));
        test.later(30,()->p.click("OnHand",2,false));
        test.later(35,()->p.click("Storage",1,false));
        test.later(40,()->{
            check(!p.seen().contains("#Pace"),"no output switch for a single product");
            p.click("OnHand",6,false);
        });
        test.later(45,()->p.click("Storage",2,false));
        test.later(50,()->p.click("Previous"));
        test.later(55,()->p.click("OnHand",8,false));
        test.later(60,()->p.click("Storage",3,false));
        test.later(65,()->{
            check(p.text("PaceText").equals("Cycle main") && p.seen().contains("#Pace") && p.slots("OnHand").get(8).equals("3 Ingredient_Bar_Gold"),
                "switch products across three pages "+p.text("PaceText")+" "+p.slots("OnHand"));
            p.click("Pace");
        });
        test.later(70,()->{
            var line=p.slots("OnHand");
            check(line.get(0).isEmpty() && line.get(2).equals("1 Ingredient_Crystal_Cyan") && line.get(6).equals("3 Ingredient_Bar_Gold"),
                "output order rotated without moving the gaps "+line);
            p.dismiss();
        });
        test.later(76,()->open(p));
        test.later(82,()->p.click("Action"));
        test.later(89,()->{
            var product=Crafting.patternIcon(device(4).result().getItemStack(ZERO));
            check(SECOND.equals(product) && device(4).bays().isEmpty() && count(BLANK)==0 && count(protectedBlank)==1,
                "preserve metadata and use the last ordinary blank "+product+" "+p.text("Reply"));
            check(p.seen().contains("#Erase"),"can erase the encoded card");
            p.click("Erase");
        });
        test.later(96,()->{
            check(BLANK.equals(device(4).result().getItemStack(ZERO)) && !p.seen().contains("#Erase")
                && p.slots("OnHand").get(2).equals("1 Ingredient_Crystal_Cyan"),"erasing leaves the draft intact");
            p.click("Action");
        });
        test.later(103,()->{
            check(SECOND.equals(Crafting.patternIcon(device(4).result().getItemStack(ZERO))) && count(BLANK)==0,
                "re-encode a cleared card without taking another blank");
            p.click("OnHand",6,false);
        });
        test.later(110,()->p.click("Previous"));
        test.later(117,()->{
            check(p.slots("OnHand").get(8).equals("2 Ingredient_Bar_Copper"),"the original main product moved to output 27");
        });
        test.later(124,()->{
            p.dismiss();
            encoder.result().clear();
            check(encode() && encoder.bays().isEmpty(),"consume staged card with no blanks left");
            encoder.result().clear();
            check(!encode() && count(protectedBlank)==1 && encoder.result().isEmpty(),"no blanks left means no new pattern");
            test.later(5,()->exact(p,done));
        });
    }

    private void exact(PretendPlayer p,Runnable done) {
        var ref=p.ref().getReference();
        var bag=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bag.setItemStackForSlot((short)5,new ItemStack(com.hytaleinfinite.api.fluid.FluidContainers.WATER),false);
        open(p);
        test.later(8,()->p.middleClick("Targets",0));
        test.later(14,()->{
            check(p.text("ProcessCount").equals("4"),"pick a precise input count "+p.text("ProcessCount"));
            p.middleClick("OnHand",6);
        });
        test.later(20,()->{
            check(p.text("ProcessCount").equals("3"),"pick a precise output count "+p.text("ProcessCount"));
            p.middleClick("Targets",5);
        });
        test.later(26,()->{
            check(p.text("ProcessCount").isEmpty(),"an empty slot clears the previous number");
            p.click("Storage",5,true);
        });
        test.later(32,()->p.middleClick("Targets",5));
        test.later(38,()->{
            check(p.text("ProcessCount").equals("1000"),"select fluid quantity in millibuckets "+p.text("ProcessCount"));
            p.type("ProcessCount","250*2");
        });
        test.later(44,()->p.click("Set"));
        test.later(50,()->{
            check(p.text("Value").equals("500 mB per batch") && bag.getItemStack((short)5).getQuantity()==1,
                "exact formula changes the draft only "+p.text("Value"));
            p.dismiss();
            test.later(5,done);
        });
    }
    private void open(PretendPlayer p) {
        p.open(Console.open(p.ref(),BlockModule.getBlockEntity(world,x+4,y,z)));
    }
}
