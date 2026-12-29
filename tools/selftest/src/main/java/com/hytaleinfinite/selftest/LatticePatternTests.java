package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import java.util.stream.IntStream;

/** A full processing pattern and an ordered delivery to four single-item slots. */
record LatticePatternTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack GOLD=new ItemStack("Ingredient_Bar_Gold",2);
    private static final ItemStack A=new ItemStack("Lattice_Memory_Card");
    private static final ItemStack B=new ItemStack("Lattice_Network_Tool");
    private static final ItemStack RESULT=new ItemStack("Lattice_Prism_Dust");
    private static ItemStack product(int i) {
        return new ItemStack("Ingredient_Bar_Copper",i==26 ? 3 : 1).withMetadata("Lot",Codec.INTEGER,i);
    }
    private boolean check(boolean ok,String reason) { return test.expect(ok,"Lattice patterns • "+reason); }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private Device terminal() { return node(3); }
    private Device cpu() { return node(5); }
    private ItemPort stock() { return node(2).port(Direction.UP); }
    private ItemPort chest() { return ItemLookup.find(world,x+4,y,z+1,Direction.UP); }
    private List<ItemStack> contents() {
        var list=new java.util.ArrayList<ItemStack>();
        chest().extract(Integer.MAX_VALUE,s->{ list.add(s); return false; },true);
        return list;
    }
    private boolean present(ItemStack sample) {
        return sample.equals(stock().extract(99,sample::isStackableWith,true));
    }
    void run(boolean resume) {
        if (!resume) {
            String[] line={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Pattern_Provider","Crafting_Storage_64K","Crafting_Terminal"};
            for (int i=0;i<line.length;i++) test.place(x+i,y,z,"Lattice_"+line[i],Direction.UP);
            test.place(x+4,y,z+1,"Lattice_Sky_Stone_Chest",Direction.UP);
        }
        test.when(()->terminal()!=null && terminal().online() && cpu()!=null && cpu().online() && chest()!=null,120,()->{
            if (!check(cpu()!=null && cpu().online() && chest()!=null,"ready for "+(resume ? "receipts" : "payment"))) return;
            if (resume) complete();
            else issue();
        });
    }
    private String install(short slot) {
        var pattern=terminal().result().getItemStack(SLOT);
        if (!check(Containers.move(terminal().result(),SLOT,node(4).bays(),slot,1)==1,"install into "+slot)) return "";
        node(4).changed();
        terminal().changed();
        return pattern.getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
    }
    private void issue() {
        node(4).configure(Direction.SOUTH,null,0,0);
        node(1).bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_16K"),false);
        node(1).changed();
        var blanks=new ItemStack("Lattice_Blank_Pattern",5);
        terminal().bays().setItemStackForSlot(SLOT,blanks,false);
        terminal().changed();
        var inputs=IntStream.range(0,82).mapToObj(i->i==80 ? GOLD : IRON).toList();
        var outputs=IntStream.range(0,28).mapToObj(LatticePatternTests::product).toList();
        var full=inputs.subList(0,81);
        var products=outputs.subList(0,27);
        check(!Crafting.encodeProcess(terminal(),inputs,products) && !Crafting.encodeProcess(terminal(),full,outputs)
            && terminal().result().isEmpty() && blanks.equals(terminal().bays().getItemStack(SLOT)),
            "reject input 82 and output 28 with no charge");
        if (!check(Crafting.encodeProcess(terminal(),full,products),"write all 81 inputs and 27 outputs")) return;
        var id=install(SLOT);
        check(Crafting.encodeProcess(terminal(),full,products) && terminal().result().getItemStack(SLOT).equals(node(4).bays().getItemStack(SLOT)),
            "keep an identical editable copy and three blanks");
        check(stock().insert(IRON.withQuantity(80),false)==80 && stock().insert(GOLD,false)==2
            && Crafting.request(node(6),id,1).startsWith("Queued"),"queue the full contract");
        test.when(()->contents().size()>=2,100,()->{
            var paid=contents();
            if (!check(paid.stream().filter(IRON::isStackableWith).mapToInt(ItemStack::getQuantity).sum()==80 && paid.contains(GOLD)
                    && !present(IRON) && !present(GOLD),"pay 80 iron and both final-slot gold ("+cpu().status()+" "+paid+")")) return;
            for (var s:paid) chest().extract(s.getQuantity(),s::isStackableWith,false);
            check(node(4).port(Direction.UP).insert(product(26),false)==3 && cpu().reserved(product(26))==3
                && cpu().pending()==1 && !present(product(0)),"receive the last output before shutdown");
        });
    }
    private void complete() {
        if (!check(cpu().pending()==1 && cpu().reserved(product(26))==3 && contents().isEmpty(),
            "restore all outstanding products without repeating payment")) return;
        var returns=node(4).port(Direction.UP);
        check(IntStream.range(1,26).allMatch(i->returns.insert(product(i),false)==1 && cpu().reserved(product(i))==1)
            && cpu().pending()==1 && !present(product(26)),"hold every secondary lot until the primary arrives");
        check(returns.insert(product(0),false)==1,"finish the primary lot last");
        test.when(()->cpu().pending()==0 && present(product(26)),100,()->{
            check(IntStream.range(0,27).allMatch(i->present(product(i))) && contents().isEmpty(),"all 27 lots credited exactly once");
            ordered();
        });
    }
    private void ordered() {
        int max=IRON.getItem().getMaxStack();
        var input=List.of(A,A,B,A,IRON.withQuantity(max+5));
        var spare=terminal().result().getItemStack(SLOT);
        terminal().result().clear();
        if (!check(Crafting.encodeProcess(terminal(),input,List.of(RESULT)),"two repeated ingredients around a different one")) return;
        var id=install((short)1);
        terminal().result().setItemStackForSlot(SLOT,spare,false);
        terminal().changed();
        var expected=List.of(A,A,B,A,IRON.withQuantity(max),IRON.withQuantity(5));
        check(A.getItem().getMaxStack()==1 && B.getItem().getMaxStack()==1
            && expected.stream().allMatch(s->stock().insert(s,false)==s.getQuantity())
            && Crafting.request(node(6),id,1).startsWith("Queued"),"queue single-item slots and one large quantity");
        test.when(()->contents().size()==6,90,()->{
            var received=contents();
            check(received.size()>=4 && input.subList(0,4).equals(received.subList(0,4)),
                "single-item slots preserve A A B A in order ("+cpu().status()+")");
            check(expected.equals(received),"one multi-stack ingredient delivered as "+max+" then five");
            for (var s:expected) chest().extract(s.getQuantity(),s::isStackableWith,false);
            chest().insert(RESULT,false);
            test.when(()->present(RESULT),50,()->check(present(RESULT) && cpu().pending()==0,"collect one physical result"));
        });
    }

    void visit(PretendPlayer player,Runnable done) {
        player.stand(x+3.5,y+1,z+1.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        test.later(5,()->{
            check(player.text("SourceText").equals("Custom") && player.slots("Targets").getFirst().equals("1 Ingredient_Bar_Iron"),
                "opening a saved process restores the first input page");
            player.click("Previous");
        });
        test.later(10,()->{
            check(player.text("StockCaption").contains("9 OF 9") && player.slots("Targets").get(8).equals("2 Ingredient_Bar_Gold"),
                "reach input 81");
            player.click("OnHand",8,false);
        });
        test.later(15,()->player.click("Previous"));
        test.later(20,()->{
            check(player.text("StockLabel").contains("3 OF 3") && player.slots("OnHand").get(8).equals("3 Ingredient_Bar_Copper")
                && player.slots("Targets").get(8).equals("2 Ingredient_Bar_Gold"),"reach output 27 without moving the input page");
            player.click("OnHand",8,true);
        });
        test.later(23,()->{
            check(player.slots("OnHand").get(8).equals("2 Ingredient_Bar_Copper"),"right-click subtracts exactly one");
            player.click("OnHand",7,true);
        });
        test.later(26,()->player.click("Action"));
        test.later(30,()->{
            check(player.text("Reply").equals("Process encoded") && terminal().bays().getItemStack(SLOT).getQuantity()==2
                && !terminal().result().getItemStack(SLOT).equals(node(4).bays().getItemStack(SLOT)),"rewrite while leaving both blanks alone");
            player.click("Face");
        });
        test.later(35,()->player.click("OnHand",8,false));
        test.later(40,()->player.click("Previous"));
        test.later(45,()->{
            check(!player.slots("OnHand").get(7).contains("Copper") && player.slots("OnHand").get(8).equals("2 Ingredient_Bar_Copper"),
                "reopen the edited final output with its empty neighbor");
            terminal().result().setItemStackForSlot(SLOT,node(4).bays().getItemStack((short)1),false);
            terminal().changed();
            player.click("Action");
        });
        test.later(50,()->{
            check(terminal().result().getItemStack(SLOT).equals(node(4).bays().getItemStack((short)1))
                && terminal().bays().getItemStack(SLOT).getQuantity()==2 && player.text("Reply").contains("changed"),
                "a second editor's replacement is never overwritten");
            player.dismiss();
            test.later(4,done);
        });
    }
}
