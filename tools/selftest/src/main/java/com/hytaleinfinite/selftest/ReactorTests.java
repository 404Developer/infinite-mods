package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.reactor.CellReclaimer;
import com.hytaleinfinite.circuitry.reactor.CrystalReactor;
import com.hytaleinfinite.circuitry.reactor.Reactors;
import com.hytaleinfinite.signals.LeverInteraction;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.reactor.Reactors.*;

/** Real assembled towers, an alarm line, a dry shutdown test and all cell recovery paths. */
final class ReactorTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private FluidPort upperWater;
    private ItemPort upperItems;
    private int pausedCharge;
    private float pausedBatch;
    private int beforeRemoval;

    ReactorTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::place);
        test.step(12, this::build);
        test.step(22, this::fitting);
        test.step(130, this::start);
        test.step(146, this::running);
        test.step(158, this::paused);
        test.step(169, this::warning);
        test.step(188, this::firstTrip);
        test.step(216, this::detach);
        test.step(226, this::broken);
        test.step(300, () -> restart(1));
        test.step(310, this::products);
        test.step(368, this::complete);
        test.step(465, () -> restart(2));
        test.step(525, this::fault);
        test.step(645, this::repair);
        test.step(660, this::restarted);
        return 661;
    }

    private void clear() {
        for (int dx = 1; dx <= 25; dx++) {
            for (int dz = 1; dz <= 22; dz++) {
                for (int h = dz < 9 ? 6 : 2; h >= 0; h--) {
                    int bx = x + dx, by = y + h, bz = z + dz;
                    if (!Blocks.isClear(Blocks.type(world, bx, by, bz))) Blocks.place(world, bx, by, bz, "air", UP);
                    if (Fluids.fluid(world, bx, by, bz) != null) Fluids.set(world, bx, by, bz, null, 0);
                }
            }
        }
    }

    private void place() {
        for (int dx : new int[]{4, 10, 16, 22}) {
            int count = dx == 4 ? 5 : dx == 10 ? 4 : dx == 16 ? 2 : 1;
            for (int h = 1; h <= count; h++) {
                test.expect(Blocks.place(world, x + dx, y + h, z + 5, h == 1 ? REACTOR : RING, RotationTuple.NONE),
                    "place a crystal layer at " + dx + ", " + h);
            }
        }
        int n = 0;
        for (Direction front : new Direction[]{SOUTH, WEST, NORTH, EAST}) {
            int dx = 4 + 6 * n++;
            for (var rotation : RotationTuple.VALUES) {
                if (Blocks.rotate(rotation, 0, 1, 0).y == 1 && Direction.of(Blocks.rotate(rotation, 0, 0, 1)) == front) {
                    test.expect(Blocks.place(world, x + dx, y + 1, z + 13, REACTOR, rotation), "face the plant " + front);
                    break;
                }
            }
        }
        test.place(x + 16, y, z + 6, "Rock_Stone", UP);
        test.place(x + 16, y + 1, z + 6, "Signals_Lever", UP);
        test.place(x + 10, y + 3, z + 6, "Signals_Lamp", UP);
        test.place(x + 18, y, z + 21, "Rock_Stone", UP);
        test.place(x + 18, y + 1, z + 21, "Signals_Lever", UP);
        test.place(x + 18, y + 2, z + 5, "Circuitry_Battery", UP);
        for (int i = 0; i < 5; i++) test.place(x + 3 + 5 * i, y + 1, z + 20, RECLAIMER, UP);
    }

    private void build() {
        for (int dx : new int[]{4, 10, 16, 22}) {
            for (int h = 1; h <= (dx == 4 ? 5 : dx == 10 ? 4 : dx == 16 ? 2 : 1); h++) {
                parts(dx, h, 5, dx == 22);
            }
            parts(dx, 1, 13, false);
        }
    }

    private void parts(int dx, int h, int dz, boolean upgraded) {
        var missing = Assemblies.of(world).missing(x + dx, y + h, z + dz);
        int rods = 0, frames = 0;
        for (var spot : missing) {
            if (ROD.equals(spot.part())) rods++;
            if (Cores.FRAME.equals(spot.part())) frames++;
            String part = upgraded && Cores.FRAME.equals(spot.part()) ? "Circuitry_Core_Prism" : spot.part();
            test.place(BlockPos.x(spot.pos()), BlockPos.y(spot.pos()), BlockPos.z(spot.pos()), part, UP);
        }
        test.expect(missing.size() == 8 && rods == 1 && frames == 7, "one prism rod and seven frame sockets per layer");
    }

    private void fitting() {
        test.expect(at(4) == null && EnergyLookup.find(world, x + 4, y + 1, z + 5, SOUTH) == null
            && FluidLookup.find(world, x + 4, y + 1, z + 5, WEST) == null
            && ItemLookup.find(world, x + 4, y + 1, z + 5, EAST) == null, "no usable ports during crystal fitting");
    }

    private CrystalReactor at(int dx) { return Reactors.at(world, x + dx, y + 1, z + 5); }
    private CellReclaimer bench(int i) { return Reactors.reclaimer(world, x + 3 + 5 * i, y + 1, z + 20); }
    private ItemPort input(int i) { return ItemLookup.find(world, x + 3 + 5 * i, y + 1, z + 20, EAST); }
    private ItemPort output(int i) { return ItemLookup.find(world, x + 3 + 5 * i, y + 1, z + 20, DOWN); }

    private static int count(SimpleItemContainer items) {
        var stack = items.getItemStack((short) 0);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }

    private void start() {
        for (int dx : new int[]{4, 10, 16, 22}) {
            var reactor = Reactors.at(world, x + dx, y + 1, z + 13);
            test.expect(reactor != null && reactor.layers() == 1 && !reactor.enabled()
                && Assembly.BUILT.equals(Blocks.state(world, x + dx, y + 1, z + 13)), "crystal reactor assembled facing " + dx);
        }
        test.expect(at(4).layers() == 4 && Reactors.at(world, x + 4, y + 5, z + 5) == null
            && Reactors.at(world, x + 5, y + 4, z + 3) == at(4), "three extra rings share one heart and a fifth stays isolated");
        test.expect(at(22).ratedPower() > at(4).ratedPower() / 4, "upgraded frame sockets improve the yield per spark");
        test.expect(!at(4).setPower(0) && !at(4).setPower(101) && !at(4).setPower(40), "only four rod stops are valid");
        var feed = ItemLookup.find(world, x + 5, y + 4, z + 3, UP);
        var water = FluidLookup.find(world, x + 5, y + 4, z + 3, EAST);
        test.expect(feed != null && !feed.canExtract() && feed.insert(new ItemStack(FADED, 1), false) == 0
            && feed.insert(new ItemStack(CELL, 1), true) == 1 && count(at(4).fuel()) == 0
            && feed.insert(new ItemStack(CELL, 1), false) == 1, "only fresh crystals enter the upper feed");
        test.expect(water != null && water.insert("Lava", 100, false) == 0 && water.insert("Water", 20_000, true) == 16_000
            && water.amount() == 0 && water.insert("Water", 4_000, false) == 4_000 && !water.canExtract(),
            "cold port filters, simulation and shared coolant tank");
        test.expect(at(4).setPower(100) && at(4).setEnabled(true), "light the four-storey crystal");
        test.expect(at(10).port(UP).insert(new ItemStack(CELL, 1), false) == 1
            && at(10).setPower(100) && at(10).setEnabled(true), "start a dry crystal for trip tests");
        upperWater = FluidLookup.find(world, x + 16, y + 2, z + 5, EAST);
        upperItems = ItemLookup.find(world, x + 16, y + 2, z + 5, EAST);
        test.expect(upperItems.insert(new ItemStack(RESONANT, 1), false) == 1
            && upperWater.insert("Water", 5_000, false) == 5_000 && at(16).setEnabled(true), "feed a resonant cell via a ring");
        at(22).setEnergy(at(22).getCapacity());
        at(22).port(UP).insert(new ItemStack(CELL, 1), false);
        at(22).setEnabled(true);
        for (var mode : CellReclaimer.Mode.values()) {
            int i = mode.ordinal();
            var bench = bench(i);
            bench.setEnergy(160_000);
            test.expect(bench.setMode(mode) && input(i).insert(new ItemStack(CELL, 1), false) == 0
                && input(i).insert(new ItemStack(FADED, mode.faded()), false) == mode.faded()
                && (mode.ingredient().isEmpty() || input(i).insert(new ItemStack(mode.ingredient(), 1), false) == 1),
                "pipe in one exact reclaimer batch " + mode);
        }
        var held = bench(4);
        held.setMode(CellReclaimer.Mode.RESONATE);
        input(4).insert(new ItemStack(FADED, 1), false);
        held.setEnergy(100_000);
    }

    private void running() {
        var r = at(4);
        test.expect(r.working() && r.madePerTick() == 4096 && r.coolantPerTick() == 16 && r.heat() == 0
            && r.water().amount() + r.steam().amount() == 4000 && count(r.fuel()) == 0,
            "four cooled layers share one paid cell and transfer heat into Steam");
        test.expect("Working".equals(Blocks.state(world, x + 4, y + 4, z + 5))
            && Inspector.inspect(world, x + 4, y + 1, z + 5).stream().anyMatch(s -> s.contains("sparks")),
            "live prism state and Probe follow the same clock");
        test.expect(at(22).status() == CrystalReactor.Status.FULL && count(at(22).fuel()) == 1,
            "a full power buffer cannot eat a crystal");
        at(22).setEnergy(0);
        at(22).spent().setItemStackForSlot((short) 0, new ItemStack(FADED, 100), false);
        var battery = EnergyLookup.find(world, x + 18, y + 2, z + 5, null);
        test.expect(at(16).resonant() && at(16).madePerTick() == 1536 && battery != null && battery.getAmount() > 0
            && EnergyLookup.connects(world, x + 17, y + 2, z + 5, EAST),
            "a ring exports to a real battery beside its frame");
        test.expect(BlockSides.setEnergy(world, x + 16, y + 1, z + 5, EAST, SideMode.OFF)
            && EnergyLookup.find(world, x + 17, y + 2, z + 5, EAST) == null
            && !EnergyLookup.connects(world, x + 17, y + 2, z + 5, EAST), "ring obeys the base output switch");
        test.expect(LeverInteraction.use(world, x + 16, y + 1, z + 6), "pause a glowing reactor from the front");
        test.expect(LeverInteraction.use(world, x + 18, y + 1, z + 21), "hold a partly paid phase batch");
        var saved = CrystalReactor.CODEC.decode(CrystalReactor.CODEC.encode(r, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.remaining() == r.remaining() && saved.enabled() && saved.steam().amount() == r.steam().amount()
            && saved.getAmount() == r.getAmount() && saved.power() == 100, "the live crystal survives its save codec");
        test.expect(saved.steam().extract("Steam", 1, false) == 1 && saved.steam().amount() + 1 == r.steam().amount(),
            "the saved steam store is independent");
        var press = bench(2);
        var copy = CellReclaimer.CODEC.decode(CellReclaimer.CODEC.encode(press, new ExtraInfo()), new ExtraInfo());
        test.expect(copy.mode() == press.mode() && copy.progress() == press.progress() && copy.progress() > 0
            && count(copy.additive()) == 1 && copy.getAmount() == press.getAmount(), "save a partial cell treatment");
        test.expect(bench(4).status() == CellReclaimer.Status.NO_ADDITIVE && bench(4).getAmount() == 100_000,
            "a missing wafer cannot start the reclaimer");
        bench(4).setMode(CellReclaimer.Mode.STRIP);
        bench(4).output().setItemStackForSlot((short) 0, new ItemStack(CELL, 1), false);
    }

    private void paused() {
        var jam = at(22);
        test.expect(jam.status() == CrystalReactor.Status.WASTE_FULL && jam.getAmount() == 0 && jam.heat() == 0
            && count(jam.fuel()) == 1, "blocked faded outlet cannot start a fresh cell");
        jam.setEnabled(false);
        pausedCharge = at(16).remaining();
        pausedBatch = bench(3).progress();
        test.expect(bench(3).paused() && pausedBatch > 0 && count(bench(3).input()) == 3, "pause retains the three casings");
        test.expect(at(16).paused() && !at(16).working(), "signal pauses a live crystal");
        test.expect(bench(4).status() == CellReclaimer.Status.FULL && bench(4).getAmount() == 100_000
            && count(bench(4).input()) == 1, "blocked reclaimer conserves power and input");
        output(4).extract(1, s -> true, false);
    }

    private void warning() {
        test.expect(bench(3).progress() == pausedBatch && LeverInteraction.use(world, x + 18, y + 1, z + 21),
            "resume the same batch after a signal pause");
        test.expect(at(16).remaining() == pausedCharge && LeverInteraction.use(world, x + 16, y + 1, z + 6),
            "paused sparks remain available after releasing the signal");
        var dry = at(10);
        test.expect(dry.warning() && dry.working() && !dry.tripped() && alarm() == 8
            && "Warning".equals(Blocks.state(world, x + 10, y + 1, z + 5)), "heat warning is visible before shutdown");
        var reading = SignalReadings.read(world, x + 10, y + 1, z + 5, SignalReadings.Kind.ACTIVITY);
        test.expect(reading != null && reading.percent() == dry.heat(), "the activity reader reports the heat gauge");
        test.expect(bench(4).progress() > 0 && bench(4).setMode(CellReclaimer.Mode.RECHARGE)
            && bench(4).progress() == 0 && count(bench(4).input()) == 1, "switching treatment cancels work without stealing cells");
        bench(4).setMode(CellReclaimer.Mode.STRIP);
        bench(4).output().setItemStackForSlot((short) 0, new ItemStack(FLAKES, 99), false);
    }

    private int alarm() {
        var source = SignalOutputs.source(Blocks.type(world, x + 10, y + 2, z + 5));
        return source == null ? -1 : source.sample(world, x + 10, y + 2, z + 5).level();
    }

    private void firstTrip() {
        var jam = bench(4);
        test.expect(jam.status() == CellReclaimer.Status.FULL && jam.progress() == 0 && count(jam.input()) == 1
            && count(jam.output()) == 99, "reserve room for both flakes before charging for work");
        output(4).extract(1, s -> true, false);
        var r = at(10);
        test.expect(r.tripped() && !r.enabled() && !r.working() && r.strain() == 1 && alarm() == 15
            && !r.reset() && !r.setEnabled(true), "dry tower trips safely and rejects hot resets");
        test.expect("On".equals(Blocks.state(world, x + 10, y + 3, z + 6)), "the upper ring lights a real lamp on its front");
        test.expect(at(16).working() && at(16).remaining() < pausedCharge, "power resumes when the pause clears");
    }

    private void detach() {
        beforeRemoval = at(16).remaining();
        test.expect(Blocks.place(world, x + 16, y + 2, z + 4, "air", UP), "take a running ring's central rod");
    }

    private void broken() {
        var r = at(16);
        test.expect(r.layers() == 1 && !r.enabled() && r.remaining() <= beforeRemoval && r.remaining() >= beforeRemoval - 8,
            "missing ring stops a live plant without losing the cell");
        test.expect(upperWater.insert("Water", 1, false) == 0 && upperItems.insert(new ItemStack(CELL, 1), false) == 0,
            "a disconnected ring cannot use retained port handles");
        test.place(x + 16, y + 2, z + 4, ROD, UP);
    }

    private void restart(int trips) {
        var r = at(10);
        test.expect(r.strain() == trips && r.heat() <= 25 && r.reset() && !r.enabled() && r.setEnabled(true),
            "cooling permits a deliberate restart after trip " + trips);
    }

    private void products() {
        test.expect(count(bench(4).output()) == 100 && count(bench(4).input()) == 0,
            "the entire batch fits after extracting one flake");
        for (var mode : CellReclaimer.Mode.values()) {
            int i = mode.ordinal();
            var r = bench(i);
            ItemStack sample = output(i).extract(64, s -> true, true);
            ItemStack made = output(i).extract(64, s -> true, false);
            test.expect(!ItemStack.isEmpty(sample) && !ItemStack.isEmpty(made)
                && sample.getItemId().equals(made.getItemId()) && sample.getQuantity() == made.getQuantity()
                && mode.product().equals(made.getItemId())
                && mode.quantity() == made.getQuantity() && count(r.input()) == 0 && count(r.additive()) == 0
                && count(r.output()) == 0 && r.getAmount() == 160_000 - mode.ticks() * mode.cost(),
                "one fully paid batch and one automatic output for " + mode);
        }
    }

    private void complete() {
        var r = at(4);
        var bottom = FluidLookup.find(world, x + 4, y + 1, z + 5, DOWN);
        var spent = ItemLookup.find(world, x + 4, y + 1, z + 5, DOWN);
        test.expect(r.remaining() == 0 && r.getAmount() == 3_600L * 256 && count(r.spent()) == 1
            && !bottom.canInsert() && bottom.extract("Steam", 5000, false) == 3600 && r.water().amount() == 400,
            "one complete cell conserves its sparks, water and shell");
        var item = spent.extract(1, stack -> true, false);
        test.expect(!ItemStack.isEmpty(item) && FADED.equals(item.getItemId()) && count(r.spent()) == 0,
            "the sole faded casing is available from below");
        test.expect(at(16).layers() == 2 && !at(16).enabled() && at(16).remaining() > 0,
            "rebuilt ring recognises the stopped owner");
    }

    private void fault() {
        var r = at(10);
        test.expect(r.fault() && !r.working() && !r.enabled() && !r.reset() && alarm() == 15
            && "Fault".equals(Blocks.state(world, x + 10, y + 4, z + 5)), "three shutdowns fracture the rod, leaving the tower intact");
        var copy = CrystalReactor.CODEC.decode(CrystalReactor.CODEC.encode(r.clone(), new ExtraInfo()), new ExtraInfo());
        test.expect(copy.fault() && copy.tripped() && !copy.setEnabled(true) && copy.remaining() == r.remaining(),
            "neither reload nor a second operator bypasses a broken rod");
    }

    private void repair() {
        var r = at(10);
        test.expect(r.heat() <= 25 && !r.reset() && !r.service() && r.port(UP).insert(new ItemStack(ROD, 2), false) == 2
            && r.reset() && !r.reset() && count(r.repair()) == 1 && !r.enabled() && r.strain() == 0,
            "one cool repair spends one rod and requires an explicit restart");
        test.expect(r.water().insert("Water", 3000, false) == 3000 && r.setPower(25) && r.setEnabled(true), "restore cooling");
    }

    private void restarted() {
        test.expect(at(10).working() && !at(10).warning() && alarm() == 0 && at(10).coolantPerTick() == 4
            && !"On".equals(Blocks.state(world, x + 10, y + 3, z + 6)),
            "a repaired tower returns to low power and the alarm clears");
    }
}
