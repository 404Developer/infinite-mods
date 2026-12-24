package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.ChargeStation;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.signals.LeverInteraction;
import org.bson.BsonBoolean;
import org.bson.BsonString;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Service-only by default. An authorized Pass singles setting may relay one ordinary item at a time. */
record ChargeSocketTests(SelfTest test, World world, int x, int y, int z) {
    private static final String KEY = "PassSingles";
    private static final ItemStack STICK = PackExchangeTests.labelled(new ItemStack("Ingredient_Stick"));

    private ItemPort port(int dx, Direction face) { return ItemLookup.find(world, x + dx, y, z, face); }
    private ChargeStation station() { return ChargeStations.at(world, x, y, z); }

    private void save() {
        var data = ChargeStation.CODEC.encode(station(), new ExtraInfo()).asDocument();
        var saved = ChargeStation.CODEC.decode(data, new ExtraInfo()).clone();
        test.expect(data.getBoolean(KEY, BsonBoolean.FALSE).getValue()
                && STICK.equals(saved.input().getItemStack((short) 0)) && STICK.equals(saved.output().getItemStack((short) 0))
                && data.equals(ChargeStation.CODEC.encode(saved, new ExtraInfo())),
            "a blocked relay saves the option and two distinct labelled single items");
        data.remove(KEY);
        var legacy = ChargeStation.CODEC.decode(data, new ExtraInfo());
        legacy.input().clear();
        test.expect(legacy.port(UP).insert(STICK, true) == 0, "a saved station without the routing option remains service only");
    }

    private void protections() {
        var data = PortableTank.CODEC.encode(PortableTank.unpack(new ItemStack(PortableTank.SMALL)), new ExtraInfo()).asDocument();
        for (var mode : new String[]{"Off", "Export"}) {
            data.put("Valve", new BsonString(mode));
            var tank = PortableTank.CODEC.decode(data, new ExtraInfo()).write(new ItemStack(PortableTank.SMALL));
            test.expect(port(0, WEST).insert(tank, false) == 0, mode + " reservoirs cannot bypass the service filter");
        }
        test.expect(port(0, EAST).insert(new ItemStack(FluidContainers.SAMPLE), false) == 0
                && port(0, EAST).insert(new ItemStack(FluidContainers.WATER), false) == 0,
            "a filled or invalid measure never becomes ordinary traffic");
    }

    void run(PretendPlayer player, Runnable then) {
        var visit = new StorageScreenTests.Visit(player,
            () -> new StoragePermissionTests(test, world, x, y, z).run(player, then));
        visit.give(0, STICK);
        test.place(x, y - 1, z + 1, "Rock_Stone", UP);
        test.place(x, y, z + 1, "Signals_Lever", UP);
        test.place(x, y, z, ChargeStations.ID, UP);
        test.later(4, () -> {
            var original = port(0, NORTH);
            test.expect(original != null && original.insert(STICK, false) == 0
                    && station().inlet().insert("Water", 203, false) == 203 && station().insert(31, false) == 31
                    && visit.open(world, ChargeStations.ID, new Vector3i(x, y, z)),
                "default station rejects ordinary items and accepts two measured supplies");
            test.later(6, () -> {
                boolean[] checked = {false};
                var gate = MachinePermissions.register(c -> {
                    if (c.world() != world || c.x() != x || c.y() != y || c.z() != z || !KEY.equals(c.product())) {
                        return MachinePermissions.Decision.PASS;
                    }
                    checked[0] = player.ref().getUuid().equals(c.builder());
                    return MachinePermissions.Decision.DENY;
                });
                player.click(KEY);
                test.later(4, () -> {
                    gate.close();
                    test.expect(checked[0] && "Service only".equals(player.text(KEY + " #Caption")) && original.canInsert(),
                        "a changed claim can veto the pass option after opening");
                    test.expect(LeverInteraction.use(world, x, y, z + 1), "pause the station before inserting");
                    player.click(KEY);
                });
            });
            test.later(18, () -> {
                boolean faces = true;
                for (var side : Direction.ALL) faces &= port(0, side).insert(STICK, true) == 1;
                test.expect(faces && original.insert(STICK, false) == 0 && !original.canInsert() && !original.canExtract()
                        && "Pass singles".equals(player.text(KEY + " #Caption")) && station().input().isEmpty(),
                    "each face can quote one item and the previous socket handle expires");
                protections();
                player.click("Storage", 0, false);
            });
        });
        test.later(28, () -> {
            test.expect(station().status() == ChargeStation.Status.PAUSED && STICK.equals(station().input().getItemStack((short) 0))
                    && station().output().isEmpty() && visit.count(STICK.getItemId()) == 0, "a paused socket holds the paid single");
            player.click(KEY);
        });
        test.later(34, () -> {
            test.expect("Socket busy".equals(player.text(KEY + " #Caption")) && station().input().getItemStack((short) 0) != null,
                "a pending job prevents a change of routing");
            LeverInteraction.use(world, x, y, z + 1);
        });
        test.later(42, () -> {
            var port = port(0, SOUTH);
            test.expect(STICK.equals(port.extract(1, a -> true, true)) && port.insert(STICK.withQuantity(3), true) == 1
                    && port.insert(STICK.withQuantity(3), false) == 1 && port.insert(STICK, false) == 0,
                "a larger pipe offer deposits only one ordinary item behind a blocked return");
        });
        test.later(48, () -> {
            save();
            test.expect(STICK.equals(port(0, DOWN).extract(1, a -> true, false)) && station().getAmount() == 31
                    && station().inlet().amount() == 203, "ordinary transfers spend neither charge nor liquid");
        });
        test.later(54, () -> {
            var port = port(0, EAST);
            test.expect(STICK.equals(port.extract(1, a -> true, false)) && port.extract(1, a -> true, false) == null
                    && port.insert(EquipmentTests.item(Equipment.BANK, Equipment.BANK.capacity() - 31), false) == 1,
                "the second ordinary item leaves once and a power bank still enters for service");
        });
        test.later(60, () -> {
            var active = port(0, EAST);
            var bank = active.extract(1, a -> true, false);
            test.expect(Equipment.of(bank) == Equipment.BANK && Equipment.energy(bank) == Equipment.BANK.capacity()
                    && station().getAmount() == 0 && station().inlet().amount() == 203,
                "Pass singles still charges supported gear to completion");
            player.click(KEY);
            test.later(6, () -> {
                test.expect(active.insert(STICK, false) == 0 && port(0, WEST).insert(STICK, false) == 0,
                    "returning to Service only rejects a held quote and a new ordinary offer");
                for (int side : new int[]{-1, 1}) {
                    test.place(x + 2 * side, y, z, "Furniture_Crude_Chest_Small", UP);
                    test.place(x + side, y, z, "Circuitry_Item_Pipe", UP);
                }
                pipes(player, visit);
            });
        });
    }

    private void pipes(PretendPlayer player, StorageScreenTests.Visit visit) {
        test.later(4, () -> {
            test.expect(port(-2, EAST).insert(STICK.withQuantity(2), false) == 2, "load two labelled items into a chest");
            for (int side : new int[]{-1, 1}) {
                test.expect("circuitry.routing.pull".equals(PipeInteraction.adjust(world, x + side, y, z,
                    new BlockHit(WEST, -.45, 0, 0))), "set the west pull on pipe " + side);
            }
        });
        test.later(35, () -> {
            test.expect(STICK.withQuantity(2).equals(port(-2, EAST).extract(2, a -> true, true))
                    && port(2, WEST).extract(1, a -> true, true) == null,
                "ordinary cargo stays at the source while the socket filter is closed");
            player.click(KEY);
        });
        test.later(41, () -> player.click(BlockScreen.CLOSE));
        test.later(100, () -> {
            var outlet = port(2, WEST);
            test.expect(STICK.withQuantity(2).equals(outlet.extract(2, a -> true, false))
                    && outlet.extract(1, a -> true, false) == null && port(-2, EAST).extract(1, a -> true, true) == null
                    && station().input().isEmpty() && station().output().isEmpty() && !player.hasPage(),
                "two pipes pass each single once, with no viewer or available power");
            for (int dx = -2; dx <= 2; dx++) test.place(x + dx, y, z, "air", UP);
            test.place(x, y, z + 1, "air", UP);
            test.place(x, y - 1, z + 1, "air", UP);
            visit.finish();
        });
    }
}
