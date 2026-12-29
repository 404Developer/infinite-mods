package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.ResourceCounter;
import java.util.ConcurrentModificationException;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Competing automation, nested simulation and physical ejection on a live drive. */
record LatticeTransactionTests(SelfTest test,World world,int x,int y,int z) {
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack STAMPED=IRON.withMetadata("Lot",Codec.INTEGER,12);
    private Device at(int i) { return Device.at(world,x,y,z+i); }
    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice transaction • "+what); }
    private CellContents cell(int bay) { return CellContents.read(at(1).bays().getItemStack((short)bay)); }
    private boolean stored(int plain,int stamped,int water) {
        return cell(0).count(IRON)==plain && cell(0).count(STAMPED)==stamped && cell(1).volume("Water")==water;
    }
    void run(boolean resume) {
        if (!resume) {
            String[] blocks={"Drive","Interface","Creative_Energy_Cell"};
            for (int i=0;i<blocks.length;i++) test.place(x,y,z+i+1,"Lattice_"+blocks[i],UP);
        }
        test.later(16,()->test.when(()->at(2)!=null && at(2).online(),75,()->{
            if (!check(at(2)!=null && at(2).online(),"live interface")) return;
            new LatticeTimingTests(test,at(2)).run(resume ? 1000 : 50);
            if (resume) {
                check(stored(18,5,12117),"only committed counts survive restart");
                return;
            }
            exercise();
        }));
    }

    private void variants() {
        var counter=new ResourceCounter();
        var pick=new ItemStack("Lattice_Prism_Pickaxe");
        var half=pick.withDurability(250);
        var engraved=pick.withMetadata("Engraving",Codec.STRING,"Larch");
        check(counter.first()==null && counter.add(pick,1)==1 && counter.first().item().equals(pick)
            && counter.first().amount()==1 && counter.add(pick,1)==2 && counter.add(pick,-3)==-1
            && counter.size()==1 && counter.count(pick)==-1,"from first tool to signed minus one");
        counter.add(pick,1);
        counter.removeZeros();
        check(counter.isEmpty(),"prune only zero key");
        var used=pick.withDurability(495);
        counter.add(pick,1);
        counter.add(used,1);
        check(counter.size()==2 && counter.count(pick)==1 && counter.count(used)==1,"separate 99 and 100 percent keys");
        counter.clear();
        counter.add(pick,1);
        var it=counter.iterator();
        it.next();
        it.remove();
        boolean threw=false;
        try { it.remove(); } catch (IllegalStateException expected) { threw=true; }
        check(threw && counter.isEmpty(),"sole entry removed once");
        counter.add(pick,1);
        counter.add(half,1);
        it=counter.iterator();
        check(it.hasNext() && it.hasNext() && it.hasNext() && it.next().item().equals(pick),"three peeks retain the first tool");
        it.remove();
        check(counter.size()==1 && counter.count(pick)==0 && counter.first().item().equals(half),"other wear variant survives removal");
        counter.clear();
        var keys=List.of(pick,half,pick.withDurability(125),engraved,IRON,STAMPED);
        keys.forEach(s->counter.add(s,1));
        var seen=new java.util.LinkedHashSet<ItemStack>();
        for (var e:counter) seen.add(e.item());
        check(counter.size()==6 && seen.equals(java.util.Set.copyOf(keys)),"all six exact tool and material keys");
        counter.clear();
        counter.add(pick,1);
        counter.add(IRON,1);
        counter.reset();
        check(counter.size()==2 && counter.count(pick)==0 && counter.count(IRON)==0,"reset retains both tool and bar");
        counter.removeZeros();
        check(counter.isEmpty(),"reset then prune both keys");
        var other=IRON.withMetadata("Lot",Codec.INTEGER,23);
        var names=List.of(IRON,STAMPED,other);
        names.forEach(s->counter.add(s,1));
        counter.add(pick,1);
        boolean named=true;
        for (int mode:MODES) named&=counter.variants(IRON,mode).stream().map(ResourceCounter.Balance::item).toList().equals(names);
        check(named,"three named bars and no tool at every threshold");
        counter.clear();
        for (int n=0;n<=100;n++) counter.add(pick.withDurability(n*5),1);
        int all=0,single=0;
        for (int mode:MODES) for (int end:new int[]{0,100}) {
            var filter=pick.withDurability(end*5);
            int cut=mode==99 ? 100 : mode;
            var bulk=counter.variants(filter,mode);
            var present=new java.util.HashSet<ItemStack>();
            for (var row:bulk) present.add(row.item());
            for (int n=0;n<=100;n++) {
                var key=pick.withDurability(n*5);
                var solo=new ResourceCounter();
                solo.add(key,1);
                boolean included=(end>=cut)==(n>=cut);
                if (included==present.contains(key) && present.size()==bulk.size()) all++;
                var group=solo.variants(filter,mode);
                if (included ? group.size()==1 && group.getFirst().item().equals(key) : group.isEmpty()) single++;
            }
        }
        check(all==1010 && single==1010,"1010 grouped and 1010 single wear selections");
        var marked=IRON.withMaxDurability(100);
        var bars=List.of(IRON,STAMPED,marked.withDurability(100),marked.withDurability(50),marked.withDurability(10));
        var tools=List.of(pick,half,pick.withDurability(0),pick.withMaxDurability(100).withDurability(40),
            pick.withMaxDurability(0).withDurability(0));
        check(permutations(bars,new int[]{100,100,100,50,10},new int[5],0)==3000,
            "all 120 bar orders across five filters and five thresholds");
        check(permutations(tools,new int[]{100,50,0,40,100},new int[5],0)==3000,
            "all 120 tool orders across five filters and five thresholds");
    }

    private static final int[] MODES={0,25,50,75,99};
    private static int permutations(List<ItemStack> keys,int[] remaining,int[] order,int depth) {
        int hits=0;
        if (depth<order.length) {
            for (int i=0;i<order.length;i++) {
                boolean used=false;
                for (int j=0;j<depth;j++) if (order[j]==i) used=true;
                if (used) continue;
                order[depth]=i;
                hits+=permutations(keys,remaining,order,depth+1);
            }
            return hits;
        }
        var counter=new ResourceCounter();
        for (int i:order) counter.add(keys.get(i),1);
        for (int mode:MODES) for (int i:order) {
            int cut=mode==99 ? 100 : mode;
            var entries=counter.variants(keys.get(i),mode);
            int match=0;
            for (int j:order) if ((remaining[i]>=cut)==(remaining[j]>=cut)) {
                if (match>=entries.size() || !entries.get(match).item().equals(keys.get(j))) return 0;
                match++;
            }
            if (entries.size()==match) hits++;
        }
        return hits;
    }

    private void totals() {
        variants();
        var counter=new ResourceCounter();
        check(counter.isEmpty() && counter.first()==null,"empty counter");
        check(counter.add(IRON,1)==1 && counter.add(IRON.withQuantity(5),2)==3 && counter.add(IRON,-7)==-4
            && counter.first().item().equals(IRON) && counter.first().amount()==-4,"signed deltas and first key");
        counter.add(STAMPED,0);
        counter.removeZeros();
        check(counter.size()==1 && counter.count(IRON)==-4 && counter.count(STAMPED)==0,"prune zero balances");
        counter.add(STAMPED,7);
        counter.addFluid("Water",Integer.MAX_VALUE);
        counter.addFluid("Water",1);
        counter.addFluid("Ingredient_Bar_Iron",7);
        var it=counter.iterator();
        check(it.hasNext() && it.hasNext() && it.next().item().equals(IRON) && it.hasNext(),"iterator lookahead");
        it.remove();
        check(counter.first().item().equals(STAMPED) && counter.volume("Water")==2147483648L
            && counter.volume("Ingredient_Bar_Iron")==7 && counter.count(IRON)==0,
            "remove one of two variants and retain long fluid balances");
        it.next();
        it.remove();
        check(counter.size()==2 && it.next().fluid().equals("Water") && it.next().amount()==7 && !it.hasNext(),
            "remove final variant without skipping the next key");
        it=counter.iterator();
        counter.add(IRON,6);
        boolean rejected=false;
        try { it.next(); } catch (ConcurrentModificationException expected) { rejected=true; }
        check(rejected,"structural modification detected");
        counter.reset();
        check(counter.size()==3 && counter.count(IRON)==0 && counter.volume("Water")==0,"reset retains keys");
        counter.removeZeros();
        check(counter.isEmpty(),"remove all reset entries");
        var tool=new ItemStack("Lattice_Prism_Pickaxe");
        var variants=List.of(tool,tool.withDurability(248),tool.withDurability(249),tool.withDurability(250),
            tool.withMaxDurability(120).withDurability(60),tool.withMaxDurability(0).withDurability(0),
            tool.withMetadata("Owner",Codec.STRING,"Eve"));
        for (var t:variants) counter.add(t,1);
        counter.add(IRON,1);
        counter.add(STAMPED,2);
        int trials=0;
        for (int threshold:new int[]{0,25,50,75,99}) {
            int limit=threshold==99 ? 100 : threshold;
            for (var key:variants) {
                var group=counter.variants(key,threshold);
                var expected=variants.stream().filter(t->(t.getDurability()*100>=limit*t.getMaxDurability())
                    ==(key.getDurability()*100>=limit*key.getMaxDurability())).toList();
                if (group.stream().map(ResourceCounter.Balance::item).toList().equals(expected)) trials++;
            }
            if (counter.variants(STAMPED,threshold).size()==2) trials++;
        }
        check(trials==40 && counter.size()==9 && counter.count(STAMPED)==2,
            "fuzzy groups across names, stamps, wear and maximum life ("+trials+"/40)");
        int invalid=0;
        try { counter.add(null,1); } catch (NullPointerException expected) { invalid++; }
        try { counter.count(null); } catch (NullPointerException expected) { invalid++; }
        try { counter.variants(null,99); } catch (NullPointerException expected) { invalid++; }
        check(invalid==3 && counter.size()==9,"null keys rejected");
        counter.clear();
        counter.add(IRON,Long.MAX_VALUE);
        boolean overflow=false;
        try { counter.add(IRON,1); } catch (ArithmeticException expected) { overflow=true; }
        check(overflow && counter.count(IRON)==Long.MAX_VALUE,"overflow leaves balance intact");
    }

    private void exercise() {
        totals();
        var drive=at(1);
        var port=at(2);
        var bays=drive.bays();
        bays.setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        bays.setItemStackForSlot((short)1,new ItemStack("Lattice_Fluid_Cell_1K"),false);
        drive.changed();
        try (var tx=port.beginCellTransaction()) {
            check(tx.insert(IRON,24)==24 && tx.fill("Water",12345)==12345
                && tx.count(IRON.withQuantity(4))==24 && tx.volume("Water")==12345 && stored(0,0,0),
                "staged item and mB counts are private");
            check(tx.extract(drive,0,STAMPED,1)==0 && tx.extract(drive,1,IRON,1)==0
                && tx.drain(drive,1,"Lava",1)==0 && tx.extract(drive,2,IRON,1)==0
                && tx.extract(null,-1,IRON,2)==0 && tx.extract(port,0,IRON,2)==0,
                "wrong variant, resource, empty bay and foreign slot rejected");
            try (var inner=tx.nested()) {
                check(inner.extract(drive,0,IRON,10)==10 && inner.drain(drive,1,"Water",1000)==1000
                    && inner.insert(STAMPED,4)==4 && inner.count(IRON)==14,"nested trial sees staged stock");
                boolean suspended=false;
                try { tx.commit(); } catch (IllegalStateException expected) { suspended=true; }
                check(suspended,"outer transaction suspended during trial");
            }
            check(tx.count(IRON)==24 && tx.volume("Water")==12345 && tx.count(STAMPED)==0,
                "rollback restores all three pending changes");
            try (var inner=tx.nested()) {
                check(inner.insert(drive,0,STAMPED,5)==5 && inner.extract(IRON,8)==8
                    && inner.drain("Water",250)==250 && inner.commit(),"nested commit");
            }
            check(tx.count(IRON)==16 && tx.count(STAMPED)==5 && tx.items().size()==2
                && tx.fluids().get("Water")==12095 && stored(0,0,0),"inner commit waits for outer publication");
            var totals=tx.balances();
            check(totals.size()==3 && totals.count(IRON)==16 && totals.count(STAMPED)==5 && totals.volume("Water")==12095,
                "mixed snapshot");
            totals.clear();
            check(tx.commit() && stored(16,5,12095),"mixed commit independent of detached snapshot");
        }
        try (var tx=port.beginCellTransaction()) {
            check(tx.extract(IRON,9)==9 && tx.drain("Water",99999)==12095 && stored(16,5,12095),
                "extraction stays private and clamps to available volume");
        }
        check(stored(16,5,12095),"implicit close discards both withdrawals");
        try (var tx=port.beginCellTransaction()) {
            check(tx.extract(IRON,1)==1 && tx.fill("Water",1)==1 && port.port(UP).insert(IRON.withQuantity(2),false)==2
                && !tx.commit() && stored(18,5,12095),"item race preserves the entire tank");
        }
        try (var tx=port.beginCellTransaction()) {
            var tank=FluidLookup.find(world,x,y,z+2,UP);
            check(tx.insert(IRON,1)==1 && tx.drain("Water",1)==1 && tank!=null && tank.insert("Water",22,false)==22
                && !tx.commit() && stored(18,5,12117),"fluid race preserves every item");
        }
        try (var tx=port.beginCellTransaction()) {
            var held=bays.getItemStack((short)1);
            int accepted=tx.insert(IRON,50);
            bays.removeItemStackFromSlot((short)1);
            drive.changed();
            check(accepted==50 && !tx.commit() && cell(0).count(IRON)==18 && cell(1)==null,
                "removing a read cartridge stops publication");
            bays.setItemStackForSlot((short)1,held,false);
            drive.changed();
        }
        var parent=port.beginCellTransaction();
        var child=parent.nested();
        child.extract(IRON,4);
        parent.close();
        boolean expired=false;
        try { child.commit(); } catch (IllegalStateException expected) { expired=true; }
        check(expired && stored(18,5,12117),"discarded parent invalidates child");
    }
}
