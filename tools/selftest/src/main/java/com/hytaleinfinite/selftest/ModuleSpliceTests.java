package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.machine.ControlMode;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.HarvestCrops;
import com.hytaleinfinite.circuitry.machine.InventoryModule;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.ui.ModuleControlPage;
import com.hytaleinfinite.circuitry.ui.PulverizerPage;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.machine.PoweredMachine.Status;

/** Follow the articles from their first solder joint through a paid, pulse-controlled grinding job. */
record ModuleSpliceTests(SelfTest test, World world, int x, int y, int z) {
    private static final String CONTROL = ModuleControlPage.ID;
    private static final String MILL = PulverizerPage.ID;
    private static final String BENCH = "Circuitry_Assembler";
    private static final String MASTER = "Circuitry_Mastery_Module";
    private static final String DRIVE = "Circuitry_Drive_Module";
    private static final String DYNAMO = "Circuitry_Dynamo_Module";
    private static final String INVENTORY = "Circuitry_Inventory_Module";
    private static final String SPEED = "Circuitry_Speed_Module";
    private static final String ARRAY = "Circuitry_Logic_Array";
    private static final String MATRIX = "Circuitry_Prism_Matrix";
    private static final String MIRROR = "Circuitry_Ingot_Mirror_Alloy";
    private static final String IRRIGATION = "Circuitry_Irrigation_Module";
    private static final String CULTIVATION = "Circuitry_Cultivation_Module";
    private static final String ORE = "Ore_Copper";
    private static final String SMALL = "Circuitry_Dust_Small_Copper";
    private static final String CONCENTRATE = "Circuitry_Concentrate_Copper";
    private static final String STONE = "Rock_Stone";

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(12, this::assemble);
        test.step(20, this::meters);
        test.step(27, this::firstPulse);
        test.step(33, () -> flip(4, 4));
        test.step(39, () -> flip(4, 4));
        test.step(45, this::queued);
        test.step(130, () -> test.expect(module(5, 4).pulses() == 1 && count(machine(6, 4), ORE) == 2,
            "one paid cycle leaves the second edge pending"));
        test.step(205, this::rack);
        test.step(214, this::supply);
        test.step(235, this::join);
        test.step(251, this::running);
        test.step(300, this::pair);
        test.step(390, this::trio);
        test.step(400, this::lastMatrix);
        test.step(535, this::install);
        test.step(543, this::operate);
        test.step(607, this::products);
        test.step(618, this::removed);
        // Keep the empty meter and its nearby lamp for the visitor.
        return 620;
    }

    private void clear() {
        for (int dy = 2; dy >= -1; dy--) {
            for (int dx = 1; dx <= 20; dx++) {
                for (int dz = 2; dz <= 26; dz++) {
                    if (!Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + dz))) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                }
            }
        }
    }

    private void put(int dx, int dy, int dz, String id) {
        test.place(x + dx, y + dy, z + dz, id, UP);
    }

    private void build() {
        put(6, 0, 4, MILL);
        put(14, 0, 4, MILL);
        put(15, 0, 10, MILL);
        put(15, 0, 15, PoweredMachine.CENTRIFUGE);
        for (int dz : new int[]{10, 15}) {
            test.expect(Blocks.place(world, x + 6, y, z + dz, BENCH, RotationTuple.NONE), "place west-frame Assembler");
        }
        put(7, 0, 10, "Circuitry_Battery");
        put(13, 0, 15, "Circuitry_Fluid_Tank");
        put(4, -1, 4, STONE);
        put(4, 0, 4, "Signals_Lever");
        put(13, -1, 10, STONE);
        put(13, 0, 10, "Signals_Lever");
        put(12, -1, 4, STONE);
        put(12, 0, 4, "Signals_Lamp");
        put(13, 0, 5, "Signals_Lamp");
        put(3, 0, 21, FieldMachines.BREAKER);
        put(17, 0, 21, FieldMachines.FERTILIZER);
        put(15, 0, 21, "Circuitry_Fluid_Tank");
        for (int dx = 1; dx <= 19; dx++) {
            for (int dz = 22; dz <= 26; dz++) {
                if (dx == 1 || dx == 19 || dz == 22 || dz == 26) {
                    put(dx, 0, dz, "Circuitry_Area_Marker");
                }
            }
        }
    }

    private void assemble() {
        for (int[] site : new int[][]{{6, 10}, {6, 15}, {15, 15}, {3, 21}, {17, 21}}) {
            for (var part : Assemblies.of(world).missing(x + site[0], y, z + site[1])) {
                long pos = part.pos();
                String id = site[1] == 10 && part.accepts("Circuitry_Core_Prism") ? "Circuitry_Core_Prism" : part.part();
                test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), id, UP);
            }
        }
        fit(5, 4, CONTROL, EAST);
        fit(13, 4, CONTROL, EAST);
        fit(14, 10, CONTROL, EAST);
        fit(16, 10, INVENTORY, WEST);
    }

    private void fit(int dx, int dz, String id, Direction side) {
        test.expect(ModulePlacement.support(world, x + dx, y, z + dz, id, side) == side
            && Blocks.place(world, x + dx, y, z + dz, id, ModulePlacement.rotation(side)), "fit " + id + " at " + dx + ", " + dz);
    }

    private MachineModule module(int dx, int dz) { return MachineModule.at(world, x + dx, y, z + dz); }
    private PoweredMachine machine(int dx, int dz) { return PoweredMachines.at(world, x + dx, y, z + dz); }
    private ItemPort port(int dx, int dz) { return ItemLookup.find(world, x + dx, y, z + dz, UP); }

    private void feed(int dx, int dz, String id, int quantity) {
        var target = port(dx, dz);
        ItemStack stack = new ItemStack(id, quantity);
        test.expect(target != null && target.insert(stack, true) == quantity && target.insert(stack, false) == quantity,
            "accept " + quantity + " of " + id);
    }

    private static int count(PoweredMachine machine, String id) {
        return machine.contents().stream().filter(s -> s.getItemId().equals(id)).mapToInt(ItemStack::getQuantity).sum();
    }

    private void flip(int dx, int dz) {
        test.expect(LeverInteraction.use(world, x + dx, y, z + dz), "toggle the fitted signal lever");
    }

    private void select(int dx, int dz, ControlMode mode) {
        var module = module(dx, dz);
        test.expect(module.select(world, x + dx, y, z + dz, mode) && module.mode() == mode, "select " + mode);
    }

    private MachineModule reload(MachineModule module) {
        var saved = MachineModule.CODEC.encode(module, new ExtraInfo());
        return MachineModule.CODEC.decode(saved, new ExtraInfo()).clone();
    }

    private void meters() {
        var block = Blocks.withoutState(Blocks.type(world, x + 13, y, z + 4));
        test.expect(block.getInteractions().get(InteractionType.Use) != null
            && block.getBlockForState("On").getInteractions().get(InteractionType.Use) != null,
            "both appearances offer the Control Module page");
        feed(6, 4, ORE, 3);
        select(5, 4, ControlMode.PULSE);
        feed(14, 4, ORE, new ItemStack(ORE).getItem().getMaxStack());
        select(13, 4, ControlMode.INPUT_1);
        var module = module(13, 4);
        test.expect(!module.select(world, x + 13, y, z + 4, ControlMode.INPUT_2)
                && !module.select(world, x + 13, y, z + 4, ControlMode.OUTPUT_3)
                && reload(module).mode() == ControlMode.INPUT_1,
            "a slot selection is persistent and cannot be redirected to an absent tray");
    }

    private void firstPulse() {
        test.expect(SignalInputs.level(world, x + 12, y, z + 4) == 15 && SignalInputs.level(world, x + 13, y, z + 5) == 0,
            "only the outer lamp receives the full input reading");
        select(13, 4, ControlMode.OUTPUT_2);
        flip(4, 4);
    }

    private void queued() {
        var module = module(5, 4);
        test.expect(SignalInputs.level(world, x + 12, y, z + 4) == 0 && machine(6, 4).status() == Status.NO_ENERGY
                && module.pulses() == 2 && reload(module).pulses() == 2,
            "an empty output extinguishes the lamp and both short edges survive the power cut and a save");
        select(5, 4, ControlMode.PULSE);
        machine(6, 4).setEnergy(25_000);
    }

    private void rack() {
        var mill = machine(6, 4);
        test.expect(mill.gated() && count(mill, ORE) == 1 && count(mill, SMALL) == 6 && mill.getAmount() == 25_000 - 100 * 32,
            "a held second pulse does not create a third order");
        fit(5, 9, "Circuitry_Spliced_Module", SOUTH);
        fit(6, 9, "Circuitry_Spliced_Module", SOUTH);
        fit(5, 11, "Circuitry_Reserve_Module", NORTH);
        fit(6, 11, CONTROL, NORTH);
        fit(4, 10, INVENTORY, EAST);
        fit(14, 15, "Circuitry_Fluid_Module", EAST);
        fit(16, 15, MASTER, WEST);
        fit(5, 21, CULTIVATION, WEST);
        fit(16, 21, IRRIGATION, EAST);
        test.expect(ModulePlacement.support(world, x + 7, y, z + 15, MASTER, WEST) == null
                && ModulePlacement.support(world, x + 1, y, z + 21, IRRIGATION, EAST) == null
                && ModulePlacement.support(world, x + 18, y, z + 21, CULTIVATION, WEST) == null,
            "yield and mixed field splices require support for every effect");
        Batteries.at(world, x + 7, y, z + 10).setEnergy(100_000);
        test.expect(BlockSides.setEnergy(world, x + 7, y, z + 10, WEST, SideMode.EXPORT), "connect the battery to the Assembler");
    }

    private void nextSlot() {
        test.expect(InventoryModule.cycle(world, x + 4, y, z + 10) != null, "switch the soldering feed slot");
    }

    private void supply() {
        var bench = machine(6, 10);
        test.expect(bench.moduleLimit() == 10 && bench.slotsUsed() == 5 && bench.speedFactor() == 2
                && bench.workCost() == 213 && bench.fittedCapacity() == 2_050_000 && bench.getAmount() > 0,
            "the two Prism Cores run a five-fitting rack on an actual battery");
        select(6, 11, ControlMode.INPUT_4);
        feed(4, 10, SPEED, 1);
        nextSlot();
        feed(4, 10, Batteries.CAPACITOR, 1);
        nextSlot();
        nextSlot();
        var invalid = machine(6, 15);
        invalid.setEnergy(50_000);
        feed(6, 15, SPEED, 1);
        feed(6, 15, DRIVE, 1);
        feed(6, 15, ARRAY, 1);
        var wash = machine(15, 15);
        wash.setEnergy(25_000);
        wash.toggleWashOnly();
        feed(15, 15, CONCENTRATE, 2);
        test.expect(FluidLookup.find(world, x + 13, y, z + 15, UP).insert("Water", 1250, false) == 1250,
            "supply one whole wash and a quarter bucket");
        FieldMachines.at(world, x + 3, y, z + 21).cycleSize();
        FieldMachines.at(world, x + 17, y, z + 21).cycleSize();
        test.expect(HarvestCrops.select(world, x + 5, y, z + 21, "Plant_Crop_Corn_Block")
                && FluidLookup.find(world, x + 15, y, z + 21, UP).insert("Water", 750, false) == 750,
            "the combined heads accept a crop filter and a water supply");
    }

    private long remaining() {
        return Batteries.at(world, x + 7, y, z + 10).getAmount() + machine(6, 10).getAmount();
    }

    private void join() {
        test.expect(remaining() == 100_000 && machine(6, 10).status() == Status.TOO_FEW, "wait for the joining metal without charging");
        feed(4, 10, MIRROR, 1);
        var out = SignalOutputs.source(Blocks.type(world, x + 6, y, z + 11)).sample(world, x + 6, y, z + 11);
        test.expect(out.face() == SOUTH && out.level() == 1, "the fourth slot reads its new item before the next machine tick");
        nextSlot();
    }

    private void running() {
        var bench = machine(6, 10);
        test.expect(bench.status() == Status.WORKING && ControlMode.PROGRESS.level(bench) > 0 && ControlMode.ACTIVE.level(bench) == 15,
            "a paid splice has live progress and activity");
        var field = FieldMachines.at(world, x + 3, y, z + 21);
        var water = FieldMachines.at(world, x + 17, y, z + 21);
        test.expect(field.extended() && field.plotWidth() == 17 && water.extended() && water.plotWidth() == 17
                && water.inlet().amount() == 750 && "Plant_Crop_Corn_Block".equals(HarvestCrops.selected(world, x + 5, y, z + 21)),
            "both heads unlock the same large plot while keeping the crop setting and all 750 mB");
        put(5, 0, 21, "air");
        put(16, 0, 21, "air");
    }

    private ItemStack result(String id, int paidTicks) {
        var bench = machine(6, 10);
        var output = port(4, 10);
        var item = output.extract(1, stack -> id.equals(stack.getItemId()), false);
        test.expect(item != null && item.getQuantity() == 1 && bench.input().isEmpty() && bench.output().isEmpty()
                && remaining() == 100_000 - 213L * paidTicks * 20 / world.getTps(), "one " + id + " after " + paidTicks + " ticks of paid work");
        return item;
    }

    private void pair() {
        var drive = result(DRIVE, 48);
        test.expect(drive != null && port(6, 10).insert(drive, false) == 1, "feed the actual two-effect fitting to the next job");
        feed(6, 10, "Circuitry_Efficiency_Module", 1);
        feed(6, 10, ARRAY, 1);
        var invalid = machine(6, 15);
        test.expect(invalid.getAmount() == 50_000 && invalid.output().isEmpty() && invalid.contents().size() == 3,
            "overlapping speed effects cannot be paid for or duplicated");
        var water = FieldMachines.at(world, x + 17, y, z + 21);
        test.expect(!FieldMachines.at(world, x + 3, y, z + 21).extended() && !water.extended() && water.inlet().amount() == 750,
            "detaching both heads removes range without removing the water");
    }

    private void trio() {
        var dynamo = result(DYNAMO, 120);
        test.expect(dynamo != null && port(6, 10).insert(dynamo, false) == 1, "accept the finished three-effect fitting");
        feed(6, 10, "Circuitry_Recovery_Module", 1);
        feed(6, 10, MATRIX, 1);
        var wash = machine(15, 15);
        test.expect(wash.status() == Status.NO_WATER && count(wash, CONCENTRATE) == 1 && count(wash, "Circuitry_Crystal_Copper") == 2
                && wash.getAmount() == 25_000 - 50 * 144 && FluidLookup.find(world, x + 14, y, z + 15, UP).amount() == 250,
            "parallel wash cannot reuse a bucket or recover extra crystals from the wet route");
    }

    private void lastMatrix() {
        test.expect(remaining() == 100_000 - 80 * 213 && count(machine(6, 10), MATRIX) == 1,
            "the final splice requires two actual refined matrices");
        feed(6, 10, MATRIX, 1);
    }

    private void install() {
        var item = result(MASTER, 240);
        if (item != null) {
            fit(15, 9, item.getBlockKey(), SOUTH);
        }
    }

    private void operate() {
        var mill = machine(15, 10);
        test.expect(mill.moduleCount() == 3 && mill.slotsUsed() == 4 && mill.moduleLimit() == 4
                && mill.yieldModules() == 1 && mill.processingModules() == 1 && mill.efficiencyModules() == 1
                && mill.speedModules() == 1 && mill.capacitors() == 1 && mill.workCost() == 72
                && ModulePlacement.support(world, x + 15, y, z + 11, SPEED, NORTH) == NORTH && !mill.canFit(SPEED),
            "Mastery carries all five effects and leaves no fifth slot for a fourth plug");
        var page = PulverizerPage.open(InstrumentSnapshot.viewer(), BlockModule.getBlockEntity(world, x + 15, y, z + 10));
        test.expect(page != null && "4/4 slots".equals(InstrumentSnapshot.read(page).labels().get("#ModuleCapacity")),
            "the instrument counts slots separately from physical plugs");
        feed(16, 10, ORE, 4);
        mill.setEnergy(1_000_000);
        select(14, 10, ControlMode.PULSE);
        flip(13, 10);
    }

    private void products() {
        var mill = machine(15, 10);
        test.expect(mill.gated() && count(mill, ORE) == 2 && count(mill, "Circuitry_Dust_Copper") == 2
                && count(mill, SMALL) == 8 && mill.getAmount() == 1_000_000 - 50 * 72 * 20 / world.getTps(),
            "one Mastery pulse pays once and consumes both ore for the full pair of products");
        put(15, 0, 9, "air");
    }

    private void removed() {
        var mill = machine(15, 10);
        test.expect(mill.slotsUsed() == 2 && mill.workCost() == 32 && mill.fittedCapacity() == 25_000
                && mill.getAmount() == 997_600 && mill.insert(1, false) == 0 && count(mill, ORE) == 2,
            "removing the entire combination keeps its excess charge but admits no more");
    }

    void use(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var home = new Vector3d(ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition());
        Runnable finish = () -> {
            if (player.hasPage()) player.dismiss();
            player.stand(home.x, home.y, home.z);
            clear();
            then.run();
        };
        player.keepUp(true);
        player.stand(x + 12.5, y, z + 3.5);
        var page = ModuleControlPage.placed(player.ref(), BlockModule.getBlockEntity(world, x + 13, y, z + 4));
        if (!test.expect(page != null, "open the fitted Control Module through F")) {
            finish.run();
            return;
        }
        var saved = module(13, 4);
        player.open(page);
        test.later(4, () -> {
            test.expect(player.seen().contains("#ChosenOutput2") && player.seen().contains("#CardInput1")
                    && !player.seen().contains("#CardInput2") && !player.seen().contains("#CardOutput3")
                    && "0 / 15".equals(player.text("Level")), "show only the connected mill's slots and last selected meter");
            player.click("Input1");
        });
        test.later(9, () -> {
            test.expect(player.seen().contains("#ChosenInput1") && player.seen().contains("#Bar15")
                    && "15 / 15".equals(player.text("Level")) && saved.mode() == ControlMode.INPUT_1
                    && player.slots("PreviewInput1").equals(List.of(new ItemStack(ORE).getItem().getMaxStack() + " " + ORE))
                    && SignalInputs.level(world, x + 12, y, z + 4) == 15, "one click updates the exact preview, bar and real lamp");
            player.click("Output3");
        });
        test.later(13, () -> {
            test.expect(saved.mode() == ControlMode.INPUT_1, "reject clicks for a missing tray");
            put(13, 0, 4, "air");
            test.expect(!saved.select(world, x + 13, y, z + 4, ControlMode.LOW), "a stale module cannot edit the host");
        });
        test.later(19, () -> {
            test.expect(!player.hasPage() && SignalInputs.level(world, x + 12, y, z + 4) == 0,
                "removing the module closes its page and cuts the output");
            finish.run();
        });
    }
}
