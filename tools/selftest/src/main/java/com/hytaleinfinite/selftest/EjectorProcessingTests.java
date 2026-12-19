package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

record EjectorProcessingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor", IRON = "Ingredient_Bar_Iron", PLATE = "Kinetic_Plate_Iron";

    void schedule() {
        test.step(38, this::clear);
        test.step(44, this::build);
        test.step(54, this::load);
        test.step(155, this::pressed);
        test.step(415, this::finish);
        test.step(431, this::clear);
    }

    private void clear() {
        Fluids.set(world, x + 6, y, z + 2, null, 0);
        for (int i = -1; i <= 7; i++) for (int j = 0; j <= 4; j++) for (int h = -1; h <= 3; h++)
            Blocks.place(world, x + i, y + h, z + j, "air", UP);
    }

    private void build() {
        test.place(x, y, z, Handling.EJECTOR, UP);
        test.place(x - 1, y, z, MOTOR, EAST);
        test.place(x, y + 2, z, "Kinetic_Press", UP);
        test.place(x + 1, y + 2, z, MOTOR, WEST);
        test.place(x, y, z + 3, "Kinetic_Depot", UP);
        test.place(x + 3, y, z, Handling.EJECTOR, UP);
        test.place(x + 3, y + 2, z, "Kinetic_Spout", UP);
        test.place(x + 6, y + 1, z, MOTOR, SOUTH);
        test.place(x + 6, y + 1, z + 1, "Kinetic_Fan", SOUTH);
        test.place(x + 6, y, z + 3, Handling.EJECTOR, UP);
        for (int[] d : new int[][]{{-1, 0, 0}, {1, 0, 0}, {0, 0, -1}, {0, -1, 0}})
            test.place(x + 6 + d[0], y + d[1], z + 2 + d[2], "Rock_Stone", UP);
    }

    private boolean put(int i, int j, String id, int count) {
        var port = ItemLookup.find(world, x + i, y, z + j, UP);
        return port != null && port.insert(new ItemStack(id, count), false) == count;
    }

    private void load() {
        KineticSource.set(world, x - 1, y, z, 0);
        KineticSource.set(world, x + 1, y + 2, z, 256);
        KineticSource.set(world, x + 6, y + 1, z, 64);
        Fluids.set(world, x + 6, y, z + 2, "Water_Source", 1);
        var top = ItemLookup.worktop(world, x, y, z);
        var part = new ItemStack(PLATE);
        test.expect(top != null && put(0, 0, IRON, 3) && top.make(1, List.of(part), true)
                && new ItemStack(IRON, 3).equals(top.held()), "preview a spring workpiece without spending it");
        test.expect(top.make(1, List.of(part), false) && new ItemStack(IRON, 2).equals(top.held()),
            "leave the finished plate beside the remaining two bars");
        var unit = HandlingUnit.at(world, x, y, z);
        var saved = HandlingUnit.CODEC.decode(HandlingUnit.CODEC.encode(unit, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.contents().equals(List.of(new ItemStack(IRON, 2), part))
                && unit.clone().contents().equals(saved.contents()), "save the input and pending plate exactly once");
        top.claim(true);
        test.expect(ItemLookup.find(world, x, y, z, UP).extract(1, s -> true, false) == null,
            "a claimed load cannot be stolen during a press stroke");
        test.expect(put(3, 0, FluidContainers.EMPTY, 1)
                && FluidLookup.find(world, x + 3, y + 2, z, UP).insert("Water", 1000, false) == 1000,
            "load an empty canister and one bucket of water above the spring");
        test.expect(put(6, 3, "Ingredient_Flour", 2), "put flour on a spring beneath a washing lane");
    }

    private void pressed() {
        var pad = HandlingUnit.at(world, x, y, z);
        test.expect(pad.contents().equals(List.of(new ItemStack(PLATE, 3))),
            "press both remaining bars and combine the three plates on the spring · " + pad.contents());
        var filled = HandlingUnit.at(world, x + 3, y, z);
        test.expect(filled.contents().equals(List.of(new ItemStack(FluidContainers.WATER)))
                && FluidLookup.find(world, x + 3, y + 2, z, UP).amount() == 0,
            "a spout fills a canister in place once · " + filled.contents());
        test.place(x, y + 2, z, "air", UP);
        KineticSource.set(world, x - 1, y, z, 128);
    }

    private void finish() {
        var landed = ItemLookup.find(world, x, y, z + 3, UP).extract(10, s -> true, false);
        test.expect(new ItemStack(PLATE, 3).equals(landed) && HandlingUnit.at(world, x, y, z).contents().isEmpty(),
            "launch only the finished plates after the press clears · " + landed);
        var washed = HandlingUnit.at(world, x + 6, y, z + 3);
        test.expect(washed.contents().equals(List.of(new ItemStack("Ingredient_Dough", 2))),
            "fan washing on a weighted ejector · " + washed.contents());
    }
}
