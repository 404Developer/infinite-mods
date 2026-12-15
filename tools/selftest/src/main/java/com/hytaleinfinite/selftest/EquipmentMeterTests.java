package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.StringParamValue;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.suit.SuitMode;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Check the actual styled tooltip and migrate both generations of saved equipment. */
final class EquipmentMeterTests {
    private static final String MARK = "EquipmentMeterTest";

    private record Sample(Equipment kind, String mode) {}

    private static final List<Sample> SAMPLES = List.of(
        new Sample(Equipment.DRILL, "single"), new Sample(Equipment.FORESTRY, "single"),
        new Sample(Equipment.BANK, "on"), new Sample(Equipment.PACK, "worn"),
        new Sample(Equipment.HELMET, "lamp"), new Sample(Equipment.HARNESS, "precision"),
        new Sample(Equipment.GLOVES, "feed"), new Sample(Equipment.GREAVES, "landing"));

    private EquipmentMeterTests() {}

    /** Check both colored rows, the live values and the plain controls sent to the client. */
    static boolean tooltip(ItemStack stack, String mode) {
        var kind = Equipment.of(stack);
        var display = kind == null ? null : stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        return display != null && same(display.getName(), stack.getItem().getTranslationMessage())
            && section(display.getDescription(), mode, Equipment.energy(stack), kind.capacity(),
                stack.getItem().getDescriptionTranslationMessage());
    }

    private static boolean section(Message text, String mode, long stored, long maximum, Message description) {
        var parts = text == null ? null : text.getFormattedMessage().children;
        if (parts == null || parts.length != 9 || !"  ".equals(parts[1].rawText)
                || !"\n".equals(parts[3].rawText) || !"  ".equals(parts[5].rawText)
                || !"\n\n".equals(parts[7].rawText) || !same(new Message(parts[8]), description)) {
            return false;
        }
        var amount = parts[2];
        return "circuitry.equipment.charge".equals(parts[0].messageId)
            && "circuitry.equipment.amount".equals(amount.messageId)
            && "circuitry.equipment.mode".equals(parts[4].messageId)
            && ("circuitry.equipment." + mode).equals(parts[6].messageId)
            && "#f4c56a".equalsIgnoreCase(parts[0].color) && "#f4c56a".equalsIgnoreCase(parts[4].color)
            && "#72e4d2".equalsIgnoreCase(amount.color) && "#72e4d2".equalsIgnoreCase(parts[6].color)
            && amount.params != null
            && amount.params.get("energy") instanceof StringParamValue current && Format.number(stored).equals(current.value)
            && amount.params.get("capacity") instanceof StringParamValue capacity && Format.number(maximum).equals(capacity.value);
    }

    static void run(SelfTest test) {
        var bar = new SimpleItemContainer((short) 18);
        var drill = legacy(Equipment.DRILL, "_Half", 4_321, "seam", true);
        var saw = legacy(Equipment.FORESTRY, "_Low", 876, "tree", true);
        var bank = legacy(Equipment.BANK, "_Full", 789_012, "off", true);
        var pack = legacy(Equipment.PACK, "_Half", 2_345_678, "worn", false);
        var fresh = new ItemStack(Equipment.DRILL.id());
        var named = fresh.withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw("Workshop drill"), Message.raw("Reserved")));
        var battery = Equipment.charged(new ItemStack(Equipment.BATTERY.id()), 987);
        var large = Equipment.charged(new ItemStack(Equipment.HIGH_CAPACITY.id()), 999_999);
        var other = new ItemStack("Ingredient_Bar_Copper", 3);
        ItemStack[] before = {drill, saw, bank, pack, fresh, named, battery, other, large};
        for (short slot = 0; slot < before.length; slot++) {
            bar.setItemStackForSlot(slot, before[slot]);
        }
        for (int i = 0; i < SAMPLES.size(); i++) {
            bar.setItemStackForSlot((short) (before.length + i), grey(SAMPLES.get(i)));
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
            for (int i = 0; i < SAMPLES.size(); i++) {
                var sample = SAMPLES.get(i);
                var saved = reload(bar.getItemStack((short) (before.length + i)));
                long limit = sample.kind.capacity();
                test.expect(tooltip(saved, sample.mode) && Equipment.energy(saved) == limit / 2
                        && saved.getItemId().equals(sample.kind.id() + "_Half")
                        && Integer.valueOf(71).equals(saved.getFromMetadataOrNull(MARK, Codec.INTEGER)),
                    "the old grey line migrates without losing data on " + sample.kind);
                var full = reload(Equipment.charged(saved, limit));
                var empty = reload(Equipment.charged(full, 0));
                test.expect(tooltip(full, sample.mode) && Equipment.energy(full) == limit
                        && tooltip(empty, sample.mode) && Equipment.energy(empty) == 0,
                    "one charge section tracks both ends of the range for " + sample.kind);
                if (sample.kind == Equipment.HARNESS) {
                    var off = reload(Equipment.toggle(full));
                    var flight = reload(Equipment.toggle(off));
                    test.expect(SuitMode.of(saved) == SuitMode.PRECISION && tooltip(off, "standby")
                            && tooltip(flight, "flight") && Equipment.energy(flight) == limit,
                        "the harness preserves its charge while switching from precision to off to flight");
                }
            }
            test.expect(named.equals(bar.getItemStack((short) 5)) && battery.equals(bar.getItemStack((short) 6))
                    && other.equals(bar.getItemStack((short) 7)) && large.equals(bar.getItemStack((short) 8))
                    && ItemStack.isEmpty(bar.getItemStack((short) 17)),
                "the meter scan respects custom labels, battery displays, ordinary stacks and empty slots");
            var switched = reload(Equipment.toggle(Equipment.charged(named, 1_234)));
            var label = switched.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            test.expect(label != null && same(label.getName(), Message.raw("Workshop drill"))
                    && section(label.getDescription(), "seam", 1_234, Equipment.DRILL.capacity(), Message.raw("Reserved")),
                "charging and switching modes keep the custom title and paragraph exactly once");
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

    /** The immediately preceding release put a grey readout directly above the instructions. */
    private static ItemStack grey(Sample sample) {
        long energy = sample.kind.capacity() / 2;
        var stack = new ItemStack(sample.kind.id() + "_Half").withMetadata(ItemEnergy.KEY, energy)
            .withMetadata(MARK, Codec.INTEGER, 71);
        if (sample.kind == Equipment.HARNESS) {
            stack = stack.withMetadata("CircuitrySuitMode", Codec.STRING, sample.mode);
        }
        var item = stack.getItem();
        var old = Message.join(meter(sample.kind, energy, sample.mode), Message.raw("\n"), item.getDescriptionTranslationMessage());
        return reload(stack.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(item.getTranslationMessage(), old)));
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
        test.expect(tooltip(saved, mode), "styled charge and " + mode + " precede the original instructions for " + kind);
    }

    private static boolean same(Message actual, Message expected) {
        return actual != null && Message.CODEC.encode(actual, new ExtraInfo())
            .equals(Message.CODEC.encode(expected, new ExtraInfo()));
    }
}
