package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.List;
import org.bson.BsonDocument;
import org.bson.BsonString;
import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class CompressionChecks {
    private CompressionChecks() {}

    static void run(String ore) {
        var bar = new ItemStack("Ingredient_Bar_Copper");
        var bundle = new ItemStack("Stowage_Copper_Bundle");
        var crate = new ItemStack("Stowage_Copper_Crate");
        var compression = new ItemStack(Fitting.COMPRESSION.id);
        var compactor = new ItemStack(Fitting.COMPACTOR.upgrade);
        var tray = new SimpleItemContainer((short)4);
        check(StoreGear.install(tray,compactor) && !StoreGear.install(tray,compression), "Compactor blocks Compression");
        var barrel = NetworkChecks.create("Stowage_Iron_Limited_Barrel_2");
        tray = barrel.gear();
        check(StoreGear.install(tray,compression) && !barrel.gear(tray), "Limited fronts cannot share a compression group");
        var chest = NetworkChecks.create("Stowage_Gold_Chest");
        var fittings = chest.gear();
        check(StoreGear.install(fittings,compression) && !StoreGear.install(fittings,compactor)
            && chest.gear(fittings), "Compression blocks Compactor");
        check(chest.put(bar.withQuantity(2),false)==2 && chest.put(bundle.withQuantity(2),false)==2
            && chest.put(crate,false)==1, "Seed all three forms");
        chest.plan("Exclude",1,null);
        chest.compress(0);
        check(!chest.compressed() && chest.contents().size()==3, "Sort exclusion blocks a group");
        chest.plan("Exclude",1,null);
        chest.plan("Remember",1,null);
        chest.compress(0);
        check(!chest.compressed(), "Remembered sample blocks a group");
        chest.plan("Remember",1,null);
        chest.compress(0);
        check(chest.compressed() && chest.intact() && chest.units(0)==101 && chest.units(1)==11 && chest.units(2)==1
            && chest.items().isEmpty(), "The run owns 101 base items without a second physical copy");
        check(!chest.gear(null) && !chest.plan("Reserve",1,null).contains("Reserved") && !chest.reserved(1),
            "No fitting removal or reservation over a linked slot");
        var rule = FittingRule.read(compression);
        rule.paused = true;
        var paused = chest.gear();
        paused.setItemStackForSlot((short)0,rule.write(compression),false);
        check(!chest.gear(paused) && chest.intact(), "An active run prevents pausing Compression");
        long[] reported = {0};
        chest.report((s,n) -> {
            check(Cargo.same(s,bar), "Only the canonical key reaches catalogues");
            reported[0] += n;
        });
        check(reported[0]==101 && chest.count(0)==101 && chest.quantity(bar)==101 && chest.quantity(crate)==0
            && chest.take(1,s -> Cargo.same(s,bundle),true)==null && chest.withdrawAmount(crate,1,true)==0,
            "Alternative forms cannot be counted twice");
        var paid = new SimpleItemContainer((short)4);
        var receiver = ContainerPort.of(paid);
        check(chest.withdraw(2,64,receiver)==1 && chest.withdraw(1,1,receiver)==1 && chest.withdraw(0,3,receiver)==3
            && chest.units(0)==8 && chest.units(1)==0 && chest.units(2)==0, "81 + 9 + 3 out of one balance");
        check(chest.withdraw(1,1,receiver)==0 && Cargo.count(paid,bundle)==1 && Cargo.count(paid,bar)==3
            && Cargo.count(paid,crate)==1, "Insufficient base stock cannot buy another item");
        check(chest.acceptAmount(bundle,2,true)==2 && chest.units(0)==8 && chest.acceptAmount(bundle,2,false)==2
            && chest.units(0)==26, "Counted price and simulation");
        var variant = new ItemStack(bar.getItemId(),1,new BsonDocument("Origin",new BsonString("Caves")));
        check(chest.put(variant,false)==1 && chest.units(0)==26 && Cargo.same(chest.items().getItemStack((short)3),variant),
            "Non-standard variants remain distinct in a physical slot");
        var fibre = new ItemStack(Compactor.FIBRE);
        check(chest.put(fibre.withQuantity(10),false)==10, "Second reversible family");
        chest.compress(3);
        check(chest.linked(3)==null, "Metadata blocks compression");
        chest.compress(4);
        check(chest.units(4)==10 && chest.units(5)==2 && chest.linked(4)==chest.linked(5)
            && chest.linked(4)!=chest.linked(0), "Independent two- and three-form ranges");
        check(chest.sort() && chest.units(0)==26 && chest.units(4)==10 && chest.visible(3).equals(variant),
            "Sort leaves both ranges intact");
        var copy = chest.clone();
        var single = copy.take(25,s -> Cargo.same(s,bar),false);
        check(single.getQuantity()==25 && copy.units(0)==1 && chest.units(0)==26, "Stock copies do not share balances");
        var bigger = chest.resized(StoreKind.of("Stowage_Adamantite_Chest"));
        var drops = Packed.drops(bigger);
        check(drops.size()==1 && Packed.sealed(drops.getFirst()), "Compression always packs the balance once");
        var restored = Packed.read(drops.getFirst());
        check(restored!=null && restored.units(0)==26 && restored.units(4)==10 && restored.linked(5).active(),
            "Upgrade, tape and reload keep the group signatures");
        restored.compress(1);
        check(restored.linked(0)!=null, "Loaded group cannot be detached");
        check(restored.withdrawAmount(bar,99,false)==26, "Extract the last canonical units");
        restored.compress(2);
        check(restored.linked(0)==null && restored.linked(4)!=null, "Release an empty group through its last slot");
        check(restored.withdrawAmount(fibre,99,false)==10, "Release the second balance");
        restored.compress(4);
        check(!restored.compressed() && restored.gear(null), "Fitting can be removed once no groups remain");

        var trunk = NetworkChecks.create("Stowage_Iron_Travel_Trunk");
        var tray2 = trunk.gear();
        check(StoreGear.install(tray2,compression) && StoreGear.install(tray2,new ItemStack(StackScale.EXTREME.id))
            && trunk.gear(tray2) && trunk.acceptAmount(bar,6400,false)==6400, "Combine scaled and compressed storage");
        trunk.compress(0);
        check(trunk.units(0)==6400 && trunk.acceptAmount(crate,Integer.MAX_VALUE,true)==(Integer.MAX_VALUE-6400)/81,
            "Price conversion clamps before multiplication");
        check(trunk.acceptAmount(bar,Integer.MAX_VALUE,false)==Integer.MAX_VALUE-6400
            && trunk.units(0)==Integer.MAX_VALUE && trunk.put(bar,false)==0, "Extreme compression cap");
        tray2.setItemStackForSlot((short)1,ItemStack.EMPTY,false);
        check(!trunk.gear(tray2), "Cannot lower a live compression ceiling");
        var full = Packed.read(Packed.write(trunk,new ItemStack(trunk.spec().id())));
        check(full != null && full.units(0)==Integer.MAX_VALUE && full.units(2)==Integer.MAX_VALUE/81, "Travel Trunk balance persists");

        var chain = new Compaction.Recipe("Fixture:Set", List.of(ore,"Fixture_Frame"), List.of(4));
        var source = new ItemStack(ore);
        var extra = NetworkChecks.create(Cabinet.CHEST);
        var modules = extra.gear();
        check(StoreGear.install(modules,compression) && extra.gear(modules), "External chain enabled");
        var route = new ItemPort.StockStamp("fixture",false);
        var originalStamp = FittingProviders.observe(route);
        var firstRecipe = Compaction.register(chain);
        var liveStamp = FittingProviders.observe(route);
        check(!liveStamp.equals(originalStamp),"New conversion invalidates a stable catalogue");
        try (firstRecipe) {
            extra.items().setItemStackForSlot((short)26,source,false);
            extra.compress(26);
            check(!extra.compressed(), "A run cannot extend off the tray");
            extra.items().setItemStackForSlot((short)25,bar,false);
            extra.compress(25);
            check(!extra.compressed(), "Unrelated chain or insufficient width");
            extra.items().setItemStackForSlot((short)25,source.withQuantity(8),false);
            extra.compress(25);
            check(extra.units(25)==9 && extra.units(26)==2, "Successful partner chain at final pair");
        }
        check(!liveStamp.equals(FittingProviders.observe(route)),"Closing a conversion invalidates a stable catalogue");
        var sealed = Packed.write(extra,new ItemStack(Cabinet.CHEST));
        check(sealed!=null && extra.intact() && extra.withdrawAmount(source,9,false)==0
            && extra.withdraw(26,1,receiver)==0 && extra.put(source,false)==0, "Missing dependency preserves a frozen balance");
        try (var ignored = Compaction.register(new Compaction.Recipe(chain.id(),chain.items(),List.of(2)))) {
            var changed = Packed.read(sealed);
            check(changed!=null && changed.withdraw(26,1,receiver)==0 && changed.units(25)==9,
                "Repricing cannot redeem archived stock");
        }
        try (var ignored = Compaction.register(chain)) {
            var restoredStamp = FittingProviders.observe(route);
            firstRecipe.close();
            check(restoredStamp.equals(FittingProviders.observe(route)),"Retired registration cannot invalidate the current catalogue");
            check(Compaction.lookup(ore)==chain,"A stale handle must not close the restored compaction recipe");
            var back = Packed.read(sealed);
            check(back != null && back.withdraw(26,1,receiver)==1 && back.units(25)==5,
                "Original partner recipe reactivates its exact saved price");
        }
    }
}
