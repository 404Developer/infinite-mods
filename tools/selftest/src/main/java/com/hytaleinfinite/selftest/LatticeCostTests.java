package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.CraftingEstimate;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.ResourceStack;
import java.util.List;
import java.util.Map;

record LatticeCostTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack A=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack B=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack C=new ItemStack("Lattice_Prism");
    private static final ItemStack D=new ItemStack("Ingredient_Bar_Gold");
    private static final ItemStack E=new ItemStack("Ingredient_Stick");
    private static final ItemStack F=new ItemStack("Lattice_Prism_Dust");

    private boolean check(boolean value,String label) { return test.expect(value,"Lattice estimate • "+label); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private Device machine() { return Device.at(world,x+3,y,z+1); }
    private Device cpu() { return at(4); }
    private String encode(int slot,List<ItemStack> materials,ItemStack... outputs) {
        return encode(slot,materials,Map.of(),outputs);
    }
    private String encode(int slot,List<ItemStack> materials,Map<Integer,List<ItemStack>> options,ItemStack... outputs) {
        if (!Crafting.encodeProcess(at(2),materials,List.of(outputs),options)) return "";
        var out=at(2).result();
        var key=out.getItemStack(ZERO).getFromMetadataOrNull("LatticeRecipe",Codec.STRING);
        if (Containers.move(out,ZERO,at(3).bays(),(short)slot,1)!=1) return "";
        at(3).changed();
        return key;
    }
    private CraftingEstimate quote(String id,int n) {
        return CraftingEstimate.preview(at(2),id,n,false,0);
    }
    private long count(ItemStack item) {
        try (var t=at(1).beginCellTransaction()) { return t.count(item); }
    }

    void run(boolean resume) {
        if (resume) return;
        var row=new String[]{"Energy_Cell","Drive","Pattern_Terminal","Pattern_Provider","Crafting_Storage_1K","Level_Emitter","Interface"};
        for (int i=0;i<row.length;i++) test.place(x+i,y,z,"Lattice_"+row[i],Direction.UP);
        test.place(x+3,y,z+1,"Lattice_Interface",Direction.UP);
        test.later(10,()->{
            machine().configure(Direction.NORTH,null,0,1);
            at(3).configure(Direction.SOUTH,null,0,0);
            at(3).access(1,false);
            at(1).bays().setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_16K"),false);
            at(1).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_16K"),false);
            at(1).changed();
            at(2).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Blank_Pattern",24),false);
            at(2).changed();
        });
        // A directional socket retires both old energy views immediately.
        test.later(24,()->check(at(0).networkEnergy().insert(100000,false)>0,
            "charge the source grid after isolating the machine"));
        test.later(48,()->{
            if (check(cpu().online() && cpu().craftingMemory()==1024,"online one KiB CPU")) exercise();
        });
    }

    void visit(PretendPlayer player,Runnable done) {
        var writer=at(2);
        var ref=player.ref().getReference();
        var bag=ref.getStore().getComponent(ref,com.hypixel.hytale.server.core.inventory.InventoryComponent.Storage.getComponentType()).getInventory();
        var a=bag.getItemStack(ZERO);
        var b=bag.getItemStack((short)1);
        var milk=new ItemStack(com.hytaleinfinite.api.fluid.LiquidMeasure.MILK);
        var water=new ItemStack("Infinite_Canister_Water");
        if (!check(Containers.move(at(3).bays(),ZERO,writer.result(),ZERO,1)==1,
                "load saved mixed contract after restart")) { done.run(); return; }
        bag.setItemStackForSlot(ZERO,milk,false);
        bag.setItemStackForSlot((short)1,water,false);
        player.stand(x+2.5,y+1,z+.5);
        player.open(com.hytaleinfinite.lattice.Console.open(player.ref(),
            com.hypixel.hytale.server.core.modules.block.BlockModule.getBlockEntity(world,x+2,y,z)));
        test.later(5,()->player.click("Targets",1,false));
        test.later(9,()->player.click("ToolToggle"));
        test.later(13,()->{
            check(player.text("CostMore").equals("Filled first, then stored mB")
                && player.slots("OnHand").getFirst().equals("1 "+com.hytaleinfinite.api.fluid.LiquidMeasure.WATER),
                "saved water bucket option and payment order "+player.text("CostMore"));
            player.click("Storage",0,false);
        });
        test.later(17,()->{
            check(player.text("Reply").contains("whole containers"),"reject milk for water");
            player.click("Storage",1,false);
        });
        test.later(21,()->{
            check(player.slots("OnHand").get(1).equals("1 Infinite_Canister_Water"),"add one water canister");
            player.click("ToolToggle");
        });
        test.later(25,()->player.click("Targets",1,true));
        test.later(29,()->{
            check(player.text("Reply").contains("whole fills") && player.text("Value").contains("2000 mB"),
                "prevent a 1999 mB contract while full buckets are allowed");
            player.click("Action");
        });
        test.later(34,()->{
            check(player.text("Reply").equals("Process encoded") && milk.equals(bag.getItemStack(ZERO))
                && water.equals(bag.getItemStack((short)1)), "encoding container alternatives consumes neither sample");
            player.dismiss();
            bag.setItemStackForSlot(ZERO,a,false);
            bag.setItemStackForSlot((short)1,b,false);
            test.later(4,done);
        });
    }

    private void exercise() {
        var child=encode(0,List.of(A),B);
        var main=encode(1,List.of(B),C);
        var unavailable=quote(main,1);
        check(!unavailable.ready() && unavailable.inputs().isEmpty()
            && unavailable.missing().equals(List.of(ResourceStack.item(A,1))) && unavailable.emissions().isEmpty()
            && unavailable.patternRuns().equals(Map.of(child,1L,main,1L)) && unavailable.bytes()==29,
            "lazy two-stage shortage costs 29 B "+unavailable.reason());
        var none=CraftingEstimate.preview(at(2),child,1000,true,0);
        check(!none.ready() && none.batches()==1000 && none.patternRuns().equals(Map.of(child,1000L))
            && none.output().equals(ResourceStack.item(B,1000)),"no smaller order retains full requested output");
        try (var t=at(1).beginCellTransaction()) {
            check(t.insert(B,1)==1 && t.insert(A,547)==547 && t.commit(),"supply one intermediate and 547 raw inputs");
        }
        long balance=at(0).networkEnergy().getAmount();
        var lazy=quote(main,1);
        check(lazy.ready() && lazy.patternRuns().equals(Map.of(main,1L)) && lazy.emissions().isEmpty()
            && lazy.inputs().equals(List.of(ResourceStack.item(B,1))) && lazy.bytes()==19 && lazy.nodes()==2,
            "existing intermediate skips child, 19 B "+lazy.reason());
        var adaptive=CraftingEstimate.preview(at(2),child,1000,true,0);
        check(adaptive.ready() && adaptive.batches()==547 && adaptive.patternRuns().equals(Map.of(child,547L))
            && adaptive.output().equals(ResourceStack.item(B,547))
            && adaptive.inputs().equals(List.of(ResourceStack.item(A,547))),"cut 1000 requested outputs to 547 with existing stock");
        var fit=CraftingEstimate.preview(at(2),child,1000,true,1024);
        var tooBig=CraftingEstimate.preview(at(2),child,337,false,1024);
        var rejected=Crafting.request(at(2),child,337);
        check(fit.ready() && fit.bytes()==1024 && fit.batches()==336 && !tooBig.ready() && tooBig.bytes()==1027
            && rejected.contains("1027 B") && cpu().pending()==0 && count(A)==547 && cpu().reserved(A)==0
            && balance==at(0).networkEnergy().getAmount(),"reject 1027 byte order without stock, CPU or power changes "+rejected);
        check(Crafting.request(at(2),child,336).startsWith("Queued") && cpu().reserved(A)==336 && count(A)==211
            && Crafting.cancelJob(cpu()) && count(A)==547,"1024 byte job fits exactly");
        extras();
        choices();
        returns();
        liquid();
    }

    private void returns() {
        at(3).bays().clear();
        at(3).changed();
        var bucket=new ItemStack(com.hytaleinfinite.api.fluid.LiquidMeasure.BUCKET);
        var full=new ItemStack(com.hytaleinfinite.api.fluid.LiquidMeasure.WATER);
        var dust=part(15);
        var soil=part(16);
        var ore=part(17);
        var rod=part(18);
        try (var t=at(1).beginCellTransaction()) {
            check(t.insert(bucket,1)==1 && t.insert(dust,10000)==10000 && t.insert(soil,1000)==1000
                && t.insert(ore,3)==3 && t.insert(rod,2)==2 && t.commit(),"supply raw material and one empty bucket");
        }
        var fill=encode(0,List.of(bucket,Crafting.fluidSample("Water",1000)),full);
        var wet=encode(1,List.of(dust,full),part(19),bucket);
        at(5).configure(Direction.UP,new ItemStack("Infinite_Canister_Water"),0,1);
        var reuse=quote(wet,100);
        check(reuse.ready() && reuse.patternRuns().equals(Map.of(wet,100L,fill,100L)) && reuse.nodes()==5
            && reuse.inputs().size()==2 && reuse.inputs().containsAll(List.of(ResourceStack.item(dust,100),ResourceStack.item(bucket,1)))
            && reuse.emissions().equals(Map.of(Crafting.emitterOrder(at(5)),100L)) && reuse.bytes()==840,
            "reused bucket and 100 emitted measures cost 840 B "+reuse.reason());
        var tool=new ItemStack("Lattice_Prism_Pickaxe").withMetadata("Finish",Codec.INTEGER,17);
        var pick=encode(2,List.of(ore.withQuantity(3),rod.withQuantity(2)),tool.withDurability(147));
        var harvest=encode(3,List.of(soil,tool),part(20),tool.withDurability(tool.getDurability()-1));
        for (int i=0;i<2;i++) {
            if (i==1) encode(4,List.of(part(21).withQuantity(42)),tool.withDurability(147));
            var work=quote(harvest,100);
            check(work.ready() && work.patternRuns().equals(Map.of(pick,1L,harvest,100L)) && work.nodes()==5+i
                && work.emissions().isEmpty() && work.bytes()==546+8*i && work.inputs().size()==3
                && work.inputs().containsAll(List.of(ResourceStack.item(soil,100),ResourceStack.item(ore,3),ResourceStack.item(rod,2))),
                "one worn pick for 100 passes costs "+(546+8*i)+" B "+work.reason());
        }
    }

    private void liquid() {
        at(3).bays().clear();
        at(3).changed();
        var bucket=new ItemStack(com.hytaleinfinite.api.fluid.LiquidMeasure.WATER);
        var dirt=part(13);
        var output=part(14);
        var water=Crafting.fluidSample("Water",2000);
        var options=Map.of(1,List.of(bucket));
        check(encode(0,List.of(dirt,Crafting.fluidSample("Water",1750)),options,output).isEmpty()
            && encode(0,List.of(dirt,Crafting.fluidSample("Lava",2000)),options,output).isEmpty(),
            "reject partial fills and a different liquid without encoding");
        var recipe=encode(0,List.of(dirt,water),options,output);
        var farm=at(5);
        farm.configure(Direction.UP,dirt,0,1);
        try (var t=at(1).beginCellTransaction()) {
            check(!recipe.isEmpty() && t.insert(bucket,1)==1 && t.fill("Water",3500)==3500 && t.commit(),
                "supply one bucket and 3500 mB");
        }
        var mixed=quote(recipe,2);
        if (!check(mixed!=null && mixed.ready() && mixed.nodes()==3 && mixed.bytes()==34
                && mixed.patternRuns().equals(Map.of(recipe,2L)) && mixed.emissions().equals(Map.of(Crafting.emitterOrder(farm),2L))
                && mixed.inputs().size()==2 && mixed.inputs().containsAll(List.of(ResourceStack.item(bucket,1),ResourceStack.fluid("Water",3000))),
                "two signal requests, one bucket and 3000 stored mB cost 34 B")) return;
        check(Crafting.request(at(2),recipe,2).startsWith("Queued") && count(bucket)==0
            && at(6).fluidPort(Direction.UP).extract("Water",5000,true)==500,"single joint debit leaves exactly 500 mB");
        receive(0,dirt,bucket,output);
    }

    private void receive(int run,ItemStack dirt,ItemStack bucket,ItemStack output) {
        var inlet=at(6).port(Direction.UP);
        var items=machine().port(Direction.UP);
        var tank=machine().fluidPort(Direction.UP);
        test.when(()->at(5).signal()>0,50,()->{
            if (!check(at(5).signal()>0 && inlet.insert(dirt,false)==1,"supply requested ingredient "+run)) return;
            test.when(()->tank.amount()>0,50,()->{
                var actual=items.extract(1,bucket::isStackableWith,false);
                int liquid=tank.extract("Water",5000,false);
                if (!check((run==0 ? bucket.equals(actual) : ItemStack.isEmpty(actual))
                        && dirt.equals(items.extract(1,dirt::isStackableWith,false))
                        && liquid==(run==0 ? 1000 : 2000) && tank.amount()==0,
                        "physical shipment "+run+" bucket "+!ItemStack.isEmpty(actual)+" and "+liquid+" mB")) return;
                check(at(3).port(Direction.SOUTH).insert(output,false)==1,"receipt "+run);
                if (run==0) test.later(2,()->receive(1,dirt,bucket,output));
                else test.when(()->cpu().pending()==0 && count(output)==2,50,()->check(count(output)==2 && count(bucket)==0
                    && at(6).fluidPort(Direction.UP).extract("Water",5000,true)==500 && at(5).signal()==0,
                    "two mixed shipments conserve every input"));
            });
        });
    }

    private ItemStack part(int i) { return F.withMetadata("Species",Codec.INTEGER,i); }
    private void choices() {
        at(3).bays().clear();
        at(3).changed();
        var boards=encode(0,List.of(part(0)),part(1).withQuantity(4));
        var table=encode(1,List.of(part(1).withQuantity(4)),Map.of(0,List.of(part(2),part(3))),part(4));
        try (var t=at(1).beginCellTransaction()) {
            check(t.insert(part(1),2)==2 && t.insert(part(2),1)==1 && t.insert(part(3),2)==2 && t.commit(),
                "three material species, five boards in stock");
        }
        var want=List.of(ResourceStack.item(part(1),2),ResourceStack.item(part(2),1),ResourceStack.item(part(3),2));
        var shortage=quote(table,2);
        check(!shortage.ready() && shortage.patternRuns().equals(Map.of(table,2L,boards,1L)) && shortage.emissions().isEmpty()
            && shortage.inputs().size()==3 && shortage.inputs().containsAll(want)
            && shortage.missing().equals(List.of(ResourceStack.item(part(0),1))),"three alternatives short one raw lot "+shortage.reason());
        try (var t=at(1).beginCellTransaction()) { check(t.insert(part(0),1)==1 && t.commit(),"one raw lot supplied"); }
        var ready=quote(table,2);
        check(ready.ready() && ready.patternRuns().equals(Map.of(table,2L,boards,1L)) && ready.emissions().isEmpty()
            && ready.inputs().size()==4 && ready.inputs().containsAll(want) && ready.missing().isEmpty()
            && ready.inputs().contains(ResourceStack.item(part(0),1)),"one child and five assorted boards supply two sets of four "+ready.reason());
        var first=encode(2,List.of(part(5)),Map.of(0,List.of(part(6))),part(7));
        var sub=encode(3,List.of(part(8)),part(6));
        var farm=at(5);
        farm.card().setItemStackForSlot(ZERO,new ItemStack("Lattice_Crafting_Card"),false);
        farm.configure(Direction.UP,part(8),0,1);
        String emission=Crafting.emitterOrder(farm);
        var emitted=quote(first,10);
        check(emitted.ready() && emitted.patternRuns().equals(Map.of(first,10L,sub,10L))
            && emitted.inputs().isEmpty() && emitted.emissions().equals(Map.of(emission,10L)),
            "ten alternate subcrafts from ten signal requests "+emitted.reason());
        var output=encode(4,List.of(part(9).withQuantity(3)),part(10));
        encode(5,List.of(part(11)),part(10));
        var source=encode(6,List.of(part(12)),part(9).withQuantity(4));
        try (var t=at(1).beginCellTransaction()) { check(t.insert(part(12),3)==3 && t.commit(),"three raw pieces supplied"); }
        var reuse=quote(output,4);
        check(reuse.ready() && reuse.patternRuns().equals(Map.of(output,4L,source,3L))
            && reuse.inputs().equals(List.of(ResourceStack.item(part(12),3))),
            "three lots of four supply four orders of three without using the fallback "+reuse.reason());
    }

    private void extras() {
        var primary=encode(2,List.of(D),F);
        var alternate=encode(3,List.of(E),F);
        try (var t=at(1).beginCellTransaction()) {
            check(t.insert(D,5)==5 && t.insert(E,3)==3 && t.commit(),"stock both paths");
        }
        var split=quote(primary,8);
        check(split.ready() && split.patternRuns().equals(Map.of(primary,5L,alternate,3L))
            && split.emissions().isEmpty() && split.missing().isEmpty() && split.inputs().size()==2
            && split.inputs().containsAll(List.of(ResourceStack.item(D,5),ResourceStack.item(E,3))),
            "five plus three payments over two independent routes");
        var pick=new ItemStack("Lattice_Prism_Pickaxe");
        var worn=pick.withDurability(pick.getDurability()-10);
        var needed=new ItemStack("Rock_Stone");
        var exact=encode(4,List.of(needed),pick);
        try (var t=at(1).beginCellTransaction()) {
            check(t.insert(worn,1)==1 && t.commit(),"stock only a damaged tool");
        }
        var damaged=quote(exact,1);
        check(!damaged.ready() && damaged.patternRuns().equals(Map.of(exact,1L)) && damaged.emissions().isEmpty()
            && damaged.inputs().isEmpty() && damaged.missing().equals(List.of(ResourceStack.item(needed,1)))
            && damaged.bytes()==19 && count(worn)==1,"damaged product cannot fulfill a pristine order");
        var water=Crafting.fluidSample("Water",1000);
        var passthrough=encode(5,List.of(water),water);
        var dry=quote(passthrough,1);
        check(dry!=null && !dry.ready() && dry.inputs().isEmpty(),"a valid one-bucket pass-through cannot supply its own water");
        at(3).bays().removeItemStackFromSlot((short)5);
        at(3).changed();
        var fluid=encode(5,List.of(Crafting.fluidSample("Water",375),Crafting.fluidSample("Lava",625)),new ItemStack("Lattice_Prism_Block"));
        var combined=quote(fluid,1);
        check(combined.nodes()==3 && combined.bytes()==27,"375 and 625 mB share a whole request byte "+combined.bytes());
    }
}
