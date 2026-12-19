package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.machine.Millstones;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burners;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** A powered mill, a charged burner and a full basin move as one load. */
record TravellingMachineTests(SelfTest test, World world, int x, int y, int z) {
    private static final String[] ROW = {"Millstone", "Basin", "Burner", "Press", "Mixer", "Fan", "Crushing_Wheel",
        "Mechanical_Crafter", "Sequenced_Gearshift", "Rotation_Speed_Controller", "Chute", "Smart_Chute"};

    void schedule() {
        test.step(5, () -> {
            for (int i = 0; i < ROW.length; i++) test.place(x + i, y, z, "Kinetic_" + ROW[i], UP);
            test.place(x, y - 1, z, "Kinetic_Creative_Motor", UP);
        });
        test.step(9, () -> {
            test.expect(KineticSource.set(world, x, y - 1, z, 256)
                && Millstones.at(world, x, y, z).port(null).insert(new ItemStack("Plant_Crop_Wheat_Item", 5), false) == 5
                && Basins.at(world, x + 1, y, z).insert(new ItemStack("Ingredient_Bar_Iron", 3), false) == 3
                && Burners.use(world, x + 2, y, z, new ItemStack("Ingredient_Charcoal")) == 1,
                "load the moving mill, basin and burner");
            for (int i = 0; i < ROW.length; i++) test.expect(BlockMotion.carryable(world, BlockPos.pack(x + i, y, z)),
                "allow a travelling " + ROW[i]);
        });
        test.step(12, () -> move(0));
        test.step(16, () -> move(1));
        test.step(20, () -> move(0));
        test.step(24, () -> move(1));
        test.step(32, this::finish);
    }

    private void move(int dz) {
        var cells = new long[ROW.length + 1];
        for (int i = 0; i < ROW.length; i++) cells[i] = BlockPos.pack(x + i, y, z + dz);
        cells[ROW.length] = BlockPos.pack(x, y - 1, z + dz);
        int next = z + 1 - dz;
        if (!test.expect(BlockMotion.carry(world, cells, dz == 0 ? SOUTH : NORTH), "shift the working machine row")) return;
        test.expect(BlockMotion.clear(world, cells[0]) && Float.valueOf(256).equals(KineticSource.get(world, x, y - 1, next))
            && Basins.at(world, x + 1, y, next).contents().equals(List.of(new ItemStack("Ingredient_Bar_Iron", 3)))
            && Burners.at(world, x + 2, y, next).left() > 0,
            "keep speed, inventory and fuel during a working move");
    }

    private void finish() {
        test.expectSpeed(x, y, z, 256, "a travelling mill keeps its own motor");
        var flour = new ArrayList<ItemStack>();
        var bars = new ArrayList<ItemStack>();
        Millstones.use(world, x, y, z, null, flour);
        Basins.use(world, x + 1, y, z, null, bars);
        test.expect(flour.equals(List.of(new ItemStack("Ingredient_Flour"))) && bars.equals(List.of(new ItemStack("Ingredient_Bar_Iron", 3))),
            "the travelling mill completes one batch and the basin returns the same bars · " + flour + " " + bars);
        test.expect(DroppedItems.within(world, new Vector3d(x - 1, y - 7, z - 1), new Vector3d(x + ROW.length, y + 2, z + 3)).isEmpty(),
            "no ingredient drops at old machine positions");
        for (int i = 0; i < ROW.length; i++) test.place(x + i, y, z, "air", UP);
        test.place(x, y - 1, z, "air", UP);
    }
}
