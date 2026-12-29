package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.List;

/** Each line runs the same two-batch request across shutdown. The two waits are provider state,
 * independent of the CPU's inventory and of the old strict return and pulse-to-start programs. */
record LatticeLockTests(SelfTest test,World world,int x,int y,int z,boolean part,boolean pulse,boolean initiallyHigh) {
    private static final short ZERO=0;
    private static final ItemStack BAR=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack KEY=new ItemStack("Ingredient_Bar_Gold");
    private static final ItemStack PRODUCT=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack SECOND=new ItemStack("Ingredient_Crystal_Cyan");
    private void check(boolean pass,String message) {
        test.expect(pass,"Lattice "+(part ? "mounted" : "block")+(pulse ? initiallyHigh ? " pulse high" : " pulse low" : " result")+" • "+message);
    }
    private Device node(int i) { return Device.at(world,x+i,y,z); }
    private Device provider() { return part ? node(4).part(Direction.SOUTH) : node(4); }
    private ItemPort inlet() { return node(4).port(Direction.SOUTH); }
    private ItemPort stock() { return node(2).port(Direction.UP); }
    private ItemPort machine() { return ItemLookup.find(world,x+4,y,z+1,Direction.UP); }
    private int count(ItemPort port,ItemStack stack,boolean take) {
        var result=port.extract(99,stack::isStackableWith,!take);
        return ItemStack.isEmpty(result) ? 0 : result.getQuantity();
    }
    private void toggle() { check(LeverInteraction.use(world,x+4,y,z-1),"toggle adjacent signal"); }
    private boolean deliver(int amount,boolean preview) {
        return part ? inlet().insert(PRODUCT.withQuantity(amount),preview)==amount
            : node(4).fluidPort(Direction.SOUTH).insert("Water",amount,preview)==amount;
    }
    private int total() { return part ? 2 : 500; }
    private boolean batch() { return count(machine(),BAR,true)==2 && count(machine(),KEY,true)==1; }

    void build() {
        String[] rig={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal",
            part ? "Glass_Cable" : "Pattern_Provider","Crafting_Storage_1K","Crafting_Terminal"};
        for (int i=0;i<rig.length;i++) test.place(x+i,y,z,"Lattice_"+rig[i],Direction.UP);
        test.place(x+4,y,z+1,"Lattice_Sky_Stone_Chest",Direction.UP);
        if (pulse) {
            test.place(x+4,y-1,z-1,"Rock_Stone",Direction.UP);
            check(Blocks.place(world,x+4,y,z-1,"Signals_Lever",SignalPlacement.along(0,1)),"fit the signal lever");
        }
        test.later(8,()->{
            if (part) {
                node(4).bays().setItemStackForSlot((short)Direction.SOUTH.ordinal(),new ItemStack("Lattice_Pattern_Provider"));
                node(4).changed();
            }
            if (initiallyHigh) toggle();
        });
        test.later(52,this::issue);
    }

    // Both pulse lines end high. Reuse these live machines to test the two steady signal gates.
    private void exerciseLevel() {
        String level=initiallyHigh ? "high" : "low";
        if (!initiallyHigh) toggle();
        provider().configure(Direction.SOUTH,null,initiallyHigh ? 2 : 1,0);
        provider().access(0,false); // One busy machine throughout each steady gate.
        test.later(12,()->{
            var id=provider().bays().getItemStack(ZERO).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
            check(stock().insert(BAR.withQuantity(4),false)==4 && stock().insert(KEY.withQuantity(2),false)==2
                && Crafting.request(node(6),id,2).startsWith("Queued"),"queue while locked "+level);
        });
        test.later(36,()->{
            check(count(machine(),BAR,false)==0 && node(5).reserved(BAR)==4,"steady "+level+" prevents dispatch");
            toggle();
        });
        test.later(58,()->{
            check(count(machine(),BAR,false)==2 && count(machine(),KEY,false)==1 && node(5).reserved(BAR)==2,
                "opposite level releases first batch");
            // With parallel dispatch the moment the input slots empty, the next batch can start.
            // Wait for the lever's new level to settle before the target consumes the first batch.
            toggle();
        });
        test.later(66,()->check(com.hytaleinfinite.api.signal.SignalInputs.level(world,x+4,y,z)>0==initiallyHigh
            && batch(),"the machine consumes the first batch after the gate closes"));
        test.later(71,()->check(deliver(total(),false) && inlet().insert(SECOND,false)==1,
            "a lock never blocks incoming products"));
        test.later(92,()->{
            check(count(machine(),BAR,false)==0 && node(5).reserved(BAR)==2,"returning to "+level+" blocks the next batch, held "+node(5).reserved(BAR)+" in CPU and "+count(machine(),BAR,false)+" in machine");
            toggle();
        });
        test.later(114,()->check(batch() && deliver(total(),false) && inlet().insert(SECOND,false)==1,
            "second release through the same signal gate"));
        test.later(138,()->{
            int result=part ? count(stock(),PRODUCT,false) : node(2).fluidPort(Direction.UP).extract("Water",4*total(),true);
            check(result==4*total() && count(stock(),SECOND,false)==4 && node(5).pending()==0
                && count(stock(),BAR,false)==0 && count(stock(),KEY,false)==0,"both gated deliveries conserved all products");
        });
    }

    private void issue() {
        node(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
        node(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
        node(1).changed();
        var writer=node(3);
        writer.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern"));
        provider().configure(Direction.SOUTH,null,pulse ? 5 : 6,0);
        var primary=part ? PRODUCT.withQuantity(total()) : Crafting.fluidSample("Water",total());
        boolean written=Crafting.encodeProcess(writer,List.of(BAR,KEY,BAR),List.of(primary,SECOND));
        check(written && Containers.move(writer.result(),ZERO,provider().bays(),ZERO,1)==1,"fit duplicate and separated input entries");
        if (!written) return;
        provider().changed();
        var id=provider().bays().getItemStack(ZERO).getFromMetadataOrNull(new KeyedCodec<>("LatticeRecipe",Codec.STRING));
        check(stock().insert(BAR.withQuantity(4),false)==4 && stock().insert(KEY.withQuantity(2),false)==2
            && Crafting.request(node(6),id,2).startsWith("Queued"),"request two batches with one payment each");
        test.later(28,()->{
            check(batch() && node(5).reserved(BAR)==2,"first dispatch needs no signal");
            if (pulse) {
                check(deliver(total(),false) && inlet().insert(SECOND,false)==1,"return the first complete batch");
                check(provider().status().contains(initiallyHigh ? "low, then high" : "rising edge"),"respect initial signal state ("+provider().status()+")");
            } else {
                check(deliver(total(),true) && provider().status().startsWith("Waiting for "+total()+" "),"preview cannot acknowledge a product");
                check(deliver(total()/2,false) && provider().status().startsWith("Waiting for "+total()/2+" "),
                    "only delivered primary output counts toward release ("+provider().status()+")");
            }
        });
    }

    void restart() {
        check(node(5).reserved(BAR)==2 && count(machine(),BAR,false)==0,"restart leaves the second payment untouched");
        if (pulse) {
            check(provider().status().startsWith("Waiting"),"a saved lock still blocks the next dispatch");
            if (initiallyHigh) toggle();
            test.later(16,()->{
                check(count(machine(),BAR,false)==0 && node(5).reserved(BAR)==2,"steady low does not release the provider");
                toggle();
            });
        } else {
            check(provider().status().startsWith("Waiting for "+total()/2+" "),"a partial primary amount survives shutdown");
            check(deliver(total()/2,false) && provider().status().startsWith("Ready") && node(5).pending()==2,
                "the full primary releases the provider before byproducts arrive");
            check(inlet().insert(SECOND,false)==1 && node(5).pending()==1,"only the last byproduct satisfies the CPU");
        }
        test.later(43,()->{
            check(batch() && node(5).reserved(BAR)==0 && provider().status().startsWith("Waiting"),
                "second dispatch relocks the provider");
            check(inlet().insert(SECOND,false)==1 && provider().status().startsWith("Waiting")
                && deliver(total(),false),"secondary output cannot release the provider");
        });
        test.later(68,()->{
            int result=part ? count(stock(),PRODUCT,false) : node(2).fluidPort(Direction.UP).extract("Water",2000,true);
            check(result==2*total() && count(stock(),SECOND,false)==2 && node(5).pending()==0
                && count(stock(),BAR,false)==0 && count(stock(),KEY,false)==0
                && provider().status().startsWith(pulse ? "Waiting" : "Ready"),"two payments and exactly two complete results");
            if (pulse) exerciseLevel();
        });
    }
}
