package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.ActiveAnimationComponent;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyCable;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.fluid.FluidPipe;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.reactor.CellReclaimer;
import com.hytaleinfinite.circuitry.reactor.CrystalReactor;
import com.hytaleinfinite.circuitry.reactor.Reactors;
import com.hytaleinfinite.circuitry.transport.ItemPipe;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.joml.Vector3d;
import org.joml.Vector3i;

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

    private record Socket(int u, int h, int v, Direction face) {
        Socket opposite() { return new Socket(u + face.dx, h + face.dy, v + face.dz, face.opposite()); }
        BlockHit hit() { return new BlockHit(face, .45 * face.dx, .45 * face.dy, .45 * face.dz); }
    }

    private static final Socket LOWER = new Socket(5, 1, 13, EAST);
    private static final Socket UPPER = new Socket(5, 3, 11, EAST);
    private static final Socket[] POWER = {LOWER, new Socket(3, 3, 12, WEST), new Socket(4, 1, 13, SOUTH),
        new Socket(4, 3, 11, NORTH), new Socket(4, 3, 12, UP), new Socket(4, 1, 12, DOWN)};
    private static final Socket WATER = new Socket(3, 1, 12, WEST);
    private static final Socket STEAM = new Socket(3, 1, 11, DOWN);
    private static final Socket FUEL = new Socket(3, 3, 11, UP);
    private static final Socket CASING = new Socket(5, 1, 13, DOWN);
    private static final Set<Socket> LINES = Set.of(WATER, STEAM, FUEL, CASING);
    private static final Set<Socket> WIRES = Set.of(POWER[0], POWER[1], POWER[2], POWER[3], POWER[4], POWER[5], UPPER);
    private static final Socket BENCH = new Socket(3, 1, 20, WEST);
    private static final Map<Socket, Direction> CROWNS = Map.of(
        new Socket(11, 1, 13, UP), WEST, new Socket(16, 1, 14, UP), NORTH, new Socket(21, 1, 13, UP), EAST);
    private record Display(int id, String clip, Ref<EntityStore> ref) {}
    private Map<Socket, Display> powered = Map.of();
    private Map<Socket, Display> routing = Map.of();
    private Map<Socket, Display> benchArms = Map.of();
    private EnergyStorage lowerPower, upperPower;
    private FluidPort lowerPort, upperPort;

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
        test.step(148, () -> test.expect(displays(false).isEmpty() && displays(true).isEmpty(),
            "finished machines hide unused ports before any lines are fitted"));
        test.step(150, this::wire);
        test.step(157, () -> {
            parts(4, 2, 13, false);
            parts(4, 3, 13, true);
        });
        test.step(158, this::paused);
        test.step(164, () -> CROWNS.keySet().forEach(p -> connect(p, "Circuitry_Cable")));
        test.step(169, this::warning);
        test.step(182, this::unloadCrown);
        test.step(188, this::firstTrip);
        test.step(199, this::unplugCrowns);
        test.step(214, () -> CROWNS.forEach((p, front) -> test.expect(displays(p.u, p.v, front, false).isEmpty(),
            "clear the crown after removing the only cable on " + front)));
        test.step(216, this::detach);
        test.step(226, this::broken);
        test.step(268, this::powerSides);
        test.step(272, this::retracting);
        test.step(291, this::restoreSides);
        test.step(295, this::extending);
        test.step(300, () -> restart(1));
        test.step(310, this::products);
        test.step(318, this::separate);
        test.step(343, this::separated);
        test.step(368, this::complete);
        test.step(380, this::wireBench);
        test.step(401, this::stopBench);
        test.step(405, this::resumeBench);
        test.step(430, this::removeBench);
        test.step(434, () -> test.expect(displays(true).isEmpty(), "no orphaned couplings after removing the reclaimer"));
        test.step(465, () -> restart(2));
        test.step(470, this::rejoined);
        test.step(492, this::openBase);
        test.step(510, this::baseRemoved);
        test.step(525, this::fault);
        test.step(630, this::baseRestored);
        test.step(645, this::repair);
        test.step(660, this::restarted);
        return 661;
    }

    private void clear() {
        for (int dx = 1; dx <= 25; dx++) {
            for (int dz = 1; dz <= 22; dz++) {
                for (int h = dz < 9 ? 6 : dz <= 16 ? 4 : 2; h >= 0; h--) {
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
            sockets(dx, 1, 13, true, true);
        }
        test.expect(at(4).layers() == 4 && Reactors.at(world, x + 4, y + 5, z + 5) == null
            && Reactors.at(world, x + 5, y + 4, z + 3) == at(4), "three extra rings share one heart and a fifth stays isolated");
        test.expect(!BlockSides.canSet(world, x + 5, y + 5, z + 5)
            && wrench(new Socket(5, 5, 5, EAST)) == null, "an excess ring cannot alter the working tower");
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
        input(4).insert(new ItemStack(FADED, CellReclaimer.Mode.STRIP.faded()), false);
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
            && count(bench(4).input()) == 9, "blocked reclaimer conserves power and input");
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
            && bench(4).progress() == 0 && count(bench(4).input()) == 9, "switching treatment cancels work without stealing cells");
        bench(4).setMode(CellReclaimer.Mode.STRIP);
        bench(4).output().setItemStackForSlot((short) 0, new ItemStack(FLAKES, 100), false);
    }

    private int alarm() {
        var source = SignalOutputs.source(Blocks.type(world, x + 10, y + 2, z + 5));
        return source == null ? -1 : source.sample(world, x + 10, y + 2, z + 5).level();
    }

    private void firstTrip() {
        var jam = bench(4);
        test.expect(jam.status() == CellReclaimer.Status.FULL && jam.progress() == 0 && count(jam.input()) == 9
            && count(jam.output()) == 100, "reserve room for all recovered flakes before charging for work");
        output(4).extract(1, s -> true, false);
        var r = at(10);
        test.expect(r.tripped() && !r.enabled() && !r.working() && r.strain() == 1 && alarm() == 15
            && !r.reset() && !r.setEnabled(true), "dry tower trips safely and rejects hot resets");
        test.expect("On".equals(Blocks.state(world, x + 10, y + 3, z + 6)), "the upper ring lights a real lamp on its front");
        test.expect(at(16).working() && at(16).remaining() < pausedCharge, "power resumes when the pause clears");
    }

    private void detach() {
        replaceDuringPull();
        beforeRemoval = at(16).remaining();
        test.expect(Blocks.place(world, x + 16, y + 2, z + 4, "air", UP), "take a running ring's central rod");
    }

    private void replaceDuringPull() {
        var base = BlockModule.getBlockEntity(world, x + 16, y + 1, z + 5);
        var port = ItemLookup.find(world, x + 16, y + 2, z + 5, DOWN);
        var reactor = at(16);
        if (!test.expect(base != null && port != null && reactor != null && reactor.spent().isEmpty(),
                "an upper ring addresses the lower spent-cell tray")) return;
        var store = base.getStore();
        @SuppressWarnings("unchecked")
        var type = (ComponentType<ChunkStore, CrystalReactor>) ChunkStore.REGISTRY.getData().getComponentType(CrystalReactor.ID);
        var cell = new ItemStack(FADED);
        reactor.spent().setItemStackForSlot((short) 0, cell, false);
        try {
            var stale = port.extract(1, offered -> {
                store.replaceComponent(base, type, reactor.clone());
                return true;
            }, false);
            test.expect(reactor != at(16) && stale == null && cell.equals(reactor.spent().getItemStack((short) 0)),
                "an intact ring cannot drain a displaced controller during a filtered pull");
        } finally {
            store.replaceComponent(base, type, reactor);
        }
        var fresh = ItemLookup.find(world, x + 16, y + 2, z + 5, DOWN);
        test.expect(fresh != null && cell.equals(fresh.extract(1, s -> true, false)) && reactor.spent().isEmpty(),
            "a fresh ring connection takes exactly the one stored spent cell");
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
        var strip = CellReclaimer.Mode.STRIP;
        test.expect(strip.faded() == 9 && strip.quantity() == 1 && strip.product().equals(FLAKES)
                && strip.ticks() * strip.cost() == 5_120, "one recovered flake costs nine faded cells and 5,120 E");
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

    /** Check the center of every exposed socket, including rotated cores and both rod ends. */
    private void sockets(int u, int h, int v, boolean top, boolean bottom) {
        int bx = x + u, by = y + h, bz = z + v;
        var center = Blocks.rotate(Blocks.rotation(world, bx, by, bz), 0, 0, -1).add(bx, by, bz);
        int good = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int px = center.x + dx, pz = center.z + dz;
                var host = EnergyLookup.sideHost(world, px, by, pz);
                if (host == null || host.x != bx || host.y != y + 1 || host.z != bz) continue;
                for (var face : Direction.ALL) {
                    if (face == UP ? !top : face == DOWN ? !bottom : dx * face.dx + dz * face.dz != 1) continue;
                    var look = new Vector3d(-face.dx, -face.dy, -face.dz);
                    var eye = new Vector3d(px + .5, by + .5, pz + .5).sub(look);
                    var hit = BlockHit.of(world, new Vector3i(px, by, pz), eye, look);
                    var power = EnergyLookup.find(world, px, by, pz, face);
                    var liquid = FluidLookup.find(world, px, by, pz, face);
                    var items = ItemLookup.find(world, px, by, pz, face);
                    boolean drain = face == DOWN;
                    if (hit.face() == face && hit.x() * face.dx + hit.y() * face.dy + hit.z() * face.dz > .46
                            && power != null && power.canExtract() && !power.canInsert()
                            && liquid != null && liquid.canExtract() == drain && liquid.canInsert() != drain
                            && items != null && items.canExtract() == drain && items.canInsert() != drain
                            && items.storageBase(BlockPos.pack(px, by, pz)) == BlockPos.pack(bx, y + 1, bz)) good++;
                }
            }
        }
        int expected = 12 + (top ? 9 : 0) + (bottom ? 9 : 0);
        test.expect(good == expected, "flush, reachable crystal sockets at " + u + "/" + h + " checked " + good + "/" + expected);
    }

    private Map<Socket, Display> displays(boolean bench) {
        return displays(bench ? 3 : 4, bench ? 20 : 12, SOUTH, bench);
    }

    /** Inspect native networked models independently of the connection table. */
    private Map<Socket, Display> displays(int cx, int cz, Direction front, boolean bench) {
        Map<Socket, Display> found = new HashMap<>();
        var problems = new ArrayList<String>();
        Query<EntityStore> props = Query.and(TransformComponent.getComponentType(), ModelComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(props, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var pose = chunk.getComponent(i, TransformComponent.getComponentType());
                var at = pose.getPosition();
                int u = (int) Math.floor(at.x) - x, h = (int) Math.floor(at.y) - y, v = (int) Math.floor(at.z) - z;
                if (bench ? u != cx || h != 1 || v != cz
                          : Math.abs(u - cx) > 1 || h < 1 || h > 3 || Math.abs(v - cz) > 1) continue;
                String id = chunk.getComponent(i, ModelComponent.getComponentType()).getModel().getModelAssetId();
                if (id == null || !id.startsWith("Circuitry_Reactor_Port_")) continue;

                var normal = pose.getRotation().transform(new Vector3d(0, 0, 1));
                var face = id.endsWith("_Bottom") ? DOWN : id.endsWith("_Top") || id.endsWith("_Cap") ? UP
                    : Direction.of((int) Math.round(normal.x), 0, (int) Math.round(normal.z));
                if (face == null) {
                    problems.add("invalid normal " + normal + " at " + at);
                    continue;
                }
                String style = switch (face) {
                    case UP -> !bench && u == cx && v == cz ? "Cap" : "Top";
                    case DOWN -> "Bottom";
                    default -> bench ? "Bench" : "Side";
                };
                var yaw = face.dy == 0 ? face : "Cap".equals(style) ? front : SOUTH;
                Socket socket = new Socket(u, h, v, face);
                var parts = chunk.getArchetype();
                if (!parts.contains(NetworkId.getComponentType()) || !parts.contains(EntityScaleComponent.getComponentType())
                    || !parts.contains(ActiveAnimationComponent.getComponentType()) || !parts.contains(Intangible.getComponentType())
                    || !parts.contains(PropComponent.getComponentType()) || !parts.contains(EntityStore.REGISTRY.getNonSerializedComponentType())) {
                    problems.add("missing prop components at " + socket);
                    continue;
                }
                if (!id.equals("Circuitry_Reactor_Port_" + style)
                    || !at.equals(new Vector3d(x + u + .5, y + h + .5, z + v + .5), 1e-6)
                    || !normal.equals(new Vector3d(yaw.dx, 0, yaw.dz), 1e-6)
                    || chunk.getComponent(i, EntityScaleComponent.getComponentType()).getScale() != 2f) {
                    problems.add(id + " at " + socket + " with normal " + normal);
                }
                var anim = chunk.getComponent(i, ActiveAnimationComponent.getComponentType());
                var net = chunk.getComponent(i, NetworkId.getComponentType());
                String clip = anim.getActiveAnimations()[AnimationSlot.Action.getValue()];
                if (found.put(socket, new Display(net.getId(), clip, chunk.getReferenceTo(i))) != null) {
                    problems.add("duplicate at " + socket);
                }
            }
        });
        test.expect(problems.isEmpty(), "unique centered transient couplings with no collision " + problems);
        return found;
    }

    private static boolean idle(Map<Socket, Display> shown, Socket p) {
        var part = shown.get(p);
        return part != null && part.clip == null;
    }

    private static boolean allConnected(Map<Socket, Display> shown) {
        return shown.size() == WIRES.size() + LINES.size() && WIRES.stream().allMatch(p -> idle(shown, p))
            && LINES.stream().allMatch(p -> idle(shown, p));
    }

    private void retracting() {
        var shown = displays(false);
        test.expect(WIRES.stream().allMatch(p -> shown.containsKey(p) && powered.containsKey(p)
            && shown.get(p).id == powered.get(p).id && "Retract".equals(shown.get(p).clip)),
            "closing power plays a single retract stroke on every existing cable coupling");
    }

    private void extending() {
        var shown = displays(false);
        test.expect(WIRES.stream().allMatch(p -> shown.containsKey(p) && "Extend".equals(shown.get(p).clip)),
            "all six outward directions deploy after the cable wrench reopens the ports");
    }

    private void unloadCrown() {
        var p = new Socket(11, 1, 13, UP);
        var shown = displays(p.u, p.v, WEST, false);
        if (!test.expect(shown.size() == 1 && idle(shown, p), "locate a single crown before unloading")) return;
        var ref = shown.get(p).ref;
        ref.getStore().removeEntity(ref, RemoveReason.UNLOAD);
        test.expect(!ref.isValid() && displays(p.u, p.v, WEST, false).isEmpty(),
            "unload the transient display while both of its blocks stay in place");
    }

    private void unplugCrowns() {
        CROWNS.forEach((p, front) -> {
            var shown = displays(p.u, p.v, front, false);
            test.expect(shown.size() == 1 && idle(shown, p), "one still bridge over the central rod facing " + front);
            test.expect(Blocks.place(world, x + p.u, y + 2, z + p.v, "air", UP), "remove the overhead cable");
        });
    }

    private void wireBench() {
        for (var face : Direction.ALL) connect(new Socket(3, 1, 20, face), "Circuitry_Cable");
    }

    private void stopBench() {
        benchArms = displays(true);
        boolean complete = benchArms.size() == 6;
        for (var face : Direction.ALL) complete &= idle(benchArms, new Socket(3, 1, 20, face));
        test.expect(complete && wrench(BENCH) == SideMode.OFF, "all six reclaimer sockets deploy and west can be closed");
    }

    private void resumeBench() {
        var arms = displays(true);
        test.expect(arms.containsKey(BENCH) && "Retract".equals(arms.get(BENCH).clip)
            && wrench(BENCH.opposite()) == SideMode.IMPORT, "reopen a reclaimer socket during its retract stroke");
    }

    private void removeBench() {
        test.expect(benchArms.equals(displays(true)), "rapid reversal settles to the same six still props without respawning");
        test.expect(Blocks.place(world, x + 3, y + 1, z + 20, "air", UP), "remove a cabled reclaimer");
    }

    private void connect(Socket port, String id) {
        Socket cell = port.opposite();
        test.place(x + cell.u, y + cell.h, z + cell.v, id, UP);
    }

    private void wire() {
        for (int h = 2; h <= 3; h++) test.place(x + 4, y + h, z + 13, RING, UP);
        for (Socket port : POWER) connect(port, "Circuitry_Advanced_Cable");
        connect(UPPER, "Circuitry_Advanced_Cable");
        connect(WATER, "Circuitry_Fluid_Pipe");
        connect(STEAM, "Circuitry_Fluid_Pipe");
        connect(FUEL, "Circuitry_Item_Pipe");
        connect(CASING, "Circuitry_Item_Pipe");
    }

    private SideMode wrench(Socket socket) {
        return WrenchInteraction.use(world, x + socket.u, y + socket.h, z + socket.v, socket.hit());
    }

    private SideMode side(Socket socket) {
        return BlockSides.energy(world, x + socket.u, y + socket.h, z + socket.v, socket.face);
    }

    private EnergyStorage outlet(Socket socket) {
        return EnergyLookup.find(world, x + socket.u, y + socket.h, z + socket.v, socket.face);
    }

    private boolean sign(Socket socket, boolean exporting) {
        Socket end = socket.opposite();
        float expected = exporting ? EnergyCable.frame(EnergyCable.sign(end.face, SideMode.EXPORT)) : -1;
        return BlockFrames.of(world).frame(x + end.u, y + end.h, z + end.v) == expected;
    }

    private String pipe(Socket socket) {
        return PipeInteraction.adjust(world, x + socket.u, y + socket.h, z + socket.v, socket.hit());
    }

    private boolean joint(Socket port, boolean fluid, boolean open, boolean pull) {
        Socket end = port.opposite();
        int bx = x + end.u, by = y + end.h, bz = z + end.v;
        if (fluid) {
            var line = FluidPipe.at(world, bx, by, bz);
            return line != null && line.open(end.face) == open && line.pulls(end.face) == pull;
        }
        var line = ItemPipe.at(world, bx, by, bz);
        return line != null && line.open(end.face) == open && line.pulls(end.face) == pull;
    }

    private void pipeEnds(Socket in, Socket out, boolean fluid) {
        String kind = fluid ? "fluid" : "item";
        String delivered = fluid ? "circuitry.fluidRouting.deliver" : "circuitry.routing.deliver";
        String pulled = fluid ? "circuitry.fluidRouting.pull" : "circuitry.routing.pull";
        test.expect("circuitry.routing.closed".equals(pipe(in)) && joint(in, fluid, false, false)
            && delivered.equals(pipe(in.opposite())) && joint(in, fluid, true, false),
            "the fitted " + kind + " inlet closes and the pipe restores delivery");
        test.expect(pulled.equals(pipe(out.opposite())) && joint(out, fluid, true, true)
            && "circuitry.routing.closed".equals(pipe(out)) && joint(out, fluid, false, false)
            && pulled.equals(pipe(out)) && joint(out, fluid, true, true),
            "the " + kind + " outlet and its pipe share one extraction ring");
    }

    private void powerSides() {
        var base = Reactors.at(world, x + 4, y + 1, z + 13);
        test.expect(base != null && base.layers() == 3, "power test tower built around pre-existing cables");
        if (base == null) return;
        for (int h = 1; h <= 3; h++) sockets(4, h, 13, h == 3, h == 1);
        powered = displays(false);
        test.expect(WIRES.stream().allMatch(p -> idle(powered, p)), "each idle cable has one still, deployed coupling");
        base.setEnergy(50_000);
        lowerPower = outlet(LOWER);
        upperPower = outlet(UPPER);
        lowerPort = FluidLookup.find(world, x + 3, y + 1, z + 12, WEST);
        upperPort = FluidLookup.find(world, x + 3, y + 3, z + 12, WEST);
        test.expect(upperPower != null && lowerPower != null && upperPower.extract(1, true) == 1
            && lowerPower.extract(1, true) == 1 && sign(UPPER, true), "both cable rows reach one powered store");
        for (Socket port : POWER) {
            Direction face = port.face;
            test.expect(sign(port, true) && side(port) == SideMode.EXPORT && wrench(port) == SideMode.OFF
                && BlockSides.energy(world, x + 4, y + 1, z + 13, face) == SideMode.OFF
                && outlet(port) == null, "wrench fitted " + face + " to stop export");
        }
        test.expect(upperPower != null && lowerPower != null && upperPower.extract(1, false) == 0
            && lowerPower.extract(1, false) == 0 && side(UPPER) == SideMode.OFF && base.getAmount() == 50_000,
            "closed host rejects retained lower and upper electrical handles");
        pipeEnds(WATER, STEAM, true);
        pipeEnds(FUEL, CASING, false);
        test.expect(side(UPPER) == SideMode.OFF && side(FUEL) == SideMode.OFF && side(STEAM) == SideMode.OFF,
            "routing water and items leaves power settings alone");
    }

    private void restoreSides() {
        routing = displays(false);
        test.expect(routing.keySet().equals(LINES) && LINES.stream().allMatch(p -> idle(routing, p)),
            "only the four pipe connections stay visible with power off");
        test.expect(sign(UPPER, false), "changing a lower side clears the top extraction ring");
        for (Socket port : POWER) {
            Socket cable = (port == LOWER ? UPPER : port).opposite();
            test.expect(sign(port, false) && wrench(cable) == SideMode.EXPORT && side(port) == SideMode.EXPORT
                && outlet(port) != null, "retracted cable restores " + port.face + " through the machine");
        }
        test.expect(joint(WATER, true, true, false) && joint(FUEL, false, true, false)
            && joint(STEAM, true, true, true) && joint(CASING, false, true, true),
            "cable refresh does not change saved pipe ends");
    }

    private void separate() {
        var shown = displays(false);
        test.expect(allConnected(shown) && LINES.stream().allMatch(p -> shown.get(p).equals(routing.get(p))),
            "restoring power leaves the four pipe props stationary with the same network IDs");
        for (Socket port : POWER) test.expect(sign(port, true), "orange export sign restored on " + port.face);
        test.expect(sign(UPPER, true) && upperPower != null && upperPower.extract(1, false) == 1,
            "restored ring exports from the same buffer");
        test.expect(Blocks.place(world, x + 4, y + 2, z + 12, "air", UP), "take only the middle layer rod");
    }

    private void separated() {
        test.expect(displays(false).keySet().equals(Set.of(LOWER, POWER[2], POWER[5], WATER, STEAM, CASING)),
            "only the six connected bottom tier faces remain after separating the tower");
        test.expect(sign(LOWER, true) && sign(UPPER, false) && side(UPPER) == null && wrench(UPPER) == null
            && wrench(UPPER.opposite()) == null && side(LOWER) == SideMode.EXPORT,
            "an isolated completed upper ring cannot alter the base from either end");
        test.expect(upperPort != null && !upperPort.canInsert() && upperPort.insert("Water", 1, false) == 0
            && upperPower != null && upperPower.extract(1, false) == 0 && outlet(UPPER) == null,
            "breaking an intervening layer withdraws every retained upper port");
        test.expect(wrench(LOWER) == SideMode.OFF, "save the lower side while the upper ring is offline");
        test.place(x + 4, y + 2, z + 12, ROD, UP);
    }

    private void rejoined() {
        test.expect(side(UPPER) == SideMode.OFF && sign(UPPER, false) && wrench(UPPER.opposite()) == SideMode.EXPORT
            && side(LOWER) == SideMode.EXPORT && outlet(UPPER) != null, "repaired ring borrows the saved lower side");
        test.expect(upperPort != null && !upperPort.canInsert() && upperPower != null && upperPower.extract(1, false) == 0,
            "handles from before separation stay retired");
    }

    private void openBase() {
        test.expect(allConnected(displays(false)), "rejoining a tower restores each occupied face exactly once");
        test.expect(sign(UPPER, true) && sign(LOWER, true), "cable wrench restores both signs after reassembly");
        test.expect(Blocks.place(world, x + 4, y + 1, z + 12, "air", UP), "unseat the base rod");
    }

    private void baseRemoved() {
        test.expect(displays(false).isEmpty(), "opening the base removes every display on the disconnected layers");
        test.expect(side(LOWER) == null && outlet(LOWER) == null && outlet(UPPER) == null
            && wrench(LOWER.opposite()) == null && lowerPort != null && !lowerPort.canInsert()
            && lowerPower != null && lowerPower.extract(1, false) == 0 && sign(LOWER, false) && sign(UPPER, false),
            "a missing base has no power or fluid authority");
        test.place(x + 4, y + 1, z + 12, ROD, UP);
    }

    private void baseRestored() {
        test.expect(allConnected(displays(false)), "restored tower reconstructs its eleven visible connectors");
        var water = FluidLookup.find(world, x + 3, y + 1, z + 12, WEST);
        test.expect(sign(UPPER, true) && sign(LOWER, true) && water != null && water.insert("Water", 1, false) == 1
            && lowerPort != null && lowerPort.insert("Water", 1, false) == 0
            && lowerPower != null && lowerPower.extract(1, false) == 0, "refitted base issues fresh handles only");
    }

    private void restarted() {
        test.expect(at(10).working() && !at(10).warning() && alarm() == 0 && at(10).coolantPerTick() == 4
            && !"On".equals(Blocks.state(world, x + 10, y + 3, z + 6)),
            "a repaired tower returns to low power and the alarm clears");
    }
}
