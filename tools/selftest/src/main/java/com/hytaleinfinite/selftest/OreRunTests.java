package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Feed one raw ore to each line and pass only its actual intermediate stacks to the next machine. */
record OreRunTests(SelfTest test, World world, int x, int z) {
    private record Metal(String name, int secondsPerDust) {
        boolean selective() { return "Silver".equals(name); }
        int refineryCost() { return selective() ? 4800 : 3200; }
        int washCost() { return selective() ? 14_336 : 9600; }
        int total() { return refineryCost() + washCost() + 122_880 + 12 * 640 * secondsPerDust; }
    }
    private static final List<Metal> ORES = List.of(
        new Metal("Iron", 5), new Metal("Copper", 5), new Metal("Silver", 5), new Metal("Gold", 5),
        new Metal("Thorium", 9), new Metal("Cobalt", 5), new Metal("Adamantite", 10), new Metal("Mithril", 15),
        new Metal("Onyxium", 2), new Metal("Prisma", 2));
    private static final int REFINER = 86, SPINNER = 91, FORGE = 96;
    private static final int[] OVENS = {33, 37, 48, 124};

    int schedule() {
        int rate = world.getTps(), first = 9 * rate + 5;
        int wash = first + 6 + Math.ceilDiv(15 * rate, 4) + 2;
        int resume = wash + 6 + Math.ceilDiv(28 * rate, 5) + 3;
        int forge = resume + Math.ceilDiv(28 * rate, 5) + 3;
        int smelt = forge + 17;
        int i = 0;
        for (var metal : ORES) {
            var line = new Line(metal, i++);
            test.step(1, line::clear);
            test.step(5, line::build);
            test.step(14, line::assemble);
            test.step(first - 12, line::fit);
            if (metal.selective() || metal.name.equals("Cobalt")) {
                test.step(first, line::raw);
                test.step(first + 5 * rate + 1, line::lastUnit);
                test.step(first + 5 * rate + 6, line::bar);
            }
            test.step(first, line::load);
            test.step(first + 6, line::refine);
            test.step(wash, line::wash);
            test.step(wash + 6, line::spin);
            test.step(resume, line::topUp);
            test.step(forge, line::forge);
            test.step(forge + 5, line::focus);
            test.step(smelt, line::smelt);
            test.step(smelt + metal.secondsPerDust * rate + 1, line::collect);
        }
        return smelt + 15 * rate + 4;
    }

    private final class Line {
        final Metal ore;
        final int a, b, offset;
        boolean live = true;

        Line(Metal ore, int i) {
            this.ore = ore;
            a = x + 3 + 6 * (i % 5);
            b = z + 5 + 14 * (i / 5);
            offset = i * 12;
        }

        void check(boolean ok, String what) {
            live &= test.expect(ok, ore.name + " line " + what);
        }

        void clear() {
            for (int height : new int[]{REFINER, SPINNER, FORGE}) clear(a, height, b);
            for (int i = offset; i < offset + 12; i++) clear(px(i), py(i), pz(i));
        }

        void clear(int a, int y, int b) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int h = 2; h >= 0; h--) {
                if (!Blocks.isClear(Blocks.type(world, a + dx, y + h, b + dz))) test.place(a + dx, y + h, b + dz, "air", UP);
            }
        }

        int px(int i) { return x + 3 + i % 6 * 5; }
        int py(int i) { return OVENS[i / 30]; }
        int pz(int i) { return z + 3 + i / 6 % 5 * 6; }

        void build() {
            test.place(a, REFINER, b, FluidProcessors.REFINERY, UP);
            test.place(a, SPINNER, b, PoweredMachine.CENTRIFUGE, UP);
            test.place(a, FORGE, b, AtomicForges.ID, UP);
            for (int i = offset; i < offset + 12; i++) test.place(px(i), py(i), pz(i), "Circuitry_Powered_Furnace", UP);
        }

        void assemble() {
            for (int height : new int[]{REFINER, SPINNER, FORGE}) assemble(a, height, b);
            for (int i = offset; i < offset + 12; i++) assemble(px(i), py(i), pz(i));
        }

        void assemble(int a, int y, int b) {
            for (var part : Assemblies.of(world).missing(a, y, b)) {
                var cell = part.pos();
                test.place(BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell), part.part(), UP);
            }
        }

        void fit() {
            check(Blocks.place(world, a - 1, SPINNER, b, "Circuitry_Fluid_Module", ModulePlacement.rotation(EAST)),
                "mounts one liquid inlet");
        }

        // The same furnace processes raw ore first, then one of the twelve Forge dusts.
        void raw() {
            var furnace = PoweredMachines.at(world, px(offset), py(offset), pz(offset));
            var top = ItemLookup.find(world, px(offset), py(offset), pz(offset), UP);
            test.expect(top != null && top.insert(new ItemStack("Ore_" + ore.name), false) == 1,
                "load raw " + ore.name + " for direct powered smelting");
            furnace.setEnergy(3_199);
        }

        void lastUnit() {
            var furnace = PoweredMachines.at(world, px(offset), py(offset), pz(offset));
            test.expect(furnace.output().isEmpty() && !furnace.input().isEmpty() && furnace.progressShare() > .98
                && furnace.progressShare() < 1, "raw " + ore.name + " waits for the last E of a five-second melt");
            furnace.setEnergy(furnace.getAmount() + 1);
        }

        void bar() {
            var furnace = PoweredMachines.at(world, px(offset), py(offset), pz(offset));
            var out = ItemLookup.find(world, px(offset), py(offset), pz(offset), DOWN);
            var bar = out.extract(100, item -> true, false);
            test.expect(new ItemStack("Ingredient_Bar_" + ore.name).equals(bar)
                    && furnace.getAmount() == 0 && furnace.input().isEmpty() && furnace.output().isEmpty(),
                "raw " + ore.name + " produces one bar for 3,200 E");
        }

        void load() {
            var source = ItemLookup.find(world, a, REFINER, b, UP);
            var feed = FluidLookup.find(world, a, REFINER, b, UP);
            var refiner = FluidProcessors.at(world, a, REFINER, b);
            check(source != null && feed != null && feed.insert("SheolFire", 249, false) == 249
                    && source.insert(new ItemStack("Ore_" + ore.name), false) == 1
                    && refiner.recipe().id().equals("extract" + ore.name),
                "auto-detects a single raw ore in 249 mB of Sheol Fire");
            refiner.setEnergy(ore.refineryCost());
        }

        void refine() {
            if (!live) return;
            var p = FluidProcessors.at(world, a, REFINER, b);
            check(p.getAmount() == ore.refineryCost() && p.progressShare() == 0 && p.inlet().insert("SheolFire", 1, false) == 1,
                "holds the first payment until 250 mB is present");
        }

        void wash() {
            if (!live) return;
            var p = FluidProcessors.at(world, a, REFINER, b);
            var clumps = ItemLookup.find(world, a, REFINER, b, DOWN).extract(100, s -> true, false);
            var rinse = FluidLookup.find(world, a - 1, SPINNER, b, WEST);
            var spinner = PoweredMachines.at(world, a, SPINNER, b);
            if (ore.selective()) check(spinner.cycleProgram() && spinner.selective(), "select the 5.6 s Silver acid wash");
            var target = ItemLookup.find(world, a, SPINNER, b, UP);
            check(new ItemStack("Circuitry_Concentrate_" + ore.name, 2).equals(clumps)
                    && p.getAmount() == 0 && p.inlet().amount() == 0 && p.input().isEmpty() && p.output().isEmpty()
                    && FluidLookup.find(world, a, REFINER, b, DOWN).extract("Lava", 1000, false) == 100
                    && target.insert(clumps, false) == 2 && rinse.insert("SulfuricAcid", 999, false) == 999,
                "returns 100 mB lava and sends both concentrates to the Centrifuge for " + ore.refineryCost() + " E");
            spinner.setEnergy(ore.washCost() / 2);
        }

        void spin() {
            if (!live) return;
            var spinner = PoweredMachines.at(world, a, SPINNER, b);
            var rinse = FluidLookup.find(world, a - 1, SPINNER, b, WEST);
            check(spinner.getAmount() == ore.washCost() / 2 && spinner.progressShare() == 0 && rinse.insert("SulfuricAcid", 1001, false) == 1001,
                "refuses a short bath before admitting two full acid washes");
        }

        void topUp() {
            if (!live) return;
            // Two selective Silver washes exceed the bare Centrifuge's 10,000 E buffer.
            var spinner = PoweredMachines.at(world, a, SPINNER, b);
            var exit = ItemLookup.find(world, a, SPINNER, b, DOWN).outputsOnly();
            var gems = exit.extract(100, s -> true, true);
            check(new ItemStack("Circuitry_Crystal_" + ore.name, 3).equals(gems)
                    && spinner.getAmount() == 0 && FluidLookup.find(world, a - 1, SPINNER, b, WEST).amount() == 1000,
                "holds exactly three crystals and one unused acid dose after " + ore.washCost() / 2 + " E");
            spinner.setEnergy(ore.washCost() / 2);
        }

        void forge() {
            if (!live) return;
            var spinner = PoweredMachines.at(world, a, SPINNER, b);
            var gems = ItemLookup.find(world, a, SPINNER, b, DOWN).extract(100, s -> true, false);
            var top = ItemLookup.find(world, a, FORGE, b, UP);
            var p = AtomicForges.at(world, a, FORGE, b);
            check(new ItemStack("Circuitry_Crystal_" + ore.name, 6).equals(gems)
                    && spinner.getAmount() == 0 && spinner.input().isEmpty() && spinner.output().isEmpty()
                    && FluidLookup.find(world, a - 1, SPINNER, b, WEST).amount() == 0
                    && FluidLookup.find(world, a, SPINNER, b, UP).extract("MineralSlurry", 1000, false) == 500,
                "recovers six crystals and 500 mB slurry for " + ore.washCost() + " E");
            if (!live) return;
            check(top.insert(new ItemStack("Circuitry_Prism_Dust", 12), false) == 12
                    && top.insert(gems, false) == 6 && p.cost() == 20_480 && p.laser(20_479, false) == 20_479,
                "shares twelve Prism Dust between the two catalyst trays");
        }

        void focus() {
            if (!live) return;
            var p = AtomicForges.at(world, a, FORGE, b);
            check(p.laserEnergy() == 20_479 && p.output().isEmpty() && p.water() == 0
                    && p.laser(102_401, false) == 102_401, "holds the last E and accepts the other five charges");
        }

        void smelt() {
            if (!live) return;
            var p = AtomicForges.at(world, a, FORGE, b);
            var dust = ItemLookup.find(world, a, FORGE, b, DOWN).extract(100, s -> true, false);
            check(new ItemStack("Circuitry_Dust_" + ore.name, 12).equals(dust) && p.input().isEmpty()
                    && p.output().isEmpty() && p.water() == 0 && p.getAmount() == 0 && p.laserEnergy() == 0,
                "produces twelve dust with 122,880 optical E and no water");
            if (!live) return;
            for (int i = offset; i < offset + dust.getQuantity(); i++) {
                var furnace = PoweredMachines.at(world, px(i), py(i), pz(i));
                var top = ItemLookup.find(world, px(i), py(i), pz(i), UP);
                if (furnace == null || top == null || top.insert(dust.withQuantity(1), false) != 1) {
                    check(false, "cannot supply furnace " + i);
                    return;
                }
                furnace.setEnergy(640L * ore.secondsPerDust);
            }
        }

        void collect() {
            if (!live) return;
            int total = 0;
            for (int i = offset; i < offset + 12; i++) {
                var furnace = PoweredMachines.at(world, px(i), py(i), pz(i));
                var out = ItemLookup.find(world, px(i), py(i), pz(i), DOWN);
                var bar = out.extract(100, s -> true, false);
                if (new ItemStack("Ingredient_Bar_" + ore.name).equals(bar) && furnace.getAmount() == 0
                        && furnace.input().isEmpty() && furnace.output().isEmpty()) total++;
            }
            check(total == 12, "recovered " + total + " bars for " + ore.total() + " E");
        }
    }
}
