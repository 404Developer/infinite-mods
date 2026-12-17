package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Read real comparator outputs and individual belt sections, including their empty states. */
record WorkshopReadingTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<String> PARTS = List.of("Speed_Gauge", "Stress_Gauge", "Depot", "Basin",
        "Toolbox_Red", "Mechanical_Crafter");

    int schedule() {
        test.step(0, this::clear);
        test.step(245, this::build);
        test.step(253, this::charge);
        test.step(281, this::check);
        test.step(310, this::stopped);
        test.step(315, this::clear);
        return 316;
    }

    private void clear() {
        for (int i = -1; i <= 24; i++) for (int j = 0; j <= 4; j++) {
            for (int h = -1; h <= 1; h++) Blocks.place(world, x + i, y + h, z + j, "air", UP);
        }
    }

    private void build() {
        for (int i = 0; i < PARTS.size(); i++) {
            int bx = x + i * 4;
            for (int j = 0; j <= 2; j++) test.place(bx, y - 1, z + j, "Rock_Stone", UP);
            test.place(bx, y, z, "Kinetic_" + PARTS.get(i), i < 2 ? EAST : UP);
            test.expect(Blocks.place(world, bx, y, z + 1, "Signals_Comparator", SignalPlacement.along(0, 1)),
                "place a comparator behind " + PARTS.get(i));
            test.place(bx, y, z + 2, "Signals_Display", UP);
        }
        test.place(x - 1, y, z, "Kinetic_Creative_Motor", EAST);
        test.place(x + 3, y, z, "SelfTest_Weak_Motor", EAST);
        test.place(x + 5, y, z, "Kinetic_Dynamo", WEST);
        test.place(x + 24, y, z, "Kinetic_Shaft", EAST);
        test.place(x + 24, y, z + 4, "Kinetic_Shaft", EAST);
        var plan = BeltBuilder.plan(world, new Vector3i(x + 24, y, z), new Vector3i(x + 24, y, z + 4));
        if (test.expect(plan.path() != null, "a stationary belt for the meter test")) BeltBuilder.build(world, plan);
    }

    private int level(int i, int j) {
        var reading = SignalReadings.read(world, x + i, y, z + j, Kind.AUTO);
        return reading == null ? -1 : reading.level();
    }

    private void charge() {
        KineticSource.set(world, x - 1, y, z, -32);
        KineticSource.set(world, x + 3, y, z, 32);
        var copper = new ItemStack("Ingredient_Bar_Copper");
        int max = copper.getItem().getMaxStack();
        var stack = copper.withQuantity(max);
        for (int i = 8; i <= 20; i += 4) test.expect(level(i, 0) == 0, "empty " + PARTS.get(i / 4) + " measures zero");
        var basin = Basins.at(world, x + 12, y, z);
        test.expect(Depots.at(world, x + 8, y, z).port(UP).insert(stack, false) == max
            && basin.insert(stack, false) == max && Toolbox.at(world, x + 16, y, z).insert(stack, false) == max
            && MechanicalCrafter.at(world, x + 20, y, z).insert(copper, false) == 1,
            "charge four comparator targets");
        basin.fluidPort(NORTH).insert("Water", 500, false);
        var value = SignalReadings.read(world, x + 12, y, z, Kind.FLUID);
        test.expect(value != null && value.amount() == 500 && value.capacity() == 4000,
            "a specific basin liquid measurement includes all four reservoirs");
        test.expect(Belts.use(world, x + 24, y, z + 2, stack, new java.util.ArrayList<>()) == max,
            "place a stack by hand on the middle section of a stopped belt");
    }

    private void check() {
        int[] expected = {8, 15, 15, 2, 1, 15};
        for (int i = 0; i < expected.length; i++) {
            int actual = SignalInputs.level(world, x + i * 4, y, z + 2);
            test.expect(actual == expected[i] && actual == level(i * 4, 0),
                PARTS.get(i) + " drives the comparator at " + expected[i] + " · got " + actual + " · meter " + level(i * 4, 0));
        }
        test.expect(level(24, 2) == 15 && level(24, 1) == 0, "a belt load belongs only to its own belt section");
        KineticSource.set(world, x - 1, y, z, 0);
        Depots.at(world, x + 8, y, z).port(DOWN).extract(999, stack -> true, false);
    }

    private void stopped() {
        test.expect(SignalInputs.level(world, x, y, z + 2) == 0 && SignalInputs.level(world, x + 8, y, z + 2) == 0,
            "a stopped gauge and empty depot release the comparator outputs");
    }
}
