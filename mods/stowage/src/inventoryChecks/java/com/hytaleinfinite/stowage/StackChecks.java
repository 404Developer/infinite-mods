package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import org.bson.BsonDocument;
import org.bson.BsonString;
import static com.hytaleinfinite.stowage.InventoryChecks.check;

/** Native trays and counted balances must agree, including in detached previews and on reload. */
final class StackChecks {
    private StackChecks() {}

    static void run(String ore, String copper) {
        var sample = new ItemStack(copper);
        var tool = new ItemStack("Fixture_Saw");
        int[] limits = {37,50,75,100,200,400,800,Integer.MAX_VALUE,3,1,1};
        for (var scale : StackScale.values()) {
            int max = limits[scale.ordinal()];
            var module = new ItemStack(scale.id);
            check(scale.limit(sample) == max && scale.limit(tool) == 1, "Copper rounding and unique gear " + scale);
            var shell = new ItemStack(Pack.IRON);
            var pack = Pack.read(shell);
            check(pack.fit(module) == scale.pack, "Pack scale compatibility " + scale);
            if (scale.pack) {
                check(pack.insertAmount(sample, max) == max && pack.units(0) == max && pack.units(1) == 0,
                    "One scaled pack slot " + scale);
                check(pack.insert(sample) == 1 && pack.units(1) == 1 && pack.total(sample) == (long) max + 1,
                    "Carry to next stack " + scale);
                check(pack.items().getItemStack((short) 0).getQuantity() == Math.min(max, 25)
                    && StackSpace.display(pack.space(), pack.items(), 0).getFirst().getQuantity() == max,
                    "Display total remains separate from native payment " + scale);
                pack = Pack.read(pack.write(shell));
                check(pack != null && pack.units(0) == max && pack.fitted(scale.id), "Loaded scale reload " + scale);
                check(pack.protect(0) && pack.extractAmount(sample,Integer.MAX_VALUE) == 1 && pack.total(sample) == max,
                    "Protected reserve excluded from request " + scale);
                check(!pack.protect(0) && pack.upgrade("Stowage_Adamantite_Kit") && pack.units(0) == max,
                    "Tier upgrade retains reserve " + scale);
                check(pack.fit(new ItemStack(Fitting.CELL.id)) && pack.units(0) == max && pack.unfit((short)1)
                    && pack.units(0) == max, "Equipment row trade honours fitted stacks " + scale);
                var rule = FittingRule.read(module);
                rule.paused = true;
                check(pack.configure((short)0,rule) == (max <= 25), "Loaded pause guard " + scale);
                check(pack.unfit((short)0) == (max <= 25), "Loaded removal guard " + scale);
                check(pack.extractAmount(sample, max) == max && pack.total(sample) == 0, "Full debit " + scale);
                if (max > 25) check(pack.unfit((short)0), "Empty pack may downgrade " + scale);
            }
            var chest = NetworkChecks.create(Cabinet.CHEST);
            var tray = chest.gear();
            check(StoreGear.install(tray,module) == scale.store, "Store scale compatibility " + scale);
            if (!scale.store) continue;
            check(chest.gear(tray) && chest.acceptAmount(sample,max,true) == max && chest.contents().isEmpty(),
                "Simulation leaves the original tray empty " + scale);
            check(chest.acceptAmount(sample,max,false) == max && chest.units(0) == max && chest.units(1) == 0,
                "One scaled store slot " + scale);
            check(chest.take(Integer.MAX_VALUE, s -> true, true).getQuantity() == Math.min(max,25)
                && chest.units(0) == max, "Native simulation caps the request " + scale);
            var copy = chest.clone();
            var offer = copy.take(Integer.MAX_VALUE, s -> true, false);
            check(offer.getQuantity() == Math.min(max,25) && copy.units(0) == max - offer.getQuantity()
                && chest.units(0) == max, "Ordinary extraction draws one native stack from detached state " + scale);
            var loaded = chest.resized(StoreKind.of("Stowage_Adamantite_Chest"));
            var packed = Packed.write(loaded, new ItemStack(loaded.spec().id()));
            var restored = Packed.read(packed);
            check(restored != null && restored.units(0) == max && restored.units(1) == 0, "Pack and replace " + scale);
            check(restored.gear(null) == (max <= 25), "Cannot strand a reserve " + scale);
            check(restored.withdrawAmount(sample,max,true) == max && restored.units(0) == max
                && restored.withdrawAmount(sample,max,false) == max && restored.contents().isEmpty(), "Stock settlement " + scale);
        }
        var raw = new ItemStack(ore);
        var other = new ItemStack(ore, 1, new BsonDocument("Origin",new BsonString("Caves")));
        var shell = new ItemStack("Stowage_Gold_Pack");
        var bag = Pack.read(shell);
        check(bag.manual(raw.withQuantity(32)) == 32 && !bag.fit(new ItemStack(StackScale.EIGHTH.id))
            && bag.sockets().isEmpty() && bag.total(raw) == 32, "Reject reduction across an occupied stack without charging");
        check(bag.fit(new ItemStack(StackScale.FOUR.id)) && bag.insertAmount(raw,108)==108
            && bag.insertAmount(other,129)==129 && bag.total(raw)==140 && bag.total(other)==129, "Distinct metadata reserves");
        check(bag.replaceScale(new ItemStack(StackScale.DOUBLE.id)) == null && bag.units(0) == 140,
            "Direct downgrade refuses a single over-limit slot");
        check(bag.replaceScale(new ItemStack(StackScale.EIGHT.id)).getItemId().equals(StackScale.FOUR.id)
            && bag.units(0) == 140 && bag.units(1) == 129, "Direct loaded conversion returns the original module");
        bag.debit((short)0, 12);
        StackSpace.refund(bag.space(),bag.items(),(short)0,raw.withQuantity(9));
        check(bag.total(raw)==137 && bag.total(other)==129 && bag.items().getItemStack((short)0).getQuantity()==64,
            "Partial host recredit replenishes the exact reserve");
        var restored = Pack.read(bag.write(shell));
        restored.items().setItemStackForSlot((short)0, other.withQuantity(64),false);
        check(restored.write(shell) == null, "A different physical sample cannot redeem an existing balance");
        var limit = NetworkChecks.create("Stowage_Field_Limited_Barrel_2");
        var gear = limit.gear();
        check(StoreGear.install(gear,new ItemStack(StackScale.EXTREME.id)) && limit.gear(gear), "Extreme limited barrel");
        check(limit.acceptAmount(raw,Integer.MAX_VALUE,false)==Integer.MAX_VALUE && limit.acceptAmount(other,123,false)==123
            && limit.count(0)==Integer.MAX_VALUE && limit.count(1)==123, "Compartment counts do not wrap");
        var larger = limit.resized(StoreKind.of("Stowage_Cobalt_Limited_Barrel_2"));
        check(larger.sort() && larger.units(larger.start(1))==123 && larger.sample(1).equals(other)
            && larger.count(0)==Integer.MAX_VALUE, "A larger divided barrel remaps reserve indices");
        var chest = NetworkChecks.create("Stowage_Gold_Chest");
        gear = chest.gear();
        check(StoreGear.install(gear,new ItemStack(StackScale.EXTREME.id)) && chest.gear(gear), "Extreme chest");
        chest.plan("Reserve",0,other);
        check(chest.acceptAmount(raw,Integer.MAX_VALUE,false)==Integer.MAX_VALUE
            && chest.acceptAmount(raw,Integer.MAX_VALUE,false)==Integer.MAX_VALUE && chest.acceptAmount(other,4321,false)==4321,
            "Multiple full extreme slots");
        check(chest.sort() && chest.units(0)==4321 && chest.units(1)==Integer.MAX_VALUE && chest.units(2)==Integer.MAX_VALUE,
            "Sort never expands a large reserve or shifts a reservation");
        long[] totals = {0,0};
        chest.report((s,n) -> totals[Cargo.same(s,raw)?0:1]+=n);
        check(totals[0]==2L*Integer.MAX_VALUE && totals[1]==4321, "Catalogue balances are long and exact");
        var drops = Packed.drops(chest);
        check(drops.size()==1 && Packed.read(drops.getFirst()).units(2)==Integer.MAX_VALUE, "Loaded break emits one sealed chest");
        var press = Pack.read(shell);
        var bar = new ItemStack("Ingredient_Bar_Copper");
        var bundle = new ItemStack("Stowage_Copper_Bundle");
        var crate = new ItemStack("Stowage_Copper_Crate");
        check(press.fit(new ItemStack(Fitting.COMPACTOR.upgrade)) && press.fit(new ItemStack(StackScale.EXTREME.id)),
            "Compactor and stack socket");
        check(press.restock(bar.withQuantity(9))==9 && press.total(bar)==9 && press.total(bundle)==0,
            "Return Tag keeps the requested bars even with an automatic Compactor");
        check(press.insertAmount(bar,8101)==8101 && press.total(bar)==1 && press.total(bundle)==1 && press.total(crate)==100,
            "One counted offer conserves 8,110 bars through two forms");
        check(Pack.read(press.write(shell)).total(crate)==100, "Pressed reserve remains exact on reload");
    }
}
