package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.fluid.TankItems;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import java.util.List;
import org.bson.BsonString;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Two real pipe sources share a station with the player and a blocked return. */
record TankRoutingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String CHEST = "Furniture_Crude_Chest_Small", PIPE = "Circuitry_Item_Pipe";

    private ItemStack partial(int amount) {
        var water = new FluidStore(FluidTank.CAPACITY);
        water.set("Water", amount);
        return TankItems.packed(new ItemStack(FluidTank.BLOCK), water);
    }

    private ItemPort port(Direction d) { return ItemLookup.find(world, x, y, z, d); }
    private void pull(int dx, int dy, Direction face) {
        test.expect("circuitry.routing.pull".equals(PipeInteraction.adjust(world, x + dx, y + dy, z,
            new BlockHit(face, .45 * face.dx, .45 * face.dy, .45 * face.dz))), "open the " + face + " item feed");
    }

    void run(PretendPlayer player, StorageScreenTests.Visit visit, Runnable done) {
        test.place(x, y, z, FluidTank.BLOCK, UP);
        test.place(x - 2, y, z, CHEST, UP);
        test.place(x + 2, y, z, CHEST, UP);
        test.place(x, y + 2, z, CHEST, UP);
        test.place(x - 1, y, z, PIPE, UP);
        test.place(x + 1, y, z, PIPE, UP);
        test.place(x, y + 1, z, PIPE, UP);
        test.later(4, () -> {
            var tank = FluidLookup.find(world, x, y, z, EAST);
            test.expect(visit.open(world, FluidTank.BLOCK, new Vector3i(x, y, z))
                    && tank.insert("Water", 1_300, false) == 1_300
                    && port(WEST).insert(new ItemStack(FluidContainers.EMPTY), false) == 1,
                "block the return of a 300 mB reservoir with one freshly filled canister");
        });
        test.later(10, () -> {
            var old = port(UP);
            boolean[] guarded = { false };
            var claim = MachinePermissions.register(c -> {
                if (c.world() != world || c.x() != x || c.y() != y || c.z() != z) return MachinePermissions.Decision.PASS;
                guarded[0] |= player.ref().getUuid().equals(c.builder()) && c.kind() == MachinePermissions.Kind.USE;
                return MachinePermissions.Decision.DENY;
            });
            player.click("Pipes");
            test.later(5, () -> {
                claim.close();
                test.expect(guarded[0] && player.text("PipeMode").endsWith("Empty") && old.canInsert(),
                    "claim changes after opening prevent the station routing edit");
                player.click("Pipes");
            });
            test.later(10, () -> {
                test.expect(player.text("PipeMode").endsWith("Top up") && player.text("Mode").endsWith("Empty")
                        && !old.canInsert() && old.extract(1, a -> true, false) == null,
                    "the edit invalidates the old port and preserves the viewer's independent choice");
                saved();
                player.click("Pipes");
            });
        });
        test.later(27, () -> {
            var side = ItemLookup.find(world, x - 2, y, z, EAST);
            var top = ItemLookup.find(world, x, y + 2, z, DOWN);
            test.expect(player.text("PipeMode").contains("Top fills")
                    && side.insert(partial(73), false) == 1 && top.insert(partial(115), false) == 1,
                "route two partly filled, two-way packs through separate automated faces");
            pull(-1, 0, WEST);
            pull(0, 1, UP);
        });
        test.later(66, () -> {
            var trays = FluidTank.at(world, x, y, z).exchange();
            test.expect(trays.contents().size() == 3 && port(UP).insert(partial(1), true) == 0
                    && port(WEST).insert(partial(1), true) == 0 && FluidLookup.find(world, x, y, z, EAST).amount() == 300,
                "independent pipe inputs wait behind an occupied output without touching either dose");
            player.click("Pipes");
        });
        test.later(72, () -> {
            test.expect(player.text("PipeMode").endsWith("Empty"), "changing the rule leaves the paid queues intact");
            pull(1, 0, WEST);
        });
        test.later(116, () -> {
            var outlet = ItemLookup.find(world, x + 2, y, z, WEST);
            var first = outlet.extract(1, a -> FluidContainers.WATER.equals(a.getItemId()), false);
            var full = outlet.extract(1, a -> TankItems.contents(a) != null && TankItems.contents(a).amount() == 415, false);
            var empty = outlet.extract(1, a -> TankItems.contents(a) != null && TankItems.contents(a).amount() == 0, false);
            test.expect(first != null && full != null && empty != null && outlet.extract(1, a -> true, false) == null
                    && FluidLookup.find(world, x, y, z, EAST).amount() == 73
                    && FluidTank.at(world, x, y, z).exchange().contents().isEmpty(),
                "top adds exactly 300 mB to 115, sides empty 73 and the return pipe pays each pack once");
            player.click(BlockScreen.CLOSE);
        });
        test.later(120, () -> {
            for (int dy = 2; dy > 0; dy--) test.place(x, y + dy, z, "air", UP);
            for (int dx = -2; dx <= 2; dx++) test.place(x + dx, y, z, "air", UP);
            test.place(x, y, z, KineticTank.CREATIVE, UP);
        });
        test.later(125, () -> test.expect(visit.open(world, KineticTank.CREATIVE, new Vector3i(x, y, z)),
            "open a separate creative exchange"));
        test.later(130, () -> player.click("Pipes"));
        test.later(135, () -> {
            test.expect(player.text("PipeMode").endsWith("Top up")
                    && port(WEST).insert(partial(177), false) == 1, "route a partial tank to a creative source by pipe");
        });
        test.later(141, () -> {
            var result = TankItems.contents(port(WEST).extract(1, a -> true, false));
            test.expect(result != null && result.amount() == FluidTank.CAPACITY && "Water".equals(result.fluid()),
                "a creative exchange tops up a partly filled loose tank to its exact limit");
            player.click(BlockScreen.CLOSE);
        });
        test.later(146, () -> {
            test.place(x, y, z, "air", UP);
            done.run();
        });
    }

    private void saved() {
        var host = FluidTank.at(world, x, y, z);
        var saved = FluidTank.CODEC.encode(host, new ExtraInfo());
        var copy = FluidTank.CODEC.decode(saved, new ExtraInfo()).clone();
        var trays = copy.exchange();
        var port = copy.port(WEST);
        var tank = copy.fluidPort(UP);
        var full = new ItemStack(FluidContainers.WATER);
        test.expect(port.canInsertAll(List.of(partial(42), full))
                && !port.canInsertAll(List.of(partial(42), new ItemStack(FluidContainers.EMPTY)))
                && port.insert(partial(42), false) == 1 && !trays.step(tank)
                && full.equals(port.extract(1, a -> true, false)) && trays.step(tank)
                && TankItems.contents(port.extract(1, a -> true, false)).amount() == 342 && tank.amount() == 0,
            "forecast and debit share the saved Top up choice after reload and clone");
        var data = TankExchange.CODEC.encode(trays, new ExtraInfo()).asDocument();
        data.remove("Routing");
        var old = TankExchange.CODEC.decode(data, new ExtraInfo());
        test.expect(old.insert(partial(42), false) == 1 && old.step(tank) && tank.amount() == 42,
            "a legacy tray still empties ambiguous tanks");
        var partial = PortableTank.unpack(new ItemStack(PortableTank.SMALL));
        partial.insert("Water", 13, false);
        var item = PortableTank.CODEC.encode(partial, new ExtraInfo()).asDocument();
        item.put("Valve", new BsonString("Export"));
        test.expect(port.insert(PortableTank.CODEC.decode(item, new ExtraInfo()).packed(), false) == 1
                && trays.step(tank) && tank.amount() == 55, "Top up cannot override an export-only valve");
        var incoming = Equipment.fuelled(PackExchangeTests.pack(Equipment.PULSE, 12_000), 1_000);
        tank.extract("Water", 55, false);
        tank.insert("Turbofuel", 22, false);
        port.extract(1, a -> true, false);
        test.expect(port.insert(incoming, false) == 1 && trays.step(tank)
                && PackExchangeTests.intact(incoming, port.extract(1, a -> true, true), 1_022),
            "a saved Top up automation rule services a two-way jetpack without losing its metadata");
        var restored = trays.copy();
        var stale = port.extract(1, a -> {
            trays.restore(restored);
            return true;
        }, false);
        test.expect(stale == null && !port.canInsert() && !port.canExtract()
                && PackExchangeTests.intact(incoming, copy.port(WEST).extract(1, a -> true, false), 1_022)
                && trays.contents().isEmpty(),
            "restoring a moving tray in a filter closes the old quote and returns its pack once");
    }
}
