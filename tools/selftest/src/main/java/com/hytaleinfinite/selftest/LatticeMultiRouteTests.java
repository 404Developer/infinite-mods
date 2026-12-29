package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

/** Two equivalent contracts and one with an extra output. Stop the server
 * while the first shipment is still owned by the receiving machine. */
record LatticeMultiRouteTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack COPPER=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack GOLD=new ItemStack("Ingredient_Bar_Gold");
    private static final ItemStack PRODUCT=new ItemStack("Lattice_Prism");
    private static final short ZERO=0;
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice multiple recipes • "+msg); }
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
                provider().configure(EAST,null,4,0); // Inspect each return separately.
                at(3).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern",3),false);
                at(3).changed();
            });
        }
        test.later(17,()->test.when(()->cpu()!=null && cpu().online() && provider().online(),90,()->{
            if (resume) receive(0);
            else request();
        }));
    }

    private String program(short slot,ItemStack input,List<ItemStack> outputs) {
        var encoder=at(3);
        if (!Crafting.encodeProcess(encoder,List.of(input),outputs)) return "";
        var id=encoder.result().getItemStack(ZERO).getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
        if (Containers.move(encoder.result(),ZERO,provider().bays(),slot,1)!=1) return "";
        encoder.changed();
        provider().changed();
        return id;
    }

    private void request() {
        String first=program(ZERO,COPPER,List.of(PRODUCT));
        if (!check(!first.isEmpty() && !program((short)1,GOLD,List.of(PRODUCT,new ItemStack("Lattice_Prism_Dust"))).isEmpty()
            && !program((short)2,IRON,List.of(PRODUCT)).isEmpty(),"install three contracts with the same primary item")) return;
        if (!check(stock().insert(COPPER.withQuantity(5),false)==5 && stock().insert(GOLD.withQuantity(8),false)==8
            && Crafting.request(at(3),first,8).startsWith("Queued") && count(COPPER)==5 && count(GOLD)==8
            && cpu().reserved(COPPER)==0 && Crafting.cancelJob(cpu()),"different byproducts never authorize a substitution")) return;
        if (!check(stock().insert(IRON.withQuantity(3),false)==3 && Crafting.request(at(3),first,8).startsWith("Queued")
            && cpu().reserved(COPPER)==5 && cpu().reserved(IRON)==3 && count(GOLD)==8 && count(COPPER)+count(IRON)==0
            && Crafting.cancelJob(cpu()) && count(COPPER)==5 && count(IRON)==3 && !Crafting.cancelJob(cpu()),
            "reserve five copper and three iron and refund exactly once ("+cpu().status()+")")) return;
        check(Crafting.request(at(3),first,8).startsWith("Queued"),"request eight operations again");
        test.when(()->!ItemStack.isEmpty(machine().extract(1,COPPER::isStackableWith,true)),80,()->
            check(cpu().pending()==8 && cpu().reserved(COPPER)==4 && cpu().reserved(IRON)==3
                && COPPER.equals(machine().extract(10,s->true,true)),"save in flight with the first copper outside the CPU"));
    }
    private void receive(int delivered) {
        if (delivered==8) {
            test.when(()->count(PRODUCT)==8,70,()->check(count(PRODUCT)==8 && cpu().pending()==0 && count(IRON)==0
                && count(COPPER)==0 && count(GOLD)==8 && ItemStack.isEmpty(machine().extract(10,s->true,true)),
                "exactly eight products with all gold still in the drive"));
            return;
        }
        test.when(()->!ItemStack.isEmpty(machine().extract(1,s->true,true)),90,()->{
            var input=machine().extract(99,s->true,false);
            if (check((delivered<5 ? COPPER : IRON).equals(input) && cpu().pending()==8-delivered
                && provider().port(UP).insert(PRODUCT,false)==1 && cpu().pending()==7-delivered,
                "delivery "+(delivered+1)+" uses "+(ItemStack.isEmpty(input) ? "nothing" : input.getItemId())+" "+cpu().status()))
                test.later(1,()->receive(delivered+1));
        });
    }
}
