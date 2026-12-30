package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.circuitry.machine.CropHarvest;
import com.hytaleinfinite.kinetic.farm.FarmUse;
import com.hytaleinfinite.rootstock.Catalog;
import com.hytaleinfinite.rootstock.Fields;
import com.hytaleinfinite.rootstock.GraftStation;
import com.hytaleinfinite.rootstock.Grafts;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.ReturnTrip;
import java.util.List;
import java.util.Map;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.selftest.PartnerTests.site;

/** One actual cut and one round trip per base crop. Keep bonuses, including extra seeds, in the accounting. */
final class PartnerCrops {
    private static final int Y = 171, BASE = 117;
    private static final long HUB = site(18,Y,5), BIN = offset(HUB,WEST), SEEDS = offset(HUB,EAST),
        BENCH = site(18,Y,9), PRINT = site(20,Y,9);
    private static final String NATURE = "Rootstock_Nature_Essence", WOOD = "Rootstock_Wood_Essence",
        CHARCOAL = "Rootstock_Charcoal_Essence";
    private static final List<String> PRESS = List.of("Nature","Nature","Nature","Nature","Wood","Charcoal");
    private final PartnerTests t;
    private final List<String> names;
    private final SimpleItemContainer kit = new SimpleItemContainer((short)2);
    private final ReturnTrip.Slot bag = new ReturnTrip.Slot(kit,(short)0), tag = new ReturnTrip.Slot(kit,(short)1);

    PartnerCrops(PartnerTests t) {
        this.t = t;
        names = Catalog.CROPS.values().stream().filter(c -> !c.material().startsWith("Lattice_"))
            .map(Catalog.Crop::name).sorted().toList();
    }
    private void test(boolean ok,String msg) { t.test(ok,"Rootstock / "+msg); }
    private static String packet(String name) { return "Plant_Seeds_Rootstock_"+name; }
    private static String essence(String name) { return "Rootstock_"+name+"_Essence"; }
    private static long plot(int i) { return site(1+i%13,Y,1+i/13); }
    private static long stock(int i) { return site(1+i%13,Y,13+i/13); }
    private static long archive(int i) { return site(17+i/9%7,Y,14+2*(i/9/7)); }
    private String name(int i) { return i<BASE ? names.get(i) : PRESS.get(i-BASE); }

    private void start() {
        test(names.size()==BASE && names.stream().distinct().count()==BASE, "Expected 117 base crops / "+names.size());
        t.put(HUB,Cabinet.CONTROLLER);
        t.put(BIN,Cabinet.DRAWER);
        t.put(SEEDS,Cabinet.CHEST);
        t.put(BENCH,"Rootstock_Grafting_Bench");
        t.put(PRINT,Cabinet.CHEST);
        kit.setItemStackForSlot((short)1,new ItemStack(Pack.TAG),false);
        test(ReturnTrip.bind(t.world,HUB,t.actor,tag),"Bind the harvest route");
    }

    private void plant(int i) {
        String name=name(i);
        var seed=new ItemStack(packet(name));
        var block=FarmUse.crop(seed);
        test(seed.isValid() && block!=null && ("Plant_Crop_Rootstock_"+name+"_Block").equals(block.getId())
            && Catalog.page("Seeds").stream().anyMatch(b -> b.output().equals(packet(name)))
            && Catalog.page("Seed_Reprocessor").stream().anyMatch(b -> b.output().equals(essence(name))
                && b.inputs().equals(Map.of(packet(name),1))), "Seed Wheel, graft and reprocessor / "+name);
        long p=plot(i);
        t.place(offset(p,DOWN),"Rootstock_Awakened_Supremium_Farmland",UP);
        t.place(p,block.getId(),UP);
        if (i<BASE) {
            t.put(stock(i),Cabinet.DRAWER);
            if (i%9==0) t.put(archive(i),"Furniture_Crude_Chest_Small");
        }
    }

    private void harvest(int i) {
        String name=name(i);
        long p=plot(i);
        test(Fields.advance(t.world,x(p),Y,z(p),true),"Ripen "+name);
        var ripe=CropHarvest.inspect(t.world,p,CropHarvest.Mode.PICK,0,List.of());
        var product=new ItemStack(essence(name));
        var seed=new ItemStack(packet(name));
        var shell=new ItemStack(Pack.IRON);
        var pack=Pack.read(shell);
        test(ripe!=null && ripe.collect(t.world,pack.items()) && pack.total(product)>0
            && !ripe.collect(t.world,pack.items()),"One paid harvest / "+name);
        if (i>=BASE) {
            for (var stack : Containers.stacks(pack.items()))
                test(t.port(PRINT).insert(stack,false)==stack.getQuantity(),"Reserve harvested ingredients / "+name);
            return;
        }
        int amount=Math.toIntExact(pack.total(product));
        int bonus=Math.toIntExact(pack.total(seed));
        var extras=Containers.stacks(pack.items()).stream().filter(item -> !item.getItemId().equals(product.getItemId())
            && !item.getItemId().equals(seed.getItemId())).toList();
        test(bonus<3 && extras.stream().allMatch(ItemStack::isValid),
            "Measure the complete roll / "+name+" / "+Containers.stacks(pack.items()));
        test(Cabinet.toggleLock(t.world,BIN,t.actor,product) && t.port(BIN).insert(seed,false)==0
            && t.port(SEEDS).insert(seed.withQuantity(5),false)==5,"Lock essence, stock seeds / "+name);
        test(pack.fit(new ItemStack(Pack.DEPOSIT)) && pack.fit(new ItemStack(Pack.RESTOCK))
            && pack.target(seed,3),"Set three seed target / "+name);
        kit.setItemStackForSlot((short)0,pack.write(shell),false);
        var quote=ReturnTrip.preview(t.world,HUB,t.actor,bag,tag,ReturnTrip.Mode.BOTH);
        test(quote.stowed()==amount && quote.supplied()==3-bonus && t.store(BIN).count(0)==0
            && quote.confirm() && !quote.confirm(),"Confirm the measured delta once / "+name+" / "+quote.lines());
        var refill=Pack.read(bag.get());
        test(refill.total(seed)==3 && refill.total(product)==0 && Containers.stacks(refill.items()).containsAll(extras)
            && t.store(BIN).count(0)==amount
            && seed.withQuantity(2+bonus).equals(t.port(SEEDS).extract(10,s->true,false)),
            "Exactly three seeds including any bonus / "+name);
        var saved=t.port(BIN).extract(amount,s->true,false);
        test(product.withQuantity(amount).equals(saved) && Cabinet.toggleLock(t.world,stock(i),t.actor,product)
            && t.port(stock(i)).insert(saved,false)==amount && t.port(archive(i)).insert(bag.get(),false)==1,
            "Save real harvest and restocked pack / "+name);
        test(Cabinet.toggleLock(t.world,BIN,t.actor,product),"Release the empty sample / "+name);
        kit.setItemStackForSlot((short)0,ItemStack.EMPTY,false);
    }

    private void make(String id,int n,Map<String,Integer> payment) {
        var bill=Catalog.page("Produce").stream().filter(b -> b.output().equals(id)).findFirst().orElseThrow();
        var bench=GraftStation.at(t.world,x(BENCH),Y,z(BENCH));
        test(bill.inputs().equals(payment) && bill.count()==n && bench.select(bill)
            && Grafts.craft(bench.inputs(),bench.outputs(),bill,1,false,false)==0,"No free "+id);
        payment.forEach((kind,amount) -> {
            var cargo=t.port(PRINT).extract(amount,s->s.getItemId().equals(kind),false);
            test(new ItemStack(kind,amount).equals(cargo) && t.port(BENCH).insert(cargo,false)==amount,
                "Feed measured "+kind+" for "+id);
        });
        test(Grafts.craft(bench.inputs(),bench.outputs(),bill,1,false,true)==1 && bench.outputs().isEmpty()
            && Grafts.craft(bench.inputs(),bench.outputs(),bill,1,false,false)==1
            && bench.inputs().isEmpty() && Grafts.craft(bench.inputs(),bench.outputs(),bill,1,false,false)==0,
            "Pay the live Grafting Bench recipe once / "+id);
        var result=t.port(BENCH).extract(n,s->true,false);
        test(new ItemStack(id,n).equals(result) && t.port(PRINT).insert(result,false)==n,"Collect "+id);
    }

    void play(int step) {
        if (step==0) start();
        if (step>=1 && step<=BASE+PRESS.size()) plant(step-1);
        if (step>=151 && step<151+BASE+PRESS.size()) harvest(step-151);
        if (step==280) make("Glyph_Paper",8,Map.of(NATURE,3,WOOD,1));
        if (step==285) make("Glyph_Ink",3,Map.of(CHARCOAL,1,NATURE,1));
    }
    void verify() {
        test(names.size()==BASE,"Same crop set on restart");
        for(int i=0;i<BASE;i++) {
            String name=name(i);
            var drawer=t.store(stock(i));
            test(drawer.locked() && drawer.count(0)>0 && new ItemStack(essence(name)).equals(drawer.sample()),
                "Retained locked harvest / "+name);
            var wallet=t.port(archive(i)).extract(1,s->{
                var loaded=Pack.read(s);
                return loaded!=null && loaded.total(new ItemStack(packet(name)))==3;
            },true);
            test(!ItemStack.isEmpty(wallet),"Recover exact seed pack / "+name);
        }
        test(t.store(PRINT).contents().containsAll(List.of(new ItemStack("Glyph_Paper",8),new ItemStack("Glyph_Ink",3))),
            "Recover the two Glyph products");
    }
}
