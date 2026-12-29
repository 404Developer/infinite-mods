package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.ResourceStack;
import com.hytaleinfinite.lattice.ToolWear;
import java.util.List;

/** All 101 whole percentages on each side of every supported preset. */
record LatticeConditionTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final ItemStack TOOL=new ItemStack("Lattice_Prism_Pickaxe");
    private static final ItemStack CARD=new ItemStack("Lattice_Fuzzy_Card");
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private ItemPort store() { return at(1).port(Direction.UP); }
    private boolean check(boolean ok,String name) { return test.expect(ok,"Lattice condition • "+name); }
    void run(boolean resume) {
        if (resume) return;
        String[] rig={"Cell_Workbench","Cell_Chest","Creative_Energy_Cell","Interface",
            "Storage_Bus","Storage_Bus","Interface","Drive","Creative_Energy_Cell"};
        for (int i=0;i<rig.length;i++) test.place(x+i,y,z,"Lattice_"+rig[i],Direction.UP);
        test.place(x+4,y-1,z,"Lattice_Sky_Stone_Chest",Direction.UP);
        test.later(7,()->{
            at(4).configure(Direction.DOWN,null,0,0);
            at(1).configure(Direction.UP,null,0,1);
            at(5).configure(Direction.EAST,null,0,0);
            at(4).access(2,false);
            at(5).access(2,false);
            at(7).bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
            at(7).changed();
        });
        test.later(18,()->test.when(()->at(1)!=null && at(1).online() && at(3).online(),80,this::probe));
    }

    private void probe() {
        var bench=at(0);
        var chest=at(1);
        var broken=TOOL.withDurability(0);
        for (var filter:List.of(TOOL,broken)) for (int percent:new int[]{0,25,50,75,99}) {
            bench.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_1K"),false);
            bench.card().setItemStackForSlot(ZERO,CARD,false);
            bench.configure(Direction.UP,filter,0,0);
            if (!CellWorkbench.apply(bench).equals("Upgrade installed")
                    || !CellWorkbench.apply(bench).equals("1 filters saved")) { check(false,"setup"); return; }
            CellWorkbench.durability(bench,percent);
            var cell=bench.bays().getItemStack(ZERO);
            bench.bays().clear();
            chest.bays().setItemStackForSlot(ZERO,cell,false);
            chest.changed();
            int split=percent==99 ? 100 : percent;
            boolean ok=store().insert(new ItemStack("Lattice_Prism_Axe"),true)==0;
            int hits=0;
            for (int hp=0;hp<=100;hp++) {
                var sample=TOOL.withDurability(hp*5).withMetadata("Tag",Codec.INTEGER,hp+31);
                int accepted=store().insert(sample,true);
                hits+=accepted;
                ok&=accepted==(percent==0 || (filter==TOOL)==(hp>=split) ? 1 : 0);
            }
            if (!check(ok && ItemStack.isEmpty(store().extract(1,s->true,true)),
                percent+"% with "+(filter==TOOL ? "fresh" : "broken")+" sample allows "+hits+" of 101, stores none")) return;
            chest.bays().clear();
            chest.changed();
        }
        chest.bays().setItemStackForSlot(ZERO,new ItemStack("Lattice_Item_Cell_4K"),false);
        chest.changed();
        var marked=broken.withMetadata("Stamp",Codec.INTEGER,31);
        var low=TOOL.withMaxDurability(100).withDurability(10);
        var half=TOOL.withDurability(250);
        var noLimit=TOOL.withMaxDurability(0).withDurability(0);
        var variants=List.of(TOOL,noLimit,half,low,marked);
        if (!check(variants.stream().allMatch(s->store().insert(s,false)==1)
            && variants.stream().allMatch(s->s.equals(store().extract(1,s::isStackableWith,true))),
            "exact reads keep five separate wear, cap and custom data variants")) return;
        var requester=at(3);
        requester.card().setItemStackForSlot(ZERO,CARD,false);
        // Exercise ordering among substitutes. The exact request must be
        // absent here. LatticeLocalStockTests also covers an exact match.
        var missing=TOOL.withDurability(499);
        if (!check(requester.requestStock(0,missing,false,1),"stock a single tool using ignore wear")) return;
        receive(List.of(marked,low,half),0,noLimit);
    }

    private void receive(List<ItemStack> expected,int index,ItemStack noLimit) {
        var port=at(3).stockSlot(0);
        test.when(()->!ItemStack.isEmpty(port.extract(1,s->true,true)),60,()->{
            var actual=port.extract(1,s->true,false);
            if (index<expected.size()) {
                if (check(expected.get(index).equals(actual),"take "+actual.getDurability()+" of "+actual.getMaxDurability()+" first"))
                    test.later(1,()->receive(expected,index+1,noLimit));
                return;
            }
            at(3).requestStock(0,null,false,0);
            var last=store().extract(1,s->true,false);
            check((TOOL.equals(actual) && noLimit.equals(last) || TOOL.equals(last) && noLimit.equals(actual))
                && ItemStack.isEmpty(store().extract(1,s->true,true)),"fresh and no-limit finish last, all original items recovered");
            acrossBuses();
        });
    }

    private void acrossBuses() {
        var box=com.hytaleinfinite.api.item.ItemLookup.find(world,x+4,y-1,z,null);
        var subnet=at(6).port(Direction.UP);
        var ordinary=TOOL.withDurability(250).withMetadata("Lot",Codec.INTEGER,591);
        var half=ToolWear.protect(ordinary);
        var key=ResourceStack.item(half,1);
        var restored=ResourceStack.fromBytes(key.bytes());
        if (!check(half.isUnbreakable() && !half.isBroken() && key.damaged() && key.wear()==250 && key.maximumWear()==500
                && !half.withDurability(13).isBroken() && half.equals(half.withDurability(13))
                && restored.equals(key) && restored.item().isUnbreakable() && ToolWear.restore(restored.item()).equals(ordinary)
                && key.matches(ResourceStack.item(TOOL,1),50) && !key.matches(ResourceStack.item(TOOL,1),75),
                "an unbreakable half-worn tool retains 250 of 500 uses and restores lot 591")) return;
        var noLimit=TOOL.withMaxDurability(0);
        if (!check(ToolWear.of(noLimit).used()==0 && ToolWear.of(noLimit).fraction()==1
                && ToolWear.restore(noLimit).equals(noLimit),"a no-limit tool without saved wear has zero damage")) return;
        var low=TOOL.withMaxDurability(100).withDurability(10);
        var high=TOOL.withDurability(450);
        var broken=TOOL.withDurability(0);
        var mostlyNew=TOOL.withDurability(400);
        at(4).priority(-50);
        if (!check(store().insert(half,false)==1 && box.insert(TOOL,false)==1 && subnet.insert(mostlyNew,false)==1
            && subnet.insert(broken,false)==1 && at(3).requestStock(0,TOOL,false,1),"offer tools from a cell, a chest and a subnet")) return;
        var sink=at(3).stockSlot(0);
        test.when(()->!ItemStack.isEmpty(sink.extract(1,s->true,true)),60,()->{
            var first=sink.extract(1,s->true,false);
            if (!check(TOOL.equals(first),"lower-priority chest wins over a broken tool elsewhere")) return;
            at(4).priority(0);
            check(box.insert(high,false)==1 && box.insert(low,false)==1,"add a better-worn chest candidate behind a fresh one");
            compare(List.of(broken,low,half,mostlyNew,high),0);
        });
    }

    private void compare(List<ItemStack> expected,int index) {
        var sink=at(3).stockSlot(0);
        test.when(()->!ItemStack.isEmpty(sink.extract(1,s->true,true)),60,()->{
            var seen=sink.extract(1,s->true,true);
            var actual=sink.extract(1,s->true,false);
            if (!check(expected.get(index).equals(seen) && expected.get(index).equals(actual),
                "equal-rank tool "+index+" wanted "+expected.get(index).getDurability()+" got "
                    +(ItemStack.isEmpty(actual) ? "none" : actual.getDurability()))) return;
            if (index==2) check(actual.isUnbreakable() && ToolWear.of(actual).fraction()==.5
                && ToolWear.restore(actual).getDurability()==250,"retrieve the protected 50 percent tool between 10 and 80 percent");
            if (index+1<expected.size()) {
                // Rebuild a disconnected line between requests. An unaffected
                // subnet must stay visible whichever grid updates first.
                test.place(x+8,y,z+2+index,"Lattice_Glass_Cable",Direction.UP);
                test.later(1,()->compare(expected,index+1));
            }
            else {
                at(3).requestStock(0,null,false,0);
                check(ItemStack.isEmpty(store().extract(1,s->true,true)) && ItemStack.isEmpty(at(6).port(Direction.UP).extract(1,s->true,true))
                    && ItemStack.isEmpty(com.hytaleinfinite.api.item.ItemLookup.find(world,x+4,y-1,z,null).extract(1,s->true,true)),
                    "all external and local variants consumed once");
            }
        });
    }
}
