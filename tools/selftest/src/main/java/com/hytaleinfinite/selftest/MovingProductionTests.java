package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.CarriedProduction;
import com.hytaleinfinite.kinetic.mixing.Mixers;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.*;

/** Move faster than a stroke. Neither press nor whisk can finish if a step restarts its work. */
record MovingProductionTests(SelfTest test, World world, int x, int y, int z) {
    int schedule() {
        test.step(0, this::clear);
        test.step(7, this::build);
        test.step(14, this::power);
        test.step(23, this::fill);
        for (int i = 0; i < 64; i++) {
            boolean outbound = i % 2 == 0;
            test.step(26 + 3 * i, () -> move(outbound));
        }
        test.step(217, this::check);
        test.step(224, this::clear);
        return 225;
    }

    private void clear() {
        for (int i = 0; i <= 5; i++) for (int j = 0; j <= 1; j++) for (int h = 3; h >= 0; h--) {
            Blocks.place(world, x + i, y + h, z + j, "air", UP);
        }
    }

    private void build() {
        test.place(x, y, z, CarriedProduction.BASIN, UP);
        test.place(x, y + 2, z, CarriedProduction.PRESS, UP);
        test.place(x + 1, y + 2, z, CarriedProduction.MOTOR, WEST);
        test.place(x + 5, y, z, CarriedProduction.BASIN, UP);
        test.place(x + 5, y + 2, z, CarriedProduction.MIXER, UP);
        test.place(x + 5, y + 3, z, CarriedProduction.MOTOR, DOWN);
    }

    private void power() {
        test.expect(KineticSource.set(world, x + 1, y + 2, z, 96)
                && KineticSource.set(world, x + 5, y + 3, z, 96), "start both moving drives");
    }

    private void fill() {
        var clay = Basins.at(world, x, y, z);
        var food = Basins.at(world, x + 5, y, z);
        test.expect(clay != null && clay.insert(new ItemStack("Rock_Sandstone_Red", 8), false) == 8
                && food != null && food.insert(new ItemStack("Ingredient_Flour"), false) == 1
                && food.insert(new ItemStack("Food_Egg", 2), false) == 2
                && food.insert(new ItemStack("*Deco_Tankard_State_Filled_Water"), false) == 1,
            "supply two compacting strokes and a dough recipe to the traveling basins");
    }

    private void move(boolean outbound) {
        int from = outbound ? z : z + 1, to = outbound ? z + 1 : z;
        int h = y + 2, m = x + 5;
        var drive = KineticNetworks.of(world);
        float before = drive.stroke(x, h, from);
        var dip = drive.dip(m, h, from);
        var mixer = Mixers.at(world, m, h, from);
        float mixed = mixer == null ? -1 : mixer.progress();
        long[] blocks = {pack(x, y, from), pack(x, h, from), pack(x + 1, h, from),
            pack(m, y, from), pack(m, h, from), pack(m, h + 1, from)};
        if (!test.expect(BlockMotion.carry(world, blocks, outbound ? SOUTH : NORTH), "shift both production lines")) return;
        var after = Mixers.at(world, m, h, to);
        test.expect(drive.stroke(x, h, from) == -1 && drive.stroke(x, h, to) == before
                && drive.dip(m, h, from) == null && dip != null && drive.dip(m, h, to) == dip
                && after != null && after != mixer && after.progress() == mixed,
            "carry the ram, whisk and batch together at " + before + " / " + dip + " / " + mixed);
    }

    private void check() {
        var clay = Basins.at(world, x, y, z);
        var food = Basins.at(world, x + 5, y, z);
        test.expect(clay != null && clay.contents().equals(List.of(new ItemStack("Soil_Clay", 2))),
            "finish both press strokes in motion " + (clay == null ? "-" : clay.contents()));
        var made = food == null ? List.of() : food.contents();
        test.expect(made.size() == 2 && made.contains(new ItemStack("Ingredient_Dough"))
                && made.contains(new ItemStack("Deco_Tankard")), "finish mixing during repeated moves " + made);
    }
}
