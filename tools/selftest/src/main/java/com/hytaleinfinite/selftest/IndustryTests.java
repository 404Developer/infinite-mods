package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.energy.PowerClock;
import com.hytaleinfinite.circuitry.fluid.FluidPump;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.*;

/** Exercise actual placed controllers, hand transfer, finite extraction and mounted sockets on a server. */
record IndustryTests(SelfTest test, World world, int x, int y, int z) {
    private static final String HEART = "Circuitry_Heart_Module";

    int schedule() {
        test.step(3, () -> MetalRouteTests.verify(test));
        test.step(3, () -> MetalRouteTests.recovery(test));
        var slots = new SlotModuleTests(test, world, x, 298, z);
        slots.schedule();
        new GeneratorContainerTests(test, world, x, 309, z).schedule();
        new FilteredRecoveryTests(test, world, x + 3, 291, z + 5).schedule();
        var pumps = new PumpTests(test, world, x + 1, y + 8, z + 1);
        pumps.schedule();
        test.step(0, () -> {
            for (int a = 0; a <= 25; a++) for (int b = 0; b <= 5; b++) for (int c = 0; c <= 13; c++) {
                if (!Blocks.isClear(Blocks.type(world, x + a, y + b, z + c))) {
                    Blocks.place(world, x + a, y + b, z + c, "air", UP);
                }
            }
        });
        test.step(1, this::costs);
        test.step(3, this::place);
        test.step(12, this::assemble);
        int ready = 7 * world.getTps() + 24;
        var inputs = new InputModeTests(test, world, x + 5, y + 12, z + 11);
        inputs.schedule(ready);
        int distillation = new DistillationTests(test, world, x, y + 1, z).schedule(ready);
        poweredExtenders(ready);
        burst(ready + 21);
        new TaintedReserveTests(test, world, x + 21, y + 1, z + 20).schedule(ready);
        test.step(ready, this::supply);
        test.step(ready + 5, this::start);
        for (int i = 1; i <= 8; i++) test.step(ready + i * 10, () -> {
            var p = FluidProcessors.at(world, x + 5, y + 1, z + 6);
            if (p != null && p.inlet().amount() > 0) p.setEnergy(50_000);
        });
        int end = ready + 5 * world.getTps() + 26;
        test.step(end, this::verify);
        var outputs = new TaintedOutputTests(test, world, x + 5, y + 1, z + 6);
        if ("industry".equals(System.getProperty("infinite.test"))) {
            var visitor = new PretendPlayer(58);
            test.step(ready, () -> {
                visitor.join();
                test.when(visitor::hasJoined, 4 * world.getTps(), () -> {
                    visitor.keepUp(true);
                    pumps.live(visitor);
                });
            });
            test.step(end + 3, () -> fit(visitor));
            int closed = outputs.schedule(end + 18, visitor);
            return Math.max(slots.screens(inputs.screens(closed + 6, visitor) + 2, visitor), distillation);
        }
        return Math.max(outputs.schedule(end + 18, null), distillation);
    }

    private void costs() {
        for (int rate : new int[]{15, 20, 30, 45, 60}) {
            boolean aligned = true;
            for (int wake = 0; wake < rate; wake++) {
                int moved = 0;
                for (int t = wake; t < wake + rate; t++) {
                    moved += WorldTicks.steps(t, rate, 20);
                    aligned &= moved == (t + 1) * 20 / rate - wake * 20 / rate;
                }
                aligned &= moved == 20;
            }
            test.expect(aligned, "a late fluid supply matches every scheduled boiler draw at " + rate + " TPS");
        }
        for (int rate : new int[]{20, 30, 60}) {
            double progress = 0, carry = 0;
            long paid = 0;
            float tick = 1f / rate;
            for (int n = 0; n < Math.ceil(3.75 * rate); n++) {
                double due = carry + PowerClock.work(64, tick, 3.75 - progress, 1);
                paid += PowerClock.whole(due);
                carry = PowerClock.remainder(due);
                progress += PowerClock.duration(tick);
            }
            test.expect(paid == 4_800 && carry < 1e-6, "one 3.75-second wash costs 4,800 E at " + rate + " TPS");
        }
    }

    private void poweredExtenders(int ready) {
        int px = x + 10, py = y + 1, pz = z + 12;
        String bank = "Circuitry_Bank_Module";
        test.step(3, () -> test.place(px, py, pz, "Circuitry_Pulverizer", UP));
        test.step(ready, () -> test.expect(ModulePlacement.support(world, px + 1, py, pz, bank, WEST) == WEST
                && Blocks.place(world, px + 1, py, pz, bank, ModulePlacement.rotation(WEST)),
            "a Pulverizer accepts a Power Bank Extender on a machine socket"));
        test.step(ready + 6, () -> {
            var mill = PoweredMachines.at(world, px, py, pz);
            test.expect(mill.moduleLimit() == 8 && mill.slotsUsed() == 0 && mill.getCapacity() == 2_525_000
                    && mill.insert(10_000, true) == 1_256 && mill.insert(10_000, false) == 1_256,
                "one powered extension adds four free slots, 2,500,000 E and 1,000 E of input");
            test.expect(ModulePlacement.support(world, px + 2, py, pz, bank, WEST) == WEST
                    && Blocks.place(world, px + 2, py, pz, bank, ModulePlacement.rotation(WEST))
                    && Blocks.place(world, px + 3, py, pz, "Circuitry_Synergy_Module", ModulePlacement.rotation(WEST)),
                "another powered extension can support a real upgrade");
        });
        test.step(ready + 12, () -> {
            var mill = PoweredMachines.at(world, px, py, pz);
            test.expect(mill.moduleLimit() == 9 && mill.slotsUsed() == 1 && mill.speedFactor() == 1.75
                    && mill.getCapacity() == 5_025_000 && mill.insert(10_000, true) == 2_256,
                "a second powered extension reaches nine slots and preserves its storage and transfer benefits");
            mill.setEnergy(5_025_000);
            for (int i = 3; i > 0; i--) test.place(px + i, py, pz, "air", UP);
        });
        test.step(ready + 18, () -> {
            var mill = PoweredMachines.at(world, px, py, pz);
            test.expect(mill.moduleLimit() == 4 && mill.fittedCapacity() == 25_000 && mill.getAmount() == 5_025_000
                    && mill.insert(1, false) == 0, "unplugging a charged mill retains the surplus and blocks refills");
        });
    }

    /** Meter the same loaded mill and a cold- or warm-biome chiller through actual accelerated jobs. */
    private void burst(int ready) {
        int px = x + 10, py = y + 1, pz = z + 12, cx = x + 19;
        String drive = "Circuitry_Burst_Module";
        String bank = "Circuitry_Bank_Module";
        test.step(3, () -> test.place(cx, py, pz, FluidProcessors.CHILLER, UP));
        test.step(12, () -> {
            for (var part : Assemblies.of(world).missing(cx, py, pz)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
            }
        });
        test.step(ready, () -> {
            test.expect(ModulePlacement.support(world, px + 1, py, pz, drive, WEST) == WEST
                    && Blocks.place(world, px + 1, py, pz, drive, ModulePlacement.rotation(WEST)),
                "mount a Burst Module on the restored mill");
            boolean mounted = false;
            for (var side : ALL) {
                int a = cx + side.dx, b = py + side.dy, c = pz + side.dz;
                var face = side.opposite();
                if (!Blocks.isClear(Blocks.type(world, a, b, c)) || ModulePlacement.support(world, a, b, c, bank, face) != face)
                    continue;
                mounted = Blocks.place(world, a, b, c, bank, ModulePlacement.rotation(face))
                    && Blocks.place(world, a + side.dx, b + side.dy, c + side.dz, drive, ModulePlacement.rotation(face));
                break;
            }
            test.expect(mounted, "mount a Burst Module through the chiller's Power Bank Extender");
        });
        int tps = world.getTps(), start = ready + 2 * tps;
        test.step(start, () -> {
            var mill = PoweredMachines.at(world, px, py, pz);
            var chiller = FluidProcessors.at(world, cx, py, pz);
            test.expect(mill.speedFactor() == 8 && mill.workCost() == 32 && chiller.speedFactor() == (chiller.cold() ? 16 : 8)
                    && chiller.workCost() == (chiller.cold() ? 16 : 32) && chiller.getCapacity() == 2_550_000
                    && chiller.insert(5_000, true) == 1_256,
                "stored Burst seconds accelerate both processors without multiplying their draw");
            mill.setEnergy(10_000);
            chiller.setEnergy(10_000);
            test.expect(mill.input().addItemStack(new ItemStack("Ore_Copper")).succeeded()
                    && chiller.select("ice") && chiller.inlet().insert("Water", 1000, false) == 1000,
                "supply ore and water for the accelerated jobs");
        });
        test.step(start + 3, () -> {
            var mill = PoweredMachines.at(world, px, py, pz);
            var chiller = FluidProcessors.at(world, cx, py, pz);
            test.expect(mill.getAmount() == 10_000 - 3 * 20 * 32 / tps && mill.progressShare() > 0
                    && chiller.getAmount() == 10_000 - 3 * 20 * (chiller.cold() ? 16 : 32) / tps && chiller.progressShare() > 0,
                "three real Burst ticks debit the base rate on both drives");
        });
        test.step(start + 2 * tps, () -> {
            var mill = PoweredMachines.at(world, px, py, pz);
            var chiller = FluidProcessors.at(world, cx, py, pz);
            test.expect(!mill.output().isEmpty() && mill.getAmount() == 9_800 && !chiller.output().isEmpty()
                    && chiller.getAmount() == (chiller.cold() ? 9_800 : 9_200),
                "the final partial tick costs only the remaining Burst time for ore and ice, balances "
                    + mill.getAmount() + " and " + chiller.getAmount());
        });
    }

    private void place() {
        test.place(x + 5, y + 1, z + 6, FluidProcessors.TAINTED, UP);
        test.place(x + 4, y + 1, z + 12, "Circuitry_High_Capacity_Battery", UP);
        test.place(x + 12, y + 1, z + 6, PoweredMachine.SPLICER, UP);
        test.place(x + 18, y + 1, z + 6, PoweredMachine.CENTRIFUGE, UP);
        test.place(x + 18, y + 1, z + 5, "Circuitry_Fluid_Attachment", UP);
        test.place(x + 18, y + 1, z + 7, "Circuitry_Fluid_Attachment", UP);
        test.place(x + 23, y + 1, z + 6, "Circuitry_Fluid_Pump", UP);
        test.place(x + 23, y, z + 6, "Circuitry_Oil_Sand", UP);
        var rock = new String[] {"Rock_Shale", "Rock_Volcanic", "Rock_Basalt", "Circuitry_Oil_Sand"};
        for (int a = 0; a < 4; a++) for (int b = 0; b < 4; b++) test.place(x + 3 + a, y, z + 4 + b, rock[b], UP);
    }

    private void assemble() {
        for (int a : new int[] {5, 12, 18}) {
            var missing = Assemblies.of(world).missing(x + a, y + 1, z + 6);
            test.expect(missing.size() == (a == 5 ? 9 : a == 12 ? 4 : 1), "advanced assembly cell count " + a);
            for (var spot : missing) {
                test.place(BlockPos.x(spot.pos()), BlockPos.y(spot.pos()), BlockPos.z(spot.pos()), spot.part(), UP);
            }
        }
    }

    private PoweredMachine machine(int dx) {
        return PoweredMachines.at(world, x + dx, y + 1, z + 6);
    }

    private void supply() {
        var battery = com.hytaleinfinite.circuitry.energy.Batteries.at(world, x + 4, y + 1, z + 12);
        battery.setEnergy(20_000);
        battery.setOutputLimit(100);
        battery.socket().setItemStackForSlot((short) 0, new ItemStack("Circuitry_Electric_Drill"));
        var p = FluidProcessors.at(world, x + 5, y + 1, z + 6);
        test.expect(p.tainted() && p.multiplier() == 3 && p.select("fractionate"), "four stone types maximize distillate");
        p.cycleFraction();
        p.cycleFraction();
        boolean before = p.isOutlet(WEST);
        p.reverse(WEST);
        test.expect(before != p.isOutlet(WEST) && p.fluidPort(WEST).canExtract() == !before
            && p.clone().isOutlet(WEST) == !before, "reverse the west liquid socket without touching the others");
        test.expect(p.inlet().insert("CrudeOil", 1000, false) == 1000, "feed a single oil sample");
        p.setEnergy(50_000);
        var c = machine(18);
        var other = com.hytaleinfinite.circuitry.fluid.FluidAttachment.at(world, x + 18, y + 1, z + 5);
        var water = com.hytaleinfinite.circuitry.fluid.FluidAttachment.at(world, x + 18, y + 1, z + 7);
        test.expect(other.insert("Naphtha", 12_000, false) == 12_000 && water.insert("Water", 6_000, false) == 6_000,
            "fill two extra inlets with a larger volume of different liquids");
        var bag = new SimpleItemContainer((short) 1);
        var acid = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), "SulfuricAcid");
        bag.setItemStackForSlot((short) 0, acid);
        test.expect(c.exchange(bag, (short) 0, acid, false), "Centrifuge accepts a labelled acid sample");
        test.expect(c.input().addItemStack(new ItemStack("Circuitry_Concentrate_Iron")).succeeded(), "load concentrate");
        c.setEnergy(50_000);
        var press = machine(12);
        press.input().setItemStackForSlot((short) 0, new ItemStack(HEART));
        press.input().setItemStackForSlot((short) 1, new ItemStack("Circuitry_Speed_Module", 3));
        press.input().setItemStackForSlot((short) 2, new ItemStack("Circuitry_Efficiency_Module"));
        press.input().setItemStackForSlot((short) 3, new ItemStack("Circuitry_Fluid_Module"));
        press.setEnergy(100_000);
        FluidPump.at(world, x + 23, y + 1, z + 6).insert(1000, false);
        for (int i = 0; i < 2; i++) {
            test.expect(Blocks.place(world, x + 17 - i, y + 1, z + 6,
                i == 0 ? "Circuitry_Extender_Module" : "Circuitry_Synergy_Module", ModulePlacement.rotation(EAST)),
                "place nested fitting " + i);
        }
        test.expect(Blocks.place(world, x + 19, y + 1, z + 6, "Circuitry_Acceptor_Module", ModulePlacement.rotation(WEST)),
            "attach additional input");
    }

    private void start() {
        var p = FluidProcessors.at(world, x + 5, y + 1, z + 6);
        test.expect(p.outlet(0).capacity() == 16_000 && p.clone().outlet(0).capacity() == 16_000,
            "the selected outlet keeps its full sixteen buckets after cloning");
        test.expect(p.getAmount() == 0 && (p.progressShare() > 0 || p.outlet(0).amount() > 0), "tainted work uses its whole reserve");
        var c = machine(18);
        test.expect(c.moduleLimit() >= 8 && c.speedFactor() == 1.75f, "extension and nested synergy apply to one host");
        var port = EnergyLookup.find(world, x + 19, y + 1, z + 6, EAST);
        test.expect(port != null && port.insert(6000, true) == 5000 && c.fittedCapacity() >= 500_000,
            "acceptor has an independent 5000 E socket and adds storage");
        var second = EnergyLookup.find(world, x + 19, y + 1, z + 6, EAST);
        test.expect(port != null && second != null && port.insert(3_000, false) == 3_000
            && second.insert(5_000, true) == 2_000 && port.insert(5_000, false) == 2_000
            && second.insert(1, false) == 0, "all callers share one real socket budget and simulations spend none");
    }

    private void fit(PretendPlayer visitor) {
        var fitting = machine(12).output().getItemStack((short) 0);
        if (!test.expect(visitor.hasJoined() && !ItemStack.isEmpty(fitting), "bring the spliced Heart to the Centrifuge")) return;
        var pos = new Vector3i(x + 18, y + 2, z + 7);
        visitor.stand(pos.x + .5, pos.y, pos.z + 2.5);
        if (!test.expect(visitor.place(fitting, pos, RotationTuple.NONE),
                "a normal placement event can fit the loaded Heart to a piston")) return;
        machine(12).output().clear();
        test.later(6, () -> {
            var c = machine(18);
            var port = FluidLookup.find(world, pos.x, pos.y, pos.z, SOUTH);
            test.expect(c.speedModules() == 3 && c.efficiencyModules() == 1 && c.speedFactor() == 3.25f
                && port != null && port.canInsert(), "a mounted Heart applies repeated effects and exposes its inlet");
            test.expect(MachineModule.cycle(world, pos.x, pos.y, pos.z) != null,
                "the Heart can reverse its Fluid Module with the wrench");
        });
        test.later(11, () -> {
            var port = FluidLookup.find(world, pos.x, pos.y, pos.z, SOUTH);
            test.expect(port != null && port.canExtract() && port.extract("MineralSlurry", 250, true) == 250,
                "the reversed Heart exports the real separated liquid");
        });
    }

    private void verify() {
        var battery = com.hytaleinfinite.circuitry.energy.Batteries.at(world, x + 4, y + 1, z + 12);
        var cell = battery.socket().getItemStack((short) 0);
        test.expect(battery.getAmount() == 10_000 && battery.outputLimit() == 100
            && com.hytaleinfinite.circuitry.equipment.Equipment.energy(cell) == 10_000,
            "a portable power bank charges exactly one drill while keeping its export limit");
        var p = FluidProcessors.at(world, x + 5, y + 1, z + 6);
        test.expect(p.inlet().amount() == 0 && p.outlet(0).amount() == 750 && p.outlet(0).fluid().equals("SulfuricAcid")
            && p.outlet(1).amount() == 0, "recover triple acid alone from fraction three");
        var c = machine(18);
        var crystals = c.output().getItemStack((short) 0);
        test.expect(!ItemStack.isEmpty(crystals) && crystals.getQuantity() == 3 && crystals.getItemId().equals("Circuitry_Crystal_Iron")
            && c.fluidPort(null).amount() == 250 && c.fluidPort(null).fluid().equals("MineralSlurry"),
            "a hand-fed bath consumes acid and produces three crystals and slurry");
        var other = com.hytaleinfinite.circuitry.fluid.FluidAttachment.at(world, x + 18, y + 1, z + 5);
        var water = com.hytaleinfinite.circuitry.fluid.FluidAttachment.at(world, x + 18, y + 1, z + 7);
        c.input().addItemStack(new ItemStack("Circuitry_Concentrate_Iron"));
        test.expect(water.amount() == 6_000 && other.amount() == 12_000 && c.feed(world, x + 18, y + 1, z + 6).inlet() == water,
            "the next job finds water despite a fuller attachment with an unrelated reagent");
        var heart = machine(12).output().getItemStack((short) 0);
        test.expect(!ItemStack.isEmpty(heart) && HEART.equals(heart.getItemId())
            && "Circuitry_Speed_Module,Circuitry_Speed_Module,Circuitry_Speed_Module,Circuitry_Efficiency_Module,Circuitry_Fluid_Module"
                .equals(heart.getFromMetadataOrNull("CircuitryFittings", Codec.STRING))
            && machine(12).input().isEmpty(), "the Heart preserves repeated effects and pays for each fitting once");
        var pump = FluidPump.at(world, x + 23, y + 1, z + 6);
        test.expect(pump.fluidPort(null).amount() == 1000 && "CrudeOil".equals(pump.fluidPort(null).fluid())
            && pump.getAmount() == 488 && "Soil_Sand".equals(Blocks.type(world, x + 23, y, z + 6).getId()),
            "consume an oil deposit only once and leave sand");
    }
}
