package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.energy.CreativePower;
import com.hytaleinfinite.circuitry.energy.EnergyHistory;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.ui.CreativePowerPage;

/** The creative source has charging and metering in addition to independently reversible faces. */
record CreativeSourceTests(SelfTest test, World world, int x, int y, int z) {
    void run(PretendPlayer player, GameMode previous, Runnable done) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var empty = Equipment.charged(new ItemStack(Equipment.DRILL.id()), 0);
        var locked = ItemLookup.find(world, x, y, z, Direction.UP);
        test.expect((locked == null || locked.insert(empty, false) == 0) && page(player) == null,
            "no socket or page access from an Adventure world");
        var meter = new EnergyHistory();
        for (int i = 0; i < 1_801 * 20; i++) meter.tick(20, 0, Long.MAX_VALUE, i == 0 ? 0 : 50);
        test.expect(meter.size() == 1_800 && meter.reading().peakIn() == Long.MAX_VALUE
            && meter.reading().averageIn() == Long.MAX_VALUE && meter.sample(0, 1800).received() == Long.MAX_VALUE
            && meter.sample(0, 1800).incoming() == Long.MAX_VALUE && meter.sample(0, 1800).outgoing() == 50,
            "unlimited transfers cannot wrap the history below zero across a full thirty-minute rollover");
        player.stand(x - 1.5, y, z + .5);
        Player.setGameMode(ref, GameMode.Creative, store);
        test.later(6, () -> {
            var port = ItemLookup.find(world, x, y, z, Direction.UP);
            boolean ready = test.expect(CreativePower.enabled(world) && port != null && port.insert(empty, true) == 1
                && port.insert(empty, false) == 1 && port.insert(empty, false) == 0,
                "the Creative Power Source has exactly one automatic charging socket");
            test.later(4, () -> {
                var out = ready ? port.extract(1, stack -> true, true) : null;
                test.expect(out != null && Equipment.energy(out) == Math.min(Equipment.DRILL.capacity(),
                    4 * Equipment.DRILL.rate()), "the Creative Power Source charges at the tool's own rate");
                if (!ready || !test.expect(page(player) != null, "a Creative operator can open a live source")) {
                    Player.setGameMode(ref, previous, store);
                    done.run();
                    return;
                }
                port.extract(1, stack -> true, false);
                panel(player, port, previous, done);
            });
        });
    }

    private CreativePowerPage page(PretendPlayer player) {
        return CreativePowerPage.open(player.ref(), BlockModule.getBlockEntity(world, x, y, z));
    }

    private void panel(PretendPlayer player, ItemPort port, GameMode previous, Runnable done) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var source = CreativePower.at(world, x, y, z);
        var tool = Equipment.DRILL;
        var almost = Equipment.charged(new ItemStack(tool.id()), tool.capacity() - 1);
        test.expect(port.insert(almost, false) == 1 && port.outputsOnly().extract(1, stack -> true, false) == null,
            "a general pull leaves a partly charged tool in the socket");
        source.setOutputLimit(0);
        test.later(4, () -> {
            var deny = new boolean[1];
            try (var policy = MachinePermissions.register(c -> deny[0] && c.world() == world && c.x() == x
                    && c.y() == y && c.z() == z && c.kind() == MachinePermissions.Kind.USE
                        ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                var stale = port.outputsOnly().extract(1, stack -> {
                    deny[0] = true;
                    return true;
                }, false);
                test.expect(deny[0] && stale == null && Equipment.energy(source.socket().getItemStack((short) 0)) == tool.capacity(),
                    "a creative socket rechecks the claim after matching a finished charge");
            }
            var full = port.outputsOnly().extract(1, stack -> true, false);
            test.expect(full != null && Equipment.energy(full) == tool.capacity()
                && port.extract(1, stack -> true, false) == null && port.insert(new ItemStack(Battery.CRYSTAL), false) == 1,
                "the internal charger works with closed external export and returns the finished tool once");
            player.open(page(player));
        });
        test.later(12, () -> {
            test.expect(player.hasPage() && "Creative Power Source".equals(player.text("PanelTitle"))
                && "0".equals(player.text("Limit")) && "Unlimited".equals(player.text("Exact"))
                && source.history().reading().input() == 10, "a crystal supplies the live creative test meter");
            player.click("LimitUp");
        });
        test.later(18, () -> {
            var doc = CreativePower.CODEC.encode(source, new ExtraInfo()).asDocument();
            var copy = CreativePower.CODEC.decode(doc, new ExtraInfo());
            doc.remove("Socket");
            doc.remove("OutputLimit");
            var legacy = CreativePower.CODEC.decode(doc, new ExtraInfo());
            test.expect(copy.outputLimit() == 100 && source.clone().outputLimit() == 100
                && !copy.socket().isEmpty() && legacy.outputLimit() == Long.MAX_VALUE && legacy.socket().isEmpty(),
                "a quick output limit and socket persist while an old creative source stays unlimited");
            source.setOutputLimit(0);
            player.click("LimitMode");
        });
        var top = EnergyLookup.find(world, x, y, z, Direction.UP);
        test.later(24, () -> {
            var west = EnergyLookup.find(world, x, y, z, Direction.WEST);
            source.setOutputLimit(333);
            test.expect(player.text("LimitLabel").contains("Fine") && top.extract(1_000, true) == 333
                && top.extract(212, false) == 212 && west.extract(500, false) == 121 && top.extract(1, false) == 0,
                "a creative export limit is shared by the live faces in one server tick");
            player.click("TopSide");
            source.setOutputLimit(2_000_000_000);
            player.click("LimitUp");
        });
        test.later(31, () -> {
            test.expect(source.outputLimit() == Integer.MAX_VALUE,
                "the fine arrow reaches the standard maximum without leaping over it");
            test.expect(source.mode(Direction.UP) == SideMode.IMPORT && source.mode(Direction.SOUTH) == SideMode.EXPORT
                && top.insert(77, true) == 77 && top.insert(77, false) == 77 && !top.canExtract(),
                "the live screen reverses only its selected energy face");
            player.click("OpenHistory");
        });
        test.later(39, () -> {
            test.expect(player.hasPage() && "Creative power history".equals(player.text("Heading"))
                && "10".equals(player.text("LastIn")) && "87".equals(player.text("PeakIn")),
                "the history shows paid input, passive crystal and one real external deposit");
            player.click("Span3");
            player.click("Freeze");
        });
        test.later(46, () -> {
            test.expect("Paused".equals(player.text("Mode")) && port.extract(1, stack -> true, false) != null,
                "a paused creative plot holds a private thirty-minute view");
            player.click("Back");
        });
        test.later(54, () -> {
            test.expect(player.text("LimitLabel").contains("Fine") && source.history().reading().input() == 0,
                "return from history preserves the chosen step size without pausing the source");
            player.click("TopSide");
        });
        test.later(61, () -> {
            test.expect(!top.canInsert() && !top.canExtract() && source.mode(Direction.UP) == SideMode.OFF,
                "an off face invalidates a retained creative load");
            player.click("TopSide");
        });
        test.later(68, () -> {
            test.expect(top.canExtract() && !top.canInsert() && source.mode(Direction.UP) == SideMode.EXPORT,
                "the next face click restores export");
            source.setOutputLimit(Long.MAX_VALUE);
            var deny = MachinePermissions.register(c -> c.world() == world && c.x() == x && c.y() == y && c.z() == z
                && c.kind() == MachinePermissions.Kind.USE ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            player.click("TopSide");
            test.later(5, () -> {
                test.expect(!port.canInsert() && source.mode(Direction.UP) == SideMode.EXPORT && page(player) == null,
                    "revoking the claim blocks the open menu, new menus and retained item valves");
                deny.close();
                player.open(page(player));
            });
        });
        test.later(81, () -> Player.setGameMode(ref, GameMode.Adventure, store));
        test.later(89, () -> {
            test.expect(!player.hasPage() && !top.canExtract() && !port.canInsert() && !port.canExtract()
                && port.insert(almost, false) == 0, "leaving Creative closes the page, item port and power port");
            buffer(player, previous, done);
        });
    }

    private void buffer(PretendPlayer player, GameMode previous, Runnable done) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var visit = new StorageScreenTests.Visit(player, done);
        var bundle = new ItemStack("Ingredient_Stick", 13);
        visit.give(4, bundle);
        var source = CreativePower.at(world, x, y, z);
        Player.setGameMode(ref, GameMode.Creative, store);
        test.later(5, () -> {
            var socket = ItemLookup.find(world, x, y, z, Direction.NORTH);
            var tool = new ItemStack(Equipment.DRILL.id());
            var changed = new boolean[1];
            try (var claim = MachinePermissions.register(c -> {
                if (!changed[0] && c.world() == world && c.x() == x && c.y() == y && c.z() == z) {
                    changed[0] = true;
                    Player.setGameMode(ref, GameMode.Adventure, store);
                }
                return MachinePermissions.Decision.ALLOW;
            })) {
                test.expect(socket.insert(tool, false) == 0 && changed[0] && source.socket().isEmpty(),
                    "losing Creative during approval invalidates a retained socket offer");
                Player.setGameMode(ref, GameMode.Creative, store);
                changed[0] = false;
                var side = source.mode(Direction.UP);
                source.nextSide(world, x, y, z, Direction.UP, player.ref().getUuid());
                test.expect(changed[0] && source.mode(Direction.UP) == side,
                    "losing Creative during approval preserves the original side setting");
            }
            Player.setGameMode(ref, GameMode.Creative, store);
            socket.extract(1, s -> true, false);
            player.open(page(player));
            test.later(5, () -> {
                test.expect(socket.insert(bundle, true) == 0, "the creative source defaults to service only");
                player.click("SocketMode");
            });
            test.later(11, () -> {
                test.expect(!socket.canInsert() && "Buffer".equals(player.text("SocketMode #Caption")),
                    "the creative switch invalidates old item handles");
                player.click("Storage", 4, false);
            });
        });
        test.later(22, () -> {
            var data = CreativePower.CODEC.encode(source, new ExtraInfo()).asDocument();
            var copy = CreativePower.CODEC.decode(data, new ExtraInfo()).clone();
            test.expect(visit.count(bundle.getItemId()) == 0 && bundle.equals(copy.socket().getItemStack((short) 0))
                && copy.accepts(bundle), "the creative source saves an actual paid stack and its routing choice");
            data.remove("SocketBuffer");
            var legacy = CreativePower.CODEC.decode(data, new ExtraInfo());
            test.expect(!legacy.accepts(bundle) && bundle.equals(legacy.socket().getItemStack((short) 0)),
                "older creative saves retain the stack and recover service-only admission");
            var reading = SignalReadings.read(world, x, y, z, SignalReadings.Kind.ITEMS);
            boolean active = reading != null && reading.level() > 0;
            for (var side : Direction.ALL) {
                var valve = ItemLookup.find(world, x, y, z, side);
                active &= valve.insert(bundle, true) == bundle.getQuantity()
                    && bundle.equals(valve.outputsOnly().extract(99, s -> true, true));
            }
            test.expect(active, "the active creative buffer exposes a real stack and reading through every face");
            player.click("SocketMode");
        });
        test.later(27, () -> {
            var valve = ItemLookup.find(world, x, y, z, Direction.WEST);
            test.expect(bundle.equals(valve.outputsOnly().extract(99, a -> true, true)), "an occupied creative buffer keeps its routing");
            Player.setGameMode(ref, GameMode.Adventure, store);
            test.expect(valve.extract(99, a -> true, false) == null && valve.insert(bundle, false) == 0
                    && bundle.equals(source.socket().getItemStack((short) 0))
                    && SignalReadings.read(world, x, y, z, SignalReadings.Kind.ITEMS) == null,
                "Adventure mode cannot inspect, add to or drain stored creative cargo");
        });
        test.later(33, () -> {
            Player.setGameMode(ref, GameMode.Creative, store);
            var port = ItemLookup.find(world, x, y, z, Direction.UP);
            test.expect(bundle.equals(port.outputsOnly().extract(99, s -> true, false))
                    && port.extract(1, s -> true, false) == null, "a returning Creative user can recover the original stack once");
            player.open(page(player));
        });
        test.later(39, () -> player.click("SocketMode"));
        test.later(45, () -> {
            test.expect(!source.accepts(bundle), "return to the creative service filter");
            Player.setGameMode(ref, previous, store);
            if (player.hasPage()) player.dismiss();
            // Escape is an incoming packet. A new page opened immediately can receive it.
            test.when(() -> !player.hasPage(), world.getTps(), () -> {
                test.expect(!player.hasPage(), "the source screen closes before the next interaction");
                visit.finish();
            });
        });
    }
}
