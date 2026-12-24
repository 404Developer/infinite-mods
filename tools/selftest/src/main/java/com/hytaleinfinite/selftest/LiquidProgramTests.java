package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FluidProcessor;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.ProcessRecipe;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Run every liquid program on real controllers, with independent climate, fraction and reserve checks. */
record LiquidProgramTests(SelfTest test, World world, int x, int z) {
    private static final String BEAD = "Circuitry_Catalyst_Bead";

    int schedule() {
        int first = 8 * world.getTps() + 30;
        test.step(first, this::plans);
        int index = 0;
        for (var r : ProcessRecipe.REFINERY) {
            var tower = new Rig(x + 3 + index % 5 * 6, 68 + index / 25 * 10, z + 3 + index / 5 % 5 * 6);
            tower.build(FluidProcessors.REFINERY, 2);
            tower.run(first, r, false);
            index++;
        }
        // Each section has its own actual environment palette. Restore it when the jobs are finished.
        for (boolean cold : new boolean[]{false, true}) {
            int height = cold ? 104 : 43;
            int slot = 0;
            for (var r : ProcessRecipe.CHILLER) {
                var machine = new Rig(x + 3 + slot % 3 * 9, height, z + 5 + slot / 3 * 12);
                machine.build(FluidProcessors.CHILLER, 0);
                machine.run(first, r, cold);
                new ChillerBatchTests(test, world, machine.a, height, machine.b, r, cold)
                    .schedule(first + world.getTps() * 11);
                slot++;
            }
            test.step(15, () -> climate(height, cold, first + world.getTps() * 23 + 24 - 15));
        }
        int last = first + world.getTps() * 23 + 24;
        for (int grade = 1; grade <= 3; grade++) for (int fraction = 0; fraction < 3; fraction++) {
            var rig = new Rig(x + 5 + fraction * 10, 115, z + 5 + (grade - 1) * 10);
            rig.build(FluidProcessors.TAINTED, 0);
            last = Math.max(last, rig.tainted(first, grade, fraction));
        }
        return Math.max(last + 2, new ProcessingPipeTests(test, world, x, 62, z + 16).schedule());
    }

    private void climate(int y, boolean cold, int delay) {
        var ref = Blocks.sectionRef(world, x + 5, y, z + 5);
        var store = ref.getStore();
        var key = EnvironmentSection.getComponentType();
        var prior = store.getComponent(ref, key);
        int id = Environment.getAssetMap().getIndex(cold ? "Env_Zone3" : "Env_Zone1_Plains");
        if (!test.expect(id >= 0, "native cooling environment for " + (cold ? "winter" : "plains"))) return;
        store.putComponent(ref, key, new EnvironmentSection(id));
        test.later(delay, () -> {
            if (prior == null) store.removeComponent(ref, key);
            else store.putComponent(ref, key, prior);
        });
    }

    private void plans() {
        var p = new FluidProcessor();
        for (String name : List.of("fractionate", "acid", "acidCrack", "fire", "strange", "exotic", "biodiesel", "catalyst")) {
            double time = switch (name) {
                case "acid", "catalyst", "strange", "exotic" -> 4;
                default -> 2.5;
            };
            test.expect(p.select(name) && p.recipe().seconds() == time && p.recipe().requiredChambers() == 0,
                name + " can run on any tower in " + time + " s");
        }
        var recycle = new FluidProcessor();
        test.expect(recycle.port(UP).insert(new ItemStack("Circuitry_Exotic_Matter"), false) == 1
                && recycle.inlet().insert("Lava", 1000, false) == 1000 && recycle.recipe().id().equals("exotic")
                && recycle.recipe().fluids().equals(List.of(new ProcessRecipe.Product("SulfuricAcid", 1000),
                    new ProcessRecipe.Product("SheolFire", 250, 1), new ProcessRecipe.Product("StrangeMatter", 100, 2)))
                && !recycle.select("strange"),
            "auto routes Exotic Matter into the three lava fractions without using a Prism Matrix");
        var catalyst = new ItemStack(BEAD);
        if (!test.expect(catalyst.isValid(), "a fired catalyst bead has a usable item definition")) return;
        for (String name : List.of("acid", "biodiesel", "catalyst", "minerals")) {
            test.expect(p.select(name) && p.takes(catalyst) && p.takes(new ItemStack("Soil_Clay"))
                    && !p.takes(new ItemStack("Ingredient_Crystal_Red")), name + " takes one bead or a whole clay block");
        }
        test.expect(p.select("quartz") && p.takes(catalyst) && p.recipe().inputAmount() == 250
                && p.recipe().outputItem().equals("Circuitry_Quartz_Dust"),
            "a quarter bucket of slurry can return a quartz feedstock");
    }

    private final class Rig {
        final int a, y, b;
        Rig(int a, int y, int b) { this.a = a; this.y = y; this.b = b; }

        FluidProcessor machine() { return FluidProcessors.at(world, a, y, b); }

        void build(String type, int decks) {
            test.step(1, () -> {
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                    for (int h = y + 4; h >= y - 1; h--) {
                        if (!Blocks.isClear(Blocks.type(world, a + dx, h, b + dz))) test.place(a + dx, h, b + dz, "air", UP);
                    }
                }
            });
            test.step(4, () -> {
                test.place(a, y, b, type, UP);
                for (int i = 0; i < decks; i++) test.place(a, y + 2 + i, b, FluidProcessors.CHAMBER, UP);
            });
            test.step(12, () -> {
                for (int i = 0; i <= decks; i++) {
                    for (var part : Assemblies.of(world).missing(a, y + (i == 0 ? 0 : 1 + i), b)) {
                        long cell = part.pos();
                        test.place(BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell), part.part(), UP);
                    }
                }
            });
        }

        boolean load(ProcessRecipe r) {
            var p = machine();
            var items = ItemLookup.find(world, a, y, b, UP);
            var feed = FluidLookup.find(world, a, y, b, UP);
            if (p == null || feed == null || !p.select(r.id()) || !p.input().isEmpty() || !p.output().isEmpty()
                    || feed.amount() != 0 || feed.insert(r.inputFluid(), r.inputAmount(), true) != r.inputAmount()) return false;
            if (!r.inputItem().isEmpty()) {
                var one = new ItemStack(r.inputItem());
                if (items == null || items.insert(one, true) != 1 || items.insert(one, false) != 1) return false;
            }
            return feed.insert(r.inputFluid(), r.inputAmount(), false) == r.inputAmount();
        }

        boolean collect(ProcessRecipe r, int grade) {
            var p = machine();
            var port = ItemLookup.find(world, a, y, b, DOWN);
            var item = port == null ? null : port.extract(100, stack -> true, false);
            return p.inlet().amount() == 0 && p.input().isEmpty() && p.output().isEmpty() && !p.hasIntermediate()
                && p.progressShare() == 0 && (r.outputCount() == 0 ? item == null :
                    new ItemStack(r.outputItem(), r.outputCount() * grade).equals(item));
        }

        void run(int first, ProcessRecipe r, boolean cold) {
            boolean chiller = ProcessRecipe.CHILLER.contains(r);
            double seconds = r.seconds() / (cold ? 2 : 1);
            long energy = Math.round(seconds * 20 * (!chiller ? 64 : cold ? 16 : 32));
            int ticks = (int) Math.ceil(seconds * world.getTps() - 1e-6);
            String name = (cold ? "winter " : chiller ? "plains " : "two chambers ") + r.id();
            test.step(first, () -> {
                var p = machine();
                test.expect(load(r) && p.cold() == cold && p.chambers() == (chiller ? 0 : 2)
                        && p.speedFactor() == (cold ? 2 : 1), "start " + name);
                p.setEnergy(50_000);
            });
            test.step(first + ticks - 1, () -> {
                var p = machine();
                var copy = FluidProcessor.CODEC.decode(FluidProcessor.CODEC.encode(p, new ExtraInfo()), new ExtraInfo());
                test.expect(copy.progressShare() > 0 && copy.progressShare() < 1 && copy.recipe() == r
                        && copy.getAmount() > 50_000 - energy && copy.output().isEmpty(),
                    "before the last paid tick of " + name);
            });
            test.step(first + ticks + 1, () -> {
                var p = machine();
                boolean ok = collect(r, 1);
                for (var product : r.fluids()) {
                    var out = p.outlet(product.outlet());
                    ok &= out.extract(product.fluid(), Integer.MAX_VALUE, true) == product.amount()
                        && out.extract(product.fluid(), Integer.MAX_VALUE, false) == product.amount();
                }
                test.expect(ok && p.getAmount() == 50_000 - energy && p.outlet(0).amount() + p.outlet(1).amount()
                        + p.outlet(2).amount() == 0, name + " completes once for " + energy + " E");
            });
        }

        int tainted(int first, int grade, int fraction) {
            // Sixteen rock samples of zero, two or four types give the three recovery bands.
            test.step(6, () -> {
                String[] rock = {"Rock_Shale", "Rock_Volcanic", "Rock_Basalt", "Circuitry_Oil_Sand"};
                String[] crystal = {"Circuitry_Core_Carbon", "Circuitry_Core_Prism", "Circuitry_Core_Silicon", "Rock_Crystal_Red_Block"};
                for (int i = 0; i < 16; i++) {
                    int dx = i % 4 - 2, dz = i / 4 - 2;
                    if (grade > 1) test.place(a + dx, y - 2, b + dz, rock[i % (grade == 2 ? 2 : 4)], UP);
                    if (fraction == 2) test.place(a + dx, y + 3, b + dz, crystal[i % 4], UP);
                }
            });
            String label = "yield " + grade + ", fraction " + (fraction + 1);
            test.step(first, () -> {
                var p = machine();
                for (int i = 0; i < fraction; i++) p.cycleFraction();
                test.expect(p.tainted() && p.multiplier() == grade && p.fraction() == fraction
                        && p.arcane() == (fraction == 2 ? 9 : 1),
                    "Tainted Refinery survey " + label + " with energy factor " + p.arcane());
            });
            int next = first + 1;
            int interval = Math.max(4, (world.getTps() + 19) / 20 + 1);
            for (var r : ProcessRecipe.REFINERY) {
                var passes = r.stages().isEmpty() ? List.of(r) : r.stages();
                for (var pass : passes) {
                    String name = r.id() + " pass " + pass.id() + " at " + label;
                    test.step(next, () -> {
                        var p = machine();
                        boolean ready = pass == passes.getFirst() ? load(r) : p.stage(r) == pass;
                        if (!ready || p.insert(Long.MAX_VALUE, false) != 500_000_000L) test.fail("load " + name);
                    });
                    test.step(next + interval, () -> {
                        var p = machine();
                        var out = p.outlet(0);
                        boolean ok = p.getAmount() == 0;
                        if (!pass.fluids().isEmpty()) {
                            var product = pass.fluids().get(Math.min(fraction, pass.fluids().size() - 1));
                            ok &= out.extract(product.fluid(), Integer.MAX_VALUE, false) == product.amount() * grade;
                        }
                        ok &= pass == passes.getLast() ? collect(r, grade) : p.hasIntermediate() && p.output().isEmpty();
                        test.expect(ok && out.amount() == 0, "recover " + name);
                    });
                    next += interval + 1;
                }
            }
            if (grade == 1 && fraction == 0) reserve(next, interval);
            return next + 4 * interval;
        }

        void reserve(int next, int interval) {
            test.step(next, () -> {
                var p = machine();
                test.expect(p.select("fractionate") && p.inlet().insert("CrudeOil", 2000, false) == 2000
                        && p.insert(63, false) == 63, "meter two crude doses into the empty Tainted Refinery");
            });
            test.step(next + interval, () -> {
                var p = machine();
                test.expect(p.getAmount() == 63 && p.progressShare() == 0 && p.insert(1, false) == 1,
                    "the refinery waits for a full 64 E pulse");
            });
            test.step(next + interval * 2, () -> {
                var p = machine();
                test.expect(p.getAmount() == 0 && Math.abs(p.progressShare() - 1 / 50f) < 1e-6,
                    "a minimum pulse buys one step independent of the server tick rate");
                p.insert(296_480, false); // 58 more steps
            });
            test.step(next + interval * 3, () -> {
                var p = machine();
                var saved = FluidProcessor.CODEC.decode(FluidProcessor.CODEC.encode(p, new ExtraInfo()), new ExtraInfo());
                test.expect(p.getAmount() == 0 && p.inlet().amount() == 1000 && p.outlet(0).amount() == 500
                        && Math.abs(p.progressShare() - 9 / 50f) < 1e-6 && saved.progressShare() == p.progressShare()
                        && !p.select("oil") && !saved.select("oil"),
                    "nine paid steps stay with a matching second dose through a save");
                p.insert(137_161, false); // 41 steps
            });
            test.step(next + interval * 4, () -> {
                var p = machine();
                test.expect(p.getAmount() == 0 && p.inlet().amount() == 0 && p.outlet(0).amount() == 1000
                        && p.progressShare() == 0 && p.select("oil"), "exactly 100 paid steps finish two oil fractions");
            });
        }
    }
}
