package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import org.bson.BsonDocument;
import org.bson.BsonString;
import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class CompactorChecks {
    private CompactorChecks() {}

    static void run(String ore) {
        ReversibleChecks.run();
        var fibre = new ItemStack(Compactor.FIBRE);
        var bale = new ItemStack(Compactor.BALE);
        var felt = new ItemStack(Compactor.FELT);
        var bar = new ItemStack("Ingredient_Bar_Copper");
        var bundle = new ItemStack("Stowage_Copper_Bundle");
        var crate = new ItemStack("Stowage_Copper_Crate");
        var basic = new ItemStack(Fitting.COMPACTOR.id);
        var advanced = new ItemStack(Fitting.COMPACTOR.upgrade);
        var shell = new ItemStack(Pack.IRON);
        for (var tool : new ItemStack[]{basic,advanced}) {
            boolean nine = Fitting.COMPACTOR.advanced(tool);
            var bag = Pack.read(shell);
            check(bag.fit(tool), "Fit automatic compaction");
            check(bag.manual(fibre.withQuantity(19))==19 && Cargo.count(bag.items(),fibre)==3
                && Cargo.count(bag.items(),bale)==4 && Cargo.count(bag.items(),felt)==0, "Reversible fours by default");
            check(bag.insert(bar.withQuantity(19))==19 && Cargo.count(bag.items(),bar)==(nine ? 1 : 19)
                && Cargo.count(bag.items(),bundle)==(nine ? 2 : 0), "Nines require an advanced press");
            var marked = new ItemStack(Compactor.FIBRE,4,new BsonDocument("Owner", new BsonString("Workshop")));
            check(bag.manual(marked)==4 && Cargo.count(bag.items(),marked)==4, "Do not erase material data on exchange");
            var restored = Pack.read(bag.write(shell));
            check(restored != null && Cargo.count(restored.items(),bale)==4 && Cargo.count(restored.items(),marked)==4,
                "Pack, fitting and remainders round-trip");
            var rule = FittingRule.read(tool);
            check(rule.press.edit("RigOption4",nine)==nine, "Separate irreversible felt choice");
            check(bag.configure((short)0,rule) && bag.manual(fibre)==1 && Cargo.count(bag.items(),bale)==(nine ? 1 : 5)
                && Cargo.count(bag.items(),felt)==(nine ? 1 : 0), "Only the selected irreversible recipe");
            var fitted = bag.sockets().getItemStack((short)0);
            check(Compactor.operate(fitted,bag.items(),bag::protectedSlot,true)==1 && Cargo.count(bag.items(),fibre)==4
                && Cargo.count(bag.items(),felt)==(nine ? 1 : 0), "Unpack one, never reverse felt");
        }
        var store = NetworkChecks.create(Cabinet.CHEST);
        var tray = store.gear();
        check(StoreGear.install(tray,advanced) && store.gear(tray), "Mount automatic press");
        check(store.put(bar.withQuantity(64),true)==64 && store.items().isEmpty(), "Simulation leaves trays empty");
        check(store.put(bar.withQuantity(64),false)==64 && store.put(bar.withQuantity(18),false)==18
            && Cargo.count(store.items(),bar)==1 && Cargo.count(store.items(),crate)==1
            && Cargo.count(store.items(),bundle)==0, "Two successive nine-to-one exchanges plus remainder");
        var page = new GearPanel();
        page.enter("");
        page.edit(tray,"RigConfig",null,-1,true);
        page.edit(tray,"RigOption5",null,-1,true);
        check(store.gear(tray) && store.intake(0,fibre.withQuantity(8),true,false,null)==8 && store.put(fibre,false)==1
            && Cargo.count(store.items(),fibre)==9, "Manual only excludes both forms of intake");
        page.operate(tray,"RigOption2",store.items(),store::preserveSlot);
        check(page.changed() && Cargo.count(store.items(),fibre)==1 && Cargo.count(store.items(),bale)==2,
            "Compact now uses paid stock");
        page.operate(tray,"RigOption3",store.items(),store::preserveSlot);
        check(page.changed() && Cargo.count(store.items(),crate)==0 && Cargo.count(store.items(),bundle)==9,
            "Unpack one crate from a store");
        var full = new SimpleItemContainer((short)2);
        full.setItemStackForSlot((short)0,fibre.withQuantity(5),false);
        full.setItemStackForSlot((short)1,new ItemStack(ore),false);
        check(Compactor.operate(advanced,full,i -> false,false)==0 && Cargo.count(full,fibre)==5,
            "No room for output preserves original input");
        full.setItemStackForSlot((short)1,ItemStack.EMPTY,false);
        check(Compactor.operate(advanced,full,i -> i==0,false)==0 && Cargo.count(full,fibre)==5
            && Compactor.operate(advanced,full,i -> i==1,false)==0 && Cargo.count(full,fibre)==5,
            "Protected payments and reserved destinations are excluded");
        var allow = FittingRule.read(advanced);
        check(allow.sample(bar,9) && Compactor.operate(allow.write(advanced),full,i -> false,false)==0
            && Cargo.count(full,fibre)==5, "Compaction filters by ingredient");
        for (boolean counted : new boolean[]{false, true}) {
            var divided = NetworkChecks.create("Stowage_Iron_Limited_Barrel_2");
            var fittings = divided.gear();
            check(StoreGear.install(fittings, basic)
                && (!counted || StoreGear.install(fittings, new ItemStack(StackScale.FOUR.id)))
                && divided.gear(fittings), "Limited press with appropriate fittings");
            check(divided.put(0, fibre.withQuantity(5), true)==5 && divided.items().isEmpty(),
                "Preview cannot convert a limited barrel");
            check(divided.toggleLock(1, new ItemStack(ore))
                && divided.put(0, fibre.withQuantity(5), false)==5 && divided.quantity(fibre)==5
                && divided.quantity(bale)==0 && divided.intact(), "No output front keeps the whole payment");
            check(divided.toggleLock(1, null) && divided.put(0, fibre.withQuantity(4), false)==4
                && divided.quantity(fibre)==1 && divided.quantity(bale)==2 && divided.intact(),
                "Press separates two front variants and preserves the remainder");
            check(Compactor.operate(basic, divided.items(), divided::preserveSlot, true, divided.space(), divided)==1
                && divided.quantity(fibre)==5 && divided.quantity(bale)==1 && divided.intact(),
                "Manual unpack pays one bale into the matching front");
            check(Compactor.operate(basic, divided.items(), divided::preserveSlot, false, divided.space(), divided)==1
                && divided.quantity(fibre)==1 && divided.quantity(bale)==2 && divided.intact(),
                "Manual press consumes the quoted inputs only");
        }
        var single = NetworkChecks.create("Stowage_Iron_Limited_Barrel_1");
        var sockets = single.gear();
        check(StoreGear.install(sockets, basic) && single.gear(sockets)
            && single.put(0, fibre.withQuantity(4), false)==4 && single.quantity(bale)==1 && single.intact(),
            "Exact batch frees its only output front");
        for (int n=1;n<=128;n++) {
            var offered = Pack.read(shell);
            check(offered.fit(advanced), "Fit for conservation");
            for (int k=0;k<n;k+=13) offered.insert(bar.withQuantity(Math.min(13,n-k)));
            check(Cargo.count(offered.items(),bar)==n%9 && Cargo.count(offered.items(),bundle)==n/9%9
                && Cargo.count(offered.items(),crate)==n/81, "Exact carry for "+n+" bars");
        }
    }
}
