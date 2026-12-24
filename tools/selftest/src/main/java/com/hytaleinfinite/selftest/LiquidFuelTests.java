package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.kinetic.fluid.KineticTanks;
import com.hytaleinfinite.signals.LeverInteraction;

import static com.hytaleinfinite.api.world.Direction.*;

/** A live feed, measured charges, a saved mixed burner and a pair of upgrade pads. */
record LiquidFuelTests(SelfTest test, World world, int x, int y, int z) {
    private static final int PIPE = 4, RATES = 11, MIXED = 17, FITTED = 23, ROW = 6;
    private static final int[] MACHINES = {PIPE, RATES, MIXED, FITTED};
    private static final String[] FLUIDS = {"CrudeOil", "HeavyOil", "Naphtha", "Diesel", "Biofuel", "Steam"};
    private static final String LARGE = "Circuitry_Large_Generator";
    private static final String CREATIVE = "Kinetic_Creative_Fluid_Tank";
    private static final String SPEED = "Circuitry_Speed_Module";

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::place);
        test.step(10, this::build);
        test.step(16, () -> test.expect(port(PIPE) == null && mount(1, SPEED, NORTH) == null,
            "fuel and module ports stay closed during assembly"));
        for (int i = 0; i < FLUIDS.length; i++) {
            String id = FLUIDS[i];
            test.step(19 + i * 5, () -> checkTanks(id));
        }
        int ready = 3 * world.getTps() + 55;
        test.step(ready, this::connect);
        test.step(ready + 9, this::charge);
        test.step(ready + 22, this::save);
        // Keep the lever out of the signal tests' idle interval.
        test.step(ready + 78, this::pause);
        test.step(ready + 94, this::resume);
        test.step(ready + 114, this::export);
        test.step(ready + 16 + 3 * world.getTps(), this::capacitor);
        int next = ready;
        int[] seconds = {1, 2, 2, 4, 2};
        for (int i = 0; i < seconds.length; i++) {
            String id = FLUIDS[i];
            int ticks = seconds[i] * world.getTps();
            test.step(next, () -> measure(id, ticks));
            next += ticks + 6;
        }
        int turboTicks = 16 * world.getTps();
        test.step(next, () -> measure("Turbofuel", turboTicks));
        test.step(next + world.getTps(), () -> {
            var burning = at(RATES);
            var saved = Generator.CODEC.decode(Generator.CODEC.encode(burning, new ExtraInfo()), new ExtraInfo());
            test.expect("Turbofuel".equals(saved.burningFluid()) && saved.liquid().amount() == 0
                    && saved.burning() == burning.burning() && Math.abs(saved.burning() - 15) < 1e-6,
                "a live Turbofuel charge retains all fifteen remaining seconds on reload");
        });
        return next + turboTicks + 4;
    }

    private void clear() {
        for (int dx = 1; dx <= 25; dx++) {
            for (int dz = 3; dz <= 7; dz++) {
                for (int dy = 1; dy >= 0; dy--) {
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                }
            }
        }
        for (int dx = 2; dx <= 8; dx += 2) {
            for (int dy = 1; dy >= 0; dy--) {
                Blocks.place(world, x + dx, y + dy, z + 15, "air", UP);
            }
        }
    }

    private void place() {
        for (int dx : MACHINES) {
            test.expect(Blocks.place(world, x + dx, y, z + ROW, LARGE, RotationTuple.get(RotationTuple.NONE_INDEX)),
                "place upright large generator " + dx);
        }
        test.place(x + 1, y + 1, z + 4, CREATIVE, UP);
        test.place(x + 2, y + 1, z + 4, "Circuitry_Fluid_Pipe", UP);
        test.place(x + PIPE, y, z + ROW + 1, "Signals_Lever", UP);
        test.place(x + 2, y, z + 15, CREATIVE, UP);
        test.place(x + 2, y + 1, z + 15, CREATIVE, UP);
        test.place(x + 4, y, z + 15, "Kinetic_Fluid_Tank", UP);
        test.place(x + 6, y, z + 15, "Circuitry_Fluid_Tank", UP);
        test.place(x + 8, y, z + 15, "Circuitry_Fuel_Generator", UP);
    }

    private void build() {
        for (int dx : MACHINES) {
            var missing = Assemblies.of(world).missing(x + dx, y, z + ROW);
            test.expect(missing.size() == 17 && port(dx) == null, "unbuilt generator " + dx + " has no fuel port");
            for (var part : missing) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
            }
        }
        test.expect(FluidLookup.find(world, x + 8, y, z + 15, UP) == null,
            "the small generator stays solid-fuel only");
        test.expect(KineticTanks.wrench(world, x + 2, y + 1, z + 15, true),
            "switch a stacked creative tank to industrial fluids at its top");
    }

    private void checkTanks(String id) {
        var source = FluidLookup.find(world, x + 2, y, z + 15, UP);
        var mechanical = FluidLookup.find(world, x + 4, y, z + 15, EAST);
        var electric = FluidLookup.find(world, x + 6, y, z + 15, WEST);
        if (!test.expect(source != null && mechanical != null && electric != null && id.equals(source.fluid())
                && source.amount() == 16_000 && id.equals(Blocks.state(world, x + 2, y + 1, z + 15)),
                "both sections select unlimited " + id)) {
            return;
        }
        int filled = 0;
        for (int i = 0; i < 5; i++) {
            filled += FluidLookup.move(source, electric, 64_001 - filled);
        }
        test.expect(FluidLookup.move(source, mechanical, 3_001) == 3_001
            && filled == 64_001 && source.amount() == 16_000,
            id + " can fill both tank designs");
        test.later(2, () -> {
            test.expect((id + "4").equals(Blocks.state(world, x + 4, y, z + 15))
                && (id + "3").equals(Blocks.state(world, x + 6, y, z + 15)), "both sight glasses display " + id);
            test.expect(mechanical.extract(id, 4_000, false) == 3_001 && electric.extract(id, 80_000, false) == 64_001,
                "recover the measured " + id + " volumes");
            KineticTanks.wrench(world, x + 2, y, z + 15);
            if ("Steam".equals(id)) {
                test.expect("CrudeOil".equals(source.fluid()) && KineticTanks.wrench(world, x + 2, y, z + 15, true)
                    && "Water".equals(source.fluid()) && KineticTanks.wrench(world, x + 2, y, z + 15)
                    && "Lava".equals(source.fluid()), "industrial selection wraps and the basic cycle remains available");
            }
        });
    }

    private Generator at(int dx) {
        return Generators.at(world, x + dx, y, z + ROW);
    }

    private FluidPort port(int dx) {
        return FluidLookup.find(world, x + dx, y, z + ROW, SOUTH);
    }

    private Direction mount(int offset, String id, Direction support) {
        return ModulePlacement.support(world, x + FITTED, y, z + ROW + offset, id, support);
    }

    private void attach(int offset, String id, Direction support) {
        test.expect(mount(offset, id, support) == support && Blocks.place(world, x + FITTED, y, z + ROW + offset,
            id, ModulePlacement.rotation(support)), "attach " + id + " at " + offset);
    }

    private void connect() {
        test.expect(KineticTanks.wrench(world, x + 1, y + 1, z + 4, true), "select crude oil for the feed");
        test.expect("circuitry.fluidRouting.pull".equals(PipeInteraction.adjust(world, x + 2, y + 1, z + 4,
            new BlockHit(WEST, -.45, 0, 0))), "one pipe can draw from the source at the far corner");
        var inlet = FluidLookup.find(world, x + MIXED + 1, y + 1, z + ROW - 2, EAST);
        test.expect(inlet != null && inlet.capacity() == 4_000 && inlet.canInsert() && inlet.canExtract()
            && inlet.insert("Water", 100, false) == 0 && inlet.insert("Lava", 100, false) == 0
            && inlet.insert("Steam", 100, false) == 0 && inlet.insert("Diesel", 5_000, true) == 4_000
            && inlet.amount() == 0 && inlet.insert("Diesel", 99, false) == 99
            && inlet.insert("Biofuel", 200, false) == 0 && port(MIXED).amount() == 99,
            "all assembly parts share one filtered, simulatable tank");
        test.expect(ModulePlacement.support(world, x + FITTED + 2, y, z + ROW, SPEED, WEST) == null,
            "the unmarked sides have no sockets");
        attach(1, SPEED, NORTH);
        attach(-3, "Circuitry_Efficiency_Module", SOUTH);
    }

    private void charge() {
        var mixed = at(MIXED);
        test.expect(mixed.getAmount() == 0 && mixed.fuelLeft() == 0 && mixed.liquid().amount() == 99,
            "a partial charge stays in the tank");
        mixed.setEnergy(mixed.getCapacity() - 1);
        var items = ItemLookup.find(world, x + MIXED + 1, y, z + ROW, EAST);
        test.expect(items != null && items.insert(new ItemStack("Ingredient_Charcoal", 1), false) == 1
            && port(MIXED).insert("Diesel", 201, false) == 201, "queue both liquid and solid fuel");
        var upgraded = at(FITTED);
        test.expect(upgraded.generationRate() == 768 && upgraded.efficiencyModules() == 1
            && port(FITTED).insert("Diesel", 100, false) == 100 && Math.abs(upgraded.fuelLeft() - 4 / 1.5) < 1e-6,
            "speed and efficiency modules increase power without losing charge yield");
    }

    private void save() {
        var mixed = at(MIXED);
        double left = mixed.burning();
        test.expect(mixed.isFull() && Math.abs(left - (4.0 - 1.0 / (512 * 20))) < 1e-6
            && !mixed.fuel().isEmpty() && mixed.liquid().amount() == 200,
            "the one-unit gap spends only one unit of liquid work and leaves the charcoal intact");
        test.expect(port(MIXED).extract("Diesel", 400, false) == 200
            && port(MIXED).insert("HeavyOil", 90, false) == 90, "switch queued fluid during a paid charge");
        var saved = Generator.CODEC.decode(Generator.CODEC.encode(mixed, new ExtraInfo()), new ExtraInfo());
        test.expect(saved != null && saved.large() && saved.isFull() && saved.burning() == left
            && "Diesel".equals(saved.burningFluid()) && "HeavyOil".equals(saved.liquid().fluid())
            && saved.liquid().amount() == 90 && saved.fuelLeft() == mixed.fuelLeft() && !saved.fuel().isEmpty(),
            "a save retains the current charge separately from queued liquid and solid fuel");
        var copy = mixed.clone();
        test.expect(copy.liquid().extract("HeavyOil", 90, false) == 90 && mixed.liquid().amount() == 90,
            "cloning the generator cannot mutate its live tank");
        test.place(x + MIXED + 1, y, z + ROW - 1, "air", UP);
        test.later(8, () -> {
            test.expect(port(MIXED) == null && at(MIXED).burning() == left, "missing frame closes the tank and freezes work");
            test.place(x + MIXED + 1, y, z + ROW - 1, "Circuitry_Machine_Frame", UP);
            at(MIXED).setEnergy(0);
        });
        test.later(4 * world.getTps() + 15, () -> test.expect(port(MIXED) != null && at(MIXED).getAmount() > 0
            && at(MIXED).burning() < left && at(MIXED).liquid().amount() == 90, "rebuilding resumes the same charge"));
        test.later(8 * world.getTps() + 24, () -> test.expect(at(MIXED).fuel().isEmpty()
            && at(MIXED).liquid().amount() == 90 && at(MIXED).getAmount() > 4L * 20 * 512,
            "a partial second fuel never blocks the next charcoal"));
    }

    private void pause() {
        var burner = at(PIPE);
        var activity = SignalReadings.read(world, x + PIPE + 1, y + 1, z + 4, SignalReadings.Kind.ACTIVITY);
        var fluid = SignalReadings.read(world, x + PIPE + 1, y + 1, z + 4, SignalReadings.Kind.FLUID);
        test.expect(burner.getAmount() > 0 && Generators.BURNING.equals(Blocks.state(world, x + PIPE, y, z + ROW))
            && activity != null && activity.level() == 15 && fluid != null && fluid.amount() > 0
            && Inspector.inspect(world, x + PIPE - 1, y + 1, z + 4).stream().anyMatch(line -> line.contains("Crude Oil")),
            "the far pipe, Probe, running animation and meters see the same live generator");
        test.expect(LeverInteraction.use(world, x + PIPE, y, z + ROW + 1), "pause the liquid feed generator");
        test.later(5, () -> {
            long stored = burner.getAmount();
            double left = burner.burning();
            test.later(8, () -> test.expect(burner.paused() && !burner.isLit() && burner.getAmount() == stored
                && burner.burning() == left && burner.extract(1, false) == 0, "a stop signal saves the charge and energy"));
        });
    }

    private void resume() {
        test.place(x + PIPE + 2, y + 1, z + 4, "Circuitry_Battery", UP);
        test.expect(LeverInteraction.use(world, x + PIPE, y, z + ROW + 1), "release the stop signal");
    }

    private void export() {
        var battery = EnergyLookup.find(world, x + PIPE + 2, y + 1, z + 4, WEST);
        test.expect(battery != null && battery.getAmount() > 0 && !at(PIPE).paused() && at(PIPE).outPerTick() > 0,
            "the generator can power a battery through a remote upper part");
    }

    private void capacitor() {
        var machine = at(FITTED);
        test.expect(machine.burning() == 0 && machine.getAmount() == 4L * 20 * 512,
            "a faster compensated burn makes exactly the same energy");
        test.place(x + FITTED, y, z + ROW - 3, "air", UP);
        attach(-3, "Circuitry_Capacitor", SOUTH);
        test.later(8, () -> {
            test.expect(machine.getCapacity() == 3_000_000 && machine.outputLimit() == 6_096,
                "a capacitor expands the live buffer and its transfer limit");
            machine.setEnergy(2_000_000);
            var remote = EnergyLookup.find(world, x + FITTED + 1, y + 1, z + 4, EAST);
            test.expect(remote != null && remote.extract(10_000, true) == 6_096 && remote.extract(4_000, false) == 4_000
                && machine.extract(4_000, false) == 2_096 && remote.extract(1, false) == 0,
                "simulations spend nothing and every part shares one output budget");
            test.place(x + FITTED, y, z + ROW - 3, "air", UP);
            test.later(6, () -> test.expect(machine.fittedCapacity() == 1_000_000 && machine.isFull()
                && machine.getAmount() == 2_000_000 - 6_096, "removing a capacitor preserves its stored energy"));
        });
    }

    private void measure(String fluid, int ticks) {
        var generator = at(RATES);
        long before = generator.getAmount();
        test.expect(port(RATES).insert(fluid, 100, false) == 100, "load 100 mB of " + fluid);
        test.later(ticks + 3, () -> test.expect(generator.getAmount() - before == 512L * ticks * 20 / world.getTps() && generator.burning() == 0
            && generator.liquid().amount() == 0, fluid + " generates exactly " + 512L * ticks * 20 / world.getTps() + " E per charge"));
    }
}
