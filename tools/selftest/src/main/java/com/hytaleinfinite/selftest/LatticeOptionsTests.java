package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.lattice.Console;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

/** Program a mixed input on a sparse row from a real terminal. */
record LatticeOptionsTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack COPPER=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack GOLD=new ItemStack("Ingredient_Bar_Gold");
    private static final ItemStack PRODUCT=new ItemStack("Lattice_Prism");
    private static final short ZERO=0;
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice options • "+msg); }
    private Device at(int dx) { return Device.at(world,x+dx,y,z); }
    private Device cpu() { return at(4); }
    private Device provider() { return at(5); }
    private ItemPort stock() { return at(2).port(UP); }
    private ItemPort machine() { return ItemLookup.find(world,x+6,y,z,WEST); }
    private int count(ItemStack sample) {
        var stack=stock().extract(64,sample::isStackableWith,true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }

    void run(boolean resume) {
        if (!resume) {
            String[] row={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Crafting_Storage_1K","Pattern_Provider","Sky_Stone_Chest"};
            for (int i=0;i<row.length;i++) test.place(x+i,y,z,"Lattice_"+row[i],UP);
            test.later(8,()->{
                at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
                at(1).changed();
                provider().configure(EAST,null,0,0);
                at(3).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern",4),false);
                at(3).changed();
            });
        }
        test.later(17,()->test.when(()->cpu()!=null && cpu().online() && provider().online(),90,()->{
            if (resume) return;
            var water=Crafting.fluidSample("Water",1000);
            check(Crafting.encodeProcess(at(3),List.of(water),List.of(water))
                && at(3).bays().getItemStack(ZERO).getQuantity()==3,"a pass-through water process spends exactly one blank");
            at(3).result().removeItemStackFromSlot(ZERO);
            at(3).changed();
            if (!program(ZERO,DUST,List.of(GOLD.withQuantity(4))).isEmpty())
                check(Crafting.encodeProcess(at(3),List.of(COPPER),List.of(PRODUCT)),"prepare base pattern and separate gold route");
        }));
    }

    private static final ItemStack DUST=new ItemStack("Lattice_Prism_Dust");
    private static final ItemStack OTHER=new ItemStack("Lattice_Matter_Ball");

    private String program(short slot,ItemStack input,List<ItemStack> outputs) {
        var encoder=at(3);
        if (!Crafting.encodeProcess(encoder,List.of(input),outputs)) return "";
        var id=encoder.result().getItemStack(ZERO).getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
        if (Containers.move(encoder.result(),ZERO,provider().bays(),slot,1)!=1) return "";
        encoder.changed();
        provider().changed();
        return id;
    }

    void visit(PretendPlayer player,Runnable done) {
        var ref=player.ref().getReference();
        var inv=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        var samples=List.of(COPPER.withQuantity(4),GOLD.withQuantity(2),IRON,OTHER);
        var saved=new ItemStack[samples.size()];
        for (short i=0;i<samples.size();i++) {
            saved[i]=inv.getItemStack(i);
            inv.setItemStackForSlot(i,samples.get(i),false);
        }
        player.stand(x+3.5,y+1,z+1.5);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        test.later(4,()->player.click("Targets",0,true));
        test.later(8,()->player.click("Targets",8,false));
        test.later(12,()->player.click("Storage",0,false));
        test.later(16,()->player.click("ToolToggle"));
        test.later(20,()->{
            check(player.text("StockLabel").contains("INPUT 9") && player.slots("Targets").get(8).equals("4 Ingredient_Bar_Copper"),
                "choose four units at the ninth input ("+player.text("StockLabel")+")");
            player.click("Storage",3,false);
        });
        test.later(24,()->player.click("Storage",2,false));
        test.later(28,()->player.click("Storage",1,false));
        test.later(32,()->player.click("Storage",1,false));
        test.later(36,()->{
            check(player.text("Reply").contains("Already") && player.slots("OnHand").get(2).equals("1 Ingredient_Bar_Gold"),
                "reject duplicates and ignore the size of the substitute stack");
            player.click("OnHand",0,true);
        });
        test.later(40,()->player.click("Action"));
        test.later(44,()->{
            check(player.text("Reply").equals("Process encoded") && at(3).bays().getItemStack(ZERO).getQuantity()==1,
                "rewrite the pattern on the same blank ("+player.text("Reply")+")");
            player.click("Face");
        });
        test.later(48,()->player.click("ToolToggle"));
        test.later(52,()->{
            check(!player.slots("OnHand").contains("1 Ingredient_Bar_Iron"),"input one has no options");
            player.click("Targets",8,false);
        });
        test.later(56,()->{
            var choices=player.slots("OnHand");
            boolean ok=choices.get(0).equals("1 Ingredient_Bar_Iron") && choices.get(1).equals("1 Ingredient_Bar_Gold")
                && !choices.contains("1 Lattice_Matter_Ball") && player.slots("Targets").get(8).equals("4 Ingredient_Bar_Copper");
            for (short i=0;i<samples.size();i++) {
                ok&=samples.get(i).equals(inv.getItemStack(i));
                inv.setItemStackForSlot(i,saved[i],false);
            }
            check(ok,"reopen sparse choices without consuming samples "+choices);
            player.dismiss();
            test.later(4,()->issue(()->challenge(player,done)));
        });
    }

    private void challenge(PretendPlayer player,Runnable done) {
        if (!check(Crafting.encodeProcess(at(3),List.of(COPPER,COPPER,IRON,COPPER),List.of(DUST)),
                "four lines with overlapping inputs")) { done.run(); return; }
        var ref=player.ref().getReference();
        var inv=ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        var samples=List.of(GOLD,IRON,COPPER);
        var saved=new ItemStack[samples.size()];
        for (short i=0;i<samples.size();i++) {
            saved[i]=inv.getItemStack(i);
            inv.setItemStackForSlot(i,samples.get(i),false);
        }
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+3,y,z)));
        test.later(4,()->player.click("ToolToggle"));
        for (int i=0;i<3;i++) {
            int slot=i;
            test.later(8+8*i,()->player.click("Targets",slot,false));
            test.later(12+8*i,()->player.click("Storage",slot,false));
        }
        test.later(33,()->player.click("Action"));
        test.later(37,()->{
            for (short i=0;i<saved.length;i++) inv.setItemStackForSlot(i,saved[i],false);
            var id=at(3).result().getItemStack(ZERO).getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
            boolean ok=player.text("Reply").equals("Process encoded");
            player.dismiss();
            if (!check(ok && Containers.move(at(3).result(),ZERO,provider().bays(),(short)2,1)==1,
                "three option sets and a final exact line")) { done.run(); return; }
            provider().changed();
            at(3).changed();
            if (!check(count(GOLD)==1 && stock().insert(GOLD,false)==1 && stock().insert(COPPER.withQuantity(6),false)==6
                && Crafting.request(at(3),id,2).startsWith("Queued") && cpu().reserved(GOLD)==2 && cpu().reserved(COPPER)==6,
                "reassign the first line to gold and reserve six copper for the rest ("+cpu().status()+")")) {
                done.run(); return;
            }
            overlap(2,done);
        });
    }
    private void overlap(int left,Runnable done) {
        if (left==0) {
            test.when(()->cpu().reserved(DUST)==0,60,()->{
                check(count(DUST)==2 && count(GOLD)==0 && count(COPPER)==0 && count(PRODUCT)==2
                    && ItemStack.isEmpty(machine().extract(1,s->true,true)) && cpu().pending()==0,
                    "both exact lines protected across the order");
                done.run();
            });
            return;
        }
        test.when(()->!ItemStack.isEmpty(machine().extract(1,s->true,true)),75,()->{
            if (check(GOLD.equals(machine().extract(1,s->true,false))
                && COPPER.withQuantity(3).equals(machine().extract(3,s->true,false))
                && provider().port(UP).insert(DUST,false)==1 && cpu().pending()==left-1,
                "one gold then three copper in original slot order ("+left+" left)"))
                test.later(1,()->overlap(left-1,done));
            else done.run();
        });
    }

    private void issue(Runnable done) {
        var id=at(3).result().getItemStack(ZERO).getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
        if (!check(Containers.move(at(3).result(),ZERO,provider().bays(),(short)1,1)==1,"install choices")) {done.run();return;}
        provider().changed();
        at(3).changed();
        var marked=IRON.withMetadata("Stamp",Codec.INTEGER,9);
        if (!check(stock().insert(COPPER.withQuantity(2),false)==2 && stock().insert(IRON,false)==1
            && stock().insert(GOLD.withQuantity(2),false)==2 && stock().insert(OTHER.withQuantity(5),false)==5
            && stock().insert(marked.withQuantity(3),false)==3 && Crafting.request(at(3),id,2).startsWith("Queued")
            && cpu().reserved(GOLD)==0 && count(GOLD)==2 && Crafting.cancelJob(cpu()),
            "five of eight units block the order despite excluded and marked stock")) {done.run();return;}
        if (!check(stock().insert(DUST,false)==1 && Crafting.request(at(3),id,2).startsWith("Queued")
            && cpu().reserved(IRON)==1 && cpu().reserved(GOLD)==2 && cpu().reserved(COPPER)==2
            && cpu().reserved(DUST)==1,"reserve 2 + 1 + 2 and one child batch ("+cpu().status()+")")) {done.run();return;}
        receive(0,0,marked,done);
    }
    private void receive(int made,int supply,ItemStack marked,Runnable done) {
        if (made==2) {
            test.when(()->cpu().reserved(PRODUCT)==0,90,()->{
                check(count(PRODUCT)==2 && count(GOLD)==1 && count(OTHER)==5 && count(marked)==3 && supply==1
                    && count(IRON)==0 && count(COPPER)==0 && count(DUST)==0 && cpu().pending()==0,
                    "closed option order with one leftover and all excluded stock");
                done.run();
            });
            return;
        }
        test.when(()->!ItemStack.isEmpty(machine().extract(1,s->true,true)),90,()->{
            var dust=machine().extract(1,DUST::isStackableWith,false);
            if (!ItemStack.isEmpty(dust)) {
                if (check(supply==0 && made==1 && provider().port(UP).insert(GOLD.withQuantity(4),false)==4,
                    "make a permitted alternative for the second delivery")) test.later(1,()->receive(made,supply+1,marked,done));
                else done.run();
                return;
            }
            int paid=0;
            for (var ing:List.of(IRON,COPPER,GOLD)) {
                var stack=machine().extract(4,ing::isStackableWith,false);
                if (!ItemStack.isEmpty(stack)) paid+=stack.getQuantity();
            }
            if (check(paid==4 && provider().port(UP).insert(PRODUCT,false)==1,"pay four items in batch "+(made+1)))
                test.later(1,()->receive(made+1,supply,marked,done));
            else done.run();
        });
    }
}
