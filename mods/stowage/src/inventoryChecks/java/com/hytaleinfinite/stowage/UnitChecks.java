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
                    check(unit != null && unit.stored == 0 && unit.advanced() == role.advanced(fitting), "Read installed unit");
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
        PackPorts.service(slot);
        var first = slot.get();
        PackPorts.service(slot);
        var filled = Pack.read(slot.get());
        check(first == slot.get() && PackUnit.of(filled, Fitting.TANK).stored == 1000
            && LiquidMeasure.BUCKET.equals(filled.items().getItemStack((short)0).getItemId()), "Drain one bucket, never oscillate");
        check(filled.upgrade("Stowage_Adamantite_Kit") && filled.items().getCapacity() == 102, "Respect both units after upgrade");
        var higher = filled.write(first);
        var target = PackPorts.charger(higher);
        check(target != null && target.capacity() == 100_000 && target.accepts(Long.MAX_VALUE) == 1024, "Shared charger respects intake rate");
        var charged = target.add(900);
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
}
