package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.Accelerator;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.ui.AcceleratorPage;
import java.util.List;
import org.joml.Vector3i;

/** Use a separate floor so that every legacy pair still runs unchanged. */
record MaterialCollisionTests(SelfTest test, World world, int x, int y, int z) {
    private static final int FIRST = 18;
    private record Pair(String name, String first, String second, String result, int speed) {}
    private static final List<Pair> PAIRS = List.of(
        new Pair("Alloy charge", "Circuitry_Prism_Dust", "Circuitry_Dust_Arc_Alloy", "Circuitry_Prism_Matrix", 5000),
        new Pair("Silver shift", "Circuitry_Dust_Gold", "Circuitry_Dust_Gold", "Circuitry_Dust_Silver", 500),
        new Pair("Crystal binding", "Ingredient_Crystal_Red", "Ingredient_Bone_Fragment", "Circuitry_Exotic_Matter", 500),
        new Pair("Prism fusion", "Circuitry_Dust_Electrum", "Ingredient_Crystal_Red", "Circuitry_Prism_Dust", 1000),
        new Pair("Carbide press", "Circuitry_Dust_Carbide", "Rock_Volcanic", "Ore_Onyxium", 2500),
        new Pair("Glider weave", "Ingredient_Feathers_Dark", "Ingredient_Voidtaken_Grizzly_Hide", "Glider_Scrap", 10000),
        new Pair("Wall fusion", "Circuitry_Reactor_Wall", "Circuitry_Dust_Silvered_Adamantite", "Circuitry_Quantum_Core", 8000),
        new Pair("Prism isotope", "Circuitry_Dust_Uranium", "Circuitry_Prism_Dust", "Circuitry_Dust_Plutonium", 2500)
    );

    private Accelerator launcher(int lane, int side) { return Accelerators.at(world, x + side, y, z + 2 * lane); }

    void schedule() {
        test.step(2, () -> {
            for (int i = 0; i <= PAIRS.size(); i++) for (int side : new int[]{0, 8}) {
                test.expect(Blocks.place(world, x + side, y, z + 2 * i, Accelerators.ID, RotationTuple.NONE)
                    && Blocks.place(world, x + side, y - 1, z + 2 * i, Accelerators.MOTOR, RotationTuple.NONE),
                    "prepare the material injector at lane " + i);
            }
        });
        test.step(6, () -> {
            var source = launcher(0, 0);
            if (!test.expect(source != null && source.recipeCount() == FIRST + PAIRS.size()
                    && source.selectRecipe(16) && source.bore() && source.selectRecipe(17) && source.threshold() == 15001,
                "the material programs follow the original loops, eleven pairs and four special shots")) return;
            for (int i = 0; i <= PAIRS.size(); i++) {
                int index = i == PAIRS.size() ? 1 : i;
                var pair = PAIRS.get(index);
                fire(i, 0, FIRST + index, pair.second, pair.speed);
                fire(i, 8, i == PAIRS.size() ? 5 : FIRST + index, pair.first, pair.speed);
            }
        });
        for (int tick = 6; tick < 72; tick++) test.step(tick, () -> {
            for (int i = 0; i <= PAIRS.size(); i++) for (int side : new int[]{0, 8}) {
                var source = launcher(i, side);
                if (source != null && !source.input().isEmpty())
                    Accelerators.power(world, BlockPos.pack(x + side, y - 1, z + 2 * i)).insert(5_000_000, false);
            }
        });
        test.step(72, () -> {
            for (int i = 0; i <= PAIRS.size(); i++) {
                var a = launcher(i, 0);
                var b = launcher(i, 8);
                boolean mixed = i == PAIRS.size();
                var pair = PAIRS.get(mixed ? 1 : i);
                var result = mixed ? "Circuitry_Dust_Prisma" : pair.result;
                var feeder = a.output().isEmpty() ? b : a;
                var stack = feeder.port(Direction.DOWN).extract(1, s -> true, false);
                test.expect(a.impact() == pair.speed && b.impact() == pair.speed && a.batches() == 1 && b.batches() == 1
                        && !ItemStack.isEmpty(stack) && stack.isValid() && stack.getQuantity() == 1
                        && result.equals(stack.getItemId()) && a.output().isEmpty() && b.output().isEmpty()
                        && a.input().isEmpty() && b.input().isEmpty(),
                    (mixed ? "one silver selector preserves the default" : pair.name) + " yields exactly one "
                        + result + " at " + pair.speed + " · " + a.event());
            }
        });
    }

    private void fire(int lane, int side, int program, String id, int threshold) {
        var source = launcher(lane, side);
        var stack = new ItemStack(id);
        var port = source.port(Direction.UP);
        if (!test.expect(source.selectRecipe(program) && source.threshold() == threshold && stack.isValid()
            && port.insert(new ItemStack("Ingredient_Bar_Iron"), true) == 0 && port.insert(stack, true) == 1
            && source.input().isEmpty() && port.insert(stack, false) == 1,
            "material launcher " + program + " takes " + id + " only after preview")) return;
        if (side == 8) source.reverse();
        source.toggle();
    }

    void panel(PretendPlayer player, Runnable next) {
        var source = launcher(0, 0);
        if (source.enabled()) source.toggle();
        source.selectRecipe(FIRST - 1);
        player.stand(x + .5, y, z + 2.5);
        player.open(AcceleratorPage.open(player.ref(), world, new Vector3i(x, y, z)));
        for (int i = 0; i <= PAIRS.size(); i++) {
            int index = i;
            test.later(4 + 3 * i, () -> player.click("Next"));
            test.later(6 + 3 * i, () -> {
                if (index == PAIRS.size()) {
                    test.expect(source.recipe() == 0 && !source.injector(), "Next wraps back to the first closed loop");
                    return;
                }
                var pair = PAIRS.get(index);
                var snapshot = InstrumentSnapshot.read(AcceleratorPage.open(InstrumentSnapshot.viewer(), world, new Vector3i(x, y, z)));
                var copy = Accelerator.CODEC.decode(Accelerator.CODEC.encode(source, new ExtraInfo()), new ExtraInfo());
                test.expect(player.hasPage() && source.recipe() == FIRST + index && copy.recipe() == source.recipe()
                        && snapshot.controls().contains("#Next") && pair.name.equals(snapshot.labels().get("#Recipe"))
                        && (pair.speed + " blocks/s").equals(snapshot.labels().get("#Laps"))
                        && copy.takes(0, new ItemStack(pair.first)) && copy.takes(0, new ItemStack(pair.second)),
                    "live Next reaches and saves " + pair.name + " · " + source.recipeName());
            });
        }
        int end = 8 + 3 * PAIRS.size();
        test.later(end, player::dismiss);
        test.later(end + 3, () -> {
            for (int i = 0; i <= PAIRS.size(); i++) for (int side : new int[]{0, 8}) {
                for (int dy : new int[]{0, -1}) Blocks.place(world, x + side, y + dy, z + 2 * i, "air", Direction.UP);
            }
            next.run();
        });
    }
}
