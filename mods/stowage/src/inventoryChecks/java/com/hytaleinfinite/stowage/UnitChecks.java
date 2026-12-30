package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.List;
import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class UnitChecks {
    private UnitChecks() {}

    static void run(String metal) {
        for (int max : new int[]{8000,32000,100000,500000}) {
            check(PackGauges.notches(0,max)==0 && PackGauges.notches(1,max)==1, "Display the smallest paid amount");
            check(PackGauges.notches(max/2,max)==5 && PackGauges.notches(max-1,max)==9
                && PackGauges.notches(max,max)==10, "Only a full unit lights the last notch");
        }
        var sample = new ItemStack(metal);
        for (var tier : StoreKind.TIERS) {
            for (var role : List.of(Fitting.TANK, Fitting.CELL)) {
                for (var type : List.of(role.id, role.upgrade)) {
                    var original = new ItemStack("Stowage_" + tier + "_Pack");
                    var pack = Pack.read(original);
                    var fitting = new ItemStack(type);
                    short last = (short) (pack.items().getCapacity() - 1);
                    pack.protect(last);
                    check(!pack.fit(fitting) && pack.sockets().isEmpty(), "Protected tail stops " + type);
                    pack.protect(last);
                    pack.items().setItemStackForSlot(last, sample, false);
                    check(!pack.fit(fitting) && sample.equals(pack.items().getItemStack(last)), "No displaced stock");
                    pack.items().setItemStackForSlot(last, ItemStack.EMPTY, false);
                    check(pack.fit(fitting) && pack.items().getCapacity() == last + 1 - 9, "One row per unit");
                    var saved = pack.write(original);
                    var loaded = Pack.read(saved);
                    var unit = PackUnit.of(loaded, role);
                    check(unit != null && unit.stored == 0 && unit.slot == 0 && unit.advanced() == role.advanced(fitting), "Read installed unit");
                    unit.slot = loaded.items().getCapacity() - 1;
                    check(unit.save(loaded) && PackUnit.of(Pack.read(loaded.write(saved)),role).slot==unit.slot,
                        "Retain independent service selection");
                    check(!loaded.fit(new ItemStack(role == Fitting.TANK ? Fitting.CELL.id : Fitting.TANK.id)),
                        "Never shrink past service selection");
                    unit.slot = 0;
                    var id = unit.id;
                    unit.stored = unit.capacity() + 1;
                    check(!unit.save(loaded), "Reject excess storage");
                    unit.stored = 200;
                    if (role == Fitting.TANK) {
                        check(!unit.save(loaded), "A filled reservoir needs a liquid id");
                        unit.liquid = "SpringWater";
                    }
                    check(unit.save(loaded) && !loaded.unfit((short)0) && !loaded.removable((short)0), "Nonempty hardware stays put");
                    var changed = loaded.write(saved);
                    var again = Pack.read(changed);
                    var restored = PackUnit.of(again, role);
                    check(restored.stored == 200 && restored.id.equals(id), "Volume and identity persist");
                    restored.stored = 0;
                    restored.liquid = "";
                    check(restored.save(again) && again.unfit((short)0) && again.items().getCapacity() == last + 1, "Restore paid slots on removal");
                    check(again.fit(fitting) && !id.equals(PackUnit.of(again, role).id), "Old couplings expire after refit");
                }
            }
        }
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        check(bag.fit(new ItemStack(Fitting.TANK.id)) && bag.fit(new ItemStack(Fitting.CELL.id))
            && bag.items().getCapacity() == 36, "Combined cell and tank use two rows");
        var tank = PackUnit.of(bag, Fitting.TANK);
        tank.flow = 1;
        tank.automatic = true;
        bag.items().setItemStackForSlot((short)0, new ItemStack(LiquidMeasure.WATER), false);
        check(tank.save(bag), "Configure container service");
        var slot = new Slot(new SimpleItemContainer((short)1), (short)0);
        slot.container().setItemStackForSlot((short)0, bag.write(shell), false);
        check(Pack.hasService(slot.get()), "Read service flag without decoding cargo");
        var before = slot.get();
        PackPorts.service(slot, () -> false);
        check(slot.get()==before,"Revoked access spends nothing");
        PackPorts.service(slot, () -> true);
        var first = slot.get();
        PackPorts.service(slot, () -> true);
        var filled = Pack.read(slot.get());
        check(first == slot.get() && PackUnit.of(filled, Fitting.TANK).stored == 1000
            && LiquidMeasure.BUCKET.equals(filled.items().getItemStack((short)0).getItemId()), "Drain one bucket, never oscillate");
        check(filled.upgrade("Stowage_Adamantite_Kit") && filled.items().getCapacity() == 102, "Respect both units after upgrade");
        var higher = filled.write(first);
        var target = PackPorts.charger(higher);
        check(target != null && target.capacity() == 100_000 && target.accepts(Long.MAX_VALUE) == 1024, "Shared charger respects intake rate");
        var charged = target.add(900);
        interrupted(charged, sample);
        failedCharger(charged, sample);
        var working = Pack.read(charged);
        var cell = PackUnit.of(working, Fitting.CELL);
        check(cell.stored == 900 && PackUnit.of(working, Fitting.TANK).stored == 1000, "Charge retains liquid");
        working.items().setItemStackForSlot((short)1, sample, false);
        var unregister = Rechargeable.register(item -> metal.equals(item.getItemId())
            ? new Rechargeable(java.util.Objects.requireNonNullElse(item.getFromMetadataOrNull("Charge",
                com.hypixel.hytale.codec.Codec.LONG), 0L), 600, 400, true,
                value -> item.withMetadata("Charge", com.hypixel.hytale.codec.Codec.LONG, value)) : null);
        try {
            working.protect(1);
            check(!cell.service(working, (short)1, false) && cell.stored == 900, "Skip protected targets");
            working.protect(1);
            check(cell.service(working, (short)1, false) && cell.stored == 500, "Respect partner's 400 E limit");
            check(working.items().getItemStack((short)1).getFromMetadataOrNull("Charge",
                com.hypixel.hytale.codec.Codec.LONG) == 400L, "Only the paid charge entered the other item");
        } finally {
            unregister.run();
        }
        var full = PackUnit.of(working, Fitting.TANK);
        check(full.service(working, (short)0, false) && full.stored == 0 && full.liquid.isEmpty()
            && LiquidMeasure.WATER.equals(working.items().getItemStack((short)0).getItemId()), "Return exactly one water bucket");
    }

    /** A failing partner must not interrupt service for every pack in the world. */
    private static void failedCharger(ItemStack charged, ItemStack tool) {
        for (int fault=0; fault<7; fault++) {
            int mode = fault;
            var pack = Pack.read(charged);
            var cell = PackUnit.of(pack, Fitting.CELL);
            pack.items().setItemStackForSlot((short)1, tool, false);
            var unregister = Rechargeable.register(item -> {
                if (!tool.getItemId().equals(item.getItemId())) return null;
                Long credit = item.getFromMetadataOrNull("Trial", com.hypixel.hytale.codec.Codec.LONG);
                if (mode==0 || mode==1 && credit!=null) throw new IllegalArgumentException("Unsupported charge band");
                return new Rechargeable(credit==null ? 0 : credit, mode==2 && credit!=null ? 750 : 600, 400, true,
                    value -> switch (mode) {
                        case 3 -> throw new IllegalStateException("Charger removed");
                        case 4 -> null;
                        case 5 -> item.withQuantity(2);
                        default -> item.withMetadata("Trial", com.hypixel.hytale.codec.Codec.LONG, value - (mode==6 ? 1 : 0));
                    });
            });
            try {
                check(!cell.service(pack, (short)1, true) && cell.stored==900
                    && tool.equals(pack.items().getItemStack((short)1))
                    && PackUnit.of(pack,Fitting.CELL).stored==900, "No debit for a refused provider response " + mode);
            } finally { unregister.run(); }
        }
    }

    private static void interrupted(ItemStack charged, ItemStack replacement) {
        var hot = new SimpleItemContainer((short) 2);
        var pockets = new SimpleItemContainer((short) 3);
        var carry = new Carry(null, null, hot, pockets, (short) 0, null);
        var source = new Slot(pockets, (short) 0);
        var owner = carry.hand();
        hot.setItemStackForSlot((short) 0, charged, false);
        var shell = owner.get();
        var bucket = new ItemStack(LiquidMeasure.BUCKET);
        for (int mode = 0; mode < 4; mode++) {
            final int attempt = mode;
            pockets.clear();
            pockets.setItemStackForSlot((short) 0, bucket, false);
            var view = Pack.read(shell);
            var unit = PackUnit.of(view, Fitting.TANK);
            boolean sent = unit.direct(carry, owner, shell, view, source, source.get(), () -> {
                if (attempt == 0) return false;
                if (!ItemStack.isEmpty(source.get())) return true;
                if (attempt >= 2) pockets.setItemStackForSlot((short) 0, replacement, false);
                return attempt == 3;
            });
            var saved = Pack.read(owner.get());
            check(sent == (mode == 3) && PackUnit.of(saved, Fitting.TANK).stored == (sent ? 0 : 1000)
                && PackUnit.of(saved, Fitting.CELL).stored == 900, "Direct exchange settles exactly once " + mode);
            check(sent || owner.get() == shell, "Refusal keeps the original shell");
            check((mode < 2 ? bucket : replacement).equals(source.get()), "Respect new occupant of the service slot");
            var returned = pockets.getItemStack((short) 1);
            check((mode < 2 ? ItemStack.isEmpty(returned) : (sent ? new ItemStack(LiquidMeasure.WATER) : bucket).equals(returned))
                && ItemStack.isEmpty(pockets.getItemStack((short) 2)) && ItemStack.isEmpty(hot.getItemStack((short) 1)),
                "Recover only the original or the paid replacement " + mode);
        }
    }
}
