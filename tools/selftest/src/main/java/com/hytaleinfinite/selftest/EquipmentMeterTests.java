package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import java.util.concurrent.atomic.AtomicInteger;

/** A saved hotbar from before meters moved out of equipment names. */
final class EquipmentMeterTests {
    private static final String MARK = "EquipmentMeterTest";

    private EquipmentMeterTests() {}

    static void run(SelfTest test) {
        var bar = new SimpleItemContainer((short) 9);
        var drill = legacy(Equipment.DRILL, "_Half", 4_321, "seam", true);
        var saw = legacy(Equipment.FORESTRY, "_Low", 876, "tree", true);
        var bank = legacy(Equipment.BANK, "_Full", 789_012, "off", true);
        var pack = legacy(Equipment.PACK, "_Half", 2_345_678, "worn", false);
        var fresh = new ItemStack(Equipment.DRILL.id());
        var named = fresh.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw("Workshop drill"), Message.raw("Reserved")));
        var battery = Equipment.charged(new ItemStack(Equipment.BATTERY.id()), 987);
        var other = new ItemStack("Ingredient_Bar_Copper", 3);
        ItemStack[] before = {drill, saw, bank, pack, fresh, named, battery, other};
        for (short slot = 0; slot < before.length; slot++) {
            bar.setItemStackForSlot(slot, before[slot]);
        }

        // Count actual inventory changes. Comparing equal snapshots would miss redundant writes.
        var changes = new AtomicInteger();
        var events = bar.registerChangeEvent(event -> changes.incrementAndGet());
        try {
            Equipment.updateMeters(bar);
            test.expect(changes.getAndSet(0) > 0, "the first meter migration updates the saved hotbar");
            check(test, bar.getItemStack((short) 0), drill, 4_321, "seam");
            check(test, bar.getItemStack((short) 1), saw, 876, "tree");
            check(test, bar.getItemStack((short) 2), bank, 789_012, "off");
            check(test, bar.getItemStack((short) 3), pack, 2_345_678, "worn");
            check(test, bar.getItemStack((short) 4), fresh, 0, "single");
            test.expect(named.equals(bar.getItemStack((short) 5)) && battery.equals(bar.getItemStack((short) 6))
                    && other.equals(bar.getItemStack((short) 7)) && ItemStack.isEmpty(bar.getItemStack((short) 8)),
                "the meter scan respects custom labels, battery displays, ordinary stacks and empty slots");
            Equipment.updateMeters(bar);
            Equipment.updateMeters(bar);
            test.expect(changes.get() == 0, "unchanged equipment sends no further inventory changes");
        } finally {
            events.unregister();
        }
    }

    private static Message meter(Equipment kind, long energy, String mode) {
        return Message.translation("circuitry.equipment.readout")
            .param("mode", Message.translation("circuitry.equipment." + mode))
            .param("energy", Format.number(energy)).param("capacity", Format.number(kind.capacity()));
    }

    /** Build the previous save format independently of the current charging and display logic. */
    private static ItemStack legacy(Equipment kind, String suffix, long energy, String mode, boolean alternate) {
        var stack = new ItemStack(kind.id() + suffix).withMetadata(ItemEnergy.KEY, energy)
            .withMetadata("CircuitryAlternate", Codec.BOOLEAN, alternate).withMetadata(MARK, Codec.INTEGER, 71);
        var item = stack.getItem();
        var oldTitle = Message.join(item.getTranslationMessage(), Message.raw(" · "), meter(kind, energy, mode));
        return reload(stack.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(oldTitle, item.getDescriptionTranslationMessage())));
    }

    private static ItemStack reload(ItemStack stack) {
        return ItemStack.CODEC.decode(ItemStack.CODEC.encode(stack, new ExtraInfo()), new ExtraInfo());
    }

    private static void check(SelfTest test, ItemStack migrated, ItemStack before, long energy, String mode) {
        var kind = Equipment.of(before);
        if (!test.expect(Equipment.of(migrated) == kind, "the meter refresh retains " + before.getItemId())) {
            return;
        }
        var saved = reload(migrated);
        var item = saved.getItem();
        var display = saved.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        test.expect(saved.getItemId().equals(before.getItemId()) && ItemEnergy.get(saved) == energy
                && Equipment.alternate(saved) == Equipment.alternate(before)
                && (energy == 0 || Integer.valueOf(71).equals(saved.getFromMetadataOrNull(MARK, Codec.INTEGER))),
            "meter migration preserves the model, charge, mode and custom data for " + kind + " " + mode);
        test.expect(display != null && same(display.getName(), item.getTranslationMessage()),
            "only the original translated name remains in the title for " + kind + " " + mode);
        var details = Message.join(meter(kind, energy, mode), Message.raw("\n"), item.getDescriptionTranslationMessage());
        test.expect(display != null && same(display.getDescription(), details),
            "the exact mode and " + energy + " energy precede the original description for " + kind);
    }

    private static boolean same(Message actual, Message expected) {
        return actual != null && Message.CODEC.encode(actual, new ExtraInfo())
            .equals(Message.CODEC.encode(expected, new ExtraInfo()));
    }
}
