package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentPlacement;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.instruments.ItemPlacard;
import com.hytaleinfinite.kinetic.instruments.OutfitStand;
import com.hytaleinfinite.kinetic.instruments.ItemPlacard.Action;
import com.hytaleinfinite.signals.SignalNetwork;
import org.joml.Vector3d;
import org.joml.Vector3i;

record PlacardTests(SelfTest test, World world, Vector3i at) {
    private void floor(String id) {
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            Blocks.place(world, at.x + dx, at.y - 1, at.z + dz, id, Direction.UP);
        }
    }

    void schedule() {
        int x = at.x, y = at.y, z = at.z;
        var bar = new SimpleItemContainer((short) 4);
        var stick = new ItemStack("Ingredient_Stick", 3);
        var key = new ItemStack("Ingredient_Bar_Iron", 2);
        var card = new ItemStack(Handling.FILTER);
        var rule = RoutingTools.write(card, HandlingFilter.read(card).sample(key));
        var started = new long[1];
        test.step(29, () -> {
            for (var face : Direction.ALL) {
                var turn = InstrumentPlacement.align(world, at, Instruments.PLACARD, face, null);
                test.expect(turn != null && Direction.of(Blocks.rotate(turn, 0, 0, 1)) == face, "placard faces " + face);
            }
            test.place(x - 2, y, z, "Signals_Display", Direction.UP);
            test.place(x - 1, y, z, "Rock_Stone", Direction.UP);
            test.place(x + 1, y, z, "Signals_Display", Direction.UP);
            var r = InstrumentPlacement.align(world, at, Instruments.PLACARD, Direction.EAST, null);
            test.expect(Blocks.place(world, x, y, z, Instruments.PLACARD, r), "mount a placard facing out from the wall");
            bar.setItemStackForSlot((short) 0, stick);
            bar.setItemStackForSlot((short) 1, key);
            bar.setItemStackForSlot((short) 2, rule);
        });
        test.step(32, () -> {
            test.expect(ItemPlacard.use(world, at, false, bar, (short) 0) == Action.MOUNTED
                && stick.withQuantity(2).equals(bar.getItemStack((short) 0)), "mount exactly one stick");
            test.expect(ItemPlacard.use(world, at, false, bar, (short) 1) == Action.NO
                && key.equals(bar.getItemStack((short) 1)), "reject iron without taking it");
        });
        test.step(38, () -> {
            test.expect(SignalInputs.level(world, x - 2, y, z) == 0 && SignalInputs.level(world, x + 1, y, z) == 0,
                "wrong key keeps both outputs dark");
            test.expect(ItemPlacard.use(world, at, false, bar, (short) 0) == Action.YES
                && stick.withQuantity(2).equals(bar.getItemStack((short) 0)), "present the stick without losing it");
            started[0] = SignalNetwork.of(world).stepCount();
        });
        for (int tick = 39; tick <= 74; tick++) {
            test.step(tick, () -> {
                long elapsed = SignalNetwork.of(world).stepCount() - started[0];
                int expected = elapsed > 0 && elapsed <= 19 ? 15 : 0;
                test.expect(SignalInputs.level(world, x - 2, y, z) == expected && SignalInputs.level(world, x + 1, y, z) == expected,
                    "direct and support placard outputs on step " + elapsed + " · expected " + expected);
            });
        }
        test.step(81, () -> {
            test.expect(ItemPlacard.use(world, at, true, bar, (short) 3) == Action.TAKEN
                && stick.withQuantity(1).equals(bar.getItemStack((short) 3)), "take the one displayed stick back");
            test.expect(ItemPlacard.use(world, at, false, bar, (short) 2) == Action.MOUNTED
                && ItemStack.isEmpty(bar.getItemStack((short) 2)), "install a configured item filter");
            var s = Instrument.at(world, x, y, z);
            var loaded = Instrument.CODEC.decode(Instrument.CODEC.encode(s));
            test.expect(rule.equals(loaded.displayItem()) && rule.equals(s.clone().displayItem()),
                "saving and cloning the display keep its filter settings");
            test.expect(ItemPlacard.use(world, at, false, bar, (short) 0) == Action.NO
                && ItemPlacard.use(world, at, false, bar, (short) 1) == Action.YES, "the mounted card checks the presented item");
        });
        // These two fixtures sit above open air. Catch the real drops even on long simulation ticks.
        test.step(90, () -> floor("Rock_Stone"));
        test.step(91, () -> {
            test.expect("On".equals(Blocks.state(world, x, y, z)) && SignalInputs.level(world, x - 2, y, z) == 15,
                "filtered key lights the lamp and the hidden receiver");
            Blocks.place(world, x, y, z, "air", Direction.UP);
        });
        test.step(97, () -> {
            var out = ContainerPort.of(new SimpleItemContainer((short) 3));
            int count = DroppedItems.collect(world, new Vector3d(x - 2, y - 5, z - 2), new Vector3d(x + 3, y + 4, z + 3), out);
            test.expect(count == 1 && rule.equals(out.extract(1, item -> true, false)),
                "broken placard returns the one configured filter · caught " + count);
            test.expect(SignalInputs.level(world, x - 2, y, z) == 0, "taking down the placard clears its support");
            for (int i : new int[]{-2, -1, 1}) Blocks.place(world, x + i, y, z, "air", Direction.UP);
            test.place(x, y, z, Instruments.OUTFIT, Direction.UP);
        });
        var helmet = new ItemStack("Armor_Iron_Head").withMetadata("Owner", com.hypixel.hytale.codec.Codec.INTEGER, 8);
        var armor = java.util.List.of(helmet, new ItemStack("Armor_Iron_Chest"), new ItemStack("Armor_Iron_Hands"),
            new ItemStack("Armor_Iron_Legs"));
        var hand = new SimpleItemContainer((short) 1);
        test.step(104, () -> {
            for (var item : armor.reversed()) {
                hand.setItemStackForSlot((short) 0, item);
                test.expect(OutfitStand.MOUNTED.equals(OutfitStand.use(world, at, false, hand, (short) 0))
                    && ItemStack.isEmpty(hand.getItemStack((short) 0)), "hang a real " + item.getItemId());
            }
            var stand = Instrument.at(world, x, y, z);
            if (!test.expect(stand != null && stand.outfit().equals(armor), "order all four hooks from the helmet down")) return;
            var copy = Instrument.CODEC.decode(Instrument.CODEC.encode(stand));
            test.expect(copy.outfit().equals(armor) && stand.clone().outfit().equals(armor), "outfit persists with metadata");
            for (var other : java.util.List.of(stick, new ItemStack("Armor_Iron_Head"))) {
                hand.setItemStackForSlot((short) 0, other);
                test.expect(!OutfitStand.MOUNTED.equals(OutfitStand.use(world, at, false, hand, (short) 0))
                    && other.equals(hand.getItemStack((short) 0)) && stand.outfit().equals(armor), "refuse duplicates and tools");
            }
            hand.clear();
            test.expect(OutfitStand.use(world, at, false, hand, (short) 0).contains("4/4")
                && ItemStack.isEmpty(hand.getItemStack((short) 0)), "empty-hand inspection does not take armor");
        });
        test.step(111, () -> {
            OutfitStand.use(world, at, true, hand, (short) 0);
            test.expect(helmet.equals(hand.getItemStack((short) 0)), "return the actual marked helmet first");
            Blocks.place(world, x, y, z, "air", Direction.UP);
        });
        test.step(117, () -> {
            var out = ContainerPort.of(new SimpleItemContainer((short) 4));
            int count = DroppedItems.collect(world, new Vector3d(x - 2, y - 5, z - 2), new Vector3d(x + 3, y + 4, z + 3), out);
            test.expect(count == 3 && armor.subList(1, 4).stream().allMatch(item -> item.equals(out.extract(1, item::equals, false))),
                "breaking the rack returns all remaining armor exactly once · caught " + count);
            floor("air");
        });
    }
}
