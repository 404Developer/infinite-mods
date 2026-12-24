package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.HarvestCrops;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.signals.LeverInteraction;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.machine.PoweredMachine.Status;

/** Separate rows for metering, liquid transfers, harvesting and casting. */
record ProductionAddonTests(SelfTest test, World world, int x, int y, int z) {
    private static final String CONTROL = "Circuitry_Control_Module";
    private static final String FLUID = "Circuitry_Fluid_Module";
    private static final String HARVEST = "Circuitry_Harvest_Module";
    private static final String RECOVERY = "Circuitry_Recovery_Module";
    private static final String TANDEM = "Circuitry_Tandem_Module";
    private static final String MILL = "Circuitry_Pulverizer";
    private static final String TANK = "Circuitry_Fluid_Tank";
    private static final String COPPER = "Ore_Copper";
    private static final String DEPOSIT = "Ore_Copper_Stone";
    private static final String FINES = "Circuitry_Dust_Small_Copper";
    private static final String STONE = "Rock_Stone";
    private static final String ROSE = "Circuitry_Ingot_Rose_Gold";
    private static final String TOOL = "Circuitry_Ingot_Tool_Steel";

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(12, this::assemble);
        controls();
        yields();
        liquids();
        harvesting();
        production();
        test.step(480, this::clear);
        return 490;
    }

    private void clear() {
        for (int dy = 1; dy >= -1; dy--) {
            for (int dx = 1; dx <= 25; dx++) {
                for (int dz = 1; dz <= 24; dz++) {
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

    private void build() {
        for (int dx : new int[]{4, 10, 16, 22}) {
            put(dx, 0, 3, MILL);
            put(dx, 0, 9, dx == 16 ? FieldMachines.FERTILIZER : PoweredMachine.CENTRIFUGE);
            put(dx, 0, 16, dx < 16 ? FieldMachines.BREAKER : dx == 16 ? "Circuitry_Grinder" : FluidProcessors.REFINERY);
            put(dx, 0, 23, dx == 4 ? "Circuitry_Foundry" : dx == 22 ? "Circuitry_Grinder" : "Circuitry_Assembler");
        }
        for (int dx : new int[]{2, 12, 14}) {
            put(dx, 0, 9, TANK);
        }
        put(2, -1, 3, STONE);
        put(2, 0, 3, "Signals_Lever");
        put(4, -1, 17, "Soil_Dirt");
        put(4, 0, 17, STONE);
        put(10, -1, 17, "Soil_Dirt_Tilled");
        put(10, 0, 17, "Plant_Crop_Wheat_Block_Eternal");
    }

    private void assemble() {
        for (int dz : new int[]{9, 16, 23}) {
            for (int dx : new int[]{4, 10, 16, 22}) {
                for (var spot : Assemblies.of(world).missing(x + dx, y, z + dz)) {
                    long p = spot.pos();
                    test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), spot.part(), UP);
                }
            }
        }
        test.expect(Blocks.setState(world, x + 10, y, z + 17, "StageFinal"), "ripen the filtered wheat crop");
        fit(3, 3, CONTROL, EAST);
        fit(9, 3, RECOVERY, EAST);
        fit(11, 3, TANDEM, WEST);
        fit(21, 3, RECOVERY, EAST);
    }

    private void fit(int dx, int dz, String id, Direction side) {
        test.expect(ModulePlacement.support(world, x + dx, y, z + dz, id, side) == side
            && Blocks.place(world, x + dx, y, z + dz, id, ModulePlacement.rotation(side)),
            "mount " + id + " on the " + side + " support at " + dx + ", " + dz);
    }

    private PoweredMachine machine(int dx, int dz) {
        return PoweredMachines.at(world, x + dx, y, z + dz);
    }

    private void feed(int dx, int dz, String item, int quantity) {
        var port = ItemLookup.find(world, x + dx, y, z + dz, UP);
        var stack = new ItemStack(item, quantity);
        test.expect(port != null && port.insert(stack, true) == quantity && port.insert(stack, false) == quantity,
            "feed " + quantity + " " + item + " to the production line at " + dx + ", " + dz);
    }

    private int count(SimpleItemContainer tray, String id) {
        return Containers.stacks(tray).stream().filter(stack -> id.equals(stack.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void cycle(int dx, int dz) {
        test.expect(MachineModule.cycle(world, x + dx, y, z + dz) != null, "wrench production fitting at " + dx + ", " + dz);
    }

    private void flip() {
        test.expect(LeverInteraction.use(world, x + 2, y, z + 3), "toggle the processor control lever");
    }

    private void controls() {
        test.step(20, () -> {
            feed(4, 3, COPPER, 3);
            var mill = machine(4, 3);
            test.expect(mill.controlModules() == 1 && mill.gated() && mill.status() == Status.PAUSED
                    && ModulePlacement.support(world, x + 5, y, z + 3, CONTROL, WEST) == WEST,
                "one Control Module starts closed on low and leaves room for a second meter");
            flip();
        });
        test.step(25, () -> {
            test.expect(SignalInputs.level(world, x + 3, y, z + 3) == 15 && machine(4, 3).status() == Status.NO_ENERGY,
                "an actual high signal enables the uncharged mill");
            cycle(3, 3);
        });
        test.step(30, () -> {
            test.expect(machine(4, 3).gated(), "run-low stops while the lever stays high");
            flip();
        });
        test.step(35, () -> {
            test.expect(!machine(4, 3).gated(), "run-low opens after release");
            cycle(3, 3);
        });
        test.step(40, () -> {
            test.expect(machine(4, 3).gated(), "pulse mode waits for a new edge");
            flip();
        });
        test.step(45, this::flip);
        test.step(50, () -> {
            var module = MachineModule.at(world, x + 3, y, z + 3);
            var data = MachineModule.CODEC.encode(module, new ExtraInfo());
            var saved = MachineModule.CODEC.decode(data, new ExtraInfo());
            test.expect(saved != null && data.equals(MachineModule.CODEC.encode(saved.clone(), new ExtraInfo()))
                    && !machine(4, 3).gated() && machine(4, 3).status() == Status.NO_ENERGY,
                "the pending pulse survives release, serialization and a power shortage");
            machine(4, 3).setEnergy(25_000);
        });
        test.step(135, () -> {
            var mill = machine(4, 3);
            test.expect(mill.gated() && count(mill.input(), COPPER) == 2 && mill.getAmount() == 25_000 - 50 * 32,
                "a short pulse permits exactly one full cycle");
            flip();
        });
        test.step(230, () -> {
            var mill = machine(4, 3);
            test.expect(mill.gated() && count(mill.input(), COPPER) == 1 && count(mill.output(), FINES) == 6
                    && mill.getAmount() == 25_000 - 100 * 32, "a held pulse cannot restart the next item");
            flip();
            mill.input().clear();
            var source = SignalOutputs.source(Blocks.type(world, x + 3, y, z + 3));
            for (int expected : new int[]{13, 0, 0, 1}) {
                cycle(3, 3);
                var out = source.sample(world, x + 3, y, z + 3);
                test.expect(out.face() == WEST && out.level() == expected,
                    "the outward production meter emits level " + expected + " (got " + out.level() + ")");
            }
            cycle(3, 3);
        });
    }

    private void yields() {
        test.step(20, () -> {
            for (int dx : new int[]{10, 16, 22}) {
                machine(dx, 3).setEnergy(25_000);
            }
            var pair = machine(10, 3);
            test.expect(pair.moduleCount() == 2 && pair.processingModules() == 2 && pair.yieldModules() == 1
                    && pair.efficiencyModules() == 1 && pair.workCost() == 57 && pair.insert(1, false) == 0,
                "two splices deliver four effects within the base power and socket limits");
            feed(10, 3, "Plant_Crop_Corn_Item", 3);
            feed(16, 3, COPPER, 2);
            machine(22, 3).output().setItemStackForSlot((short) 1, new ItemStack(STONE));
            feed(22, 3, DEPOSIT, 2);
        });
        test.step(55, () -> {
            fit(15, 3, RECOVERY, EAST);
            var blocked = machine(22, 3);
            test.expect(blocked.getAmount() == 25_000 && blocked.status() == Status.FULL && count(blocked.input(), DEPOSIT) == 2,
                "no deposit is charged or taken without room for the extra fraction");
            blocked.output().clear();
        });
        test.step(105, () -> {
            var pair = machine(10, 3);
            test.expect(pair.input().isEmpty() && count(pair.output(), "Circuitry_Biomass") == 6
                    && pair.getAmount() == 25_000 - 50 * 57, "three whole crops become six biomass in one paid cycle");
            var late = machine(16, 3);
            test.expect(count(late.input(), COPPER) == 1 && count(late.output(), FINES) == 3,
                "a late splice cannot claim a chamber or yield bonus for earlier work");
        });
        test.step(170, () -> {
            var deposit = machine(22, 3);
            test.expect(deposit.input().isEmpty() && count(deposit.output(), COPPER) == 4 && count(deposit.output(), FINES) == 2
                    && deposit.getAmount() == 25_000 - 50 * 48, "processing both deposits keeps all ore and their small copper dust");
        });
    }

    private FluidPort fluid(int dx) {
        return FluidLookup.find(world, x + dx, y, z + 9, UP);
    }

    private void liquids() {
        test.step(205, () -> {
            fit(3, 9, FLUID, EAST);
            fit(11, 9, FLUID, WEST);
            fit(15, 9, FLUID, EAST);
            fit(21, 9, FLUID, EAST);
            test.expect(ModulePlacement.support(world, x + 5, y, z + 3, FLUID, WEST) == null
                    && ModulePlacement.support(world, x + 6, y, z + 23, RECOVERY, WEST) == null,
                "a dry mill rejects the pump and a Foundry rejects a yield splice");
        });
        test.step(210, () -> {
            for (int dx : new int[]{4, 10, 22}) {
                machine(dx, 9).setEnergy(10_000);
            }
            machine(4, 9).toggleWashOnly();
            test.expect(fluid(2).insert("Water", 1_250, false) == 1_250 && fluid(14).insert("Water", 4_250, false) == 4_250,
                "fill separate tanks for the wash and the field");
            feed(4, 9, "Circuitry_Concentrate_Copper", 1);
            var inlet = fluid(11);
            cycle(11, 9);
            test.expect(inlet != null && inlet.insert("Water", 500, false) == 0 && fluid(12).insert("Water", 1, false) == 1,
                "reversing a pump invalidates its old inlet and leaves an incompatible sink untouched");
            feed(10, 9, "Plant_Crop_Potato_Item", 4);
            var rinse = fluid(21);
            test.expect(rinse != null && !rinse.canExtract() && rinse.insert("Lava", 1, false) == 0
                    && rinse.insert("Water", 1000, true) == 1000 && rinse.amount() == 0 && rinse.insert("Water", 1000, false) == 1000,
                "an exposed pump face accepts only water and simulation leaves the reservoir empty");
            feed(22, 9, "Soil_Quartzite_Gravel", 2);
        });
        test.step(215, () -> test.expect(fluid(3).amount() == 500 && fluid(2).amount() == 750
                && machine(4, 9).status() == Status.NO_WATER && machine(4, 9).getAmount() == 10_000,
            "the direct pump moves 100 mB per tick and waits for a complete bucket"));
        test.step(235, () -> {
            var mill = machine(4, 9);
            var encoded = PoweredMachine.CODEC.encode(mill, new ExtraInfo());
            var copy = PoweredMachine.CODEC.decode(encoded, new ExtraInfo());
            var inlet = fluid(3);
            test.expect(mill.washing() && inlet.amount() == 1_250 && fluid(2).amount() == 0 && copy != null
                    && encoded.equals(PoweredMachine.CODEC.encode((PoweredMachine) copy.clone(), new ExtraInfo())),
                "the running wash keeps its metered water and progress across a save");
            put(3, 0, 9, "air");
            test.expect(inlet.insert("Water", 1, false) == 0 && fluid(3) == null, "a removed pump cannot accept another drop");
        });
        test.step(315, () -> {
            test.expect(field(16, 9).inlet().amount() == 4000 && fluid(14).amount() == 250,
                "the full Fertilizer refuses surplus without draining its supply");
            test.expect(fluid(11).canExtract() && !fluid(11).canInsert() && fluid(11).amount() == 500
                    && fluid(12).amount() == 1 && fluid(12).extract("Water", 1, false) == 1,
                "the separated biofuel waits until the destination can accept it");
        });
        test.step(360, () -> {
            var wash = machine(4, 9);
            test.expect(count(wash.output(), "Circuitry_Crystal_Copper") == 2 && wash.input().isEmpty()
                    && wash.feed(world, x + 4, y, z + 9).inlet().amount() == 250 && wash.getAmount() == 10_000 - 75 * 64,
                "the detached wash finishes once from retained water");
            test.expect(fluid(11).amount() == 0 && fluid(12).amount() == 500 && "Biofuel".equals(fluid(12).fluid())
                    && count(machine(10, 9).output(), "Ingredient_Fibre") == 1, "the pump delivers the whole liquid co-product once");
            var rinse = machine(22, 9);
            test.expect(count(rinse.output(), "Circuitry_Silicon") == 2 && count(rinse.output(), "Soil_Sand_White") == 1
                    && rinse.input().isEmpty() && fluid(21).amount() == 0, "two quartz gravel and one bucket produce silicon and white sand");
        });
    }

    private FieldMachine field(int dx, int dz) {
        return FieldMachines.at(world, x + dx, y, z + dz);
    }

    private void filter(int dx, String id) {
        test.expect(HarvestCrops.select(world, x + dx, y, z + 16, id)
                && id.equals(HarvestCrops.selected(world, x + dx, y, z + 16)),
            "set the harvest filter at " + dx + " to " + id);
    }

    private void harvesting() {
        test.step(120, () -> {
            fit(6, 16, HARVEST, WEST);
            fit(8, 16, HARVEST, EAST);
            fit(12, 16, HARVEST, WEST);
        });
        test.step(125, () -> {
            var breaker = field(4, 16);
            breaker.toggleCrops();
            for (short i = 0; i < breaker.outputSlots(); i++) {
                breaker.output().setItemStackForSlot(i, new ItemStack("Ingredient_Bar_Iron"), false);
            }
            breaker.setEnergy(20_000);
            filter(8, "Plant_Crop_Carrot_Block");
            filter(12, "Plant_Crop_Corn_Block");
            field(10, 16).setEnergy(20_000);
        });
        test.step(160, () -> {
            var breaker = field(4, 16);
            test.expect(breaker.status() == FieldMachine.Status.FULL && breaker.getAmount() == 20_000,
                "an intact block waits for its own inventory slot");
            breaker.output().clear();
            var crop = field(10, 16);
            test.expect(!crop.working() && crop.output().isEmpty() && crop.getAmount() == 20_000
                    && "StageFinal".equals(Blocks.state(world, x + 10, y, z + 17)),
                "the carrot and corn filters leave ripe wheat and charge untouched");
            filter(12, "Plant_Crop_Wheat_Block");
            test.expect("Plant_Crop_Carrot_Block".equals(HarvestCrops.selected(world, x + 8, y, z + 16)),
                "picking wheat leaves the other module on carrots");
        });
        test.step(205, () -> {
            test.expect(field(4, 16).working(), "the intact lift is underway before interruption");
            put(6, 0, 16, "air");
        });
        test.step(255, () -> {
            var breaker = field(4, 16);
            test.expect(breaker.getAmount() == 20_000 && breaker.output().isEmpty()
                    && STONE.equals(Blocks.type(world, x + 4, y, z + 17).getId()),
                "removing the fitting before contact cancels the lift without ordinary drops");
            fit(6, 16, HARVEST, WEST);
            var crop = field(10, 16);
            test.expect(count(crop.output(), "Plant_Crop_Wheat_Item") >= 1 && crop.getAmount() == 20_000 - 5240,
                "one matching filter restores the normal wheat harvest and its exact cost");
        });
        test.step(450, () -> {
            var breaker = field(4, 16);
            test.expect(breaker.getAmount() == 20_000 - 5240 && count(breaker.output(), STONE) == 1
                    && Containers.stacks(breaker.output()).size() == 1 && Blocks.type(world, x + 4, y, z + 17) == BlockType.EMPTY,
                "refitting lifts exactly one original stone and never a second set of fragments");
        });
    }

    private void production() {
        test.step(205, () -> {
            fit(17, 16, RECOVERY, WEST);
            for (String bench : new String[]{"Circuitry_Foundry", "Circuitry_Assembler", "Circuitry_Grinder",
                    PoweredMachine.CENTRIFUGE, PoweredMachine.WASHING, MILL}) {
                test.expect(MachineRecipes.of(bench).stream().anyMatch(r -> r.getId().startsWith("Circuitry_Production_")),
                    bench + " loads the advanced production family");
            }
        });
        test.step(210, () -> {
            for (int dx : new int[]{4, 10, 16, 22}) {
                machine(dx, 23).setEnergy(50_000);
            }
            feed(4, 23, "Circuitry_Dust_Gold", 1);
            feed(4, 23, "Circuitry_Dust_Copper", 1);
            feed(10, 23, "Circuitry_Efficiency_Module", 1);
            feed(10, 23, "Circuitry_Processing_Module", 1);
            feed(16, 23, TOOL, 1);
            feed(16, 23, "Circuitry_Yield_Module", 1);
            feed(16, 23, "Circuitry_Processing_Module", 1);
            feed(22, 23, "Rock_Quartzite", 1);
            machine(16, 16).setEnergy(50_000);
            feed(16, 16, DEPOSIT, 2);
            var refinery = FluidProcessors.at(world, x + 22, y, z + 16);
            refinery.setEnergy(50_000);
            test.expect(refinery.select("resin") && refinery.inlet().insert("HeavyOil", 500, false) == 500,
                "select the resin process and meter one dose of heavy oil");
            feed(22, 16, "Circuitry_Biomass", 1);
        });
        test.step(315, () -> {
            var foundry = machine(4, 23);
            test.expect(foundry.input().isEmpty() && count(foundry.output(), ROSE) == 2
                    && foundry.getAmount() == 50_000 - 64 * 128, "cast both powders into two rose gold ingots");
            var pair = machine(10, 23);
            test.expect(pair.getAmount() == 50_000 && pair.output().isEmpty(), "a splice waits for the alloy without starting another recipe");
            var gold = ItemLookup.find(world, x + 4, y, z + 23, UP).extract(1, item -> ROSE.equals(item.getItemId()), false);
            test.expect(gold != null && ItemLookup.find(world, x + 10, y, z + 23, UP).insert(gold, false) == 1,
                "transfer one actual cast ingot to the paired drive");
            var grinder = machine(16, 16);
            test.expect(grinder.input().isEmpty() && count(grinder.output(), COPPER) == 4
                    && count(grinder.output(), "Ore_Gold") == 4 && count(grinder.output(), "Circuitry_Concentrate_Small_Copper") == 2,
                "the recovery grinder doubles each secondary metal and keeps the correct concentrate fines");
            grinder.output().clear();
            grinder.setEnergy(50_000);
            feed(16, 16, "Circuitry_Raw_Uranium", 1);
            test.expect(count(machine(22, 23).output(), "Soil_Quartzite_Gravel") == 1,
                "the quarry grinder retains the rock colour");
        });
        test.step(470, () -> {
            var grinder = machine(16, 16);
            test.expect(grinder.input().isEmpty() && count(grinder.output(), "Circuitry_Dust_Uranium") == 2
                    && count(grinder.output(), "Circuitry_Dust_Small_Plutonium") == 2,
                "a single raw uranium yields one primary batch and twice the plutonium fines");
            for (int dx : new int[]{10, 16}) {
                var bench = machine(dx, 23);
                test.expect(bench.input().isEmpty() && count(bench.output(), dx == 10 ? TANDEM : RECOVERY) == 1
                        && bench.getAmount() == 50_000 - 96 * 128, "assemble one complete paired module at " + dx);
            }
            var refinery = FluidProcessors.at(world, x + 22, y, z + 16);
            test.expect(refinery.input().isEmpty() && refinery.inlet().amount() == 0 && count(refinery.output(), "Circuitry_Plant_Resin") == 2
                    && refinery.outlet(0).amount() == 250 && "Naphtha".equals(refinery.outlet(0).fluid())
                    && refinery.getAmount() == 50_000 - 80 * 64, "advanced refining accounts for both resin and the naphtha fraction");
        });
    }
}
