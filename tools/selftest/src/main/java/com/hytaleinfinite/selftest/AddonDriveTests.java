package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.CompactGenerator;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.transmission.DroneStation;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Observe actual work, charge, overuse and recovery on running drives. */
record AddonDriveTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MILL = "Circuitry_Pulverizer";
    private static final String BURST = "Circuitry_Burst_Module";
    private static final String HEART = "Circuitry_Heart_Module";
    private static final String SPEED = "Circuitry_Speed_Module";
    private static final String ORE = "Ore_Copper";
    private static final int[] SPOTS = {4, 11, 18, 25};

    int schedule() {
        int rate = world.getTps();
        int ready = 7 * rate + 18;
        int start = ready + rate;
        test.step(0, this::clear);
        test.step(2, this::build);
        test.step(10, this::assemble);
        test.step(ready, this::fit);
        test.step(start, this::supply);
        test.step(start + rate / 2, this::running);
        test.step(start + rate, this::dispatch);
        test.step(start + rate * 3, this::spent);
        test.step(start + rate * 4, () -> checkDrives("recovering", 5f / 6, -1));
        test.step(start + rate * 6, this::delivered);
        test.step(start + rate * 15, this::saturated);
        test.step(start + rate * 16, this::removed);
        test.step(start + rate * 24, this::stored);
        test.step(start + rate * 24 + 2, this::clear);
        return start + rate * 24 + 5;
    }

    private void clear() {
        for (int b = y + 5; b >= y - 2; b--) {
            for (int a = x + 1; a <= x + 29; a++) {
                for (int c = z + 1; c <= z + 29; c++) {
                    if (Blocks.type(world, a, b, c) != BlockType.EMPTY) Blocks.place(world, a, b, c, "air", UP);
                }
            }
        }
    }

    private void build() {
        test.place(x + 4, y, z + 4, MILL, UP);
        test.place(x + 11, y, z + 4, FluidProcessors.CHILLER, UP);
        test.place(x + 18, y, z + 4, CompactGenerators.BIO, UP);
        test.place(x + 25, y, z + 4, CompactGenerators.LAVA, UP);
        test.place(x + 4, y, z + 14, "Circuitry_Large_Generator", UP);
        for (int dx : new int[]{11, 18, 25}) test.place(x + dx, y, z + 14, MILL, UP);
        test.place(x + 4, y, z + 24, FieldMachines.BREAKER, UP);
        test.place(x + 4, y, z + 25, "Rock_Stone", UP);
        test.place(x + 11, y, z + 24, MiningMachines.LASER, UP);
        for (int dx : new int[]{18, 25}) test.place(x + dx, y, z + 24, Transmission.STATION, UP);
    }

    private void assemble() {
        for (int dx : SPOTS) {
            for (var part : Assemblies.of(world).missing(x + dx, y, z + (dx == 4 ? 14 : 4))) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
            }
            for (var part : Assemblies.of(world).missing(x + dx, y, z + 24)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
            }
        }
    }

    boolean mount(int dx, int dz, String... parts) {
        String id = parts.length == 1 ? parts[0] : HEART;
        for (var side : ALL) {
            int a = x + dx + side.dx, b = y + side.dy, c = z + dz + side.dz;
            var face = side.opposite();
            if (!Blocks.isClear(Blocks.type(world, a, b, c)) || ModulePlacement.support(world, a, b, c, id, face) != face)
                continue;
            if (!HEART.equals(id)) return Blocks.place(world, a, b, c, id, ModulePlacement.rotation(face));
            var stack = new ItemStack(HEART).withMetadata("CircuitryFittings", Codec.STRING, String.join(",", parts));
            return MachineActor.consult(world, new UUID(0xade, dx), "Test upgrade builder",
                user -> PretendPlayer.place(user, stack, new Vector3i(a, b, c), ModulePlacement.rotation(face)));
        }
        return false;
    }

    private void fit() {
        for (int dx : SPOTS) test.expect(mount(dx, 4, BURST), "fit Burst to drive at " + dx);
        test.expect(mount(4, 14, BURST), "fit Burst to a large generator");
        test.expect(mount(11, 14, SPEED, SPEED, "Circuitry_Efficiency_Module", "Circuitry_Synergy_Module",
            "Circuitry_Capacitor", "Circuitry_Bank_Module", "Circuitry_Processing_Module", "Circuitry_Yield_Module"),
            "place an eight-part Heart using the real placement event");
        test.expect(mount(18, 14, BURST, BURST), "place a Heart containing two Burst Modules");
        test.expect(mount(25, 14, BURST), "fit Burst to a mill for sustained load");
        test.expect(mount(4, 24, BURST) && mount(11, 24, BURST), "fit Burst to the breaker and idle laser");
        if (breaker().crops()) breaker().toggleCrops();
        breaker().setEnergy(10_000);
        laser().setEnergy(20_000);
        test.expect(link(), "connect the two drone stations");
    }

    private PoweredMachine mill(int dx) { return PoweredMachines.at(world, x + dx, y, z + (dx == 4 ? 4 : 14)); }
    private FluidProcessor chiller() { return FluidProcessors.at(world, x + 11, y, z + 4); }
    private CompactGenerator tower(int dx) { return CompactGenerators.at(world, x + dx, y, z + 4); }
    private Generator large() { return Generators.at(world, x + 4, y, z + 14); }
    private FieldMachine breaker() { return FieldMachines.at(world, x + 4, y, z + 24); }
    private MiningMachine laser() { return MiningMachines.at(world, x + 11, y, z + 24); }
    private DroneStation station(int dx) { return Transmission.at(world, x + dx, y, z + 24); }
    private boolean link() {
        return Transmission.link(world, BlockPos.pack(x + 18, y, z + 24), BlockPos.pack(x + 25, y, z + 24));
    }

    private static int count(PoweredMachine m, String id) {
        return m.contents().stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void supply() {
        checkDrives("stored", 8, 1);
        verify("active breaker", FieldMachine.CODEC, breaker(), FieldMachine::clone, (float) breaker().speedFactor(), 5f / 6, -1);
        var legacy = PoweredMachine.CODEC.encode(mill(4), new ExtraInfo()).asDocument();
        legacy.put("Burst", Codec.FLOAT.encode(3.25f, new ExtraInfo()));
        var restored = PoweredMachine.CODEC.decode(legacy, new ExtraInfo());
        test.expect(PoweredMachine.CODEC.encode(restored, new ExtraInfo()).asDocument().getNumber("Burst").doubleValue() == 3.25,
            "a pre-existing float charge survives the signed drive codec");
        var mixed = mill(11);
        test.expect(mixed.slotsUsed() == 1 && mixed.speedModules() == 2 && mixed.efficiencyModules() == 1
            && mixed.yieldModules() == 1 && mixed.processingModules() == 1 && mixed.speedFactor() == 2.75f
            && mixed.workCost() == 149 && mixed.fittedCapacity() == 4_525_000,
            "one Heart combines two speed drives, efficiency, synergy, energy, bank, parallel work and yield");
        for (int dx : new int[]{4, 11, 25}) {
            mill(dx).setEnergy(25_000);
            test.expect(mill(dx).input().addItemStack(new ItemStack(ORE, dx == 11 ? 4 : 24)).succeeded(),
                "load copper ore into the mill at " + dx);
        }
        chiller().setEnergy(25_000);
        test.expect(chiller().select("ice") && chiller().inlet().insert("Water", 4000, false) == 4000,
            "supply enough water for sustained freezing");
        test.expect(tower(18).fuel().addItemStack(new ItemStack("Circuitry_Bio_Briquette")).succeeded()
            && tower(25).fluidPort(UP).insert("Lava", 1000, false) == 1000
            && large().liquid().insert("CrudeOil", 2000, false) == 2000, "fuel all three generators");
    }

    private void running() {
        checkDrives("discharging", 8, .5);
        test.expect(count(mill(4), ORE) == 23 && chiller().progressShare() > 0
            && tower(18).getAmount() > 0 && tower(25).getAmount() > 0 && large().getAmount() > 0,
            "a half-second of Burst finishes one ore and advances ice and three fuel burns");
    }

    private void dispatch() {
        checkDrives("charge exhausted", 1, 0);
        test.expect(mount(18, 24, BURST) && station(18).insert(6000, false) == 6000
            && station(18).input().addItemStack(new ItemStack(ORE)).succeeded(),
            "launch cargo with a fresh drive and no prior charge");
    }

    private void spent() {
        checkDrives("overused", 5f / 6, -2);
        var pad = station(18);
        test.expect(pad.carrying() && pad.status() == DroneStation.Status.FLYING
            && Math.abs(pad.duration() - 4.2) < 1e-5, "overuse affects drone cruise, preserving hatch time " + pad.duration());
        verify("outbound drone", DroneStation.CODEC, pad, DroneStation::clone, pad.duration(), 4.2f, -2);
        test.expect(Inspector.inspect(world, x + 4, y, z + 4).stream().anyMatch(s -> s.contains("idle for 2 s"))
            && Inspector.inspect(world, x + 11, y, z + 24).stream().anyMatch(s -> s.contains("4 s stored")),
            "the probe distinguishes recovery from stored charge");
        // One second charged, 50 ms at normal speed, then 20% longer cycles at every server rate.
        double fuel = 8 + .05 + 1.95 / 1.2;
        test.expect(tower(18).getAmount() == (long) (128 * 20 * fuel)
            && tower(25).getAmount() == (long) (128 * 20 * fuel)
            && large().getAmount() == (long) (512 * 20 * fuel)
            && Math.abs(tower(18).burning() / tower(18).burnFactor() + fuel - 160) < 1e-6
            && Math.abs(tower(25).fuelLeft() / tower(25).burnFactor() + fuel - 60) < 1e-6
            && Math.abs(large().fuelLeft() / large().burnFactor() + fuel - 20) < 1e-6,
            "all three burners conserve fuel at fractional rates, produced " + tower(18).getAmount()
                + ", " + tower(25).getAmount() + " and " + large().getAmount());
        var mixed = mill(11);
        // Four batches make four dust and sixteen fines. The mill packs nine fines into one more dust.
        test.expect(count(mixed, ORE) == 0 && count(mixed, "Circuitry_Dust_Copper") == 5
            && count(mixed, "Circuitry_Dust_Small_Copper") == 7 && mixed.getAmount() == 25_000 - 5 * 20 * 149 * 4 / 11,
            "two mixed-Heart cycles produce four paid jobs with yield, balance " + mixed.getAmount()
                + " and stock " + mixed.contents());
        mill(4).setEnergy(0);
        chiller().setEnergy(0);
        for (int dx : new int[]{18, 25}) tower(dx).setEnergy(tower(dx).fittedCapacity());
        large().setEnergy(large().fittedCapacity());
    }

    private void delivered() {
        checkDrives("recharged", 8, 1);
        double balance = DroneStation.CODEC.encode(station(18), new ExtraInfo()).asDocument().getNumber("Burst").doubleValue();
        test.expect(Math.abs(balance + 3.4) < 1e-6,
            "the 4.2-second flight debits through touchdown before 0.8 seconds of recovery, seconds " + balance);
        test.expect(station(18).contents().isEmpty() && station(25).contents().equals(java.util.List.of(new ItemStack(ORE)))
            && link(), "the throttled flight lands exactly once before unlinking");
        test.expect(Blocks.type(world, x + 4, y, z + 25) == BlockType.EMPTY && breaker().getAmount() == 4760
            && !breaker().output().isEmpty() && breaker().burstSeconds() > 0, "the breaker completes one paid stroke then recovers");
    }

    private void saturated() {
        var mill = mill(25);
        verify("sustained load", PoweredMachine.CODEC, mill, m -> (PoweredMachine) m.clone(), mill.speedFactor(), 5f / 6, -12);
        test.expect(count(mill, ORE) == 17 && mill.status() == PoweredMachine.Status.WORKING,
            "a throttled mill finishes seven of 24 jobs after 15 seconds, left " + count(mill, ORE));
        for (var side : ALL) {
            int a = x + 25 + side.dx, b = y + side.dy, c = z + 14 + side.dz;
            var block = Blocks.withoutState(Blocks.type(world, a, b, c));
            if (block != null && BURST.equals(block.getId())) test.place(a, b, c, "air", UP);
        }
    }

    private void removed() {
        verify("removed Burst", PoweredMachine.CODEC, mill(25), m -> (PoweredMachine) m.clone(), mill(25).speedFactor(), 1, 0);
    }

    private void stored() {
        verify("two Burst fittings in a Heart", PoweredMachine.CODEC, mill(18), m -> (PoweredMachine) m.clone(),
            mill(18).speedFactor(), 8, 24);
        checkDrives("one fitted Burst at capacity", 8, 12);
        var lens = laser();
        test.expect(!lens.running() && lens.getAmount() == 20_000
            && MiningMachine.CODEC.encode(lens.clone(), new ExtraInfo()).asDocument().getNumber("Burst").doubleValue() == 12,
            "an idle mining laser stores twelve seconds without firing or granting authority");
    }

    private void checkDrives(String stage, float factor, double reserve) {
        verify("mill " + stage, PoweredMachine.CODEC, mill(4), m -> (PoweredMachine) m.clone(), mill(4).speedFactor(), factor, reserve);
        verify("chiller " + stage, FluidProcessor.CODEC, chiller(), FluidProcessor::clone,
            chiller().speedFactor() / (chiller().cold() ? 2 : 1), factor, reserve);
        for (int dx : new int[]{18, 25}) {
            verify("tower " + dx + " " + stage, CompactGenerator.CODEC, tower(dx), CompactGenerator::clone,
                tower(dx).speedFactor(), factor, reserve);
        }
        verify("large generator " + stage, Generator.CODEC, large(), Generator::clone, large().speedFactor(), factor, reserve);
    }

    private <T> void verify(String label, BuilderCodec<T> codec, T machine, UnaryOperator<T> copy,
                            float speed, float expected, double target) {
        var data = codec.encode(machine, new ExtraInfo());
        double balance = data.asDocument().getNumber("Burst").doubleValue();
        var saved = codec.decode(data, new ExtraInfo());
        var cloned = codec.encode(copy.apply(saved), new ExtraInfo()).asDocument();
        test.expect(Math.abs(balance - target) < .051 && Math.abs(speed - expected) < 1e-5
            && cloned.getNumber("Burst").doubleValue() == balance,
            label + " retains the signed reserve on save and clone, seconds " + balance + ", speed " + speed);
    }
}
