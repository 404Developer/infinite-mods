package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.AxialRotation;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.belt.CarriedBelt;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Start in the middle, then translate into the old strand and turn around its pulley. */
record TravellingBeltTests(SelfTest test, World world, int x, int y, int z) {
    void schedule() {
        test.step(5, () -> {
            for (int i : new int[]{0, 2, 4}) test.place(x + i, y, z, "Kinetic_Shaft", NORTH);
        });
        test.step(8, () -> {
            var plan = BeltBuilder.plan(world, new Vector3i(x, y, z), new Vector3i(x + 4, y, z));
            if (!test.expect(plan.path() != null, "lay a five-cell travelling belt")) return;
            BeltBuilder.build(world, plan);
        });
        test.step(12, this::move);
    }

    private void move() {
        long center = BlockPos.pack(x + 2, y, z);
        var neighbours = new HashSet<Long>();
        test.expect(CarriedBelt.collect(world, center, "Kinetic_Belt_Pulley", neighbours::add)
            && neighbours.equals(java.util.Set.of(BlockPos.offset(center, EAST), BlockPos.offset(center, WEST))),
            "a pulley collects the strand on both sides");
        var stack = new ItemStack("Ingredient_Bar_Copper", 7);
        var port = Belts.landing(world, x + 1, y, z);
        if (!test.expect(port != null && port.insert(stack, false) == 7, "load a travelling belt")) return;
        var places = Belts.places(world, x, y, z);
        long[] cells = new long[5];
        for (int i = 0; i < cells.length; i++) cells[i] = BlockPos.pack(x + i, y, z);
        test.expect(!BlockMotion.carry(world, new long[]{cells[0], cells[1]}, SOUTH)
            && !BlockMotion.carry(world, new long[]{center}, NORTH), "cannot separate a loaded belt");
        if (!test.expect(BlockMotion.carry(world, cells, EAST) && BlockMotion.clear(world, cells[0]),
                "slide a loaded belt one block along itself")) return;
        long pivot = BlockPos.offset(center, EAST);
        var turned = new HashMap<Long, Long>();
        var along = AxialRotation.about(UP).turn(EAST, 1);
        for (int i = 0; i < cells.length; i++) {
            turned.put(BlockPos.offset(cells[i], EAST), BlockPos.offset(pivot, 0, 0, along.dz * (i - 2)));
        }
        var bent = new HashMap<>(turned);
        bent.put(pivot, BlockPos.offset(pivot, WEST));
        test.expect(!BlockMotion.carry(world, bent, UP, 1) && Belts.things(world, x + 3, y, z).equals(List.of(stack)),
            "reject a kink and restore the loaded belt");
        if (!test.expect(BlockMotion.carry(world, turned, UP, 1), "turn the entire loaded belt")) return;
        test.later(15, () -> {
            for (int i = -2; i <= 2; i++) {
                test.expect(Belts.things(world, x + 3, y, z + i).equals(List.of(stack))
                    && Belts.places(world, x + 3, y, z + i).equals(places), "all five pieces still share the same cargo " + i);
            }
        });
    }
}
