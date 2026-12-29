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

/** An exact job must reject worn tools. A second process uses one tool
 * from a child order, returning it with one less point on each pass. */
record LatticeGearLoopTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack COPPER=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack GOLD=new ItemStack("Ingredient_Bar_Gold");
    private static final ItemStack PRODUCT=new ItemStack("Lattice_Prism");
    private static final short ZERO=0;
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice gearloop • "+msg); }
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
                at(3).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern",5),false);
                at(3).changed();
            });
        }
        test.later(17,()->test.when(()->cpu()!=null && cpu().online() && provider().online(),90,()->{
            if (resume) receive(0);
            else request();
        }));
    }

    private String program(short slot,List<ItemStack> inputs,List<ItemStack> outputs) {
        var encoder=at(3);
        if (!Crafting.encodeProcess(encoder,inputs,outputs)) return "";
        var id=encoder.result().getItemStack(ZERO).getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
        if (Containers.move(encoder.result(),ZERO,provider().bays(),slot,1)!=1) return "";
        encoder.changed();
        provider().changed();
        return id;
    }

    private static final ItemStack TOOL=new ItemStack("Lattice_Prism_Pickaxe");
    private static final ItemStack STAMPED=TOOL.withMetadata("Stamp",Codec.INTEGER,7);
    private static final ItemStack BROKEN=TOOL.withDurability(0);
    private static final ItemStack DUST=new ItemStack("Lattice_Prism_Dust");
    private static final int N=100;
    private ItemStack take(ItemStack sample,int amount,boolean simulate) {
        return machine().extract(amount,sample::isStackableWith,simulate);
    }
    private void request() {
        var fresh=program(ZERO,List.of(GOLD),List.of(TOOL));
        var exact=program((short)1,List.of(TOOL),List.of(IRON));
        var worn=TOOL.withDurability(147);
        if (!check(!fresh.isEmpty() && !exact.isEmpty() && stock().insert(worn,false)==1
                && Crafting.request(at(3),exact,1).startsWith("Queued") && cpu().reserved(worn)==0
                && count(worn)==1 && Crafting.cancelJob(cpu()) && worn.equals(stock().extract(1,worn::isStackableWith,false)),
                "a worn tool cannot stand in for a pristine tool in an exact job")) return;
        var bad=program((short)2,List.of(GOLD.withQuantity(42)),List.of(worn));
        var make=program((short)3,List.of(COPPER.withQuantity(3),IRON.withQuantity(2)),List.of(worn));
        var work=program((short)4,List.of(TOOL,DUST),List.of(PRODUCT,TOOL.withDurability(TOOL.getDurability()-1)));
        if (!check(!bad.isEmpty() && !make.isEmpty() && !work.isEmpty() && stock().insert(BROKEN,false)==1
                && stock().insert(STAMPED,false)==1 && stock().insert(DUST.withQuantity(N),false)==N
                && Crafting.request(at(3),work,N).startsWith("Queued") && cpu().reserved(DUST)==0
                && count(BROKEN)==1 && count(STAMPED)==1 && Crafting.cancelJob(cpu()),
                "broken and custom tools do not qualify for the return loop")) return;
        if (!check(stock().insert(COPPER.withQuantity(3),false)==3 && stock().insert(IRON.withQuantity(2),false)==2
                && Crafting.request(at(3),work,N).startsWith("Queued") && cpu().reserved(DUST)==N
                && cpu().reserved(COPPER)==3 && cpu().reserved(IRON)==2 && cpu().reserved(worn)==0,
                "choose the affordable worn output once for 100 uses ("+cpu().status()+")")) return;
        test.when(()->!ItemStack.isEmpty(take(COPPER,3,true)),90,()->{
            if (!check(COPPER.withQuantity(3).equals(take(COPPER,3,false)) && IRON.withQuantity(2).equals(take(IRON,2,false))
                && provider().port(UP).insert(worn,false)==1 && cpu().pending()==N,
                "pay for the exact tool before using it")) return;
            test.when(()->!ItemStack.isEmpty(take(worn,1,true)),90,()->check(worn.equals(take(worn,1,true))
                && DUST.equals(take(DUST,1,true)) && cpu().reserved(worn)==0 && cpu().pending()==N,
                "save with the 147 point tool in the receiving chest"));
        });
    }
    private void receive(int done) {
        var tool=TOOL.withDurability(147-done);
        test.when(()->!ItemStack.isEmpty(take(tool,1,true)),90,()->{
            var after=tool.withDurability(tool.getDurability()-1);
            var inlet=provider().port(UP);
            if (!tool.equals(take(tool,1,false)) || !DUST.equals(take(DUST,1,false)) || cpu().pending()!=N-done
                    || inlet.insert(PRODUCT,false)!=1 || cpu().pending()!=N-done
                    || inlet.insert(after,false)!=1 || cpu().pending()!=N-done-1) {
                check(false,"unexpected tool or receipt after "+done+" ("+cpu().status()+")");
                return;
            }
            if (done%25==0) check(cpu().reserved(after)==1 && cpu().reserved(TOOL)==0 && cpu().reserved(PRODUCT)==done+1,
                "wear charged on pass "+(done+1));
            if (done+1<N) test.later(1,()->receive(done+1));
            else test.when(()->cpu().reserved(PRODUCT)==0,80,()->{
                int total=0;
                while (total<N) {
                    var made=stock().extract(N-total,PRODUCT::isStackableWith,false);
                    if (ItemStack.isEmpty(made)) break;
                    total+=made.getQuantity();
                }
                check(total==N && cpu().pending()==0 && after.equals(stock().extract(1,after::isStackableWith,false))
                    && BROKEN.equals(stock().extract(1,BROKEN::isStackableWith,false))
                    && STAMPED.equals(stock().extract(1,STAMPED::isStackableWith,false))
                    && ItemStack.isEmpty(stock().extract(1,s->true,true)) && ItemStack.isEmpty(machine().extract(1,s->true,true)),
                    "100 exact tool receipts, 47 durability left, broken and stamped tools untouched");
            });
        });
    }
}
