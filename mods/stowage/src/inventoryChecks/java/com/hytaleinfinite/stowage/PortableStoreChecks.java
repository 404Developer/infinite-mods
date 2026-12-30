package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

/** Exercise the real detached codec, all tier jumps and both charged slots. */
@SuppressWarnings("deprecation")
final class PortableStoreChecks {
    private final Carry carry = new Carry(null,null,new SimpleItemContainer((short)2),
        new SimpleItemContainer((short)3),(short)0,null);
    private final Slot hand = carry.hand(), target = new Slot(carry.pockets(),(short)2);
    private final Slot loose = new Slot(carry.bar(),(short)1);
    private final ItemStack sample;

    private PortableStoreChecks(String ore) {
        sample = new ItemStack(ore,37,new BsonDocument("Region",new BsonString("Hills")));
    }

    private static void give(Slot slot, ItemStack stack) {
        slot.container().setItemStackForSlot(slot.index(),stack,false);
    }

    private static Cabinet empty(String id) {
        var store = Cabinet.CODEC.decode(new BsonDocument("Kind",new BsonString(id)));
        store.id = UUID.randomUUID();
        return store;
    }

    static void run(String ore) {
        var trial = new PortableStoreChecks(ore);
        trial.matrix();
        trial.safeguards();
        trial.stash();
        trial.running();
    }

    static void changedLimit(ItemStack original, ItemStack recovery, ItemStack sample, ItemStack partner, int max) {
        var t = new PortableStoreChecks(sample.getItemId());
        var kit = new ItemStack(StoreKind.kit("Adamantite"));
        give(t.hand,kit);
        give(t.target,recovery);
        check(Refit.preview(t.carry,t.hand,t.target) == null && t.hand.get() == kit,
            "Restored definitions do not authorise rewriting an opaque recovery receipt");
        give(t.target,original);
        var order = Refit.preview(t.carry,t.hand,t.target);
        check(order != null && order.pay(t.carry),"Refit after stack limit change to " + max);
        var tray = Packed.read(t.target.get());
        check(tray != null && tray.spec().tier().equals("Adamantite") && tray.quantity(sample) == 10_000
            && tray.quantity(partner) == 50 && tray.id().equals(Packed.read(original).id()),"Preserve hidden reserves after a resize");
        if (max == 1) check(tray.put(sample,false) == 0,"Excess remains withdraw-only after the upgrade");
        check(tray.withdrawAmount(sample,20_000,false) == 10_000 && tray.quantity(sample) == 0,
            "All original units remain recoverable after the upgrade");
    }

    private void running() {
        var plain = new ItemStack(Pack.FIELD);
        var bag = Pack.read(plain);
        var module = new ItemStack(Fitting.FURNACE.id);
        var rule = FittingRule.read(module);
        rule.work.select("Fixture");
        rule.work.start(UUID.randomUUID(),bag.id(),false,"Fixture bill");
        rule.work.heat = 700;
        check(bag.fit(rule.write(module)) && WorkOrder.busy(bag.sockets().getItemStack((short)0))
            && !bag.unfit((short)0),"Stop a paid order before detaching the socket");
        rule.paused = true;
        check(bag.configure((short)0,rule) && !bag.unfit((short)0),"Pause keeps the host and heat");
        rule.work.stop();
        check(bag.configure((short)0,rule) && FittingRule.read(bag.sockets().getItemStack((short)0)).work.heat == 700
            && bag.unfit((short)0),"Stop releases the socket without clearing paid heat");
    }

    private void matrix() {
        int jumps = 0;
        for (String id : StoreKind.blocks()) {
            var kind = StoreKind.of(id);
            for (String tier : StoreKind.TIERS) {
                String kit = StoreKind.kit(tier);
                var up = kind.upgrade(kit);
                if (up == null) continue;
                var before = empty(id);
                before.rename("Waystation");
                before.finish(new Finish(Finish.Shade.Red,Finish.Shade.Yellow));
                before.cycle(Direction.SOUTH);
                var gear = before.gear();
                check(StoreGear.install(gear,new ItemStack(StackScale.EIGHT.id)) && before.gear(gear),
                    "Pay for stack fitting before resizing " + id);
                for (int p = 0; p < kind.compartments(); p++) {
                    if (kind.divided()) check(before.toggleLock(p,sample),"Lock the exact variant");
                    for (int n = 0; n <= p+2; n++) check(before.put(p,sample,false) == 37,"Load a counted stack");
                }
                if (!kind.divided()) {
                    before.plan("Reserve",18,sample);
                    before.plan("Exclude",19,null);
                    before.items().setItemStackForSlot((short)(before.slots()-1),sample,false);
                }
                var original = Packed.write(before,new ItemStack(id));
                var price = new ItemStack(kit,2);
                give(target,original);
                give(hand,price);
                var preview = Refit.preview(carry,hand,target);
                check(preview != null && preview.from == before.slots() && preview.to == up.capacity()
                    && hand.get() == price && target.get() == original,"Preview without debit " + id + " to " + tier);
                check(preview.pay(carry) && !preview.pay(carry) && price.withQuantity(1).equals(hand.get()),
                    "Charge exactly once for a skipped or consecutive upgrade");
                var after = Packed.read(target.get());
                check(after != null && after.id().equals(before.id()) && after.spec() == up && after.name().equals("Waystation")
                    && after.finish().equals(before.finish()) && after.closed(Direction.SOUTH) == 1
                    && StackScale.type(after.gear().getItemStack((short)0)) == StackScale.EIGHT
                    && !Cargo.allowed(target.get()),"Preserve identity, label, finish, face and fitting");
                for (int p = 0; p < kind.compartments(); p++) {
                    check(after.units(after.start(p)) == (p+3)*37 && after.count(p) == before.count(p)
                        && Cargo.same(after.visible(after.start(p)),sample)
                        && (!kind.divided() || Cargo.same(after.lock(p),sample)),"Remap each paid compartment exactly");
                }
                if (!kind.divided()) check(after.plan().reserved(18) && after.plan().fixed(19)
                    && sample.equals(after.visible(before.slots()-1)),"Keep slot plans and the final old slot");
                check(Refit.preview(carry,hand,target) == null,"Refuse repeat tier");
                jumps++;
            }
        }
        check(jumps == 105,"All fifteen jumps for seven distinct portable store shapes");
    }

    private void safeguards() {
        var kit = new ItemStack(Pack.KIT);
        give(hand,kit);
        var chest = new ItemStack(Cabinet.CHEST);
        give(target,chest.withQuantity(2));
        check(Refit.preview(carry,hand,target) == null,"Split stacked empty shells first");
        give(target,chest);
        var order = Refit.preview(carry,hand,target);
        give(target,new ItemStack(Cabinet.CHEST));
        check(order != null && !order.pay(carry) && hand.get() == kit,"Identical replacement invalidates selection");
        order = Refit.preview(carry,hand,target);
        check(order.pay(carry) && target.get().equals(new ItemStack("Stowage_Iron_Chest")),"Plain shell stays plain");
        give(hand,kit);
        check(Refit.preview(carry,hand,target) == null && Refit.preview(carry,hand,hand) == null,"No repeat or self-spend");
        give(target,chest);
        give(hand,new ItemStack(Pack.KIT,1,new BsonDocument("Foreign",new BsonInt32(1))));
        check(Refit.preview(carry,hand,target) == null,"Never spend a tagged kit");
        give(hand,kit);
        var cabinet = empty(Cabinet.CHEST);
        cabinet.put(sample,false);
        var saved = Packed.write(cabinet,chest);
        var extra = saved.getMetadata().clone();
        extra.put("Unknown",new BsonString("opaque"));
        give(target,new ItemStack(Cabinet.CHEST,1,extra));
        check(Refit.preview(carry,hand,target) == null,"Leave foreign envelopes intact");
        for (String key : new String[]{"Future",RecoveryShell.RECOVERY,"Version"}) {
            var data = saved.getMetadata().clone();
            data.getDocument(Packed.KEY).put(key,new BsonInt32(999));
            give(target,new ItemStack(Cabinet.CHEST,1,data));
            check(Refit.preview(carry,hand,target) == null && hand.get() == kit,"Never rewrite uncertain data " + key);
        }
        var stranger = new Slot(new SimpleItemContainer((short)1),(short)0);
        give(stranger,saved);
        check(Refit.preview(carry,hand,stranger) == null,"Do not target another inventory");
        give(target,saved);
        give(hand,new ItemStack(Fitting.ANVIL.id));
        check(Refit.preview(carry,hand,target) == null,"Pack-only equipment cannot enter a chest");
        give(target,new ItemStack(Pack.FIELD));
        var bag = Refit.preview(carry,hand,target);
        check(bag != null && bag.pay(carry) && Pack.read(target.get()).fitted(Fitting.ANVIL.id),"Fit a carried pack in place");
        var id = Pack.read(target.get()).id();
        give(hand,kit);
        check(Refit.preview(carry,hand,target).pay(carry) && Pack.read(target.get()).id().equals(id)
            && Pack.read(target.get()).fitted(Fitting.ANVIL.id),"Pack upgrade keeps paid fitting");
    }

    private void stash() {
        var trunk = new ItemStack("Stowage_Field_Travel_Trunk");
        give(target,trunk);
        var filter = new FittingRule();
        filter.sample(sample,8);
        var module = filter.write(new ItemStack(Fitting.INPUT.id));
        give(hand,module);
        var order = Refit.preview(carry,hand,target);
        check(order != null && order.pay(carry) && ItemStack.isEmpty(hand.get()),"Pay one configured filter");
        give(hand,module);
        check(Refit.preview(carry,hand,target) == null,"A duplicate needs a different socket role");
        give(loose,new ItemStack(sample.getItemId()));
        check(carry.stash(loose,loose.get(),target,target.get(),1) == 0,"Exact filter respects metadata");
        var prior = target.get();
        give(loose,sample);
        check(carry.stash(loose,sample,target,prior,1) == 1 && carry.stash(loose,loose.get(),target,prior,1) == 0
            && loose.get().getQuantity() == 36 && Packed.read(target.get()).count(0) == 1,"Stash one and refuse stale replay");
        var now = target.get();
        for (var nested : new ItemStack[]{trunk,now,new ItemStack(Pack.FIELD),new ItemStack(Pack.KIT)}) {
            give(loose,nested);
            check(carry.stash(loose,nested,target,now,1) == 0 && target.get() == now && loose.get() == nested,
                "No portable or protected item as automatic cargo");
        }
        give(loose,sample);
        check(TrunkStash.insert(carry,loose,sample,target,now,37,new Disposal.Receipt(),() -> false) == 0
            && target.get() == now && Cargo.count(carry.bar(),sample)+Cargo.count(carry.pockets(),sample) == 37,
            "Refund only loose supplies if the active trunk changes during payment");
    }
}
