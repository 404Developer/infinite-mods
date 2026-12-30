package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.List;
import org.bson.BsonDocument;
import org.bson.BsonString;
import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class SupplyChecks {
    private SupplyChecks() {}

    static void run(String ore) {
        var sample = new ItemStack(ore);
        for (var id : List.of(Fitting.SUPPLY.id,Supply.CREATIVE)) {
            var fitting = new ItemStack(id);
            var store = NetworkChecks.create("Stowage_Iron_Barrel");
            var pack = Pack.read(new ItemStack(Pack.IRON));
            check(Fitting.type(fitting)==Fitting.SUPPLY && !Supply.permitted(fitting,null)
                && !pack.fit(fitting) && !StoreGear.install(store.gear(),fitting), "No anonymous supply installation");
            var rule = FittingRule.read(fitting);
            check(rule!=null && !Supply.occupied(fitting) && !Cargo.automatic(fitting), "Empty supply is no cargo sample");
            for (var wrong : List.of(sample.withQuantity(2), new ItemStack(Pack.IRON), fitting,
                    new ItemStack("Fixture_Saw"),new ItemStack(ore,1,new BsonDocument("Origin",new BsonString("Do not copy"))))) {
                rule.seed = wrong;
                check(!Supply.accepts(fitting,wrong) && rule.write(fitting)==null, "Reject non-plain seed " + wrong.getItemId());
            }
            rule.seed = sample;
            var loaded = rule.write(fitting);
            check(loaded!=null && Supply.occupied(loaded) && FittingRule.read(loaded).seed.equals(sample),
                "One real paid seed survives serialisation");
            check(rule.write(new ItemStack(Fitting.INPUT.id))==null, "Filter cannot conceal a paid seed");
            rule.vending = java.util.UUID.randomUUID();
            var reserved = rule.write(fitting);
            if (id.equals(Supply.CREATIVE)) {
                check(reserved != null && rule.vending.equals(FittingRule.read(reserved).vending),
                    "Only the token, never a live grant, is serialised");
                rule.paused = true;
                check(rule.write(fitting) == null, "A paused vending fixture is invalid");
                rule.paused = false;
                rule.seed = null;
                check(rule.write(fitting) == null, "No machine without its paid seed");
                rule.seed = sample;
            } else check(reserved == null, "A survival seed cannot carry machine authority");
            rule.vending = null;
            var tray = store.gear();
            tray.setItemStackForSlot((short)0,loaded,false);
            check(store.gear(tray) && store.contents().isEmpty() && store.quantity(sample)==0,
                "Fitted sample remains outside every inventory query");
            int[] count = {0};
            store.report((item,amount) -> count[0]++);
            check(count[0]==0 && store.withdrawAmount(sample,5,true)==0 && store.withdrawAmount(sample,5,false)==0,
                "Neither measured nor extracted by a catalogue");
            check(store.put(sample.withQuantity(9),false)==9 && store.withdrawAmount(sample,12,false)==9
                && store.quantity(sample)==0 && Supply.occupied(store.gear().getItemStack((short)0)),
                "Paid inventory can still be filled and emptied");
            var drops = Packed.drops(store);
            check(drops.size()==1 && !Cargo.allowed(drops.getFirst()),"A broken fitted barrel yields only a packed barrel");
            var restored = Packed.read(drops.getFirst());
            check(restored!=null && restored.contents().isEmpty() && restored.gear().getItemStack((short)0).equals(loaded),
                "Break and restore keep a single paid seed");
            pack.sockets().setItemStackForSlot((short)0,loaded,false);
            var packed = Pack.read(pack.write(new ItemStack(Pack.IRON)));
            check(packed!=null && !packed.unfit((short)0) && packed.total(sample)==0
                && packed.sockets().getItemStack((short)0).equals(loaded),"Packs keep the sample and refuse loaded removal");
        }
    }
}
