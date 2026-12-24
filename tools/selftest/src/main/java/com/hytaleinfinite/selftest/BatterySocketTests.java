package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.CarriedPower;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyNetworks;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.ui.BatteryPage;
import com.hytaleinfinite.circuitry.ui.LargeBatteryPage;
import java.util.ArrayList;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Reuse the second assembled bank and the small signal fixture from LargeBatteryTests. */
record BatterySocketTests(SelfTest test, World world, int x, int y, int z, boolean large) {
    private static final String STICK = "Ingredient_Stick";
    private static final String DRILL = Equipment.DRILL.id();

    private BatterySocketTests(SelfTest test, World world, Vector3i origin, boolean large) {
        this(test, world, origin.x + (large ? 6 : 4), origin.y, origin.z + (large ? 0 : 3), large);
    }

    static void schedule(SelfTest test, World world, Vector3i origin) {
        new BatterySocketTests(test, world, origin, true).schedule();
        new BatterySocketTests(test, world, origin, false).schedule();
    }

    static void use(SelfTest test, World world, Vector3i origin, PretendPlayer player, Runnable then) {
        new BatterySocketTests(test, world, origin, true).use(player,
            () -> new BatterySocketTests(test, world, origin, false).use(player, then));
    }

    private Battery bank() { return Batteries.at(world, x, y, z); }
    private String id() { return large ? Batteries.LARGE : Batteries.HIGH_CAPACITY; }
    private ItemPort port() { return ItemLookup.find(world, x, large ? y + 1 : y, large ? z + 1 : z, UP); }
    private ItemStack socket() { return bank().socket().getItemStack((short) 0); }
    private void expect(boolean ok, String label) { test.expect(ok, id() + " " + label); }

    private void mount(int dy, String id, Direction face) {
        expect(ModulePlacement.support(world, x + 1, y + dy, z, id, face) == face
            && Blocks.place(world, x + 1, y + dy, z, id, ModulePlacement.rotation(face)), "mounts " + id);
    }

    private void schedule() {
        long base = large ? 20_000_000 : 1_000_000;
        long rate = large ? 25_000 : 10_000;
        connections(base, rate);
        test.step(180, () -> {
            if (large) test.place(x - 1, y + 1, z + 1, "air", UP);
            else test.place(x, y, z, id(), UP);
        });
        test.step(193, () -> {
            bank().setEnergy(20_000);
            bank().setOutputLimit(375);
            var drill = new ItemStack(DRILL).withMetadata("TestMaker", Codec.STRING, "Ada");
            var port = port();
            expect(port.insert(new ItemStack(STICK), false) == 0 && port.insert(drill, true) == 1
                && bank().socket().isEmpty() && port.insert(drill, false) == 1 && port.insert(drill, false) == 0
                && port.outputsOnly().extract(1, s -> true, false) == null
                && ItemLookup.hand(world, x, y, z, UP, null).extract(1, s -> true, false) == null,
                "takes one tool and holds it through untargeted pulls and an empty hand");
        });
        test.step(199, () -> {
            expect(bank().getAmount() == 16_928 && Equipment.energy(socket()) == 3_072
                    && bank().extract(1_000, true) == 375,
                "charges a drill at 512 E/t while preserving the entire configured export allowance");
            var saved = Battery.CODEC.decode(Battery.CODEC.encode(bank(), new ExtraInfo()), new ExtraInfo());
            var carried = CarriedPower.capture(world, BlockPos.pack(x, y, z), id());
            var drops = new ArrayList<ItemStack>();
            carried.drops(new ItemStack(id()), drops);
            expect(saved.getAmount() == 16_928 && saved.contents().equals(bank().contents()) && drops.size() == 2
                && ItemEnergy.get(drops.getFirst()) == 16_928 && drops.getLast().equals(socket())
                && carried.items(UP).extract(1, s -> true, false).equals(socket()) && !bank().socket().isEmpty(),
                "saves and carries the tool and reserve independently without duplicating the socket");
            saved.setEnergy(100_000);
            saved.setOutputLimit(Long.MAX_VALUE);
            saved.advance(1f / 20, false);
            expect(saved.extract(100_000, false) == rate && saved.extract(1, false) == 0
                    && saved.getAmount() == 100_000 - rate - 512 && Equipment.energy(saved.contents().getFirst()) == 3_584,
                "can supply a full external transfer and charge the tool in one tick with both debited once");
            saved.advance(1f / 20, true);
            var live = saved.history().reading();
            expect(live.output() == rate + 512 && live.peakOut() == rate + 512 && live.inserts() == 0,
                "last tick includes equipment charging and external output exactly once");
            expect(saved.extract(1, true) == 0 && saved.getAmount() == 100_000 - rate - 512
                    && Equipment.energy(saved.contents().getFirst()) == 3_584,
                "a signal pauses both equipment and external supply");
            for (int i = 2; i < 20; i++) saved.advance(1f / 20, true);
            expect(saved.history().sample(0, 1).sent() == rate + 512,
                "the history counts socket charging and external transfers exactly once");
            expect(bank().extract(10_000, false) == 375, "configured output applies independently of equipment");
            bank().setOutputLimit(0);
        });
        test.step(204, () -> {
            expect(Equipment.energy(socket()) == 5_632 && bank().extract(1, true) == 0,
                "zero external output leaves the charging socket active");
            bank().setOutputLimit(10_000);
        });
        test.step(230, () -> {
            var done = port().outputsOnly();
            var item = done.extract(1, s -> true, true);
            expect(Equipment.energy(item) == 10_000 && bank().getAmount() == 9_625
                && "Ada".equals(item.getFromMetadataOrNull("TestMaker", Codec.STRING))
                && item.equals(done.extract(1, s -> true, false)) && done.extract(1, s -> true, false) == null,
                "returns a fully charged tool with its original metadata exactly once");
            expect(port().insert(new ItemStack(Battery.CRYSTAL, 3), false) == 1, "takes one passive crystal");
            test.place(x, y, z - 1, "Signals_Constant", UP);
        });
        test.step(242, () -> {
            var flow = bank().history().reading();
            expect(flow.input() == 10 && flow.inserts() == 1 && flow.output() == 0,
                "a live Phase Crystal records one ten-unit delivery per tick");
            expect(bank().getAmount() == 9_745 && bank().extract(1, false) == 0
                && port().outputsOnly().extract(1, s -> true, false) == null,
                "a crystal supplies ten per tick even with output paused by a signal");
            bank().setEnergy(base - 4);
        });
        test.step(246, () -> {
            expect(bank().getAmount() == base && new ItemStack(Battery.CRYSTAL).equals(
                port().extract(1, s -> Battery.CRYSTAL.equals(s.getItemId()), false)),
                "stops at capacity and lets a targeted pull recover the crystal");
            test.place(x, y, z - 1, "air", UP);
            mount(0, "Circuitry_Bank_Module", WEST);
        });
        test.step(258, () -> {
            bank().setOutputLimit(Long.MAX_VALUE);
            expect(bank().fittedCapacity() == base + 2_500_000 && bank().insert(100_000, false) == rate + 1_000
                && bank().extract(100_000, false) == rate + 1_000,
                "Bank Extender alone adds storage and raises both transfer limits");
            mount(1, "Circuitry_Acceptor_Module", DOWN);
        });
        test.step(272, () -> {
            bank().setOutputLimit(Long.MAX_VALUE);
            expect(bank().fittedCapacity() == base + 3_000_000 && bank().insert(100_000, false) == rate + 6_000
                && bank().extract(100_000, false) == rate + 6_000,
                "an extended Acceptor increases storage and adds 5,000 to input and output");
        });
        for (int tick = 275; tick <= 280; tick++) {
            test.step(tick, () -> {
                var port = EnergyLookup.find(world, x + 1, y + 1, z, UP);
                long before = bank().getAmount();
                expect(port != null && port.insert(6_000, true) == 5_000 && port.insert(6_000, false) == 5_000
                    && port.insert(1, false) == 0 && bank().getAmount() == before + 5_000,
                    "the Acceptor takes one full budget every tick through its outer face");
            });
        }
        test.step(290, () -> {
            bank().setEnergy(base + 3_000_000);
            bank().setOutputLimit(0);
            test.place(x + 1, y + 1, z, "air", UP);
            test.place(x + 1, y, z, "air", UP);
        });
        test.step(302, () -> {
            expect(bank().getAmount() == base + 3_000_000 && bank().fittedCapacity() == base
                && bank().insert(1, false) == 0 && bank().maxTransfer() == rate,
                "removing the upgrades restores base limits and preserves the excess reserve");
            bank().setEnergy(0);
        });
        if (!large) {
            test.step(310, () -> {
                var drops = new ArrayList<ItemStack>();
                var port = port();
                var drill = Equipment.charged(new ItemStack(DRILL), 1_200);
                expect(port.insert(drill, false) == 1 && ScatterOnBreak.collect(world, BlockPos.pack(x, y, z),
                    () -> Blocks.place(world, x, y, z, "air", UP), drops::add) && drops.size() == 1
                    && drill.equals(drops.getFirst()) && port.extract(1, s -> true, false) == null,
                    "breaking a loaded socket releases the tool once and invalidates the old port");
            });
            test.step(320, () -> test.place(x, y, z, id(), UP));
        }
    }

    /** One cable network reaches the portable bank on two sides or the large bank on two top cells. */
    private void connections(long capacity, long rate) {
        int top = y + (large ? 2 : 1);
        String cable = "Circuitry_Ultimate_Cable";
        test.step(330, () -> {
            bank().setEnergy(0);
            bank().setOutputLimit(0);
            test.place(x, top, z, cable, UP);
            if (large) test.place(x, top, z + 1, cable, UP);
            else {
                test.place(x + 1, y, z, cable, UP);
                test.place(x + 1, top, z, cable, UP);
            }
        });
        test.step(342, () -> {
            var line = EnergyLookup.find(world, x, top, z, UP);
            var network = EnergyNetworks.of(world).network(x, top, z);
            expect(line != null && network != null && network.joined() == 1 && line.getAmount() == 0
                    && line.insert(100_000, true) == 2 * rate + line.getCapacity() && bank().getAmount() == 0
                    && line.insert(2 * rate, false) == 2 * rate && bank().getAmount() == 2 * rate && line.getAmount() == 0
                    && line.insert(100_000, true) == line.getCapacity()
                    && EnergyLookup.find(world, x, top - 1, z, UP).insert(1, true) == 0,
                "two real connections give one store twice the input rate and reusing the same ports adds nothing");
            expect(EnergyLookup.find(world, x, y, z, DOWN).insert(100_000, false) == rate
                    && bank().getAmount() == rate * 3,
                "an independent source retains its own budget");
            bank().setEnergy(capacity - 37);
        });
        test.step(346, () -> {
            var line = EnergyLookup.find(world, x, top, z, UP);
            expect(line.insert(100_000, true) == 37 + line.getCapacity() && line.insert(37, false) == 37
                    && bank().getAmount() == capacity && line.getAmount() == 0,
                "simulating several inlets counts the remaining space only once");
            bank().setEnergy(0);
            test.place(x - 1, top, z, Batteries.HIGH_CAPACITY, UP);
        });
        test.step(355, () -> {
            var peer = Batteries.at(world, x - 1, top, z);
            var line = EnergyLookup.find(world, x, top, z, UP);
            expect(line.insert(12_000, false) == 12_000 && bank().getAmount() == 6_000 && peer.getAmount() == 6_000,
                "two inlets and one inlet each give their bank one fair share");
            test.place(x - 1, top, z, "air", UP);
            bank().setEnergy(0);
            BlockSides.setEnergy(world, x, y, z, UP, SideMode.BOTH);
        });
        test.step(365, () -> {
            var line = EnergyLookup.find(world, x, top, z, UP);
            expect(line.insert(2 * rate, false) == 2 * rate && bank().getAmount() == 2 * rate && line.getAmount() == 0,
                "a sharing bank still receives through both connections");
            bank().setEnergy(0);
            BlockSides.setEnergy(world, x, y, z, UP, SideMode.OFF);
        });
        test.step(375, () -> {
            var line = EnergyLookup.find(world, x, top, z, UP);
            expect(line.insert(100_000, true) == (large ? 0 : rate) + line.getCapacity(),
                "turning off the top excludes exactly those physical connections");
            BlockSides.setEnergy(world, x, y, z, UP, SideMode.IMPORT);
            test.place(x, top, z, "air", UP);
            if (large) test.place(x, top, z + 1, "air", UP);
            else {
                test.place(x + 1, y, z, "air", UP);
                test.place(x + 1, top, z, "air", UP);
            }
        });
        test.step(390, () -> {
            bank().setOutputLimit(Long.MAX_VALUE);
            mount(0, "Circuitry_Extender_Module", WEST);
        });
        test.step(400, () -> {
            expect(bank().extenders() == 0 && bank().fittedCapacity() == capacity && bank().inputLimit() == rate
                    && bank().outputLimit() == rate, "a plain Machine Extender grants sockets without free power upgrades");
            mount(1, Batteries.CAPACITOR, DOWN);
        });
        test.step(412, () -> {
            expect(bank().capacitors() == 1 && bank().fittedCapacity() == capacity + 2_000_000
                    && bank().inputLimit() == rate + 2_000 && bank().maxTransfer() == rate + 2_000,
                "the plain Machine Extender routes a mounted capacitor to the bank");
            test.place(x + 1, y + 1, z, "air", UP);
            test.place(x + 1, y, z, "air", UP);
            bank().setOutputLimit(0);
        });
    }

    private void use(PretendPlayer player, Runnable then) {
        var visit = new StorageScreenTests.Visit(player, then);
        bank().setEnergy(100_000);
        bank().setOutputLimit(1_000);
        visit.give(1, Equipment.charged(new ItemStack(DRILL), 9_500));
        visit.give(2, new ItemStack(Battery.CRYSTAL, 3));
        visit.give(3, new ItemStack(STICK));
        player.stand(x + .5, y + 2, z + .5);
        player.open(large ? LargeBatteryPage.open(player.ref(), world, new Vector3i(x, y, z))
            : BatteryPage.open(player.ref(), BlockModule.getBlockEntity(world, x, y, z)));
        if (large) test.later(4, () -> {
            expect(player.seen().contains("#Overview") && !player.seen().contains("#Charging"), "starts on its graph");
            player.click("Storage", 1, false);
            player.click("ToggleSocket");
        });
        test.later(8, () -> {
            expect(bank().socket().isEmpty() && (!large || player.seen().contains("#Charging")
                && !player.seen().contains("#Overview")), "accepts inventory clicks only from its open charging panel");
            player.click("Storage", 3, false);
            player.click("Storage", 1, false);
        });
        test.later(14, () -> {
            expect(visit.count(STICK) == 1 && Equipment.energy(socket()) == 10_000 && bank().getAmount() == 99_500,
                "the charging panel refuses junk and fills the last 500 E");
            player.click("Socket", 0, false);
            player.click("Socket", 0, false);
        });
        test.later(19, () -> {
            expect(visit.count(DRILL + "_Full") == 1 && bank().socket().isEmpty(),
                "repeat clicks return one charged drill");
            player.click("Storage", 2, true);
        });
        test.later(24, () -> {
            expect(visit.count(Battery.CRYSTAL) == 2 && new ItemStack(Battery.CRYSTAL).equals(socket())
                && bank().getAmount() > 99_500, "right-click fits one crystal and begins passive charging");
            player.click("Socket", 0, false);
            if (large) player.click("ToggleSocket");
        });
        test.later(30, () -> {
            expect(visit.count(Battery.CRYSTAL) == 3 && bank().socket().isEmpty()
                && (!large || player.seen().contains("#Overview")), "returns all crystals before closing");
            expect(player.text("LimitLabel").contains("Quick") && bank().outputLimit() == 1_000,
                "keeps the original arrow presets as the default without resetting the saved limit");
            player.click("LimitMode");
        });
        test.later(35, () -> {
            expect(player.text("LimitLabel").contains("Fine") && bank().outputLimit() == 1_000,
                "choosing Fine leaves the actual power limit alone");
            player.click("LimitDown");
        });
        test.later(40, () -> {
            expect(bank().outputLimit() == 512 && bank().extract(10_000, true) == 512,
                "Fine reaches the intermediate power-of-two limit");
            bank().setOutputLimit(0);
            player.click("LimitUp");
        });
        test.later(45, () -> {
            var saved = Battery.CODEC.decode(Battery.CODEC.encode(bank(), new ExtraInfo()), new ExtraInfo());
            expect(saved.outputLimit() == 1 && bank().extract(1_000, false) == 1
                && bank().extract(1, false) == 0 && bank().insert(800, false) == 800,
                "a one-unit limit survives save and caps the real combined exports");
            player.click("OpenHistory");
        });
        for (int tick = 46; tick < 55; tick++) test.later(tick, () -> {
            bank().insert(100, true);
            bank().insert(10, false);
            bank().insert(20, false);
        });
        test.later(52, () -> {
            expect(player.hasPage() && "Battery history".equals(player.text("Heading"))
                    && "30".equals(player.text("LastIn")) && "2".equals(player.text("Inserts"))
                    && "800".equals(player.text("PeakIn")) && "1".equals(player.text("PeakOut")),
                "History separates last tick, real delivery count and independent one-second peaks");
            player.click("Freeze");
        });
        test.later(59, () -> {
            expect("Paused".equals(player.text("Mode")) && "30".equals(player.text("LastIn"))
                    && "2".equals(player.text("Inserts")) && bank().history().reading().input() == 0,
                "pausing freezes the meter while transfers on the machine continue to settle");
            player.click("Back");
        });
        test.later(65, () -> {
            expect(player.text("LimitLabel").contains("Fine") && bank().outputLimit() == 1,
                "History returns to the same arrow mode");
            player.click("LimitMode");
            player.click("LimitUp");
        });
        test.later(71, () -> {
            expect(bank().outputLimit() == 100 && player.text("LimitLabel").contains("Quick"),
                "Quick still jumps directly to the first original preset");
            bank().setOutputLimit(4);
            player.click("LimitMode");
            player.click("LimitUp");
        });
        test.later(76, () -> {
            expect(bank().outputLimit() == 5, "Fine interleaves decimal steps with powers of two");
            bank().setOutputLimit(bank().maxTransfer() - 1);
            player.click("LimitUp");
        });
        test.later(81, () -> {
            expect(bank().outputLimit() == bank().maxTransfer(), "Fine always reaches the fitted hardware ceiling");
            buffer(player, visit);
        });
    }

    private ItemPort face(Direction side) {
        return ItemLookup.find(world, x, large ? y + 1 : y, large ? z + 1 : z, side);
    }

    private static final String MODE = "SocketMode";
    private static final ItemStack BUNDLE = new ItemStack(STICK, 13).withMetadata("TestMaker", Codec.STRING, "Ada");

    private boolean load(int count) {
        var reading = SignalReadings.read(world, x, large ? y + 1 : y, large ? z + 1 : z, SignalReadings.Kind.ITEMS);
        return reading != null && reading.level() == new SignalReadings.Reading(SignalReadings.Kind.ITEMS,
            count, BUNDLE.getItem().getMaxStack()).level();
    }

    private void buffer(PretendPlayer player, StorageScreenTests.Visit visit) {
        var old = port();
        visit.give(3, BUNDLE);
        if (large) player.click(MODE);
        test.later(4, () -> {
            expect(old.canInsert() && old.insert(BUNDLE, true) == 0 && load(0), "starts in service mode and ignores hidden toggles");
            if (large) player.click("ToggleSocket");
        });
        test.later(8, () -> {
            boolean[] seen = {false};
            var policy = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == x && c.y() == y && c.z() == z && MODE.equals(c.product())) {
                    seen[0] = player.ref().getUuid().equals(c.builder());
                    return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            });
            player.click(MODE);
            test.later(4, () -> {
                policy.close();
                expect(seen[0] && old.canInsert() && old.insert(BUNDLE, true) == 0, "a changed claim vetoes stack routing");
                player.click(MODE);
            });
        });
        test.later(18, () -> {
            boolean all = true;
            for (var side : Direction.ALL) all &= face(side).insert(BUNDLE, true) == 13;
            expect(all && bank().socket().isEmpty() && !old.canInsert() && !old.canExtract()
                && "Buffer".equals(player.text(MODE + " #Caption")), "each face quotes one labelled stack and expires previous quotes");
            player.click("Storage", 3, false);
        });
        test.later(23, () -> {
            expect(BUNDLE.equals(socket()) && visit.count(STICK) == 0 && load(13), "player deposits a complete stack and its reader follows");
            player.click(MODE);
        });
        test.later(28, () -> {
            expect(BUNDLE.equals(socket()) && face(WEST).insert(new ItemStack(STICK), true) == 0
                && face(WEST).insert(BUNDLE, true) == 13 && face(EAST).extract(13, item -> false, false) == null,
                "an occupied buffer keeps its mode, filter and metadata");
            var data = Battery.CODEC.encode(bank(), new ExtraInfo()).asDocument();
            var loaded = (Battery) Battery.CODEC.decode(data, new ExtraInfo()).clone();
            expect(loaded.port(UP).insert(BUNDLE, true) == 13
                && BUNDLE.equals(loaded.port(DOWN).outputsOnly().extract(15, item -> true, false))
                && loaded.socket().isEmpty() && BUNDLE.equals(socket()), "save and copy an independent buffer");
            data.remove("SocketBuffer");
            var legacy = Battery.CODEC.decode(data, new ExtraInfo());
            expect(BUNDLE.equals(legacy.port(UP).extract(13, s -> true, false)) && legacy.port(UP).insert(BUNDLE, true) == 0,
                "saves without the switch keep contents and default to service");
            boolean all = true;
            for (var side : Direction.ALL) {
                var face = face(side);
                all &= BUNDLE.equals(face.outputsOnly().extract(99, item -> true, true)) && load(13)
                    && BUNDLE.equals(face.outputsOnly().extract(99, item -> true, false)) && load(0)
                    && face.extract(1, item -> true, false) == null && face.insert(BUNDLE, false) == 13;
            }
            expect(all && load(13), "each physical face can drain, read empty and refill the same stack");
            player.click("Socket", 0, true);
        });
        test.later(33, () -> {
            expect(visit.count(STICK) == 1 && BUNDLE.withQuantity(12).equals(socket()) && load(12),
                "a right-click returns just one item");
            player.click("Socket", 0, false);
        });
        test.later(38, () -> {
            var buffer = face(NORTH);
            expect(visit.count(STICK) == 13 && bank().socket().isEmpty() && load(0), "the last twelve return exactly once");
            player.click(MODE);
            test.later(5, () -> {
                expect(!buffer.canExtract() && buffer.insert(BUNDLE, false) == 0 && face(UP).insert(BUNDLE, true) == 0
                    && face(DOWN).insert(new ItemStack(DRILL), true) == 1 && !old.canInsert(),
                    "switching back restores the service filter without reviving stale handles");
                player.click(BlockScreen.CLOSE);
            });
        });
        test.later(48, visit::finish);
    }
}
