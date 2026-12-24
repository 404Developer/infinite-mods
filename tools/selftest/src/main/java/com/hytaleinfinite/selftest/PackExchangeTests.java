package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.suit.SuitMode;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.storage.StorageUse;
import org.bson.BsonString;
import org.joml.Vector3i;

/** Real player transfers and both automation queues must move the same amount, even on the last mB. */
record PackExchangeTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FUEL = "Turbofuel";
    private static final String MARKER = "EquipmentTest";
    private static final String TITLE = "Test pilot";

    static ItemStack labelled(ItemStack item) {
        return item.withMetadata(MARKER, Codec.INTEGER, 27).withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw(TITLE), Message.raw("Flight notes")));
    }

    static ItemStack pack(Equipment kind, long charge) {
        return Equipment.toggle(Equipment.charged(labelled(new ItemStack(kind.id())), charge));
    }

    static boolean named(ItemStack item) {
        if (ItemStack.isEmpty(item)) return false;
        var display = item.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        return display != null && display.getName() != null && TITLE.equals(display.getName().getRawText())
            && Integer.valueOf(27).equals(item.getFromMetadataOrNull(MARKER, Codec.INTEGER));
    }

    static boolean intact(ItemStack original, ItemStack result, int fuel) {
        if (!named(result) || Equipment.of(result) != Equipment.of(original)
                || Equipment.energy(result) != Equipment.energy(original) || Equipment.fuel(result) != fuel
                || SuitMode.of(result) != SuitMode.of(original)) return false;
        var notes = result.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC).getDescription();
        return notes != null && notes.getChildren() != null && !notes.getChildren().isEmpty()
            && "Flight notes".equals(notes.getChildren().getLast().getRawText());
    }

    void run(PretendPlayer player) {
        for (var kind : Equipment.values()) {
            if (!kind.jetpack()) continue;
            for (long charge : new long[]{0, 1, kind.capacity() / 2, kind.capacity()}) {
                trays(pack(kind, charge));
            }
        }
        var target = new Vector3i(x, y, z);
        var pad = new Vector3i(x + 1, y, z);
        var station = ChargeStations.at(world, pad.x, y, z);
        var tank = FluidTank.at(world, x, y, z);
        if (!test.expect(station != null && tank != null, "the hand test has a tank and a Charge Station")) return;
        var ref = player.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var items = bar.getInventory();
        short slot = bar.getActiveSlot();
        var old = items.getItemStack(slot);
        try {
            var original = pack(Equipment.VECTOR, 1_234);
            items.setItemStackForSlot(slot, original, false);
            player.stand(x + 25, y + 1, z + 2.5);
            test.expect(station.inlet().insert(FUEL, 137, false) == 137
                    && !StorageUse.use(world, ref, pad, false) && !StorageUse.use(world, ref, pad, true)
                    && !player.hasPage() && station.inlet().amount() == 137 && original.equals(items.getItemStack(slot)),
                "a distant hand cannot access the station, take fuel or open the socket");
            player.stand(x + .5, y + 1, z + 2.5);
            test.expect(StorageUse.use(world, ref, pad, false) && !player.hasPage()
                    && FluidTank.describe(station.inlet()).endsWith(" / 16,000 mB")
                    && intact(original, items.getItemStack(slot), 137) && station.inlet().amount() == 0,
                "Use at the station transfers its last drops into the held pack without draining charge");
            var fluid = tank.fluidPort(null);
            test.expect(StorageUse.use(world, ref, target, false) && fluid.amount() == 137 && FUEL.equals(fluid.fluid())
                    && intact(original, items.getItemStack(slot), 0)
                    && StorageUse.use(world, ref, target, false) && fluid.amount() == 0
                    && intact(original, items.getItemStack(slot), 137)
                    && StorageUse.use(world, ref, pad, false) && station.inlet().amount() == 137
                    && intact(original, items.getItemStack(slot), 0),
                "the station and stationary tank accept fuel in both directions through the active hand");
            var supply = station.fluidPort(null);
            var nearlyFull = Equipment.fuelled(original, 17);
            items.setItemStackForSlot(slot, nearlyFull, false);
            supply.insert(FUEL, supply.capacity() - supply.amount() - 1, false);
            test.expect(StorageUse.use(world, ref, pad, false) && supply.amount() == supply.capacity()
                    && intact(original, items.getItemStack(slot), 16),
                "one millibucket of free space drains only one millibucket from a held jetpack");
            supply.extract(FUEL, supply.capacity(), false);
            var empty = new ItemStack(FluidContainers.EMPTY);
            var sample = FluidContainers.fill(empty, "MosshornMilk");
            items.setItemStackForSlot(slot, sample, false);
            test.expect(StorageUse.use(world, ref, pad, false) && station.inlet().amount() == 1_000
                    && FluidContainers.empty(items.getItemStack(slot)) && StorageUse.use(world, ref, pad, false)
                    && sample.equals(items.getItemStack(slot)) && station.inlet().amount() == 0,
                "direct station Use returns the original labelled liquid sample");
            var partial = PortableTank.unpack(new ItemStack(PortableTank.SMALL));
            partial.insert("Water", 400, false);
            var data = PortableTank.CODEC.encode(partial, new ExtraInfo()).asDocument();
            data.put("Valve", new BsonString("Off"));
            var closed = PortableTank.CODEC.decode(data, new ExtraInfo()).packed();
            items.setItemStackForSlot(slot, closed, false);
            test.expect(fluid.insert("Water", 71, false) == 71 && !StorageUse.use(world, ref, target, false)
                    && closed.equals(items.getItemStack(slot)) && fluid.amount() == 71,
                "a held tank with its valve off cannot drain or fill on Use");
            data.put("Valve", new BsonString("Import"));
            var inlet = PortableTank.CODEC.decode(data, new ExtraInfo());
            items.setItemStackForSlot(slot, inlet.write(labelled(new ItemStack(PortableTank.SMALL))), false);
            boolean moved = StorageUse.use(world, ref, target, false);
            var saved = PortableTank.unpack(items.getItemStack(slot));
            test.expect(moved && saved != null && saved.valve() == SideMode.IMPORT && saved.amount() == 471
                    && fluid.amount() == 0 && named(items.getItemStack(slot)),
                "a held input-only tank tops up and keeps its valve, custom title and metadata");
            items.setItemStackForSlot(slot, original, false);
            test.expect(station.inlet().insert(FUEL, 137, false) == 137
                    && StorageUse.use(world, ref, pad, true) && player.hasPage()
                    && station.inlet().amount() == 137 && original.equals(items.getItemStack(slot)),
                "crouch Use opens the station without moving a held pack's fuel");
            station.fluidPort(null).extract(FUEL, 137, false);
        } finally {
            player.stand(x + .5, y + 1, z + 2.5);
            if (player.hasPage()) player.dismiss();
            items.setItemStackForSlot(slot, old, false);
        }
    }

    private void trays(ItemStack original) {
        var tank = new FluidTank();
        var fluid = tank.fluidPort(null);
        var tray = tank.exchange();
        String id = original.getItemId();
        test.expect(tray.insert(original, true) == 1 && tray.contents().isEmpty() && tray.insert(original, false) == 1
                && fluid.insert("Water", 137, false) == 137 && !tray.step(fluid) && fluid.amount() == 137
                && tray.contents().equals(java.util.List.of(original)),
            id + " cannot turn water into fuel or change during simulation");
        fluid.extract("Water", 137, false);
        fluid.insert(FUEL, 137, false);
        var loaded = FluidTank.CODEC.decode(FluidTank.CODEC.encode(tank, new ExtraInfo()), new ExtraInfo()).clone();
        var items = loaded.exchange();
        var source = loaded.fluidPort(null);
        boolean moved = items.step(source);
        var result = items.extract(1, any -> true, false);
        test.expect(moved && source.amount() == 0 && items.contents().isEmpty() && intact(original, result, 137),
            id + " accepts the exact remaining fuel after save and reload");
        test.expect(result != null && items.insert(result, false) == 1 && items.step(source) && source.amount() == 137
                && FUEL.equals(source.fluid()) && intact(original, items.extract(1, any -> true, false), 0)
                && items.contents().isEmpty(),
            id + " drains once and returns with the same charge, mode, title and notes");
    }
}
