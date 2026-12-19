package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mobile.RotorWorkshop;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import com.hytaleinfinite.signals.ControlInteraction;
import com.hytaleinfinite.signals.Controls;
import com.hytaleinfinite.signals.SignalPlacement;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** A real utility dispenser, including its return tray and signal latch, crosses a short work lane. */
record MovingDispenserTests(SelfTest test, World world, int x, int y, int z) {
    private static final ItemStack FEED = new ItemStack("Ingredient_Bar_Copper", 4).withMetadata("Mine", Codec.INTEGER, 17);
    private static final ItemStack RETURN = new ItemStack("Ingredient_Stick", 2).withMetadata("Mark", Codec.INTEGER, 94);
    private long at(int i) { return BlockPos.pack(x + i, y, z); }

    private boolean move(int i) {
        return WorkshopStep.run(world, new long[]{at(i)}, EAST, new LongOpenHashSet(), false, true).moved();
    }

    private boolean intact(int i, int count, int program) {
        var slots = BlockMotion.storage(world, at(i));
        var device = Controls.at(world, at(i));
        return slots != null && slots.getCapacity() == 9 && device != null && device.setting() == program
            && FEED.withQuantity(count).equals(slots.getItemStack((short) 0))
            && RETURN.equals(slots.getItemStack((short) 8)) && device.contents().size() == 2;
    }

    private void replenish() {
        long box = BlockPos.pack(x + 2, y, z + 3), outlet = BlockPos.offset(box, EAST);
        long next = BlockPos.offset(outlet, EAST), end = BlockPos.offset(next, EAST);
        var cargo = BlockMotion.storage(world, box);
        var device = BlockMotion.storage(world, outlet);
        if (!test.expect(cargo != null && device != null && cargo.addItemStack(FEED).succeeded()
            && device.setItemStackForSlot((short) 8, RETURN, false).succeeded(), "load only the separate chest and return tray")) return;
        if (!test.expect(WorkshopStep.run(world, new long[]{box, outlet}, EAST, new LongOpenHashSet(), false, true).moved(),
                "shift an empty dispenser and its chest together")) return;
        var slots = BlockMotion.storage(world, next);
        var vault = BlockMotion.storage(world, BlockPos.offset(next, NORTH));
        test.expect(slots != null && vault != null && Containers.stacks(slots).equals(List.of(RETURN))
            && Containers.stacks(vault).equals(List.of(FEED.withQuantity(1)))
            && Containers.stacks(BlockMotion.storage(world, outlet)).equals(List.of(FEED.withQuantity(3))),
            "one arrival refills from shared stock, retaining metadata and keeping returns separate");
        if (!test.expect(WorkshopStep.run(world, new long[]{outlet, next}, EAST, new LongOpenHashSet(), false, true).moved(),
                "shift the dispenser to a closed outlet")) return;
        var waiting = BlockMotion.storage(world, end);
        test.expect(waiting != null && FEED.withQuantity(1).equals(waiting.getItemStack((short) 0))
            && RETURN.equals(waiting.getItemStack((short) 8))
            && Containers.stacks(BlockMotion.storage(world, next)).equals(List.of(FEED.withQuantity(2))),
            "a blocked outlet holds exactly one refill, leaving the other two in the chest");
    }

    private void rotateDropper() {
        long pivot = BlockPos.pack(x + 4, y + 2, z + 1), dropper = BlockPos.offset(pivot, EAST);
        var rotor = RotorWorkshop.create(world, new long[]{dropper});
        if (!test.expect(rotor != null, "a rotor accepts a Dropper even without cutting heads")) return;
        var first = BlockMotion.storage(world, BlockPos.pack(x + 5, y + 1, z + 2));
        var end = BlockMotion.storage(world, BlockPos.pack(x + 4, y + 1, z + 2));
        if (!test.expect(first != null && end != null, "both rotor outlets are loaded")) return;
        rotor.turn(world, pivot, 1, 0, () -> true);
        rotor.turn(world, pivot, 1, -.8, () -> true);
        rotor.turn(world, pivot, 1, -.85, () -> true);
        test.expect(Containers.stacks(first).equals(List.of(FEED.withQuantity(1))) && end.isEmpty(),
            "one diagonal visit with no second pulse inside the same cell");
        rotor.turn(world, pivot, 1, -Math.PI / 2, () -> true);
        test.expect(Containers.stacks(end).equals(List.of(FEED.withQuantity(1)))
            && Containers.stacks(BlockMotion.storage(world, dropper)).equals(List.of(FEED.withQuantity(1))),
            "the rotor dispenses again in the next cell and keeps its remaining stock at the real source");
    }

    private void tubeDropper() {
        long from = BlockPos.pack(x + 4, y + 2, z + 1), to = BlockPos.offset(from, EAST);
        var out = BlockPos.offset(to, DOWN);
        var slots = BlockMotion.storage(world, from);
        if (!test.expect(slots != null && slots.addItemStack(FEED).succeeded()
            && BlockMotion.restoreStorageSetting(world, from, 1), "arm a nine-slot Dropper on a moving build")) return;
        var moved = WorkshopStep.run(world, new long[]{from}, EAST, new LongOpenHashSet(), false, true);
        var device = BlockMotion.activeStorage("Signals_Dropper");
        test.expect(moved.moved() && BlockMotion.storageSetting(world, to) == 1
            && device.outlet(Blocks.rotation(world, x + 5, y + 2, z + 1)) == DOWN
            && Containers.stacks(BlockMotion.storage(world, to)).equals(List.of(FEED.withQuantity(3)))
            && Containers.stacks(BlockMotion.storage(world, out)).equals(List.of(FEED.withQuantity(1))),
            "a moving Dropper preserves its input latch and feeds one marked bar down through its rotated outlet");
    }

    private void useItems() {
        var program = BlockMotion.activeStorage(Controls.DISPENSER);
        var tank = FluidLookup.find(world, x, y, z + 3, NORTH);
        if (!test.expect(program != null && program.validSetting(6) && tank != null, "fit automatic item use opposite a tank")) return;
        var slots = new SimpleItemContainer((short) 9);
        var water = new ItemStack(FluidContainers.WATER);
        var empty = new ItemStack(FluidContainers.EMPTY);
        slots.setItemStackForSlot((short) 0, water);
        slots.setItemStackForSlot((short) 1, empty);
        long cell = BlockPos.pack(x, y, z + 2);
        program.pass(world, cell, SOUTH, 6, slots);
        test.expect(tank.amount() == 1000 && empty.equals(slots.getItemStack((short) 6))
            && empty.equals(slots.getItemStack((short) 1)), "automatic use empties only the first canister");
        program.pass(world, cell, SOUTH, 6, slots);
        test.expect(tank.amount() == 0 && Containers.stacks(slots).equals(List.of(empty, water)),
            "the next movement fills the other canister from that same measure");
    }

    private void dropper() {
        var device = BlockMotion.activeStorage(Controls.DISPENSER);
        var feed = new SimpleItemContainer((short) 9);
        var iron = new ItemStack("Ingredient_Bar_Iron", 3).withMetadata("Batch", Codec.INTEGER, 556);
        feed.addItemStack(iron);
        var target = BlockMotion.storage(world, BlockPos.offset(at(1), SOUTH));
        if (!test.expect(device != null && target != null && device.validSetting(5), "fit a travelling dropper program")) return;
        device.pass(world, at(1), SOUTH, 5, feed);
        test.expect(Containers.stacks(target).contains(iron.withQuantity(1))
            && iron.withQuantity(2).equals(feed.getItemStack((short) 0)), "a dropper inserts one item without using it");
        device.pass(world, at(3), SOUTH, 5, feed);
        test.expect(iron.withQuantity(2).equals(feed.getItemStack((short) 0)), "a sealed outlet holds the next drop");
        device.pass(world, at(6), SOUTH, 5, feed);
        test.expect(iron.withQuantity(1).equals(feed.getItemStack((short) 0)), "a dropper ejects one item into open air");
        test.later(2, () -> {
            int found = 0;
            for (var ref : DroppedItems.within(world, new Vector3d(x + 5, y - 1, z), new Vector3d(x + 8, y + 2, z + 4))) {
                var item = ref.getStore().getComponent(ref, ItemComponent.getComponentType());
                if (item != null && iron.isStackableWith(item.getItemStack())) found += item.getItemStack().getQuantity();
            }
            test.expect(found == 1, "the ejected item has its exact metadata and count · " + found);
        });
    }

    private int drops() {
        int count = 0;
        for (var ref : DroppedItems.within(world, new Vector3d(x - 1, y - 1, z - 1), new Vector3d(x + 7, y + 2, z + 4))) {
            var item = ref.getStore().getComponent(ref, ItemComponent.getComponentType());
            if (item != null && FEED.isStackableWith(item.getItemStack())) count += item.getItemStack().getQuantity();
        }
        return count;
    }

    void schedule() {
        test.step(17, () -> {
            for (int i = 0; i <= 6; i++) for (int j = 0; j <= 3; j++)
                test.place(x + i, y - 1, z + j, "Rock_Stone", UP);
            test.place(x + 1, y, z + 1, ItemVault.BLOCK, UP);
            test.place(x + 4, y + 2, z + 1, "Signals_Dropper", DOWN);
            test.place(x + 5, y + 1, z + 1, ItemVault.BLOCK, UP);
            test.place(x, y, z + 3, "Circuitry_Fluid_Tank", SOUTH);
            test.place(x + 2, y, z + 3, "Furniture_Crude_Chest_Small", UP);
            test.place(x + 4, y, z + 2, ItemVault.BLOCK, UP);
            test.place(x + 5, y, z + 2, "Rock_Stone", UP);
            for (int i : new int[]{4, 5}) test.place(x + i, y + 1, z + 2, "Furniture_Crude_Chest_Small", UP);
            test.expect(Blocks.place(world, x + 3, y, z + 3, Controls.DISPENSER, SignalPlacement.along(0, -1)),
                "mount an empty utility dispenser beside its supply chest");
            test.place(x + 2, y, z, "Rock_Stone", UP);
            test.place(x + 3, y, z + 1, "Rock_Stone", UP);
            test.expect(Blocks.place(world, x, y, z, Controls.DISPENSER, SignalPlacement.along(0, 1)),
                "mount a south-facing utility dispenser on the transfer lane");
        });
        test.step(24, () -> {
            var port = ItemLookup.find(world, x, y, z, NORTH);
            var slots = BlockMotion.storage(world, at(0));
            if (!test.expect(port != null && slots != null && port.insert(FEED, false) == 4
                && slots.setItemStackForSlot((short) 8, RETURN, false).succeeded() && intact(0, 4, 0),
                "the six supplies and three returns form one private travelling inventory")) return;
            test.expect(BlockMotion.restoreStorageSetting(world, at(0), 24) && Controls.at(world, at(0)).powered()
                && BlockMotion.storageSetting(world, at(0)) == 24, "remember a held signal and an unprocessed input edge");
            test.expect(move(0) && intact(1, 3, 0) && BlockMotion.storageSetting(world, at(1)) == 24,
                "a successful arrival runs transfer once without spending the queued signal");
            var target = BlockMotion.storage(world, BlockPos.offset(at(1), SOUTH));
            test.expect(target != null && Containers.stacks(target).equals(List.of(FEED.withQuantity(1))),
                "the outlet feeds the new neighbour and preserves item metadata");
            test.expect(!move(1) && intact(1, 3, 0), "a blocked carrier never triggers a dispenser");
            test.expect(BlockMotion.restoreStorageSetting(world, at(1), 0)
                && !BlockMotion.restoreStorageSetting(world, at(1), 7), "refuse an unknown dispenser program");
            ControlInteraction.adjust(world, at(1), true);
        });
        test.step(32, () -> {
            test.place(x + 2, y, z, "air", UP);
            test.expect(move(1) && intact(2, 2, 1), "one moving Drop action launches one real marked item");
            test.expect(move(2) && intact(3, 2, 1), "a sealed dispenser face keeps the next item");
        });
        // The item spatial index is rebuilt after all systems have finished the spawn tick.
        test.step(35, () -> test.expect(drops() == 1, "both steps put exactly one marked item into the world · " + drops()));
        test.step(36, this::tubeDropper);
        test.step(37, this::rotateDropper);
        test.step(39, this::replenish);
        test.step(42, this::dropper);
        test.step(41, this::useItems);
        test.step(45, () -> test.expect(intact(3, 2, 1), "a stationary workshop never repeats a movement pulse"));
    }
}
