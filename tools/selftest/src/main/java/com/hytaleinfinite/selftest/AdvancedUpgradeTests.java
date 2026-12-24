package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.fluid.FluidAttachment;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.InventoryModule;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.machine.WorkArea;
import com.hytaleinfinite.circuitry.ui.FieldPage;
import com.hytaleinfinite.circuitry.ui.PulverizerPage;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Six processor types, slot-specific transfers, chamber limits and three framed field heads. */
record AdvancedUpgradeTests(SelfTest test, World world, int x, int y, int z) {
    private static final String PROCESSING = "Circuitry_Processing_Module";
    private static final String YIELD = "Circuitry_Yield_Module";
    private static final String SPLICED = "Circuitry_Spliced_Module";
    private static final String RANGE = "Circuitry_Range_Module";
    private static final String INVENTORY = "Circuitry_Inventory_Module";
    private static final String MILL = "Circuitry_Pulverizer";
    private static final String ORE = "Ore_Copper";
    private static final String DUST = "Circuitry_Dust_Copper";
    private static final String SMALL = "Circuitry_Dust_Small_Copper";
    private static final String CRYSTAL = "Circuitry_Crystal_Copper";
    private static final String CAKE = "Circuitry_Concentrate_Copper";
    private static final String BAR = "Ingredient_Bar_Copper";
    private static final String STONE = "Rock_Stone";
    private static final String DIRT = "Soil_Dirt";
    private static final String CHEST = "Furniture_Crude_Chest_Small";

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(15, this::mount);
        test.step(25, this::start);
        test.step(40, this::running);
        test.step(51, this::interrupt);
        test.step(85, this::recover);
        test.step(115, this::single);
        test.step(145, this::fields);
        test.step(158, this::lostRange);
        test.step(210, this::machines);
        test.step(225, this::load);
        test.step(250, this::breaker);
        test.step(335, this::products);
        test.step(400, this::finished);
        test.step(480, this::clear);
        return 490;
    }

    private void clear() {
        for (int dy = 2; dy >= -1; dy--) {
            for (int dx = 0; dx <= 27; dx++) {
                for (int dz = 0; dz <= 27; dz++) {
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

    private void assemble(int dx, int dz, String id) {
        put(dx, 0, dz, id);
        for (var site : Assemblies.of(world).missing(x + dx, y, z + dz)) {
            long p = site.pos();
            test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), site.part(), UP);
        }
    }

    private void border(int left, int near, int right, int far) {
        for (int dx = left; dx <= right; dx++) {
            put(dx, 0, near, WorkArea.MARKER);
            put(dx, 0, far, WorkArea.MARKER);
        }
        for (int dz = near + 1; dz < far; dz++) {
            put(left, 0, dz, WorkArea.MARKER);
            put(right, 0, dz, WorkArea.MARKER);
        }
    }

    private void build() {
        for (int dx : new int[]{2, 6, 10}) {
            put(dx, 0, 3, MILL);
        }
        assemble(14, 3, "Circuitry_Assembler");
        assemble(18, 3, "Circuitry_Grinder");
        assemble(22, 3, "Circuitry_Foundry");
        assemble(26, 3, "Circuitry_Powered_Furnace");
        for (int dx : new int[]{2, 6, 10, 14}) {
            assemble(dx, 8, PoweredMachine.CENTRIFUGE);
        }
        for (int dx : new int[]{1, 13}) {
            put(dx, 0, 8, "Circuitry_Fluid_Attachment");
        }
        assemble(20, 8, "Circuitry_Bio_Generator");
        put(24, 0, 8, "Circuitry_Tree_Cutter");
        put(3, 0, 12, FieldMachines.PLACER);
        border(1, 13, 19, 19);
        put(18, -1, 14, STONE);
        put(20, -1, 14, STONE);
        put(17, -1, 18, STONE);
        put(17, -1, 16, STONE);
        put(17, 0, 16, CHEST);
        assemble(23, 12, FieldMachines.BREAKER);
        border(21, 13, 26, 18);
        for (int dx : new int[]{22, 23}) {
            put(dx, -1, 16, DIRT);
            put(dx, 0, 16, STONE);
        }
        put(23, 1, 16, CHEST);
        put(4, 0, 21, FieldMachines.FERTILIZER);
        border(1, 22, 7, 26);
        put(6, -1, 25, "Soil_Dirt_Tilled");
        put(6, 0, 25, "Plant_Crop_Wheat_Block");
    }

    private void fit(int dx, int dy, int dz, String id, Direction support) {
        test.expect(ModulePlacement.support(world, x + dx, y + dy, z + dz, id, support) == support
            && Blocks.place(world, x + dx, y + dy, z + dz, id, ModulePlacement.rotation(support)),
            "mount " + id + " against " + support + " at " + dx + ", " + dy + ", " + dz);
    }

    private PoweredMachine machine(int dx, int dz) {
        return PoweredMachines.at(world, x + dx, y, z + dz);
    }

    private FieldMachine field(int dx, int dz) {
        return FieldMachines.at(world, x + dx, y, z + dz);
    }

    private ItemPort port(int dx, int dz) {
        return ItemLookup.find(world, x + dx, y, z + dz, EAST);
    }

    private void feed(int dx, int dz, String id, int count) {
        var port = port(dx, dz);
        test.expect(port != null && port.insert(new ItemStack(id, count), false) == count,
            "feed " + count + " " + id + " at " + dx + ", " + dz);
    }

    private static int count(PoweredMachine m, String id) {
        return m.contents().stream().filter(item -> id.equals(item.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void mount() {
        fit(1, 0, 3, SPLICED, EAST);
        fit(3, 0, 3, INVENTORY, WEST);
        for (int dx : new int[]{2, 6}) {
            fit(dx, 0, 2, PROCESSING, SOUTH);
            fit(dx, 0, 4, YIELD, NORTH);
        }
        test.expect(ModulePlacement.support(world, x + 2, y + 1, z + 3, SPLICED, DOWN) == null
            && ModulePlacement.support(world, x + 7, y, z + 3, RANGE, WEST) == null
            && ModulePlacement.support(world, x + 25, y, z + 8, RANGE, WEST) == null,
            "no upper fittings, processor range or expanded tree cutter");
        WorkArea plot = WorkArea.find(world, BlockPos.pack(x + 3, y, z + 12), SOUTH, 1, 64);
        test.expect(plot.valid() && plot.width() == 17 && plot.depth() == 5 && plot.count() == 85
            && plot.cell(0) == BlockPos.pack(x + 2, y, z + 14)
            && plot.cell(84) == BlockPos.pack(x + 18, y, z + 18), "asymmetric frame excludes every border cell");
        WorkArea rotated = WorkArea.find(world, BlockPos.pack(x, y, z + 15), EAST, 1, 64);
        test.expect(rotated.valid() && rotated.width() == 5 && rotated.depth() == 17
            && rotated.cell(0) == BlockPos.pack(x + 2, y, z + 18)
            && rotated.cell(84) == BlockPos.pack(x + 18, y, z + 14), "a rotated head traverses the same frame in its own order");
    }

    private void start() {
        var fast = machine(2, 3);
        test.expect(fast.moduleCount() == 4 && fast.moduleLimit() == 4 && fast.splicedModules() == 1
            && fast.yieldModules() == 1 && fast.processingModules() == 1 && fast.inventoryModules() == 1
            && fast.speedFactor() == 1.5f && fast.workCost() == 72, "four mounts combine five effects on a base processor");
        for (int dx : new int[]{2, 6, 10}) {
            machine(dx, 3).setEnergy(25_000);
        }
        var in = port(3, 3);
        test.expect(in != null && in.canInsert() && !in.canExtract()
            && in.insert(new ItemStack(ORE, 2), true) == 2 && fast.input().isEmpty()
            && in.insert(new ItemStack(CHEST, 1), false) == 0, "inventory mount simulates and applies the real input filter");
        feed(3, 3, ORE, 2);
        feed(6, 3, ORE, 2);
        machine(6, 3).output().setItemStackForSlot((short) 1, new ItemStack(SMALL, 97));
        feed(10, 3, ORE, 2);
        var placer = field(3, 12);
        test.expect(!placer.framed() && placer.status() == FieldMachine.Status.FRAME, "markers wait for an explicit Area selection");
        placer.cycleSize();
        placer.setEnergy(20_000);
        var fertilizer = field(4, 21);
        fertilizer.cycleSize();
        fertilizer.setEnergy(20_000);
        fertilizer.inlet().insert("Water", 250, false);
    }

    private void running() {
        var full = machine(6, 3);
        test.expect(full.status() == PoweredMachine.Status.FULL && full.getAmount() == 25_000 && count(full, ORE) == 2
            && count(full, SMALL) == 97 && count(full, DUST) == 0, "the bonus piece needs space before any input or charge is spent");
        full.output().setItemStackForSlot((short) 0, new ItemStack(DUST, 99));
        full.output().setItemStackForSlot((short) 1, new ItemStack(SMALL, 1));
        var page = PulverizerPage.open(InstrumentSnapshot.viewer(), BlockModule.getBlockEntity(world, x + 2, y, z + 3));
        if (test.expect(page != null, "open the upgraded pulverizer")) {
            var labels = InstrumentSnapshot.read(page).labels();
            test.expect("Extra".equals(labels.get("#SpeedModulesLabel")) && "Yield".equals(labels.get("#EfficiencyModulesLabel"))
                && "Ports".equals(labels.get("#CapacitorsLabel")) && "4/4 slots".equals(labels.get("#ModuleCapacity"))
                && "48 E/t".equals(labels.get("#WorkCost")), "one viewer sees the fitted upgrades and actual process cost");
        }
        test.expect("On".equals(Blocks.state(world, x + 1, y, z + 3))
            && "On".equals(Blocks.state(world, x + 2, y, z + 4)), "spliced and yield modules animate while grinding");
        fit(10, 0, 2, PROCESSING, SOUTH);
        fit(10, 0, 4, YIELD, NORTH);
        var placer = field(3, 12);
        test.expect(placer.framed() && placer.frameState() == WorkArea.State.READY && placer.getAmount() == 20_000,
            "a 17-wide plot works without a range fitting");
        placer.input().addItemStack(new ItemStack(DIRT, 2));
        fit(4, 0, 12, RANGE, WEST);
    }

    private void interrupt() {
        var placer = field(3, 12);
        var saved = FieldMachine.CODEC.decode(FieldMachine.CODEC.encode(placer, new ExtraInfo()), new ExtraInfo());
        test.expect(placer.working() && placer.extended() && placer.plotWidth() == 17 && placer.plotDepth() == 5
            && saved != null && saved.framed() && saved.progressShare() == placer.progressShare() && saved.plotWidth() == 0,
            "a paid stroke beyond the first scan window saves its progress and requires a fresh frame on load");
        var page = FieldPage.placer(InstrumentSnapshot.viewer(), world, new Vector3i(x + 3, y, z + 12));
        test.expect(page != null && "Frame  17 × 5".equals(InstrumentSnapshot.read(page).labels().get("#SizeText")),
            "the placer page shows the interior dimensions");
        put(11, 0, 19, "air");
    }

    private void recover() {
        var placer = field(3, 12);
        test.expect(placer.status() == FieldMachine.Status.FRAME && placer.getAmount() == 20_000
            && placer.input().getItemStack((short) 0).getQuantity() == 2 && is(18, 0, 14, BlockType.EMPTY_KEY),
            "breaking the far edge mid-stroke prevents contact without spending stock or power");
        put(11, 0, 19, WorkArea.MARKER);
        var fast = machine(2, 3);
        test.expect(count(fast, ORE) == 0 && count(fast, DUST) == 2 && count(fast, SMALL) == 8
            && fast.getAmount() == 22_600, "two paid copper jobs produce two dust and eight small pieces in one cycle");
        var stale = port(3, 3);
        test.expect(InventoryModule.cycle(world, x + 3, y, z + 3) != null && stale != null && !stale.canInsert()
            && stale.insert(new ItemStack(ORE, 1), false) == 0, "switching slots invalidates a previously resolved port");
        var out = port(3, 3);
        test.expect(out != null && !out.canInsert() && out.canExtract() && out.extract(64, s -> SMALL.equals(s.getItemId()), false) == null
            && out.extract(1, s -> true, true) != null && count(fast, DUST) == 2
            && out.extract(1, s -> true, false) != null && count(fast, DUST) == 1, "output one cannot leak output two or double a pull");
        InventoryModule.cycle(world, x + 3, y, z + 3);
        var module = MachineModule.at(world, x + 3, y, z + 3);
        var encoded = MachineModule.CODEC.encode(module, new ExtraInfo());
        var copy = MachineModule.CODEC.decode(encoded, new ExtraInfo());
        test.expect(copy != null && encoded.equals(MachineModule.CODEC.encode(copy.clone(), new ExtraInfo()))
            && Inspector.inspect(world, x + 3, y, z + 3).stream().anyMatch(line -> line.contains("output 2")),
            "the selected slot survives a save and clone and is visible on the Probe");
        var second = port(3, 3);
        put(3, 0, 3, "air");
        test.expect(second != null && second.extract(8, s -> true, false) == null && count(fast, SMALL) == 8,
            "a removed inventory fitting cannot extract through a stale connection");
    }

    private void single() {
        var late = machine(10, 3);
        test.expect(count(late, ORE) == 1 && count(late, DUST) == 1 && count(late, SMALL) == 3,
            "mounting modules during work does not grant an unpaid extra job or bonus piece");
    }

    private void fields() {
        var full = machine(6, 3);
        test.expect(count(full, ORE) == 1 && count(full, DUST) == 100 && count(full, SMALL) == 5
            && full.getAmount() == 22_600 && full.status() == PoweredMachine.Status.FULL,
            "one full batch commits when the optional chamber has no output room");
        var placer = field(3, 12);
        test.expect(is(18, 0, 14, DIRT) && placer.getAmount() == 19_600 && placer.input().getItemStack((short) 0).getQuantity() == 1
            && is(17, 0, 18, BlockType.EMPTY_KEY) && is(17, 0, 16, CHEST) && is(20, 0, 14, BlockType.EMPTY_KEY),
            "repairing the frame places once, preserving obstacles, blocked squares and land beyond the border");
        put(4, 0, 12, "air");
        var fertilizer = field(4, 21);
        test.expect(fertilizer.framed() && fertilizer.plotWidth() == 5 && fertilizer.plotDepth() == 3
            && fertilizer.getAmount() == 17_360 && fertilizer.inlet().amount() == 10,
            "a marked fertilizer reaches the last bed for one dose");
        var breaker = field(23, 12);
        breaker.cycleSize();
        breaker.toggleCrops();
        breaker.setEnergy(20_000);
    }

    private void lostRange() {
        var placer = field(3, 12);
        test.expect(placer.framed() && !placer.extended() && placer.frameState() == WorkArea.State.READY,
            "a standard frame keeps working when the range fitting is removed");
        put(3, 0, 13, "air");
        put(3, -1, 13, STONE);
    }

    private void machines() {
        var late = machine(10, 3);
        test.expect(count(late, ORE) == 0 && count(late, DUST) == 2 && count(late, SMALL) == 7,
            "the next full cycle earns its upgrade and consumes only the remaining ore");
        test.expect(ModulePlacement.support(world, x + 21, y, z + 8, INVENTORY, WEST) == WEST,
            "a generator's side socket can expose its fuel slot");
        for (String id : List.of(PROCESSING, YIELD, SPLICED, RANGE)) {
            test.expect(ModulePlacement.support(world, x + 21, y, z + 8, id, WEST) == null,
                "a generator's side socket refuses " + id);
        }
        fit(15, 0, 3, INVENTORY, WEST);
        fit(12, 0, 3, PROCESSING, EAST);
        fit(19, 0, 3, YIELD, WEST);
        fit(24, 0, 3, PROCESSING, WEST);
        fit(26, -1, 3, PROCESSING, UP);
        for (int dx : new int[]{2, 6, 10, 14}) {
            fit(dx + 1, 0, 8, PROCESSING, WEST);
        }
        for (int dx : new int[]{2, 14}) {
            fit(dx, 0, 7, "Circuitry_Capacitor", SOUTH);
        }
        fit(10, 0, 9, YIELD, NORTH);
    }

    private void load() {
        for (int dx : new int[]{14, 18, 22, 26}) {
            machine(dx, 3).setEnergy(50_000);
        }
        feed(15, 3, "Circuitry_Speed_Module", 1);
        InventoryModule.cycle(world, x + 15, y, z + 3);
        feed(15, 3, "Circuitry_Efficiency_Module", 1);
        var bench = machine(14, 3);
        test.expect(!ItemStack.isEmpty(bench.input().getItemStack((short) 0))
            && !ItemStack.isEmpty(bench.input().getItemStack((short) 1)), "two selected inputs feed the splicing recipe");
        feed(18, 3, ORE, 1);
        feed(22, 3, CRYSTAL, 3);
        feed(26, 3, DUST, 2);
        for (int dx : new int[]{2, 6, 10, 14}) {
            var machine = machine(dx, 8);
            machine.setEnergy(20_000);
            if (dx == 2 || dx == 14) {
                machine.toggleWashOnly();
                int water = dx == 2 ? 1_000 : 2_000;
                test.expect(FluidAttachment.at(world, x + dx - 1, y, z + 8).insert("Water", water, false) == water,
                    "supply the exact washing allowance at " + dx);
            }
            feed(dx, 8, dx == 6 ? "Rock_Shale" : CAKE, 2);
        }
    }

    private void breaker() {
        var breaker = field(23, 12);
        test.expect(breaker.framed() && breaker.plotWidth() == 4 && breaker.plotDepth() == 4
            && is(22, 0, 16, BlockType.EMPTY_KEY) && is(23, 0, 16, STONE) && is(23, 1, 16, CHEST)
            && breaker.getAmount() == 14_760 && Containers.stacks(breaker.output()).size() == 1,
            "the framed breaker starts immediately in front of its controller and leaves a chest's supporting stone intact");
        var placer = field(3, 12);
        test.expect(placer.framed() && placer.status() == FieldMachine.Status.FRAME && is(3, 0, 13, BlockType.EMPTY_KEY)
            && placer.getAmount() == 19_600, "a missing anchor never silently enables a smaller plot");
        placer.cycleSize();
    }

    private void products() {
        var bench = machine(14, 3);
        test.expect(bench.input().isEmpty() && count(bench, SPLICED) == 1 && bench.getAmount() == 50_000 - 64 * 192,
            "a single speed and efficiency pair pays for one spliced module even in a two-batch assembler");
        var mill = machine(18, 3);
        test.expect(count(mill, CAKE) == 1 && count(mill, "Circuitry_Concentrate_Small_Copper") == 6
            && count(mill, "Circuitry_Concentrate_Small_Gold") == 6, "grinder yield doubles both fines without doubling the primary metal");
        var foundry = machine(22, 3);
        test.expect(count(foundry, CRYSTAL) == 1 && count(foundry, BAR) == 3,
            "a partial set of inputs cannot pay for another foundry job");
        var oil = machine(6, 8);
        var outlet = oil.fluidPort(DOWN);
        test.expect(oil.input().isEmpty() && count(oil, "Soil_Gravel") == 2 && outlet != null
            && outlet.extract("CrudeOil", 1_000, false) == 500 && outlet.amount() == 0,
            "parallel separation pays for two solid and liquid outputs");
        var dry = machine(10, 8);
        test.expect(dry.input().isEmpty() && count(dry, CRYSTAL) == 2 && count(dry, "Circuitry_Dust_Small_Gold") == 8,
            "dry separation recovers an extra fine fraction per paid charge");
        test.expect(!field(3, 12).framed() && is(3, 0, 13, DIRT) && field(3, 12).getAmount() == 19_200,
            "explicitly leaving frame mode restores the original one-square plot");
    }

    private void finished() {
        var furnace = machine(26, 3);
        test.expect(furnace.input().isEmpty() && count(furnace, BAR) == 2 && furnace.getAmount() == 10_000 - 100 * 48,
            "the furnace's underside processing module smelts two dust for one upgraded cycle");
        for (int dx : new int[]{2, 14}) {
            var wet = machine(dx, 8);
            int jobs = dx == 2 ? 1 : 2;
            test.expect(count(wet, CAKE) == 2 - jobs && count(wet, CRYSTAL) == 2 * jobs
                && FluidAttachment.at(world, x + dx - 1, y, z + 8).amount() == 0 && wet.getAmount() == 20_000 - 75 * 96,
                "washing consumes exactly one bucket per completed job at " + dx);
        }
    }
}
