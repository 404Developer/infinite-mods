package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.beam.BeamComponent;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningBeam;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.Prospector;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** One bed, two straight lenses and a marked quarry. The first two fixtures also drive the F pages. */
record MiningTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String NODE = "Circuitry_Resource_Node_";
    private static final String DUST = "Circuitry_Dust_Small_";
    private static final String ORE = "Ore_Iron_Stone";
    private static final String CHEST = "Furniture_Crude_Chest_Small";

    int schedule() {
        int tps = world.getTps(), t = 3 * tps + 65;
        test.step(0, this::clear);
        test.step(6, this::build);
        test.step(14, this::assemble);
        test.step(27, this::sealed);
        test.step(t - 18, this::ports);
        test.step(t, this::charge);
        test.step(t + 2, () -> {
            charge(11, 5, 1024);
            charge(19, 5, 1024);
        });
        test.step(t + 4, () -> charge(19, 5, 1024));
        test.step(t + 7, this::running);
        test.step(t + 16, () -> put(4, 1, 6, "Signals_Constant"));
        test.step(t + 24, this::paused);
        test.step(t + 43, this::drain);
        test.step(t + 80, this::products);
        test.step(t + 93, this::ore);
        test.step(t + 98, () -> put(3, 3, 3, "air"));
        test.step(t + 99, this::drillApart);
        test.step(t + 112, this::interrupted);
        int restart = t + 2 * tps + 112;
        test.step(restart, () -> put(3, 3, 3, "Circuitry_Core_Copper"));
        test.step(restart + 2, () -> test.expect(Assembly.FIT.equals(Blocks.state(world, x + 4, y + 1, z + 5))
            && !Assemblies.isReady(world, x + 4, y + 1, z + 5) && !at(4, 5).working()
            && EnergyLookup.find(world, x + 3, y + 3, z + 3, EAST) == null,
            "the replacement drill core starts fitting before it can draw power"));
        test.step(restart + 3 * tps + 18, this::refit);
        int end = restart + 4 * tps + 32;
        test.step(end, this::finish);
        int shapes = new AssemblyShapeTests(test, world, x, y, z).schedule();
        return Math.max(shapes, beams(t, end));
    }

    private void clear() {
        for (int dy = 4; dy >= -1; dy--) {
            for (int dx = 2; dx <= 22; dx++) {
                for (int dz = 2; dz <= 18; dz++) {
                    if (Blocks.type(world, x + dx, y + dy, z + dz) != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                }
            }
        }
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, UP);
    }

    private boolean is(int dx, int dy, int dz, String id) {
        var block = Blocks.withoutState(Blocks.type(world, x + dx, y + dy, z + dz));
        return block != null && id.equals(block.getId());
    }

    private MiningMachine at(int dx, int dz) {
        return MiningMachines.at(world, x + dx, y + 1, z + dz);
    }

    private void build() {
        put(4, 0, 4, NODE + "Iron");
        put(4, 1, 5, MiningMachines.DRILL);
        put(11, 1, 5, MiningMachines.LASER);
        put(11, 1, 10, NODE + "Copper");
        put(19, 1, 5, MiningMachines.LASER);
        for (int a = 17; a <= 21; a++) {
            for (int b = 6; b <= 10; b++) {
                if ((a == 17 || a == 21 || b == 6 || b == 10) && !(a == 19 && b == 10)) {
                    put(a, 1, b, WorkArea.MARKER);
                }
            }
        }
        put(18, 1, 7, NODE + "Gold");
        put(20, 0, 7, NODE + "Cobalt");
        put(19, 1, 8, "Rock_Stone");
        put(19, 0, 8, NODE + "Iron");
        for (var rotation : RotationTuple.VALUES) {
            if (Blocks.rotate(rotation, 0, 1, 0).y == 1 && Blocks.rotate(rotation, 0, 0, 1).x == 1) {
                test.expect(Blocks.place(world, x + 4, y + 1, z + 16, MiningMachines.LASER, rotation),
                    "the fourth lens faces east");
                break;
            }
        }
        put(6, 0, 16, "Rock_Stone");
        put(6, 1, 16, CHEST);
        put(10, 1, 16, ORE);
        put(10, 0, 16, ORE);
        put(10, 1, 17, ORE);
        put(8, 1, 16, "Ore_Copper_Stone");
    }

    private void assemble() {
        for (int[] rig : new int[][]{{4, 5, 26}, {11, 5, 1}, {19, 5, 1}, {4, 16, 1}}) {
            int bx = x + rig[0], bz = z + rig[1];
            var missing = Assemblies.of(world).missing(bx, y + 1, bz);
            test.expect(missing.size() == rig[2] && missing.stream().allMatch(s -> FRAME.equals(s.part())),
                "mining controller at " + rig[0] + ", " + rig[1] + " outlines " + rig[2] + " cores");
        }
        for (int dy = 1; dy <= 3; dy++) {
            for (int dx = 3; dx <= 5; dx++) {
                for (int dz = 3; dz <= 5; dz++) {
                    if (dx != 4 || dy != 1 || dz != 5) {
                        put(dx, dy, dz, FRAME);
                    }
                }
            }
        }
        put(11, 1, 4, FRAME);
        put(19, 1, 4, FRAME);
        put(3, 1, 16, FRAME);
    }

    private void sealed() {
        test.expect(EnergyLookup.find(world, x + 4, y + 1, z + 5, UP) == null
            && ItemLookup.find(world, x + 11, y + 1, z + 4, DOWN) == null,
            "drill and lens expose no ports while fitting their cores");
        var tool = new ItemStack(Prospector.ITEM);
        var iron = Prospector.cycle(tool);
        var copper = Prospector.cycle(iron);
        test.expect(Prospector.selected(tool).isEmpty() && "Iron".equals(Prospector.selected(iron))
            && "Copper".equals(Prospector.selected(copper)), "each Prospector keeps its own metal filter");
        var seam = Prospector.nearest(world, x + 8, y + 1, z + 16, "");
        var node = Prospector.nearest(world, x + 8, y + 1, z + 16, "Copper");
        test.expect(seam != null && !seam.crafted() && seam.x() == x + 10 && seam.y() == y + 1 && seam.z() == z + 16
            && seam.metal().equals("Iron"), "survey ignores isolated ore and finds the nearest matching seam");
        test.expect(node != null && node.crafted() && node.x() == x + 11 && node.z() == z + 10,
            "the filtered survey finds the copper node across the yard");
        test.expect(Inspector.inspect(world, x + 10, y + 1, z + 16).stream().anyMatch(s -> s.contains("Iron deposit")),
            "the Probe identifies a discoverable iron deposit");
    }

    private void ports() {
        test.expect(at(3, 3) == at(4, 5) && at(11, 4) == at(11, 5) && at(3, 16) == at(4, 16),
            "angled and stacked cores share their controller");
        for (int dx : new int[]{4, 11, 19}) {
            var machine = at(dx, 5);
            var power = EnergyLookup.find(world, x + dx, y + 1, z + 5, EAST);
            var output = ItemLookup.find(world, x + dx, y + 1, z + 4, DOWN);
            int max = dx == 4 ? 20_000 : 1024;
            test.expect(machine != null && power != null && power.insert(Long.MAX_VALUE, true) == max
                && power.getAmount() == 0 && !power.canExtract() && power.extract(1, false) == 0,
                "charge limit, simulation and isolation on mining rig " + dx);
            test.expect(output != null && output.canExtract() && !output.canInsert()
                && output.insert(new ItemStack(ORE), false) == 0
                && ItemLookup.find(world, x + dx, y + 1, z + 5, EAST) == null
                && ItemLookup.find(world, x + dx, y + 1, z + 5, UP) == null, "bottom-only tray on mining rig " + dx);
        }
        test.expect(BlockSides.nextEnergy(world, x + 11, y + 1, z + 4, EAST) == SideMode.OFF
            && EnergyLookup.find(world, x + 11, y + 1, z + 5, EAST) == null
            && BlockSides.nextEnergy(world, x + 11, y + 1, z + 5, EAST) == SideMode.IMPORT,
            "controller and rear core share the same energy side settings");
    }

    private void charge(int dx, int dz, int energy) {
        var source = EnergyLookup.find(world, x + dx, y + 1, z + dz, EAST);
        test.expect(source != null && source.insert(energy, false) == energy, "deliver " + energy + " E at " + dx + ", " + dz);
    }

    private void charge() {
        charge(4, 5, 20_000);
        charge(11, 5, 1024);
        charge(19, 5, 1024);
        charge(4, 16, 1024);
        test.expect(at(11, 5).insert(1, false) == 0, "laser input limit is shared by every face in one tick");
    }

    private static MiningMachine restore(MiningMachine machine) {
        return MiningMachine.CODEC.decode(MiningMachine.CODEC.encode(machine, new ExtraInfo()), new ExtraInfo());
    }

    private static int count(MiningMachine machine, String item) {
        return Containers.stacks(machine.output()).stream().filter(stack -> item.equals(stack.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private void running() {
        test.expect(AssemblyShapeTests.deck(world, x + 4, y + 1, z + 5, SOUTH)
            && MiningBeam.inspect(world, x + 4, y + 1, z + 5) == null,
            "the running drill keeps its low deck and emits no laser");
        for (int dx : new int[]{4, 11}) {
            var m = at(dx, 5);
            var saved = restore(m);
            var signal = SignalReadings.read(world, x + dx, y + 1, z + 4, SignalReadings.Kind.ACTIVITY);
            test.expect(m.working() && m.progressShare() > 0 && m.inPerTick() > 0 && m.usedPerTick() > 0
                && m.target().equals(dx == 4 ? "Iron" : "Copper") && signal != null && signal.level() == 15
                && "Working".equals(Blocks.state(world, x + dx, y + 1, z + 5))
                && Inspector.inspect(world, x + dx, y + 1, z + 5).stream().anyMatch(s -> s.contains("Extracting")),
                "Probe, activity, rates and animation agree for " + m.kind() + " (" + m.status() + ")");
            test.expect(saved.getAmount() == m.getAmount() && saved.kind() == m.kind() && saved.target().equals(m.target())
                && saved.progressShare() == m.progressShare() && saved.outputSlots() == m.outputSlots(),
                "saved work stays with its deposit for " + m.kind());
        }
    }

    private void paused() {
        var drill = at(4, 5);
        float progress = drill.progressShare();
        long reserve = drill.getAmount();
        test.expect(drill.status() == Status.PAUSED && progress > 0, "a front signal pauses the drill mid-stroke");
        test.later(9, () -> {
            test.expect(at(4, 5).progressShare() == progress && at(4, 5).getAmount() == reserve,
                "the drill saves energy and progress throughout the pause");
            put(4, 1, 6, "air");
        });

        var quarry = at(19, 5);
        var area = WorkArea.find(world, BlockPos.pack(x + 19, y + 1, z + 5), SOUTH, 1, 16);
        test.expect(area.present() && !area.valid() && quarry.quarry() && quarry.status() == Status.BLOCKED
            && quarry.getAmount() == 3072 && quarry.output().isEmpty(), "one missing border marker disables the quarry");
        put(19, 1, 10, WorkArea.MARKER);

        var east = at(4, 16);
        test.expect(east.status() == Status.BLOCKED && east.getAmount() == 1024 && is(6, 1, 16, CHEST)
            && is(8, 1, 16, "Ore_Copper_Stone"), "a chest stops the turned lens without damage or cost");
        for (short slot = 0; slot < east.outputSlots(); slot++) {
            east.output().setItemStackForSlot(slot, new ItemStack("Rock_Stone"), false);
        }
        put(6, 1, 16, "air");
        put(8, 1, 16, "air");
    }

    private void drain() {
        var east = at(4, 16);
        test.expect(east.status() == Status.FULL && east.getAmount() == 1024, "a full tray costs no energy");
        var port = ItemLookup.find(world, x + 3, y + 1, z + 16, DOWN);
        for (int i = 0; i < east.outputSlots(); i++) {
            test.expect(port.extract(1, s -> true, false) != null, "unload tray " + i + " through the turned rear core");
        }
        var lens = at(11, 5);
        var signal = SignalReadings.read(world, x + 11, y + 1, z + 4, SignalReadings.Kind.ITEMS);
        test.expect(!lens.working() && lens.getAmount() == 0 && count(lens, DUST + "Copper") == 2
            && count(restore(lens), DUST + "Copper") == 2 && is(11, 1, 10, NODE + "Copper")
            && signal != null && signal.level() > 0, "2,048 E stores two copper dusts and leaves the node in place");
    }

    private void products() {
        var quarry = at(19, 5);
        var saved = restore(quarry);
        test.expect(quarry.quarry() && saved.quarry() && quarry.getAmount() == 0 && count(saved, DUST + "Gold") == 2
            && count(saved, DUST + "Cobalt") == 1 && count(saved, DUST + "Iron") == 0
            && is(18, 1, 7, NODE + "Gold") && is(20, 0, 7, NODE + "Cobalt") && is(19, 1, 10, WorkArea.MARKER)
            && is(19, 1, 8, "Rock_Stone") && is(19, 0, 8, NODE + "Iron"),
            "the quarry alternates exposed deposits, skips covered iron and preserves the entire site");
        var east = at(4, 16);
        test.expect(east.getAmount() == 0 && count(east, DUST + "Iron") == 1 && is(10, 1, 16, ORE)
            && is(10, 0, 16, ORE) && is(10, 1, 17, ORE), "a rotated lens collects from a real ore seam without breaking it");
        var drill = at(4, 5);
        test.expect(drill.status() == Status.NO_ENERGY && drill.getAmount() == 544 && drill.progressShare() == .95f
            && drill.output().isEmpty(), "a full charge buys 19 of 20 steps and no early ore");
        charge(4, 5, 480);
        charge(11, 5, 384);
    }

    private void ore() {
        var drill = at(4, 5);
        test.expect(count(drill, "Ore_Iron") == 1 && drill.getAmount() == 0 && is(4, 0, 4, NODE + "Iron"),
            "exactly 20,480 E produces one iron ore");
        charge(4, 5, 4096);
        var laser = at(11, 5);
        test.expect(laser.progressShare() == .375f && laser.getAmount() == 0, "the lens has paid for three copper steps");
        put(11, 1, 10, NODE + "Gold");
        charge(11, 5, 640);
    }

    private boolean looseFrame(int dx, int dy, int dz) {
        return is(dx, dy, dz, FRAME) && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + dx, y + dy, z + dz))
            && Blocks.base(world, x + dx, y + dy, z + dz) == BlockPos.pack(x + dx, y + dy, z + dz);
    }

    private void drillApart() {
        long controller = BlockPos.pack(x + 4, y + 1, z + 5);
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 4, y + 1, z + 5))
            && Assemblies.parts(world, controller).length == 0 && Assemblies.quality(world, controller) == 0
            && !at(4, 5).working() && looseFrame(4, 1, 4) && looseFrame(5, 3, 5),
            "the drill loses its assembled model and releases both low and high frames on the next tick");
    }

    private void interrupted() {
        var drill = at(4, 5);
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 4, y + 1, z + 5))
            && !Assemblies.isReady(world, x + 4, y + 1, z + 5)
            && EnergyLookup.find(world, x + 4, y + 1, z + 5, EAST) == null
            && ItemLookup.find(world, x + 4, y + 1, z + 5, DOWN) == null,
            "a missing upper corner closes all ports");
        test.expect(drill.progressShare() > 0 && restore(drill).progressShare() == drill.progressShare()
            && drill.getAmount() + Math.round(drill.progressShare() * drill.cost()) == 4096 && count(drill, "Ore_Iron") == 1,
            "the dismantled drill keeps the ore, paid work and remaining charge");
        var laser = at(11, 5);
        test.expect(laser.progressShare() == .625f && "Gold".equals(laser.target()) && count(laser, DUST + "Gold") == 0,
            "a new deposit cannot claim the previous deposit's paid steps");
        charge(11, 5, 384);
    }

    private void refit() {
        var drill = at(4, 5);
        test.expect(Assemblies.isReady(world, x + 4, y + 1, z + 5)
            && Assemblies.quality(world, BlockPos.pack(x + 4, y + 1, z + 5)) > 1
            && is(3, 3, 3, "Circuitry_Core_Copper") && MiningMachines.at(world, x + 3, y + 3, z + 3) == drill
            && Assemblies.parts(world, BlockPos.pack(x + 4, y + 1, z + 5)).length == 26 && drill.getAmount() == 0
            && drill.progressShare() == .2f && count(drill, "Ore_Iron") == 1,
            "a replacement copper core reconnects the original drill and resumes the paid stroke");
        charge(4, 5, 16_384);
    }

    private void finish() {
        var drill = at(4, 5);
        test.expect(count(drill, "Ore_Iron") == 2 && drill.getAmount() == 0 && drill.progressShare() == 0
            && is(4, 0, 4, NODE + "Iron"), "a second exact payment delivers one more ore after refitting");
        var port = ItemLookup.find(world, x + 4, y + 1, z + 4, DOWN);
        test.expect(port.extract(1, s -> true, true) != null && count(drill, "Ore_Iron") == 2
            && port.extract(1, s -> true, false) != null && count(drill, "Ore_Iron") == 1,
            "only committed extraction through a core takes ore from the shared tray");
        test.expect(count(at(4, 16), DUST + "Iron") == 1 && count(at(11, 5), DUST + "Copper") == 2
            && count(at(11, 5), DUST + "Gold") == 1 && at(11, 5).getAmount() == 0,
            "only fully funded laser shots yield dust after the deposit swap");
    }

    /** Observe the original production run first. Only disturb the lenses after accounting for all the dust. */
    private int beams(int powered, int end) {
        var straight = new Lens(11, 5, SOUTH);
        var turned = new Lens(4, 16, EAST);
        var quarry = new Lens(19, 5, SOUTH);
        test.step(powered + 7, () -> {
            straight.lit(11, 1, 10, false);
            var before = straight.trace();
            test.later(9, () -> {
                straight.lit(11, 1, 10, false);
                var after = straight.trace();
                test.expect(before != null && after != null && after.source().z > before.source().z,
                    "the light advances with the extending lens");
            });
            turned.dark("a chest blocks the ray");
            quarry.dark("the border is open");
        });
        for (int tick = powered + 25; tick < powered + 80; tick++) {
            test.step(tick, quarry::followQuarry);
        }
        test.step(powered + 43, () -> {
            straight.dark("the last 128 E have been spent");
            turned.dark("the tray filled");
            test.when(() -> turned.trace() != null, 15, () -> turned.lit(10, 1, 16, false));
        });
        test.step(powered + 80, () -> {
            test.expect(quarry.visits == 3, "one continuous ray visits gold, lower cobalt and gold again");
            quarry.dark("the quarry ran out of energy");
            turned.dark("the east lens ran out of energy");
        });

        test.step(end + 1, () -> {
            var tray = ItemLookup.find(world, x + 3, y + 1, z + 16, DOWN);
            test.expect(tray != null && tray.extract(1, stack -> true, false) != null, "empty the east lens before removal");
            charge(4, 16, 1024);
            charge(11, 5, 1024);
            charge(19, 5, 1024);
        });
        test.step(end + 6, () -> {
            turned.lit(10, 1, 16, false);
            straight.lit(11, 1, 10, false);
            quarry.lit(20, 0, 7, true);
            put(4, 1, 16, "air");
            put(12, 1, 5, "Signals_Constant");
            put(18, 1, 7, "air");
            put(20, 0, 7, "air");
        });
        test.step(end + 7, () -> test.expect(looseFrame(3, 1, 16) && turned.extinguished(),
            "removing the east lens releases its rear frame and removes its beam on the next tick"));
        test.step(end + 12, () -> {
            turned.dark("the controller was removed");
            test.expect(at(19, 5).status() == Status.NO_NODE && at(19, 5).getAmount() > 0,
                "an empty quarry leaves its covered iron alone");
            quarry.dark("the last exposed deposits were removed");
            test.expect(at(11, 5).status() == Status.PAUSED && at(11, 5).getAmount() > 0, "signal pauses a funded shot");
            straight.dark("a signal paused extraction");
            put(12, 1, 5, "air");
            charge(11, 5, 1024);
        });
        test.step(end + 18, () -> {
            straight.lit(11, 1, 10, false);
            put(11, 1, 7, "Rock_Stone");
        });
        test.step(end + 22, () -> {
            test.expect(at(11, 5).status() == Status.BLOCKED, "a new obstruction interrupts an active shot");
            straight.dark("stone crossed the beam");
            put(11, 1, 7, "air");
            charge(11, 5, 1024);
        });
        test.step(end + 34, () -> {
            straight.lit(11, 1, 10, false);
            put(11, 1, 8, NODE + "Copper");
        });
        test.step(end + 38, () -> {
            straight.lit(11, 1, 8, false);
            put(11, 1, 8, "air");
            charge(11, 5, 1024);
        });
        test.step(end + 42, () -> {
            straight.lit(11, 1, 10, false);
            put(11, 1, 4, "air");
        });
        test.step(end + 43, () -> test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 11, y + 1, z + 5))
            && !Assemblies.isReady(world, x + 11, y + 1, z + 5) && straight.extinguished(),
            "the laser loses its working model and beam together when the rear core breaks"));
        test.step(end + 48, () -> straight.dark("the rear core was removed"));
        return end + 49;
    }

    private final class Lens {
        private final int dx, dz;
        private final Direction front;
        private Ref<EntityStore> entity;
        private int visits;
        private long previous;

        Lens(int dx, int dz, Direction front) {
            this.dx = dx;
            this.dz = dz;
            this.front = front;
        }

        private MiningBeam.Trace trace() {
            return MiningBeam.inspect(world, x + dx, y + 1, z + dz);
        }

        private void followQuarry() {
            var ray = trace();
            if (ray == null) {
                if (at(dx, dz).working()) {
                    test.fail("a working quarry lost its beam");
                }
            } else if (ray.deposit() != previous) {
                previous = ray.deposit();
                boolean lower = ++visits == 2;
                lit(lower ? 20 : 18, lower ? 0 : 1, 7, true);
            }
        }

        private void lit(int tx, int ty, int tz, boolean area) {
            var ray = trace();
            long deposit = BlockPos.pack(x + tx, y + ty, z + tz);
            if (!test.expect(ray != null && ray.quarry() == area && ray.deposit() == deposit,
                    "beam from " + dx + ", " + dz + " reaches " + BlockPos.toString(deposit))) {
                return;
            }
            var ref = world.getEntityStore().getRefFromNetworkId(ray.networkId());
            test.expect(MiningBeam.inspectPrism(world, x + dx, y + 1, z + dz) == null
                && ref != null && ref.isValid() && (entity == null || entity.equals(ref))
                && ref.getStore().getComponent(ref, BeamComponent.getComponentType()) != null
                && ref.getStore().getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) != null,
                "the same transient network beam follows the working lens at " + dx + ", " + dz);
            entity = ref;

            var source = ray.source();
            var origin = new Vector3d(x + dx + .5, y + 1 + 22.0 / 32, z + dz + .5);
            var shift = new Vector3d(source).sub(origin);
            double travel = shift.x * front.dx + shift.z * front.dz;
            test.expect(Math.abs(shift.y) < 1e-6 && Math.abs(shift.x * front.dz - shift.z * front.dx) < 1e-6
                && travel >= 6.15 / 32 - 1e-6 && travel <= 15.0 / 32 + 1e-6, "ray starts on the moving lens axis");

            // Each fixture enters the near vertical face, including the descending shot into the quarry.
            var center = new Vector3d(x + tx + .5, y + ty + (area ? .5 : 22.0 / 32), z + tz + .5);
            var normal = new Vector3d(center).sub(ray.target());
            double depth = normal.x * front.dx + normal.z * front.dz;
            double radius = is(tx, ty, tz, ORE) ? .5 : 15.0 / 32;
            test.expect(Math.abs(depth - radius) < 1e-5 && normal.cross(new Vector3d(center).sub(source)).length() < 1e-5,
                "beam lands on the exposed ore face along the ray from the aperture");
        }

        private boolean extinguished() {
            return trace() == null && (entity == null || !entity.isValid());
        }

        private void dark(String reason) {
            test.expect(extinguished(),
                "no live beam remains at " + dx + ", " + dz + " after " + reason);
            entity = null;
        }
    }
}
