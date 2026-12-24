package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.CompactGenerator;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.circuitry.ui.FuelGeneratorPage;
import com.hytaleinfinite.signals.LeverInteraction;
import org.joml.Vector3i;

/** One pair runs out of fuel. A second pair fills, loses its frames, resumes and powers batteries. */
record CompactGeneratorTests(SelfTest test, World world, int x, int y, int z) {
    // Use the east half of the upgrade test level, relative to OX, NY + 24, OZ.
    static final int BIO = 17, LAVA = 21, ROW = 4;
    private static final int FULL_BIO = 24, FULL_LAVA = 27;
    private static final int[] ALL = {BIO, LAVA, FULL_BIO, FULL_LAVA};
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String WHEAT = "Plant_Crop_Wheat_Item";
    private static final long CAPACITY = 250_000;

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::place);
        test.step(10, this::assemble);
        test.step(15, () -> {
            for (int dx : ALL) {
                disconnected(dx);
            }
        });
        // Each three-second assembly must finish before its ports can serve either test.
        int assembly = 3 * world.getTps();
        int ready = Math.max(165, assembly + 45);
        test.step(ready, this::supply);
        test.step(ready + 8, this::release);
        test.step(ready + 22, this::almostFull);
        test.step(ready + 28, this::interrupt);
        test.step(ready + 55, this::running);
        int rebuilt = ready + Math.max(210, assembly + 80);
        test.step(rebuilt, this::rebuilt);
        test.step(rebuilt + 15, this::delivery);
        test.step(rebuilt + 25, this::pause);
        test.step(rebuilt + 55, this::resumed);
        int done = Math.max(rebuilt + 56, ready + 15 * world.getTps() + 8);
        test.step(done, this::spent);
        // Check the very next tick and both sides of the old animation deadline.
        int deadline = done + 2 * world.getTps();
        test.step(done + 1, this::dismantled);
        test.step(deadline - 2, this::dismantled);
        test.step(deadline + 3, this::dismantled);
        test.step(deadline + 4, () -> {
            put(BIO, 1, FRAME);
            put(LAVA, 1, FRAME);
        });
        int restart = deadline + assembly + 40;
        test.step(restart, this::longFuel);
        test.step(restart + 2 * world.getTps(), this::savedLongFuel);
        return restart + 2 * world.getTps() + 1;
    }

    private void clear() {
        for (int dx : ALL) {
            for (int dy = 2; dy >= 0; dy--) {
                Blocks.place(world, x + dx, y + dy, z + ROW, "air", Direction.UP);
            }
        }
        for (int dx : new int[] {FULL_BIO, FULL_LAVA}) {
            Blocks.place(world, x + dx + 1, y + 1, z + ROW, "air", Direction.UP);
        }
        Blocks.place(world, x + FULL_BIO, y, z + ROW + 1, "air", Direction.UP);
        Blocks.place(world, x + FULL_LAVA, y + 1, z + ROW + 1, "air", Direction.UP);
        Blocks.place(world, x + FULL_LAVA, y + 1, z + ROW + 2, "air", Direction.UP);
    }

    private CompactGenerator at(int dx) {
        return CompactGenerators.at(world, x + dx, y, z + ROW);
    }

    private void put(int dx, int dy, String id) {
        test.place(x + dx, y + dy, z + ROW, id, Direction.UP);
    }

    private void place() {
        for (int dx : ALL) {
            put(dx, 0, dx == BIO || dx == FULL_BIO ? CompactGenerators.BIO : CompactGenerators.LAVA);
        }
        put(LAVA, 2, "Circuitry_Fluid_Tank");
    }

    private void disconnected(int dx) {
        test.expect(!Assemblies.isReady(world, x + dx, y, z + ROW)
            && EnergyLookup.find(world, x + dx, y, z + ROW, null) == null
            && ItemLookup.find(world, x + dx, y, z + ROW, null) == null
            && FluidLookup.find(world, x + dx, y, z + ROW, null) == null,
            "generator " + dx + " has no live ports until fully assembled");
    }

    private void assemble() {
        for (int dx : ALL) {
            disconnected(dx);
            var missing = Assemblies.of(world).missing(x + dx, y, z + ROW);
            test.expect(missing.size() == 1 && FRAME.equals(missing.getFirst().part()), "one frame completes generator " + dx);
            put(dx, 1, FRAME);
        }
    }

    private void supply() {
        for (int dx : ALL) {
            var power = EnergyLookup.find(world, x + dx, y + 1, z + ROW, Direction.UP);
            test.expect(power != null && power.getCapacity() == CAPACITY && !power.canInsert() && power.canExtract()
                && power.insert(100, false) == 0, "generator " + dx + " exports through the frame and rejects incoming power");
        }
        var items = ItemLookup.find(world, x + BIO, y + 1, z + ROW, Direction.UP);
        var canisters = ItemLookup.find(world, x + LAVA, y + 1, z + ROW, Direction.UP);
        var fluid = FluidLookup.find(world, x + LAVA, y, z + ROW, Direction.WEST);
        test.expect(FluidLookup.find(world, x + BIO, y + 1, z + ROW, null) == null
            && items != null && items.insert(new ItemStack(FluidContainers.LAVA, 1), true) == 0
            && canisters != null && canisters.insert(new ItemStack(WHEAT, 1), true) == 0
            && canisters.insert(new ItemStack(FluidContainers.WATER, 1), true) == 0
            && canisters.insert(new ItemStack(FluidContainers.LAVA, 1), true) == 1
            && at(LAVA).fuel().isEmpty(), "the upper ports keep crops and lava canisters separate");
        test.expect(items != null && !items.canExtract() && items.insert(new ItemStack("Ingredient_Stick", 1), false) == 0
            && items.insert(new ItemStack("Plant_Crop_Carrot_Item", 1), true) == 1
            && items.insert(new ItemStack("Plant_Seeds_Wheat", 1), true) == 1 && at(BIO).fuel().isEmpty()
            && items.insert(new ItemStack(WHEAT, 1), false) == 1, "the upper slot accepts crops and seeds without burning wood");
        test.expect(fluid != null && fluid.capacity() == 4_000 && !fluid.canExtract()
            && fluid.insert("Water", 1_000, false) == 0 && fluid.insert("Lava", 5_000, true) == 4_000 && fluid.amount() == 0
            && fluid.insert("Lava", 99, false) == 99 && fluid.extract("Lava", 1, false) == 0,
            "the four-bucket inlet rejects water, extraction and overfilling");

        at(FULL_BIO).setEnergy(CAPACITY);
        at(FULL_LAVA).setEnergy(CAPACITY);
        var crops = ItemLookup.find(world, x + FULL_BIO, y, z + ROW, Direction.NORTH);
        var lava = FluidLookup.find(world, x + FULL_LAVA, y + 1, z + ROW, Direction.UP);
        test.expect(crops != null && crops.insert(new ItemStack(WHEAT, 2), false) == 2
            && lava != null && lava.insert("Lava", 4_500, false) == 4_000, "both full generators can queue fuel");
    }

    private void release() {
        var charge = CompactGenerator.CODEC.encode(at(BIO), new ExtraInfo()).asDocument();
        double resin = CompactGenerator.burnTime(new ItemStack("Circuitry_Plant_Resin"));
        charge.put("Duration", new org.bson.BsonDouble(resin));
        charge.put("Burning", new org.bson.BsonDouble(resin - 12.25));
        var restored = CompactGenerator.CODEC.decode(charge, new ExtraInfo());
        test.expect(resin == 300 && restored.burning() == 287.75 && restored.burningShare() == 287.75 / 300,
            "a partially consumed resin charge keeps its full duration and remaining burn after reload");
        test.expect(at(LAVA).fluidAmount() == 99 && at(LAVA).getAmount() == 0 && !at(LAVA).generating(),
            "an incomplete 100 mB charge stays in the inlet");
        var tank = FluidLookup.find(world, x + LAVA, y + 2, z + ROW, Direction.UP);
        test.expect(tank != null && tank.insert("Lava", 1, false) == 1, "a tank above the frame supplies the last millibucket");
        test.expect(at(FULL_BIO).fuelLeft() == 30 && at(FULL_LAVA).fluidAmount() == 4_000,
            "a full reserve consumes neither crop nor lava");
        for (int dx : new int[] {FULL_BIO, FULL_LAVA}) {
            var base = EnergyLookup.find(world, x + dx, y, z + ROW, Direction.NORTH);
            var head = EnergyLookup.find(world, x + dx, y + 1, z + ROW, Direction.EAST);
            test.expect(base != null && head != null && head.extract(2_000, true) == 1_024
                && base.extract(700, false) == 700 && head.extract(700, false) == 324 && base.extract(1, false) == 0
                && at(dx).getAmount() == CAPACITY - 1_024, "both faces of generator " + dx + " share one output budget");
        }
    }

    private void almostFull() {
        for (int dx : new int[] {FULL_BIO, FULL_LAVA}) {
            var g = at(dx);
            test.expect(g.isFull() && !g.generating() && g.burningShare() > 0 && g.burningShare() < 1,
                "generator " + dx + " holds a partial burn at capacity");
            test.expect(g.extract(1, false) == 1, "make room for a single unit of energy at " + dx);
        }
    }

    private void interrupt() {
        for (int dx : new int[] {FULL_BIO, FULL_LAVA}) {
            var g = at(dx);
            double burn = g.burning();
            double duration = g.lava() ? 6 : 15;
            test.expect(g.getAmount() == CAPACITY && Math.abs(duration - 1025.0 / (128 * 20) - burn) < 1e-6,
                "generator " + dx + " fills the last unit and stops spending fuel");
            var saved = CompactGenerator.CODEC.decode(CompactGenerator.CODEC.encode(g, new ExtraInfo()), new ExtraInfo());
            if (!test.expect(saved != null, "decode saved generator " + dx)) {
                continue;
            }
            saved.copySettingsFrom(g);
            var queued = saved.fuel().getItemStack((short) 0);
            test.expect(saved.getAmount() == CAPACITY && saved.burning() == burn && saved.fuelLeft() == g.fuelLeft()
                && saved.lava() == g.lava() && (g.lava() ? saved.fluidAmount() == 3_900
                    : !ItemStack.isEmpty(queued) && WHEAT.equals(queued.getItemId()) && queued.getQuantity() == 1),
                "saving generator " + dx + " preserves the active charge and waiting fuel");
            test.expect(g.extract(1_024, false) == 1_024, "leave room for more generation after rebuilding " + dx);
            put(dx, 1, "air");
            test.later(1, () -> {
                loose(dx);
                test.expect(at(dx).getAmount() == CAPACITY - 1_024 && at(dx).burning() == burn,
                    "the first tick without a frame spends no more fuel at " + dx);
            });
            test.later(12, () -> {
                loose(dx);
                test.expect(at(dx).getAmount() == CAPACITY - 1_024 && at(dx).burning() == burn,
                    "removing the frame freezes the unfinished burn in generator " + dx);
                put(dx, 1, FRAME);
                test.later(4, () -> {
                    disconnected(dx);
                    test.expect(Assembly.FIT.equals(Blocks.state(world, x + dx, y, z + ROW)),
                        "quick replacement restarts fitting on generator " + dx);
                });
                test.later(2 * world.getTps(), () -> {
                    disconnected(dx);
                    test.expect(Assembly.UNFOLD.equals(Blocks.state(world, x + dx, y, z + ROW)),
                        "the new unfolding motion continues through the previous return deadline at " + dx);
                });
            });
        }
    }

    private void running() {
        for (int dx : new int[] {BIO, LAVA}) {
            var g = at(dx);
            var active = SignalReadings.read(world, x + dx, y + 1, z + ROW, SignalReadings.Kind.ACTIVITY);
            test.expect(g.madePerTick() == 85.3f && active != null && active.level() == 15
                && Generators.BURNING.equals(Blocks.state(world, x + dx, y, z + ROW))
                && Inspector.inspect(world, x + dx, y + 1, z + ROW).stream().anyMatch(line -> line.contains("85.3 E")),
                "the frame, Probe and running model agree on generator " + dx + " making 2,560 E per second");
        }
        test.expect(at(BIO).fuel().isEmpty() && at(LAVA).fluidAmount() == 0, "each running burner consumed one charge");
    }

    private void rebuilt() {
        for (int dx : new int[] {FULL_BIO, FULL_LAVA}) {
            var g = at(dx);
            double duration = g.lava() ? 6 : 15;
            test.expect(Assemblies.isReady(world, x + dx, y, z + ROW)
                && Blocks.base(world, x + dx, y + 1, z + ROW) == BlockPos.pack(x + dx, y, z + ROW)
                && g.getAmount() == CAPACITY && Math.abs(duration - 2049.0 / (128 * 20) - g.burning()) < 1e-6,
                "rebuilding generator " + dx + " resumes the original charge for exactly 1,024 E");
            put(dx + 1, 1, "Circuitry_Battery");
        }
        test.place(x + FULL_BIO, y, z + ROW + 1, "Signals_Lever", Direction.UP);
        test.place(x + FULL_LAVA, y + 1, z + ROW + 2, "Circuitry_Fluid_Tank", Direction.UP);
        test.place(x + FULL_LAVA, y + 1, z + ROW + 1, "Circuitry_Fluid_Pipe", Direction.UP);
    }

    private void delivery() {
        for (int dx : new int[] {FULL_BIO, FULL_LAVA}) {
            var battery = EnergyLookup.find(world, x + dx + 1, y + 1, z + ROW, null);
            test.expect(battery != null && battery.getAmount() > 0 && at(dx).outPerTick() > 0 && at(dx).generating(),
                "a battery beside the upper frame restarts generator " + dx);
        }
        test.expect(LeverInteraction.use(world, x + FULL_BIO, y, z + ROW + 1), "pause the bio generator");
        var source = FluidLookup.find(world, x + FULL_LAVA, y + 1, z + ROW + 2, Direction.NORTH);
        test.expect(source != null && source.insert("Lava", 300, false) == 300, "fill the tank beside the upper pipe");
        String adjustment = PipeInteraction.adjust(world, x + FULL_LAVA, y + 1, z + ROW + 1,
            new BlockHit(Direction.SOUTH, 0, 0, .45));
        test.expect("circuitry.fluidRouting.pull".equals(adjustment), "set the tank end of the pipe to pull");
    }

    private void pause() {
        var g = at(FULL_BIO);
        double left = g.fuelLeft();
        long stored = g.getAmount();
        test.later(12, () -> {
            var stopped = at(FULL_BIO);
            test.expect(stopped.paused() && !stopped.generating() && stopped.fuelLeft() == left && stopped.getAmount() == stored,
                "a stop signal pauses fuel and delivery without losing charge");
            test.expect(LeverInteraction.use(world, x + FULL_BIO, y, z + ROW + 1), "release the generator stop signal");
        });
    }

    private void resumed() {
        test.expect(!at(FULL_BIO).paused() && at(FULL_BIO).generating(), "the generator restarts after the stop signal clears");
        var source = FluidLookup.find(world, x + FULL_LAVA, y + 1, z + ROW + 2, Direction.NORTH);
        var level = SignalReadings.read(world, x + FULL_LAVA, y + 1, z + ROW, SignalReadings.Kind.FLUID);
        test.expect(source != null && source.amount() == 200 && at(FULL_LAVA).fluidAmount() == 4_000
            && level != null && level.level() == 15, "the pipe tops up through the upper frame and leaves the excess in the tank");
    }

    private void spent() {
        for (int dx : new int[] {BIO, LAVA}) {
            var g = at(dx);
            long expected = (dx == BIO ? 15L : 6L) * 20 * 128;
            test.expect(g.getAmount() == expected && g.burning() == 0 && !g.generating()
                && Assembly.BUILT.equals(Blocks.state(world, x + dx, y, z + ROW)),
                "generator " + dx + " stops after one charge with exactly " + expected + " E");
            put(dx, 1, "air");
        }
    }

    private void longFuel() {
        // Leave room for exactly one second of production.
        for (int dx : new int[] {BIO, LAVA}) at(dx).setEnergy(CAPACITY - 20 * 128);
        var crops = ItemLookup.find(world, x + BIO, y, z + ROW, Direction.NORTH);
        var lava = FluidLookup.find(world, x + LAVA, y + 1, z + ROW, Direction.UP);
        var soul = new ItemStack("Circuitry_Unholy_Intelligence");
        test.expect(soul.isValid() && crops != null && crops.insert(soul, false) == 1,
            "the Bio Generator accepts Unholy Intelligence through its item port");
        test.expect(lava != null && lava.insert("SheolFire", 100, false) == 100 && lava.insert("Lava", 1, false) == 0,
            "the Lava Generator accepts Sheol Fire without mixing it with lava");
    }

    private void savedLongFuel() {
        var hot = at(LAVA);
        var resumed = CompactGenerator.CODEC.decode(CompactGenerator.CODEC.encode(hot, new ExtraInfo()), new ExtraInfo());
        var screen = FuelGeneratorPage.openLava(InstrumentSnapshot.viewer(), world, new Vector3i(x + LAVA, y, z + ROW));
        var labels = InstrumentSnapshot.read(screen).labels();
        test.expect(resumed.fluidAmount() == 0 && resumed.doseSeconds() == 40 && "Sheol Fire".equals(resumed.fuelName())
                && "Sheol Fire".equals(labels.get("#FuelLabel")) && labels.get("#Dose").contains("40")
                && "0 / 4,000 mB".equals(labels.get("#TankAmount")),
            "the last dose keeps its Sheol Fire name and 40 s rate on screen and after reload, got "
                + labels.get("#FuelLabel") + " and " + labels.get("#Dose"));
        test.expect(hot.fluidPort(Direction.UP).insert("SheolFire", 100, false) == 100,
            "queue another Sheol Fire charge behind a paused burn");
        for (int dx : new int[] {BIO, LAVA}) {
            var g = at(dx);
            var saved = CompactGenerator.CODEC.decode(CompactGenerator.CODEC.encode(g, new ExtraInfo()), new ExtraInfo());
            double seconds = dx == BIO ? 3000 : 40;
            var states = new CompactGenerator[] {g, saved, g.clone()};
            for (int i = 0; i < states.length; i++) {
                var copy = states[i];
                test.expect(copy.getAmount() == CAPACITY && Math.abs(copy.burning() - (seconds - 1)) < 1e-6
                        && Math.abs(copy.burningShare() - (seconds - 1) / seconds) < 1e-6
                        && (dx == BIO ? copy.fuel().isEmpty() : copy.fluidAmount() == 100 && copy.doseSeconds() == 40
                            && "SheolFire".equals(copy.fluidPort(Direction.UP).fluid()) && Math.abs(copy.fuelLeft() - 79) < 1e-6),
                    switch (i) { case 0 -> "live"; case 1 -> "reloaded"; default -> "cloned"; }
                        + " generator " + dx + " retains the " + (int) seconds + " s fuel and queued stock");
            }
        }
    }

    private void loose(int dx) {
        disconnected(dx);
        var missing = Assemblies.of(world).missing(x + dx, y, z + ROW);
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + dx, y, z + ROW))
            && missing.size() == 1 && missing.getFirst().clear() && FRAME.equals(missing.getFirst().part())
            && missing.getFirst().pos() == BlockPos.pack(x + dx, y + 1, z + ROW)
            && Assemblies.parts(world, BlockPos.pack(x + dx, y, z + ROW)).length == 0,
            "generator " + dx + " shows only its base and has one open frame slot");
    }

    private void dismantled() {
        for (int dx : new int[] {BIO, LAVA}) {
            loose(dx);
            test.expect(at(dx).getAmount() == (dx == BIO ? 15L : 6L) * 20 * 128,
                "removing the frame preserves the energy stored in generator " + dx);
        }
    }
}
