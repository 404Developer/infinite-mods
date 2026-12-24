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
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.ProcessRecipe;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Two production rows, a piped line, a detachable tower and three different chiller drives. */
record FluidProcessorTests(SelfTest test, World world, int x, int y, int z) {
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String SPEED = "Circuitry_Speed_Module";
    private static final String EFFICIENCY = "Circuitry_Efficiency_Module";
    private static final String CAP = "Circuitry_Capacitor";
    private static final long START = 50_000;

    private record Run(int dx, int dz, String id, String fluid, int dose, String ingredient,
                       String solid, int count, String liquid, int amount, double seconds) {
        boolean cold() { return dz == 24; }
    }

    private static final List<Run> RUNS = List.of(
        new Run(3, 14, "oil", "CrudeOil", 1000, "", "", 0, "HeavyOil", 1000, 2.5),
        new Run(9, 14, "catalyst", "CrudeOil", 1000, "Soil_Clay", "", 0, "Diesel", 1000, 4),
        new Run(15, 14, "cracking", "HeavyOil", 1000, "Soil_Sand_Red", "", 0, "Diesel", 2000, 2.5),
        new Run(21, 14, "biodiesel", "Biofuel", 1000, "Soil_Clay", "", 0, "Diesel", 1000, 2.5),
        new Run(3, 19, "steam", "Lava", 1000, "", "Rock_Magma_Cooled", 1, "Steam", 4000, 4),
        new Run(9, 19, "sheet", "Naphtha", 500, "Circuitry_Carbon_Fibre", "Circuitry_Carbon_Sheet", 1, "", 0, 7.5),
        new Run(15, 19, "silicon", "Water", 1000, "Soil_Sand_White", "Circuitry_Silicon", 4, "", 0, 5),
        new Run(21, 19, "ferment", "Water", 1000, "Plant_Crop_Wheat_Item", "", 0, "Biofuel", 500, 4),
        new Run(3, 24, "ice", "Water", 1000, "", "Rock_Ice", 3, "", 0, 10),
        new Run(7, 24, "magma", "Lava", 1000, "", "Rock_Magma_Cooled", 2, "", 0, 10),
        new Run(11, 24, "snow", "Steam", 1000, "", "Soil_Snow", 3, "", 0, 10),
        new Run(15, 24, "plastic", "Naphtha", 500, "", "Circuitry_Plastic", 2, "", 0, 5),
        new Run(19, 24, "carbon", "HeavyOil", 500, "", "Circuitry_Carbon_Dust", 2, "", 0, 6),
        new Run(23, 24, "crystal", "Biofuel", 1000, "", "Ingredient_Crystal_Green", 1, "", 0, 8)
    );

    int schedule() {
        int tps = world.getTps();
        test.step(0, this::clear);
        test.step(4, this::place);
        test.step(12, this::assemble);
        test.step(20, this::unfolding);
        int ready = 3 * tps + 65;
        test.step(ready, this::connect);
        test.step(ready + 10, this::supply);
        test.step(ready + 22, this::running);
        test.step(ready + 34, this::paused);
        // Keep the lever still while the independent idle circuit is measured.
        test.step(ready + 67, this::release);
        test.step(ready + 3 * tps + 20, this::disconnect);
        test.step(ready + 5 * tps + 38, this::refit);
        int end = ready + 11 * tps + 64;
        test.step(end, this::verify);
        return end + 1;
    }

    private void clear() {
        for (int dy = 3; dy >= 0; dy--) {
            for (int dx = 1; dx <= 24; dx++) {
                for (int dz = 1; dz <= (dy > 1 ? 6 : 24); dz++) {
                    if (!Blocks.isClear(Blocks.type(world, x + dx, y + dy, z + dz))) {
                        Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                    }
                }
            }
        }
    }

    private void place() {
        for (var run : RUNS) {
            place(run.dx, 0, run.dz, run.cold() ? FluidProcessors.CHILLER : FluidProcessors.REFINERY, EAST);
        }
        for (int dx : new int[] {3, 10, 16, 22}) {
            place(dx, 0, 4, FluidProcessors.REFINERY, EAST);
        }
        place(3, 2, 4, FluidProcessors.CHAMBER, EAST);
        place(6, 2, 4, FluidProcessors.CHILLER, EAST);
        place(10, 2, 4, FluidProcessors.CHAMBER, EAST);
        place(10, 3, 4, FluidProcessors.CHAMBER, EAST);
        place(22, 2, 4, FluidProcessors.CHAMBER, WEST);
        place(3, 0, 9, FluidProcessors.CHILLER, EAST);
        place(8, 0, 9, FluidProcessors.CHILLER, SOUTH);
        place(13, 0, 9, FluidProcessors.CHILLER, WEST);
    }

    private void place(int dx, int dy, int dz, String id, Direction right) {
        for (var rotation : RotationTuple.VALUES) {
            if (Blocks.rotate(rotation, 0, 1, 0).y == 1 && Direction.of(Blocks.rotate(rotation, 1, 0, 0)) == right) {
                test.expect(Blocks.place(world, x + dx, y + dy, z + dz, id, rotation), "place " + id + " turned toward " + right);
                return;
            }
        }
        test.expect(false, "no upright rotation for " + right);
    }

    private void assemble() {
        for (var run : RUNS) {
            frames(run.dx, 0, run.dz, run.cold() ? 1 : 9);
        }
        for (int dx : new int[] {3, 10, 16, 22}) {
            frames(dx, 0, 4, 9);
        }
        for (int dx : new int[] {3, 10, 22}) {
            frames(dx, 2, 4, 5);
        }
        frames(10, 3, 4, 5);
        frames(6, 2, 4, 1);
        for (int dx : new int[] {3, 8, 13}) {
            frames(dx, 0, 9, 1);
        }
    }

    private void frames(int dx, int dy, int dz, int count) {
        var missing = Assemblies.of(world).missing(x + dx, y + dy, z + dz);
        test.expect(missing.size() == count && missing.stream().allMatch(spot -> FRAME.equals(spot.part())),
            "processing assembly requires " + count + " machine frames at " + dx + " " + dy + " " + dz);
        for (var spot : missing) {
            test.place(BlockPos.x(spot.pos()), BlockPos.y(spot.pos()), BlockPos.z(spot.pos()), spot.part(), UP);
        }
    }

    private void unfolding() {
        test.expect(FluidLookup.find(world, x + 3, y, z + 4, NORTH) == null
            && EnergyLookup.find(world, x + 3, y, z + 4, SOUTH) == null
            && ItemLookup.find(world, x + 3, y, z + 9, SOUTH) == null
            && ModulePlacement.support(world, x + 5, y, z + 9, SPEED, WEST) == null,
            "processing stays offline while the parts fit");
    }

    private FluidProcessor at(int dx, int dz) {
        return FluidProcessors.at(world, x + dx, y, z + dz);
    }

    private void connect() {
        test.expect(at(3, 4).chambers() == 1 && at(10, 4).chambers() == 2
            && FluidProcessors.at(world, x + 11, y + 3, z + 4) == at(10, 4),
            "use any attached deck frame to reach the same refinery");
        test.expect("Stacked".equals(Blocks.state(world, x + 3, y, z + 4))
            && Assembly.BUILT.equals(Blocks.state(world, x + 3, y + 2, z + 4))
            && "Stacked".equals(Blocks.state(world, x + 10, y, z + 4))
            && "Stacked".equals(Blocks.state(world, x + 10, y + 2, z + 4))
            && Assembly.BUILT.equals(Blocks.state(world, x + 10, y + 3, z + 4)),
            "one crown sits on the top of each connected refinery");
        test.expect(Assembly.BUILT.equals(Blocks.state(world, x + 22, y, z + 4))
            && at(22, 4).chambers() == 0 && FluidLookup.find(world, x + 22, y + 2, z + 4, UP) == null,
            "a backward chamber remains isolated");
        test.expect(ModulePlacement.support(world, x + 2, y, z + 9, SPEED, EAST) == null
            && ModulePlacement.support(world, x + 2, y, z + 4, SPEED, EAST) == null,
            "only the outer chiller socket accepts drives");
        mount(5, 9, SPEED, WEST);
        mount(8, 11, EFFICIENCY, NORTH);
        mount(11, 9, CAP, EAST);
        test.place(x + 5, y + 2, z + 4, "Circuitry_Fluid_Pipe", UP);
        test.place(x + 16, y, z + 5, "Signals_Lever", UP);
    }

    private void mount(int dx, int dz, String id, Direction support) {
        test.expect(ModulePlacement.support(world, x + dx, y, z + dz, id, support) == support
            && Blocks.place(world, x + dx, y, z + dz, id, ModulePlacement.rotation(support)),
            "fit " + id + " against the rotated chiller frame");
    }

    private void sandInputs() {
        for (String id : List.of("Soil_Sand", "Soil_Sand_White", "Soil_Sand_Red", "Soil_Sand_Ashen")) {
            var sand = new ItemStack(id);
            var water = new FluidProcessor();
            var pocket = new SimpleItemContainer((short) 1);
            pocket.setItemStackForSlot((short) 0, sand);
            // The F menu checks takes() and then moves from the player's slot into the filtered input.
            test.expect(water.inlet().insert("Water", 8000, false) == 8000 && water.takes(sand)
                && Containers.move(pocket, (short) 0, water.input(), (short) 0, 1) == 1 && pocket.isEmpty()
                && water.recipe() != null && water.recipe().id().equals("silicon")
                && water.select("silicon") && !water.select("leach"),
                "a full automatic water refinery accepts " + id + " for silicon through the menu slot");

            var oil = new FluidProcessor();
            var items = oil.port(UP);
            test.expect(items.insert(sand, true) == 1 && oil.input().isEmpty() && items.insert(sand, false) == 1
                && oil.inlet().insert("CrudeOil", 1000, true) == 0 && oil.inlet().insert("HeavyOil", 1000, false) == 1000
                && oil.recipe() != null && oil.recipe().id().equals("cracking") && oil.select("cracking"),
                "piping " + id + " first permits heavy oil cracking");
        }
        var locked = new FluidProcessor();
        test.expect(locked.select("silicon") && !locked.takes(new ItemStack("Soil_Sand_White_Path_Half"))
            && !locked.takes(new ItemStack("Soil_Gravel_Sand_White")) && !locked.takes(new ItemStack("Rock_Sandstone"))
            && !locked.takes(new ItemStack("Soil_Quartzite_Gravel")) && locked.select("leach")
            && locked.takes(new ItemStack("Soil_Quartzite_Gravel"))
            && locked.port(UP).insert(new ItemStack("Soil_Sand_White"), false) == 0 && locked.input().isEmpty(),
            "paths, gravel and sandstone do not count as sand, and leaching stays quartzite-only");
    }

    private void supply() {
        sandInputs();
        for (var run : RUNS) {
            var p = at(run.dx, run.dz);
            test.expect(p.chiller() == run.cold() && p.select(run.id) && !p.select("missing"),
                "select " + run.id + " on the correct machine");
            var port = ItemLookup.find(world, x + run.dx + 1, y, z + run.dz, EAST);
            test.expect(port != null && port.canInsert() != run.cold()
                && port.insert(new ItemStack("Ingredient_Stick", 1), false) == 0,
                "keep foreign ingredients out of " + run.id);
            if (!run.ingredient.isEmpty()) {
                var stack = new ItemStack(run.ingredient, 1);
                test.expect(port.insert(stack, true) == 1 && p.input().isEmpty() && port.insert(stack, false) == 1
                    && port.extract(1, item -> true, false) == null, run.id + " accepts its ingredient and protects the feed");
            }
            var feed = FluidLookup.find(world, x + run.dx + 1, y, z + run.dz, EAST);
            test.expect(feed != null && !feed.canExtract() && feed.insert("Diesel", 1000, false) == 0
                && feed.insert(run.fluid, run.dose, true) == run.dose && feed.amount() == 0
                && feed.insert(run.fluid, run.dose, false) == run.dose, "meter one dose for " + run.id);
            var power = EnergyLookup.find(world, x + run.dx, y, z + run.dz, WEST);
            test.expect(power != null && power.canInsert() && !power.canExtract()
                && power.insert(2000, false) == (run.cold() ? 256 : 512) && power.insert(1, false) == 0,
                "shared per-tick power limit on " + run.id);
            p.setEnergy(START);
        }
        GaugeRecoveryTests.idle(test, at(3, 24).clone());
        test.expect("circuitry.fluidRouting.pull".equals(PipeInteraction.adjust(world, x + 5, y + 2, z + 4,
            new BlockHit(WEST, -.45, 0, 0))), "pull the middle fraction from a chamber frame");
        var cooler = FluidProcessors.at(world, x + 6, y + 2, z + 4);
        cooler.setEnergy(START);
        for (int dx : new int[] {3, 10, 16}) {
            var p = at(dx, 4);
            p.setEnergy(START);
            var inlet = FluidLookup.find(world, x + dx, y + 1, z + 4, WEST);
            test.expect(inlet != null && inlet.insert("CrudeOil", 1000, false) == 1000
                && ProcessRecipe.AUTO.equals(p.selection()) && p.recipe().id().equals("oil")
                && !p.fluidPort(SOUTH).canInsert() && !p.fluidPort(DOWN).canInsert(),
                "automatic oil recipe and segregated outlets at " + dx);
        }
        var boiler = at(22, 4);
        boiler.setEnergy(START);
        test.expect(boiler.inlet().insert("Lava", 3000, false) == 3000, "queue three steam batches in a two-batch tank");

        var fast = at(3, 9);
        fast.setEnergy(START);
        fast.inlet().insert("Naphtha", 500, false);
        fast.output().setItemStackForSlot((short) 0, new ItemStack("Ingredient_Stick", 1));
        var efficient = at(8, 9);
        efficient.setEnergy(efficient.workCost() * 20 / world.getTps() - 1);
        efficient.inlet().insert("Water", 1000, false);
        var storage = at(13, 9);
        test.expect(fast.speedModules() == 1 && fast.speedFactor() == (fast.cold() ? 3f : 1.5f)
            && fast.workCost() == (fast.cold() ? 28 : 57) && efficient.efficiencyModules() == 1
            && efficient.workCost() == (efficient.cold() ? 13 : 26)
            && storage.capacitors() == 1 && storage.fittedCapacity() == 2_050_000 && storage.inputLimit() == 2256,
            "all three chiller modules rotate with the machine");
        storage.setEnergy(1_000_000);
        test.place(x + 11, y, z + 9, "air", UP);
    }

    private static FluidProcessor reload(FluidProcessor processor) {
        return FluidProcessor.CODEC.decode(FluidProcessor.CODEC.encode(processor, new ExtraInfo()), new ExtraInfo());
    }

    private void running() {
        GaugeRecoveryTests.paid(test, at(3, 24).clone());
        GaugeRecoveryTests.paid(test, at(3, 14).clone());
        var tower = at(10, 4);
        var signal = SignalReadings.read(world, x + 11, y + 1, z + 4, SignalReadings.Kind.ACTIVITY);
        test.expect(tower.working() && tower.progressShare() > 0 && signal != null && signal.level() == 15
            && "StackedWorking".equals(Blocks.state(world, x + 10, y, z + 4))
            && "StackedWorking".equals(Blocks.state(world, x + 10, y + 2, z + 4))
            && "Working".equals(Blocks.state(world, x + 10, y + 3, z + 4))
            && Inspector.inspect(world, x + 11, y + 1, z + 4).stream().anyMatch(s -> s.contains("42.7 E")),
            "the upper model, Probe and signal reader reflect a working tower");
        var feed = at(9, 14);
        var saved = reload(feed);
        test.expect(saved.getAmount() == feed.getAmount() && saved.progressShare() == feed.progressShare()
            && saved.inlet().amount() == 1000 && !saved.input().isEmpty()
            && "catalyst".equals(saved.selection()) && !saved.select("oil"),
            "save and load a partially paid batch with its catalyst");
        var silicon = reload(at(15, 19));
        var sand = silicon.input().getItemStack((short) 0);
        test.expect(silicon.progressShare() > 0 && silicon.inlet().amount() == 1000
            && sand != null && "Soil_Sand_White".equals(sand.getItemId()) && sand.getQuantity() == 1
            && silicon.select("silicon") && !silicon.select("leach"),
            "a partially paid silicon batch keeps the original white sand through a reload");
        var storage = at(13, 9);
        test.expect(storage.capacitors() == 0 && storage.getAmount() == 1_000_000 && storage.insert(1, false) == 0
            && reload(storage).getAmount() == storage.getAmount(), "retain surplus charge after removing a capacitor");
        test.expect(at(16, 4).working() && LeverInteraction.use(world, x + 16, y, z + 5), "pause a running refinery");
        test.place(x + 4, y + 1, z + 14, "air", UP);
        test.later(1, () -> checkLoose(3, 0, 14, 1));
        var fast = at(3, 9);
        var efficient = at(8, 9);
        test.expect(fast.status() == FluidProcessor.Status.FULL && fast.getAmount() == START && fast.inlet().amount() == 500
            && efficient.status() == FluidProcessor.Status.NO_ENERGY && efficient.getAmount() == efficient.workCost() * 20 / world.getTps() - 1
            && efficient.inlet().amount() == 1000, "blocked output and low power consume nothing");
        fast.output().removeItemStackFromSlot((short) 0);
        efficient.setEnergy(START);
    }

    /** The refinery and chamber each have a surviving frame directly behind their controller. */
    private void checkLoose(int dx, int dy, int dz, int removedY) {
        int bx = x + dx, by = y + dy, bz = z + dz;
        var missing = Assemblies.of(world).missing(bx, by, bz);
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, bx, by, bz))
            && !Assemblies.isReady(world, bx, by, bz) && Assemblies.parts(world, BlockPos.pack(bx, by, bz)).length == 0
            && missing.size() == 1 && missing.getFirst().clear() && missing.getFirst().pos() == BlockPos.pack(bx + 1, y + removedY, bz)
            && Blocks.DEFAULT_STATE.equals(Blocks.state(world, bx, by, bz - 1))
            && FRAME.equals(Blocks.type(world, bx, by, bz - 1).getId())
            && Blocks.base(world, bx, by, bz - 1) == BlockPos.pack(bx, by, bz - 1),
            "losing a frame immediately separates the refinery parts at " + dx + ", " + dy + ", " + dz);
    }

    private void paused() {
        var p = at(16, 4);
        float progress = p.progressShare();
        long energy = p.getAmount();
        var offline = at(3, 14);
        float paid = offline.progressShare();
        long stored = offline.getAmount();
        test.later(10, () -> {
            var current = at(16, 4);
            test.expect(current.status() == FluidProcessor.Status.PAUSED && progress > 0
                && current.progressShare() == progress && current.getAmount() == energy && current.inlet().amount() == 1000,
                "a signal freezes work, power draw and feed");
            var idle = at(3, 14);
            test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 3, y, z + 14))
                && FluidLookup.find(world, x + 3, y, z + 14, WEST) == null && paid > 0
                && idle.progressShare() == paid && idle.getAmount() == stored && idle.inlet().amount() == 1000,
                "a missing refinery frame seals the ports and preserves the partly paid batch");
        });
    }

    private void release() {
        test.expect(LeverInteraction.use(world, x + 16, y, z + 5), "resume the refinery");
        test.place(x + 4, y + 1, z + 14, FRAME, UP);
        var fast = at(3, 9);
        test.expect(fast.working() && fast.usedPerTick() > 0 && fast.progressShare() > at(8, 9).progressShare(),
            "clearing a blocked slot restarts the accelerated chiller");
    }

    private void disconnect() {
        var tower = at(10, 4);
        var top = FluidLookup.find(world, x + 11, y + 3, z + 4, EAST);
        var saved = reload(tower);
        test.expect(top != null && !top.canInsert() && top.extract("Diesel", 500, true) == 250 && top.amount() == 250
            && saved.outlet(0).amount() == 500 && saved.outlet(1).amount() == 250 && saved.outlet(2).amount() == 250,
            "two chambers conserve the full three-way split across a save");
        test.place(x + 11, y + 2, z + 4, "air", UP);
        test.later(1, () -> {
            checkLoose(10, 2, 4, 2);
            test.expect(Assembly.BUILT.equals(Blocks.state(world, x + 10, y, z + 4))
                && Assembly.BUILT.equals(Blocks.state(world, x + 10, y + 3, z + 4))
                && top != null && top.extract("Diesel", 250, true) == 0,
                "the base regains its lid and the isolated top loses its outlet on the first tick");
        });
        test.later(10, () -> {
            var base = at(10, 4);
            test.expect(Assembly.BUILT.equals(Blocks.state(world, x + 10, y, z + 4)),
                "losing a chamber restores the standalone refinery lid");
            test.expect(base.chambers() == 0 && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 10, y + 2, z + 4))
                && top != null && top.extract("Diesel", 250, false) == 0 && base.outlet(2).amount() == 250
                && FluidLookup.find(world, x + 10, y + 3, z + 4, UP) == null,
                "a missing lower deck disconnects the upper outlet including cached ports");
        });
    }

    private void refit() {
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 10, y + 2, z + 4)),
            "the chamber remains in pieces until the missing frame is replaced");
        test.place(x + 11, y + 2, z + 4, FRAME, UP);
        test.later(2, () -> test.expect(Assembly.FIT.equals(Blocks.state(world, x + 10, y + 2, z + 4))
            && at(10, 4).chambers() == 0 && at(10, 4).outlet(2).amount() == 250
            && FluidLookup.find(world, x + 10, y + 3, z + 4, UP) == null,
            "the refitted middle chamber seals the saved fraction until its assembly completes"));
    }

    private void verify() {
        for (var run : RUNS) {
            var p = at(run.dx, run.dz);
            long ticks = (long) Math.ceil(run.seconds * world.getTps() / (p.cold() ? 2 : 1) - 1e-6);
            test.expect(p.input().isEmpty() && p.inlet().amount() == 0 && p.progressShare() == 0
                && p.getAmount() == START - ticks * (p.cold() ? 16 : run.cold() ? 32 : 64) * 20 / world.getTps()
                && p.outlet(0).fluid().equals(run.liquid) && p.outlet(0).amount() == run.amount,
                run.id + " pays only for one complete run");
            var port = ItemLookup.find(world, x + run.dx + 1, y, z + run.dz, EAST);
            var stack = port.extract(32, item -> true, false);
            test.expect(run.count == 0 ? stack == null : stack != null && stack.getQuantity() == run.count
                && run.solid.equals(stack.getItemId()) && p.output().isEmpty(), "extract exact " + run.id + " products through a frame");
        }
        var top = FluidLookup.find(world, x + 11, y + 3, z + 4, EAST);
        test.expect("Stacked".equals(Blocks.state(world, x + 10, y, z + 4))
            && "Stacked".equals(Blocks.state(world, x + 10, y + 2, z + 4))
            && Assembly.BUILT.equals(Blocks.state(world, x + 10, y + 3, z + 4)),
            "refitting the middle chamber moves the lid back to the top");
        test.expect(at(10, 4).chambers() == 2 && FluidProcessors.at(world, x + 11, y + 2, z + 4) == at(10, 4)
            && top != null && top.extract("Diesel", 500, false) == 250
            && top.extract("Diesel", 500, false) == 0 && at(10, 4).outlet(2).amount() == 0,
            "rebuilding restores access to the original diesel exactly once");
        var plastic = ItemLookup.find(world, x + 7, y + 2, z + 4, UP).extract(32, item -> true, false);
        var heavy = FluidLookup.find(world, x + 3, y, z + 4, SOUTH);
        test.expect(plastic != null && "Circuitry_Plastic".equals(plastic.getItemId()) && plastic.getQuantity() == 2
            && at(3, 4).outlet(1).amount() == 0 && heavy != null && heavy.extract("HeavyOil", 1000, false) == 500,
            "pipe naphtha to a chiller and take plastic plus the separate heavy fraction");
        test.expect(at(16, 4).outlet(0).amount() == 1000 && at(16, 4).getAmount() == at(3, 14).getAmount(),
            "pausing changes completion time without changing cost or yield");
        var boiler = at(22, 4);
        var saved = reload(boiler);
        var rock = saved.output().getItemStack((short) 0);
        test.expect(boiler.status() == FluidProcessor.Status.FULL && saved.outlet(0).amount() == 8000
            && saved.inlet().amount() == 1000 && saved.getAmount() == START - 8L * 64 * 20
            && rock != null && rock.getQuantity() == 2 && rock.getItemId().equals("Rock_Magma_Cooled"),
            "a full steam tank stops both products together and preserves the next dose");
        var fast = at(3, 9);
        var efficient = at(8, 9);
        long quickTicks = (long) Math.ceil(5 * world.getTps() / (fast.cold() ? 3 : 1.5));
        long efficientTicks = (efficient.cold() ? 5L : 10L) * world.getTps();
        test.expect(fast.getAmount() == START - fast.workCost() * quickTicks * 20 / world.getTps()
            && efficient.getAmount() == START - efficient.workCost() * efficientTicks * 20 / world.getTps(),
            "speed and efficiency change total energy per finished batch");
    }
}
