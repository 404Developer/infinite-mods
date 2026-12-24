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
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.mining.MiningBeam;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachine.Status;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.Prospector;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.transmission.LinkTool;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import java.util.HashSet;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.mining.MiningMachine.laserCost;

/** One bed, two straight lenses and a marked quarry. The first two fixtures also drive the F pages. */
record MiningTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String NODE = "Circuitry_Resource_Node_";
    private static final String COBBLE = "Rock_Stone_Cobble";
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
        for (int i = 1; i <= 8; i++) test.step(t + i, () -> charge(4, 5, 1024));
        test.step(t + 10, () -> charge(4, 5, 20_000 - 9 * 1024));
        test.step(t + 12, () -> test.expect(at(4, 5).progressShare() == .95f && at(4, 5).getAmount() == 544,
            "a burst of power advances ten paid drill steps without waiting another half-second"));
        test.step(t + 7, this::running);
        test.step(t + 16, () -> put(4, 1, 6, "Signals_Constant"));
        test.step(t + 24, this::paused);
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
        int resources = new DrillResourceTests(test, world, x + 4, y, z + 4).schedule(end + 1);
        return Math.max(shapes, resources);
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
            for (int b = 7; b <= 10; b++) {
                if ((a == 17 || a == 21 || b == 7 || b == 10) && !(a == 19 && b == 10)) {
                    put(a, 1, b, WorkArea.MARKER);
                }
            }
        }
        put(18, 0, 8, "Ore_Gold_Stone");
        put(19, 0, 8, ORE);
        put(20, 0, 8, "Ore_Cobalt_Shale");
        put(19, 0, 11, NODE + "Gold"); // Outside the marked plot.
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
        put(11, 1, 6, FRAME);
        put(19, 1, 6, FRAME);
        put(5, 1, 16, FRAME);
    }

    private void sealed() {
        test.expect(EnergyLookup.find(world, x + 4, y + 1, z + 5, UP) == null
            && ItemLookup.find(world, x + 11, y + 1, z + 6, DOWN) == null,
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
        test.expect(at(3, 3) == at(4, 5) && at(11, 6) == at(11, 5) && at(5, 16) == at(4, 16),
            "angled and stacked cores share their controller");
        for (int dx : new int[]{4, 11, 19}) {
            var machine = at(dx, 5);
            var power = EnergyLookup.find(world, x + dx, y + 1, z + 5, EAST);
            var output = ItemLookup.find(world, x + dx, y + 1, z + (dx == 4 ? 4 : 6), DOWN);
            int max = dx == 4 ? 20_000 : 1024;
            test.expect(machine != null && power != null && power.insert(Long.MAX_VALUE, true) == max
                && power.getAmount() == 0 && !power.canExtract() && power.extract(1, false) == 0,
                "charge limit, simulation and isolation on mining rig " + dx);
            test.expect(output != null && output.canExtract() && !output.canInsert()
                && output.insert(new ItemStack(ORE), false) == 0
                && ItemLookup.find(world, x + dx, y + 1, z + 5, EAST) == null
                && ItemLookup.find(world, x + dx, y + 1, z + 5, UP) == null, "bottom-only tray on mining rig " + dx);
        }
        test.expect(BlockSides.nextEnergy(world, x + 11, y + 1, z + 6, EAST) == SideMode.OFF
            && EnergyLookup.find(world, x + 11, y + 1, z + 5, EAST) == null
            && BlockSides.nextEnergy(world, x + 11, y + 1, z + 5, EAST) == SideMode.IMPORT,
            "controller and rear core share the same energy side settings");
    }

    private void charge(int dx, int dz, int energy) {
        var source = EnergyLookup.find(world, x + dx, y + 1, z + dz, EAST);
        test.expect(source != null && source.insert(energy, false) == energy, "deliver " + energy + " E at " + dx + ", " + dz);
    }

    private void charge() {
        put(11, 1, 8, COBBLE);
        put(11, 1, 12, NODE + "Copper");
        charge(4, 5, 1024);
        for (int[] rig : budgets()) fund(rig[0], rig[1], rig[2]);
        test.expect(at(11, 5).insert(1, false) == 0, "laser input limit is shared by every face in one tick");
    }

    /** An empty box is a valid cut. An occupied one must obstruct the beam without losing its contents. */
    private void chestCargo(int dx, int dz, boolean stock) {
        var port = ItemLookup.find(world, x + dx, y + 1, z + dz, UP);
        var item = new ItemStack("Ore_Silver", 2);
        test.expect(port != null && (stock ? port.insert(item, false) == 2
                : item.equals(port.extract(64, s -> true, false))),
            (stock ? "fill" : "recover both pieces of silver from") + " the laser obstruction at " + dx + ", " + dz);
    }

    /** Price the source cells, including the ore that sits behind the chest. */
    private static int[][] budgets() {
        return new int[][] {
            {11, 5, laserCost(COBBLE) + laserCost(NODE + "Copper")},
            {19, 5, laserCost("Ore_Gold_Stone") + laserCost(ORE) + laserCost("Ore_Cobalt_Shale")},
            {4, 16, laserCost("Ore_Copper_Stone")}
        };
    }

    private void fund(int dx, int dz, int remaining) {
        int input = Math.min(1024, remaining);
        charge(dx, dz, input);
        if (remaining > input) test.later(1, () -> fund(dx, dz, remaining - input));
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
        var drill = at(4, 5);
        var saved = restore(drill);
        var signal = SignalReadings.read(world, x + 4, y + 1, z + 4, SignalReadings.Kind.ACTIVITY);
        test.expect(drill.working() && drill.progressShare() > 0 && drill.inPerTick() > 0 && drill.usedPerTick() > 0
            && drill.target().equals("Iron") && signal != null && signal.level() == 15
            && "Working".equals(Blocks.state(world, x + 4, y + 1, z + 5))
            && Inspector.inspect(world, x + 4, y + 1, z + 5).stream().anyMatch(s -> s.contains("Drilling")),
            "Probe, activity, rates and animation agree on the working drill");
        test.expect(saved.getAmount() == drill.getAmount() && saved.kind() == drill.kind() && saved.target().equals(drill.target())
            && saved.progressShare() == drill.progressShare() && saved.outputSlots() == drill.outputSlots(),
            "saved drill work stays with its deposit");
        var laser = at(11, 5);
        test.expect(laser.inPerTick() > 0 && laser.usedPerTick() == 0 && !laser.running(),
            "a powered laser reports received energy without starting an operation");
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
    }

    private void products() {
        var drill = at(4, 5);
        test.expect(drill.status() == Status.NO_ENERGY && drill.getAmount() == 544 && drill.progressShare() == .95f
            && drill.output().isEmpty(), "a full charge buys 19 of 20 steps and no early ore");
        charge(4, 5, 480);
    }

    private void ore() {
        var drill = at(4, 5);
        test.expect(count(drill, "Ore_Iron") == 1 && drill.getAmount() == 0 && is(4, 0, 4, NODE + "Iron"),
            "exactly 20,480 E produces one iron ore");
        charge(4, 5, 4096);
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
        for (int[] rig : budgets()) {
            var lens = at(rig[0], rig[1]);
            test.expect(!lens.running() && !lens.working() && lens.progressShare() == 0 && lens.getAmount() == rig[2]
                && lens.output().isEmpty() && MiningBeam.inspect(world, x + rig[0], y + 1, z + rig[1]) == null,
                "power alone cannot authorize a laser at " + rig[0] + ", " + rig[1]);
        }
        test.expect(is(11, 1, 8, COBBLE) && is(11, 1, 10, NODE + "Copper") && is(6, 1, 16, CHEST),
            "a charged laser waits for its operator without changing the world");
    }

    private boolean empty(int dx, int dy, int dz) {
        return Blocks.type(world, x + dx, y + dy, z + dz) == BlockType.EMPTY;
    }

    private void legacySave(MiningMachine laser) {
        var data = MiningMachine.CODEC.encode(laser, new ExtraInfo()).asDocument();
        data.remove("VoidProducts");
        data.getDocument("Plot").remove("Run");
        data.put("Metal", new BsonString("Copper"));
        data.put("Steps", new BsonInt32(7));
        var old = MiningMachine.CODEC.decode(data, new ExtraInfo());
        test.expect(old.kind() == MiningMachine.Kind.LASER && !old.running() && old.progressShare() == 0
            && old.getAmount() == laser.getAmount() && old.voidList().isEmpty() && count(old, COBBLE) == 1
            && count(old, "Ore_Copper") == 1, "a past sampling cycle restores its goods and charge without permission to break blocks");
    }

    private int ticks(String block) {
        return Math.ceilDiv(Math.ceilDiv(laserCost(block), 128) * world.getTps(), 20);
    }

    private void checkPrice(int dx, int dz, String source) {
        float hardness = BlockBreaking.hardness(world, x + dx, y + 1, z + dz);
        int expected = Math.clamp((int) (1024 * Math.sqrt(hardness)), 1, 20_000);
        test.expect(hardness >= 0 && is(dx, 1, dz, source) && laserCost(source) == expected,
            "the actual hardness of " + source + " sets its price of " + expected + " E");
    }

    private boolean configure(PretendPlayer visitor, int dx, int dz, QuarryWork.Action action) {
        return QuarryWork.configure(world, x + dx, y + 1, z + dz, visitor.ref(), action);
    }

    private void start(PretendPlayer visitor, int dx, int dz) {
        visitor.stand(x + dx - 1.5, y + 1, z + dz - 1.5);
        test.expect(configure(visitor, dx, dz, QuarryWork.Action.START) && at(dx, dz).running(),
            "authorize mining at " + dx + ", " + dz);
    }

    /** Exercise the actual console first. Only the drill is allowed to work before a player arrives. */
    void use(PretendPlayer visitor, Runnable then) {
        new LinkMarkTests(test, world, visitor, BlockPos.pack(x + 11, y + 1, z + 8))
            .dispatch(() -> aim(visitor, () -> straight(visitor, then)));
    }

    void aim(PretendPlayer visitor, Runnable then) {
        var laser = at(11, 5);
        long reserve = laser.getAmount();
        var player = visitor.ref().getUuid();
        long controller = BlockPos.pack(x + 11, y + 1, z + 5);
        long target = BlockPos.pack(x + 14, y + 2, z + 8);
        String first = "Rock_Salt", next = "Wood_Oak_Trunk";
        put(14, 2, 8, first);
        put(17, 2, 11, COBBLE);
        put(17, 3, 11, next);
        new LinkMarkTests(test, world, visitor, controller).lasers(target, BlockPos.pack(x + 4, y + 1, z + 16),
            BlockPos.pack(x + 19, y + 1, z + 5));
        visitor.stand(x + 11.5, y + 1, z + 2.5);
        test.expect(LinkTool.use(world, player, controller, false) == LinkTool.Result.LENS
            && LinkTool.use(world, player, BlockPos.offset(controller, 129, 0, 0), false) == LinkTool.Result.BLOCKED
            && laser.aim() == 0, "the Link Tool rejects a remote target without changing aim");
        test.expect(LinkTool.use(world, player, controller, false) == LinkTool.Result.LENS
            && LinkTool.use(world, player, target, false) == LinkTool.Result.AIMED
            && laser.aim() == BlockPos.pack(3, 1, 3) && restore(laser).aim() == laser.aim() && !laser.running(),
            "a diagonal direction survives reload and the Link Tool never starts the laser");
        laser.setEnergy(laserCost(first) + laserCost(next));
        start(visitor, 11, 5);
        test.expect(LinkTool.use(world, player, controller, true) == LinkTool.Result.BLOCKED,
            "an active run cannot be redirected");
        visitor.stand(x - 64.5, y + 1, z + 2.5);
        test.later(ticks(first) + ticks(next) + 12, () -> {
            test.expect(empty(14, 2, 8) && empty(17, 3, 11) && count(laser, first) == 1 && count(laser, next) == 1
                && laser.getAmount() == 0 && is(11, 1, 8, COBBLE),
                "an owner beyond 64 blocks can mine along the saved line through salt and timber, status " + laser.status());
            visitor.stand(x + 11.5, y + 1, z + 2.5);
            if (laser.running()) configure(visitor, 11, 5, QuarryWork.Action.STOP);
            test.expect(LinkTool.use(world, player, controller, true) == LinkTool.Result.RESET && laser.aim() == 0,
                "crouch with the Link Tool to restore straight mining");
            laser.output().clear();
            laser.setEnergy(reserve);
            put(17, 2, 11, "air");
            test.later(5, () -> transmit(visitor, reserve, then));
        });
    }

    private void transmit(PretendPlayer visitor, long reserve, Runnable then) {
        var laser = at(11, 5);
        var player = visitor.ref().getUuid();
        long controller = BlockPos.pack(x + 11, y + 1, z + 5);
        long target = BlockPos.pack(x + 14, y + 2, z + 8);
        put(14, 2, 8, "Circuitry_High_Capacity_Battery");
        test.later(6, () -> {
            laser.setEnergy(4096);
            test.expect(LinkTool.use(world, player, controller, false) == LinkTool.Result.LENS
                && LinkTool.use(world, player, target, false) == LinkTool.Result.AIMED,
                "aim the laser at a power receiver");
            start(visitor, 11, 5);
            test.later(20, () -> {
                var battery = com.hytaleinfinite.circuitry.energy.Batteries.at(world, x + 14, y + 2, z + 8);
                test.expect(battery != null && battery.getAmount() == 4096 && laser.getAmount() == 0
                    && laser.output().isEmpty(), "laser charges a receiver without breaking the target");
                put(14, 2, 8, "Rock_Salt");
                laser.setEnergy(4096);
                test.later(15, () -> {
                    test.expect(is(14, 2, 8, "Rock_Salt") && laser.getAmount() == 4096,
                        "a lost receiver does not turn an optical link into a mining run");
                    if (laser.running()) configure(visitor, 11, 5, QuarryWork.Action.STOP);
                    LinkTool.use(world, player, controller, true);
                    put(14, 2, 8, "air");
                    laser.setEnergy(reserve);
                    test.later(6, then);
                });
            });
        });
    }

    private void straight(PretendPlayer visitor, Runnable then) {
        var south = at(11, 5);
        checkPrice(11, 8, COBBLE);
        checkPrice(11, 10, NODE + "Copper");
        checkPrice(10, 16, ORE);
        int budget = laserCost(COBBLE) + laserCost(NODE + "Copper");
        put(11, 1, 14, COBBLE);
        put(12, 1, 16, COBBLE);
        visitor.stand(x + 11.5, y + 1, z + 2.5);
        test.expect(!configure(visitor, 4, 16, QuarryWork.Action.START) && !at(4, 16).running(),
            "a distant operator cannot start another laser");
        var page = MiningPage.laser(visitor.ref(), world, new Vector3i(x + 11, y + 1, z + 6));
        if (!test.expect(page != null, "open the straight laser from its rear core")) {
            clear();
            then.run();
            return;
        }
        visitor.open(page);
        test.later(3, () -> {
            test.expect(visitor.hasPage() && !south.running() && south.voidList().isEmpty(),
                "opening the console neither starts mining nor discards any materials");
            test.expect(visitor.seen().contains("#Excavate") && !visitor.seen().contains("#Stop")
                && visitor.text("Advisory").contains("removes blocks"),
                "the operator sees the warning about removing real blocks before pressing Start");
            visitor.click("Excavate");
        });
        test.later(8, () -> {
            var saved = restore(south);
            test.expect(south.running() && !south.locked() && south.working() && south.progressShare() > 0
                && visitor.seen().contains("#Stop") && !visitor.seen().contains("#Excavate")
                && south.cost() == laserCost(COBBLE) && south.getAmount() == budget && COBBLE.equals(south.target()) && is(11, 1, 8, COBBLE),
                "Start works without markers and reserves the first payment until the block breaks");
            test.expect(saved.running() && saved.getAmount() == budget && saved.output().isEmpty()
                && saved.kind() == south.kind() && saved.outputSlots() == south.outputSlots()
                && saved.progressShare() == 0 && !south.clone().running(),
                "a loaded laser retains the approved job, charge and tray while a clone cannot run");
            visitor.click("Stop");
        });
        test.later(12, () -> {
            test.expect(!south.running() && !south.working() && MiningBeam.inspect(world, x + 11, y + 1, z + 5) == null,
                "Stop closes the working beam immediately");
            visitor.click("Stop");
        });
        test.later(20, () -> {
            test.expect(!south.running() && south.getAmount() == budget && south.output().isEmpty()
                && is(11, 1, 8, COBBLE), "a repeated Stop cannot restart mining or spend the reserved charge");
            visitor.click("Excavate");
        });
        test.later(23, () -> {
            test.expect(south.running() && !south.quarry(), "the console can restart straight mining");
            visitor.dismiss();
        });
        test.later(25, () -> mine(visitor, then));
    }

    private void mine(PretendPlayer visitor, Runnable then) {
        var straight = new Lens(11, 5, SOUTH);
        var turned = new Lens(4, 16, EAST);
        var south = at(11, 5);
        var east = at(4, 16);
        var quarry = at(19, 5);
        int copper = laserCost(NODE + "Copper");
        int eastCopper = laserCost("Ore_Copper_Stone");
        int plotBudget = laserCost("Ore_Gold_Stone") + laserCost(ORE) + laserCost("Ore_Cobalt_Shale");
        int first = ticks(COBBLE);
        int second = first + ticks(NODE + "Copper") + 3;
        int eastPaid = 30 + ticks("Ore_Copper_Stone");
        int done = Math.max(Math.max(eastPaid + ticks(ORE), second + 6 + ticks(NODE + "Gold")),
            ticks("Ore_Gold_Stone") + ticks(ORE) + ticks("Ore_Cobalt_Shale")) + 22;
        straight.lit(11, 8, false);
        var before = straight.trace();
        var activity = SignalReadings.read(world, x + 11, y + 1, z + 6, SignalReadings.Kind.ACTIVITY);
        test.expect(south.working() && activity != null && activity.level() == 15
            && "Working".equals(Blocks.state(world, x + 11, y + 1, z + 5))
            && Inspector.inspect(world, x + 11, y + 1, z + 5).stream().anyMatch(line -> line.contains("Mining · ")),
            "Probe, animation and activity output agree on the first straight block");

        visitor.stand(x + 19.5, y + 1, z + 2.5);
        var area = WorkArea.find(world, BlockPos.pack(x + 19, y + 1, z + 5), SOUTH, 2, 16);
        test.expect(area.present() && !area.valid() && !configure(visitor, 19, 5, QuarryWork.Action.START)
            && !quarry.running() && quarry.getAmount() == plotBudget && quarry.output().isEmpty(),
            "an incomplete perimeter cannot accidentally start a straight cut");
        put(19, 1, 10, WorkArea.MARKER);
        test.expect(quarry.toggleVoid(COBBLE) && quarry.toggleVoid("Rock_Shale_Cobble"),
            "filter both host rocks so the three trays can hold all three ore types");
        start(visitor, 19, 5);
        var locked = restore(quarry);
        test.expect(quarry.locked() && locked.locked() && locked.running()
            && locked.width() == 3 && locked.length() == 2 && locked.depth() == 3,
            "Start locks the whole plot and persists the approved dimensions");
        chestCargo(6, 16, true);
        start(visitor, 4, 16);

        var visits = new HashSet<Long>();
        for (int i = 1; i < done; i++) {
            test.later(i, () -> {
                var mirror = MiningBeam.inspectPrism(world, x + 19, y + 1, z + 5);
                if (mirror != null && mirror.down() != null) visits.add(mirror.down().deposit());
            });
        }
        test.later(7, () -> {
            test.expect(east.status() == Status.BLOCKED && !east.running() && east.getAmount() == eastCopper && east.output().isEmpty()
                && is(6, 1, 16, CHEST) && is(8, 1, 16, "Ore_Copper_Stone"),
                "an occupied chest stops the east lens without damage, payment or extracting beyond it");
            turned.dark("the chest blocked it");
            for (short slot = 0; slot < east.outputSlots(); slot++) {
                east.output().setItemStackForSlot(slot, new ItemStack("Rock_Stone"), false);
            }
            chestCargo(6, 16, false);
            put(6, 1, 16, "air");
            start(visitor, 4, 16);
        });
        test.later(first - 1, () -> {
            straight.lit(11, 10, true);
            var after = straight.trace();
            test.expect(before != null && after != null && after.source().z > before.source().z,
                "one advancing light moves with the lens on to the next exposed face");
            test.expect(empty(11, 1, 8) && is(11, 1, 10, NODE + "Copper") && count(south, COBBLE) == 1
                && south.getAmount() == copper && south.usedPerTick() > 0 && south.cost() == copper,
                "ordinary cobble is removed first and pays for exactly one operation");
        });
        test.later(19, () -> {
            test.expect(east.status() == Status.FULL && east.running() && east.getAmount() == eastCopper && is(8, 1, 16, "Ore_Copper_Stone"),
                "a full tray blocks physical extraction without spending energy");
            turned.dark("the tray filled");
            var port = ItemLookup.find(world, x + 5, y + 1, z + 16, DOWN);
            for (int i = 0; i < east.outputSlots(); i++) {
                test.expect(port != null && port.extract(1, s -> true, false) != null,
                    "unload slot " + i + " through the turned rear core");
            }
            test.when(() -> turned.trace() != null, 12, () -> turned.lit(8, 16, false));
        });
        test.later(second, () -> {
            var signal = SignalReadings.read(world, x + 11, y + 1, z + 6, SignalReadings.Kind.ITEMS);
            var saved = restore(south);
            test.expect(south.status() == Status.NO_ENERGY && south.running() && south.getAmount() == 0 && south.cost() == copper
                && count(south, "Ore_Copper") == 1
                && count(saved, COBBLE) == 1 && count(saved, "Ore_Copper") == 1
                && empty(11, 1, 10) && is(11, 1, 12, NODE + "Copper") && signal != null && signal.level() > 0,
                "exactly the two source prices buy the cobble and first node, leaving the next node untouched");
            straight.dark("the last full payment was spent");
            south.setEnergy(copper - 1);
            legacySave(south);
        });
        test.later(second + 3, () -> {
            test.expect(south.status() == Status.NO_ENERGY && south.progressShare() == 0 && south.getAmount() == copper - 1
                && straight.extinguished(), "one E short leaves the next target untouched with no paid progress");
            charge(11, 5, 1);
        });
        test.later(second + 7, () -> {
            test.expect(south.progressShare() > 0 && south.getAmount() == copper, "a new node starts its own cycle");
            put(11, 1, 12, NODE + "Gold");
        });
        test.later(second + ticks(NODE + "Gold") + 4, () -> {
            test.expect(south.working() && (NODE + "Gold").equals(south.target()) && south.getAmount() == copper
                && is(11, 1, 12, NODE + "Gold") && count(south, "Ore_Gold") == 0,
                "a replacement node cannot inherit the previous node's progress");
        });
        test.later(eastPaid, () -> {
            test.expect(east.getAmount() == 0 && east.cost() == laserCost(ORE)
                && empty(8, 1, 16) && count(east, "Ore_Copper") == 1
                && is(10, 1, 16, ORE), "a rotated laser can break isolated ore before a seam");
            turned.dark("the first eastward block was paid for");
            east.setEnergy(laserCost(ORE));
        });
        test.later(eastPaid + 5, () -> turned.lit(10, 16, false));
        test.later(done, () -> {
            var saved = restore(quarry);
            test.expect(saved.voids(COBBLE) && saved.voids("Rock_Shale_Cobble")
                && count(saved, COBBLE) == 0 && count(saved, "Rock_Shale_Cobble") == 0,
                "void only the selected secondary products on a real multi-drop harvest");
            test.expect(saved.locked() && !saved.running() && saved.getAmount() == 0 && count(saved, "Ore_Gold") == 1
                && count(saved, "Ore_Cobalt") == 1 && count(saved, "Ore_Iron") == 1
                && empty(18, 0, 8) && empty(19, 0, 8) && empty(20, 0, 8)
                && is(19, 1, 10, WorkArea.MARKER) && is(19, 0, 11, NODE + "Gold"),
                "three paid quarry blocks leave the perimeter and outside deposit intact");
            test.expect(visits.size() == 3 && visits.contains(BlockPos.pack(x + 18, y, z + 8))
                && visits.contains(BlockPos.pack(x + 19, y, z + 8)) && visits.contains(BlockPos.pack(x + 20, y, z + 8))
                && MiningBeam.inspectPrism(world, x + 19, y + 1, z + 5) == null
                && MiningBeam.inspect(world, x + 19, y + 1, z + 5) == null,
                "all three quarry shafts lit before the last charge ran out, saw " + visits.size());
            test.expect(empty(10, 1, 16) && count(east, "Ore_Iron") == 1 && east.getAmount() == 0
                && is(10, 0, 16, ORE) && is(10, 1, 17, ORE),
                "an eastward shot removes only the aligned seam block");
            test.expect(empty(11, 1, 12) && count(south, "Ore_Gold") == 1 && count(south, "Ore_Copper") == 1
                && south.getAmount() == 0, "exactly one replacement ore reaches the tray after a full new cycle");
            shutdown(visitor, straight, turned, then);
        });
    }

    /** Check interruption only on fresh targets. Nothing removed in the first run should grow back. */
    private void shutdown(PretendPlayer visitor, Lens straight, Lens turned, Runnable then) {
        var south = at(11, 5);
        var east = at(4, 16);
        var quarry = at(19, 5);
        straight.dark("the replacement node was paid for");
        turned.dark("the east lens ran out of energy");
        var tray = ItemLookup.find(world, x + 5, y + 1, z + 16, DOWN);
        var stone = tray == null ? null : tray.extract(64, stack -> COBBLE.equals(stack.getItemId()), false);
        test.expect(stone != null && stone.getQuantity() == 2 && tray.extract(1, stack -> true, false) != null
            && tray.extract(1, stack -> true, false) != null && east.output().isEmpty(),
            "empty both ores and both pieces of host rock from the east lens before removal");
        south.output().clear();
        put(8, 1, 16, COBBLE);
        put(11, 1, 10, ORE);
        put(11, 0, 7, "Rock_Stone");
        int reserve = Math.max(laserCost(ORE), laserCost(NODE + "Copper"));
        east.setEnergy(laserCost(COBBLE));
        south.setEnergy(reserve);
        charge(19, 5, 1024);
        test.expect(east.running() && south.running() && !quarry.running() && quarry.status() == Status.COMPLETE,
            "empty batteries retain live targets while finishing the last plot cell stops the quarry");
        test.later(5, () -> {
            turned.lit(8, 16, false);
            straight.lit(11, 10, false);
            put(4, 1, 16, "air");
            put(12, 1, 5, "Signals_Constant");
        });
        test.later(6, () -> test.expect(looseFrame(5, 1, 16) && turned.extinguished() && is(8, 1, 16, COBBLE),
            "removing the east controller releases its frame and beam immediately without breaking the target"));
        test.later(12, () -> {
            turned.dark("the controller was removed");
            test.expect(quarry.status() == Status.COMPLETE && !quarry.running() && quarry.getAmount() == 1024
                && is(19, 0, 11, NODE + "Gold")
                && MiningBeam.inspectPrism(world, x + 19, y + 1, z + 5) == null,
                "an empty plot cannot consume power or mine beyond the locked border");
            test.expect(south.status() == Status.PAUSED && south.running() && south.getAmount() == reserve
                && south.output().isEmpty() && is(11, 1, 10, ORE),
                "the signal pauses an authorized operation without consuming the block or its payment");
            straight.dark("the signal paused extraction");
            put(12, 1, 5, "air");
            test.when(() -> straight.trace() != null, 6, () -> {
                straight.lit(11, 10, false);
                put(11, 1, 7, CHEST);
                chestCargo(11, 7, true);
            });
        });
        test.later(21, () -> {
            test.expect(south.status() == Status.BLOCKED && !south.running()
                && is(11, 1, 7, CHEST) && is(11, 1, 10, ORE)
                && south.getAmount() == reserve && south.output().isEmpty(), "a newly placed occupied container stops a live shot");
            straight.dark("the container interrupted extraction");
            chestCargo(11, 7, false);
            put(11, 1, 7, "air");
            start(visitor, 11, 5);
        });
        test.later(26, () -> {
            straight.lit(11, 10, false);
            put(11, 1, 8, NODE + "Copper");
        });
        test.later(29, () -> {
            straight.lit(11, 8, true);
            put(11, 1, 8, "air");
        });
        test.later(32, () -> {
            straight.lit(11, 10, false);
            put(11, 1, 6, "air");
        });
        test.later(33, () -> test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 11, y + 1, z + 5))
            && !Assemblies.isReady(world, x + 11, y + 1, z + 5) && straight.extinguished(),
            "the laser loses its working model and beam together when the rear core breaks"));
        test.later(38, () -> {
            straight.dark("the rear core was removed");
            test.expect(is(11, 1, 10, ORE) && south.output().isEmpty() && south.getAmount() == reserve,
                "a nearer target and an interrupted shot cannot duplicate ore or consume partial payments");
            quarry.output().clear();
            at(4, 5).output().clear();
            clear();
            then.run();
        });
    }

    private final class Lens {
        private final int dx, dz;
        private final Direction front;
        private Ref<EntityStore> entity;

        Lens(int dx, int dz, Direction front) {
            this.dx = dx;
            this.dz = dz;
            this.front = front;
        }

        private MiningBeam.Trace trace() {
            return MiningBeam.inspect(world, x + dx, y + 1, z + dz);
        }

        private void lit(int tx, int tz, boolean node) {
            var ray = trace();
            long deposit = BlockPos.pack(x + tx, y + 1, z + tz);
            if (!test.expect(ray != null && !ray.quarry() && ray.deposit() == deposit,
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
                && travel >= 1 + 6.15 / 32 - 1e-6 && travel <= 1 + 15.0 / 32 + 1e-6, "ray starts on the moving lens axis");

            var center = new Vector3d(x + tx + .5, y + 1 + 22.0 / 32, z + tz + .5);
            var normal = new Vector3d(center).sub(ray.target());
            double depth = normal.x * front.dx + normal.z * front.dz;
            double radius = node ? 15.0 / 32 : .5;
            test.expect(Math.abs(depth - radius) < 1e-5 && normal.cross(new Vector3d(center).sub(source)).length() < 1e-5,
                "beam lands on the exposed block face along the ray from the aperture");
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
