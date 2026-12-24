package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.accelerator.Accelerator;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.accelerator.FieldDetector;
import com.hytaleinfinite.circuitry.accelerator.FieldDevice;
import com.hytaleinfinite.circuitry.accelerator.QuantumResearch;
import com.hytaleinfinite.circuitry.ui.AcceleratorPage;
import com.hytaleinfinite.circuitry.ui.ResearchPage;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Three independent paths and two grades of research station, all running on the server's actual tick. */
final class AcceleratorTests {
    private static final String WAFER = "Circuitry_Prism_Wafer";
    private static final String MATRIX = "Circuitry_Prism_Matrix";
    private static final String EXOTIC = "Circuitry_Exotic_Matter";
    private static final String PHASE = "Circuitry_Phase_Crystal";
    private static final String ECHO = "Circuitry_Echo_Shard";
    private static final String CORE = "Circuitry_Quantum_Core";
    private static final String PRISM = "Circuitry_Core_Prism";
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final long POWER = 160_000;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private long energy;
    private float progress;

    AcceleratorTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 1;
        this.z = z;
    }

    int schedule() {
        int tps = world.getTps();
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(13, this::assemble);
        test.step(20, this::launch);
        int passage = 20 + Math.ceilDiv(tps, 2) + 2;
        test.step(passage, this::pass);
        test.step(passage + 4, () -> put(5, 6, "air"));
        test.step(passage + 10, () -> suspend(FieldDevice.Status.PATH));
        test.step(passage + 20, () -> {
            suspended();
            test.expect("Fault".equals(state(5, 8)) && loop(5).alignment().contains(BlockPos.toString(
                BlockPos.pack(x + 5, y, z + 6))), "fault points to the missing channel");
            put(5, 6, Accelerators.CHANNEL);
        });
        test.step(passage + 36, () -> {
            test.expect(loop(5).working() && loop(5).progressShare() > progress, "the repaired loop keeps paid distance");
            put(5, 9, "Signals_Constant");
        });
        test.step(passage + 43, () -> suspend(FieldDevice.Status.SIGNAL));
        test.step(passage + 57, this::reverse);
        test.step(passage + 66, this::blocked);
        test.step(passage + 74, this::resume);
        test.step(passage + 90 + 4 * tps, this::matter);
        test.step(50 + 11 * tps, this::phase);
        test.step(50 + 14 * tps, this::extendedLoops);
        int ready = 40 + 4 * tps;
        test.step(ready - 10, () -> put(13, 19, "Signals_Constant"));
        test.step(ready, this::research);
        test.step(ready + 7, this::researchPaused);
        test.step(ready + tps, this::researchSave);
        test.step(ready + 2 * tps, this::echo);
        test.step(ready + 5 * tps, this::bond);
        test.step(ready + 9 * tps, this::prism);
        test.step(ready + 10 * tps, this::chooseLastFirst);
        test.step(ready + 12 * tps, this::tandem);
        test.step(ready + 15 * tps, this::recovery);
        test.step(ready + 15 * tps + 12, this::unbuilt);
        return ready + 15 * tps + 13;
    }

    private void clear() {
        for (int dx = 2; dx <= 24; dx++) {
            for (int dz = 3; dz <= 20; dz++) {
                for (int h = 2; h >= -1; h--) {
                    if (Blocks.type(world, x + dx, y + h, z + dz) != BlockType.EMPTY) {
                        Blocks.place(world, x + dx, y + h, z + dz, "air", UP);
                    }
                }
            }
        }
    }

    private void put(int dx, int dz, String id) {
        test.place(x + dx, y, z + dz, id, UP);
    }

    private String state(int dx, int dz) {
        return Blocks.state(world, x + dx, y, z + dz);
    }

    private Accelerator loop(int dx) {
        return Accelerators.at(world, x + dx, y, z + 8);
    }

    private QuantumResearch station(int dx) {
        return Accelerators.research(world, x + dx, y, z + 18);
    }

    private void ring(int dx, int radius, int depth) {
        boolean success = true;
        for (var part : Accelerators.ring(radius, depth)) {
            success &= Blocks.place(world, x + dx + part.dx(), y, z + 8 + part.dz(), part.id(), part.rotation());
        }
        test.expect(success, "place a complete field loop at " + dx);
    }

    private void build() {
        ring(5, 1, 2);
        ring(13, 2, 4);
        ring(21, 2, 2);
        put(7, 7, "Signals_Lamp");
        for (int dx : new int[]{5, 13}) {
            test.expect(Blocks.place(world, x + dx, y, z + 18, Accelerators.RESEARCH, RotationTuple.NONE),
                "place the research controller at " + dx);
        }
    }

    private void assemble() {
        for (int dx : new int[]{5, 13}) {
            var missing = Assemblies.of(world).missing(x + dx, y, z + 18);
            test.expect(missing.size() == 3 && missing.stream().allMatch(site -> FRAME.equals(site.part())
                && site.accepts(PRISM) && BlockPos.z(site.pos()) == z + 18), "research outlines three sockets in a vertical square");
            test.expect(EnergyLookup.find(world, x + dx, y, z + 18, SOUTH) == null
                && ItemLookup.find(world, x + dx, y, z + 18, UP) == null, "assembly ports stay sealed before fitting");
            for (var site : missing) {
                test.place(BlockPos.x(site.pos()), BlockPos.y(site.pos()), BlockPos.z(site.pos()), dx == 5 ? FRAME : PRISM, UP);
            }
        }
    }

    private void load(int dx, int dz, String id, int count) {
        var port = ItemLookup.find(world, x + dx, y, z + dz, UP);
        var stack = new ItemStack(id, count);
        test.expect(port != null && !port.canExtract() && port.insert(stack, true) == count
            && port.insert(stack, false) == count, "top feed accepts " + count + " " + id);
    }

    private void take(int dx, int dz, String id, int count) {
        var port = ItemLookup.find(world, x + dx, y, z + dz, DOWN);
        var items = port == null ? null : port.extract(64, s -> id.equals(s.getItemId()), false);
        test.expect(!ItemStack.isEmpty(items) && items.getQuantity() == count && !port.canInsert()
            && port.extract(1, s -> true, true) == null, "collect exactly " + count + " " + id + " below");
    }

    private void launch() {
        var small = loop(5);
        test.expect(small.aligned() && small.detectors() == 2 && small.length() == 8, "smallest legal path aligns");
        small.selectRecipe(1);
        test.expect(!small.aligned() && small.minLength() == 12, "phase project needs a longer path");
        small.selectRecipe(0);
        var power = EnergyLookup.find(world, x + 5, y, z + 8, SOUTH);
        test.expect(power != null && power.insert(100_000, true) == 8192 && power.getAmount() == 0
            && !power.canExtract() && power.insert(100_000, false) == 8192 && power.insert(1, false) == 0,
            "energy simulations and per-tick intake limit");
        test.expect(BlockSides.nextEnergy(world, x + 5, y, z + 8, SOUTH) == SideMode.OFF
            && EnergyLookup.find(world, x + 5, y, z + 8, SOUTH) == null
            && BlockSides.nextEnergy(world, x + 5, y, z + 8, SOUTH) == SideMode.IMPORT,
            "wrench can close and reopen an accelerator power socket");
        test.expect(ItemLookup.find(world, x + 5, y, z + 8, EAST) == null
            && ItemLookup.find(world, x + 5, y, z + 8, UP).insert(new ItemStack(EXOTIC), false) == 0,
            "track socket and wrong feed reject items");
        load(5, 8, WAFER, 1);
        var big = loop(13);
        big.toggle();
        load(13, 8, WAFER, 1);
        big.selectRecipe(2);
        var page = AcceleratorPage.open(InstrumentSnapshot.viewer(), world, new Vector3i(x + 13, y, z + 8));
        test.expect(page != null && InstrumentSnapshot.read(page).labels().get("#Advice").contains("Remove Prism Wafer")
            && big.input().getItemStack((short) 0).getQuantity() == 1,
            "changing the stopped accelerator's recipe identifies and retains the previous feed");
        test.expect(big.input().removeItemStackFromSlot((short) 0, 1).succeeded()
            && !big.locked() && big.batches() == 0 && big.loadingHint().contains("1 Star Flakes"),
            "Starlight accepts a first launch without either earlier program");
        big.setEnergy(POWER);
        big.reverse();
        load(13, 8, "Circuitry_Star_Flakes", 1);
        big.toggle();
        loop(21).selectRecipe(1);
        test.expect(!loop(21).locked() && loop(21).aligned() && loop(21).batches() == 0,
            "Phase shift is independent on a fresh 12-block path");
        load(21, 8, EXOTIC, 1);
    }

    private void pass() {
        var meter = Accelerators.detector(world, x + 6, y, z + 7);
        var source = SignalOutputs.source(Blocks.type(world, x + 6, y, z + 7));
        var output = source == null ? null : source.sample(world, x + 6, y, z + 7);
        test.expect(output != null && output.face() == EAST && output.level() == 15
            && "Pulse".equals(state(6, 7)) && "On".equals(state(7, 7)),
            "first passage lights the reader and its outward lamp");
        test.expect(meter != null && meter.lap() == 1 && meter.charge() == 12 && meter.speed() == 4,
            "detector samples the pulse at its own centre");
        for (int level : new int[]{2, 8, 4}) {
            var changed = Accelerators.cycleDetector(world, x + 6, y, z + 7);
            test.expect(changed != null && changed.level() == level, "wrench switches the held reading to " + level);
        }
        var copy = FieldDetector.CODEC.decode(FieldDetector.CODEC.encode(meter, new ExtraInfo()), new ExtraInfo());
        test.expect(copy.mode() == 3 && copy.level() == 0, "only detector configuration survives reload");
        var small = loop(5);
        var saved = Accelerator.CODEC.decode(Accelerator.CODEC.encode(small, new ExtraInfo()), new ExtraInfo());
        var reading = SignalReadings.read(world, x + 5, y, z + 8, SignalReadings.Kind.ACTIVITY);
        test.expect(small.working() && "Working".equals(state(5, 8)) && small.usedPerTick() > 0
            && reading != null && reading.level() == 15 && saved.progressShare() == small.progressShare()
            && saved.getAmount() == small.getAmount() && saved.charge() > 0 && !saved.input().isEmpty(),
            "working path saves charged progress, contents and remaining energy");
        test.expect(Inspector.inspect(world, x + 6, y, z + 7).stream().anyMatch(s -> s.contains("Last pass")),
            "Probe reports the detector's actual sample");
        test.expect(loop(21).status() == FieldDevice.Status.POWER && loop(21).progressShare() == 0,
            "the unpowered path cannot borrow a neighbour's charge");
        loop(21).setEnergy(POWER);
    }

    private void suspend(FieldDevice.Status reason) {
        var small = loop(5);
        test.expect(small.status() == reason && !small.working() && small.charge() > 0,
            "a partial lap suspends for " + reason);
        energy = small.getAmount();
        progress = small.progressShare();
    }

    private void suspended() {
        var small = loop(5);
        test.expect(small.getAmount() == energy && small.progressShare() == progress
            && small.output().isEmpty() && !small.input().isEmpty(), "suspension neither spends nor duplicates");
    }

    private void reverse() {
        suspended();
        var small = loop(5);
        small.toggle();
        put(5, 9, "air");
        small.reverse();
        test.expect(small.reversed() && small.progressShare() == 0 && !small.input().isEmpty(),
            "reversal restarts the pulse and retains the wafer");
        small.output().setItemStackForSlot((short) 0, new ItemStack(ECHO), false);
    }

    private void blocked() {
        var small = loop(5);
        test.expect(small.status() == FieldDevice.Status.OFF && small.getAmount() == energy
            && small.aligned() && Blocks.DEFAULT_STATE.equals(state(5, 8)), "manual stop survives signal release");
        small.toggle();
    }

    private void resume() {
        var small = loop(5);
        test.expect(small.status() == FieldDevice.Status.FULL && small.getAmount() == energy
            && small.progressShare() == 0, "incompatible product prevents launch");
        take(5, 8, ECHO, 1);
        small.setEnergy(POWER);
    }

    private long matterEnergy() {
        int rate = world.getTps();
        long paid = Math.ceilDiv(8 * rate, 4) + Math.ceilDiv(8 * rate, 6);
        return paid * 64L * 20 / rate;
    }

    private void matter() {
        var small = loop(5);
        test.expect(small.batches() == 1 && small.input().isEmpty() && "Ready".equals(state(5, 8))
            && Math.abs(POWER - small.getAmount() - matterEnergy()) <= 1
            && small.costPerTick(20) == 64 && Math.abs(30 * small.costPerTick(30) - 1280) < 1e-6,
            "two laps spend 1,280 E per paid second with fractional carry from the earlier run");
        take(5, 8, EXOTIC, 2);
    }

    private void phase() {
        var big = loop(13);
        var mid = loop(21);
        test.expect(big.batches() == 1 && big.reversed() && big.input().isEmpty() && mid.batches() == 1
            && mid.input().isEmpty() && big.getAmount() < mid.getAmount(), "independent longer paths run both programs");
        take(13, 8, PHASE, 3);
        take(21, 8, PHASE, 1);
        for (int dx : new int[]{13, 21}) {
            var path = loop(dx);
            path.selectRecipe(0);
            path.setEnergy(POWER);
            load(dx, 8, WAFER, 1);
        }
        test.expect(big.speed() == 16 && mid.speed() == 9 && big.alignment().contains("200%")
            && mid.alignment().contains("150%"), "surplus track accelerates Matter surge on either route");
        test.expect(Accelerators.detector(world, x + 6, y, z + 7).level() == 0
            && Blocks.DEFAULT_STATE.equals(state(6, 7)) && !"On".equals(state(7, 7)),
            "stale reader value, glow and lamp expire together");
        // A valid chain of the same length with plain channels is insufficient.
        for (int dx : new int[]{4, 6}) {
            var rotation = Blocks.rotation(world, x + dx, y, z + 7);
            test.expect(Blocks.place(world, x + dx, y, z + 7, Accelerators.CHANNEL, rotation),
                "replace a detector with plain track");
        }
    }

    private void extendedLoops() {
        long minimum = matterEnergy();
        long extended = POWER - loop(21).getAmount();
        long doubled = POWER - loop(13).getAmount();
        test.expect(loop(13).batches() == 2 && loop(21).batches() == 2 && minimum > extended
            && extended > doubled && Math.abs(2 * doubled - minimum) <= 2 * loop(13).costPerTick(world.getTps()) + 2,
            "same feed finishes sooner on longer tracks, with roughly half the energy at double length");
        take(13, 8, EXOTIC, 2);
        take(21, 8, EXOTIC, 2);
    }

    private void lockedPreview(int dx, String discovery, String ingredients) {
        var lab = station(dx);
        lab.selectRecipe(4);
        var page = ResearchPage.open(InstrumentSnapshot.viewer(), world, new Vector3i(x + dx, y, z + 18));
        if (!test.expect(page != null, "the last imprint can be inspected before its discoveries")) return;
        var view = InstrumentSnapshot.read(page);
        test.expect(view.visible().contains("#Prerequisite") && !view.visible().contains("#Run")
            && view.controls().contains("#Prerequisite")
            && view.labels().get("#PrerequisiteText").contains(discovery)
            && view.labels().get("#Status").contains(discovery) && view.labels().get("#Status").contains("Phase binding")
            && view.labels().get("#Advice").contains(ingredients),
            "the locked imprint names the remaining steps and the ingredients for " + discovery);
        test.expect(lab.locked() && !lab.takes(new ItemStack(PHASE))
            && ItemLookup.find(world, x + dx, y, z + 18, UP).insert(new ItemStack(MATRIX), false) == 0,
            "automation respects the same station discoveries as the research page");
        boolean enabled = lab.enabled();
        long energy = lab.getAmount();
        int tier = lab.tier();
        test.expect(lab.selectPrerequisite() && lab.recipeName().equals(discovery) && !lab.locked()
            && !lab.selectPrerequisite() && lab.enabled() == enabled && lab.tier() == tier && lab.getAmount() == energy,
            "selecting " + discovery + " twice cannot skip, start or pay for a project");
        var current = ResearchPage.open(InstrumentSnapshot.viewer(), world, new Vector3i(x + dx, y, z + 18));
        if (test.expect(current != null, "a second viewer can see the selected prerequisite")) {
            var shown = InstrumentSnapshot.read(current);
            test.expect(shown.visible().contains("#Run") && !shown.visible().contains("#Prerequisite")
                && shown.labels().get("#Recipe").equals(discovery), "only the available project's Run button appears");
        }
    }

    private void research() {
        for (int dx : new int[]{5, 13}) {
            var station = station(dx);
            test.expect(Assemblies.isReady(world, x + dx, y, z + 18) && station.tier() == 0
                && Accelerators.research(world, x + dx + 1, y, z + 18) == station, "assembled station shares three sockets");
            station.selectRecipe(1);
            test.expect(station.locked() && !station.takes(0, new ItemStack(PHASE)),
                "advanced projects are visible and reject materials until discovery");
            test.expect(station.statusText().contains("Echo mapping") && !station.statusText().contains("Phase binding"),
                "Phase binding requires only Echo mapping on this station");
            if (dx == 5) {
                station.toggle();
                lockedPreview(dx, "Echo mapping", "2 Exotic Matter + 1 Prism Wafer");
                station.toggle();
            }
            station.selectRecipe(0);
            station.setEnergy(POWER);
            load(dx, 18, WAFER, 1);
            load(dx, 18, EXOTIC, 1);
            test.expect(station.loadingHint().equals("Add 1 Exotic Matter"),
                "the feed shows the exact remaining quantity after a partial deposit");
            load(dx, 18, EXOTIC, 1);
        }
    }

    private void researchPaused() {
        test.expect(station(13).status() == FieldDevice.Status.SIGNAL && station(13).getAmount() == POWER
            && station(5).working(), "signal halts only the addressed station");
        put(13, 19, "air");
    }

    private QuantumResearch save() {
        return QuantumResearch.CODEC.decode(QuantumResearch.CODEC.encode(station(13), new ExtraInfo()), new ExtraInfo());
    }

    private void researchSave() {
        var copy = save();
        test.expect(copy.tier() == 0 && copy.progressShare() == station(13).progressShare()
            && copy.progressShare() > station(5).progressShare() && !copy.input().isEmpty()
            && "Working".equals(state(13, 18)), "better cores speed up research and progress survives serialization");
    }

    private void echo() {
        test.expect(station(5).tier() == 0 && station(13).tier() == 1 && station(13).input().isEmpty()
            && save().tier() == 1, "echo discovery persists on its own station");
        take(13, 18, ECHO, 2);
        var lab = station(13);
        lab.cycleRecipe();
        test.expect(!lab.locked() && lab.recipe() == 1 && !lab.takes(0, new ItemStack(ECHO)),
            "phase binding opens with slot-specific inputs");
        load(13, 18, PHASE, 1);
        load(13, 18, ECHO, 1);
    }

    private void bond() {
        var lab = station(13);
        test.expect(lab.tier() == 2 && lab.batches() == 2 && station(5).tier() == 1 && lab.clone().tier() == 2,
            "phase binding unlocks all projects locally");
        test.expect(station(5).getAmount() == POWER - 3 * 20 * 64,
            "base Echo mapping spends 3,840 E in three seconds independently of server tick rate");
        lockedPreview(5, "Phase binding", "1 Phase Crystal + 1 Echo Shard");
        test.expect(station(5).loadingHint().contains("Collect Echo Shard"), "remaining output is named before the new batch");
        take(5, 18, ECHO, 2);
        load(5, 18, PHASE, 1);
        load(5, 18, ECHO, 1);
        take(13, 18, CORE, 1);
        lab.cycleRecipe();
        load(13, 18, CORE, 1);
        load(13, 18, "Circuitry_Core_Carbon", 1);
    }

    private void prism() {
        take(13, 18, PRISM, 2);
        station(13).cycleRecipe();
        load(13, 18, ECHO, 2);
        load(13, 18, MATRIX, 1);
    }

    private void chooseLastFirst() {
        var lab = station(5);
        take(5, 18, CORE, 1);
        test.expect(lab.tier() == 2 && lab.batches() == 2 && lab.selectRecipe(4) && !lab.locked()
            && !lab.selectPrerequisite(), "Recovery imprint needs neither Prism weaving nor Twin imprint");
        load(5, 18, MATRIX, 1);
        load(5, 18, PHASE, 1);
    }

    private void tandem() {
        take(13, 18, "Circuitry_Tandem_Module", 1);
        station(13).cycleRecipe();
        load(13, 18, PHASE, 1);
        load(13, 18, MATRIX, 1);
    }

    private void recovery() {
        take(5, 18, "Circuitry_Recovery_Module", 1);
        test.expect(station(5).batches() == 3 && station(5).tier() == 2,
            "the last project succeeds immediately after the two discoveries on a standard bench");
        take(13, 18, "Circuitry_Recovery_Module", 1);
        var saved = save();
        test.expect(saved.tier() == 2 && saved.batches() == 5 && saved.recipe() == 4 && saved.input().isEmpty()
            && saved.getAmount() > 0, "five completed projects persist with no unspent ingredients");
        test.expect(!loop(5).aligned() && loop(5).detectors() == 0 && loop(5).length() == 8,
            "a closed loop still requires a detector");
        put(14, 18, "air");
    }

    private void unbuilt() {
        test.expect(station(13).tier() == 2 && station(13).status() == FieldDevice.Status.BUILD
            && EnergyLookup.find(world, x + 13, y, z + 18, SOUTH) == null,
            "removing one core seals ports and preserves discoveries");
    }
}
