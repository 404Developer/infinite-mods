package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.fluid.FluidAttachment;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Hold the same gauge before a job starts, across a paid batch and after it finishes. */
final class GaugeReservationTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private FluidPort oil, water;

    GaugeReservationTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    void schedule(int ready) {
        test.step(4, () -> {
            test.place(x, y, z, FluidProcessors.REFINERY, UP);
            test.place(x + 6, y, z, PoweredMachine.CENTRIFUGE, UP);
            test.place(x + 6, y, z + 1, "Circuitry_Fluid_Attachment", UP);
        });
        test.step(13, () -> {
            for (int a : new int[]{x, x + 6}) for (var part : Assemblies.of(world).missing(a, y, z)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), UP);
            }
        });
        test.step(ready, () -> {
            var tower = FluidProcessors.at(world, x, y, z);
            var bowl = PoweredMachines.at(world, x + 6, y, z);
            var inlet = FluidAttachment.at(world, x + 6, y, z + 1);
            oil = tower.feedReturn();
            water = bowl.feedReturn(inlet);
            var tray = ItemLookup.find(world, x + 6, y, z, UP);
            var supply = FluidLookup.find(world, x + 6, y, z + 1, UP);
            int crude = tower.inlet().insert("CrudeOil", 1250, false);
            int soil = tray == null ? -1 : tray.insert(new ItemStack("Soil_Dirt"), false);
            int wash = supply == null ? -1 : supply.insert("Water", 400, false);
            test.expect(crude == 1250 && tower.select("oil") && soil == 1 && wash == 400
                    && oil.amount() == 1250 && water.amount() == 400,
                "before payment both gauges can see the full feed · " + crude + "/" + soil + "/" + wash
                    + " on " + tower.status() + " / " + bowl.status() + " ready="
                    + Assemblies.isReady(world, x + 6, y, z) + " core=" + Assemblies.of(world).missing(x + 6, y, z).size());
            tower.setEnergy(10_000);
            bowl.setEnergy(10_000);
        });
        test.step(ready + 12, () -> {
            var tower = FluidProcessors.at(world, x, y, z);
            var bowl = PoweredMachines.at(world, x + 6, y, z);
            var inlet = FluidAttachment.at(world, x + 6, y, z + 1);
            test.expect(tower.progressShare() > 0 && bowl.progressShare() > 0
                    && tower.feedReturn().amount() == 250 && bowl.feedReturn(inlet).amount() == 150,
                "newly opened gauges reserve the measured oil pass and water wash");
            int oilOffer = oil.extract("CrudeOil", 1250, true);
            int waterOffer = water.extract("Water", 400, true);
            int oilTaken = oil.extract("CrudeOil", 1250, false);
            int waterTaken = water.extract("Water", 400, false);
            test.expect(oilOffer == 250 && oilTaken == 250
                    && tower.inlet().amount() == 1000, "a retained gauge cannot spend the refinery's thousand-mB dose");
            test.expect(waterOffer == 150 && waterTaken == 150
                    && inlet.amount() == 250, "a retained gauge cannot spend the centrifuge's quarter-bucket dose");
            oil = tower.feedReturn();
            water = bowl.feedReturn(inlet);
        });
        test.step(ready + 3 * world.getTps(), () -> {
            var tower = FluidProcessors.at(world, x, y, z);
            var bowl = PoweredMachines.at(world, x + 6, y, z);
            var inlet = FluidAttachment.at(world, x + 6, y, z + 1);
            test.expect(tower.outlet(0).amount() == 1000 && !bowl.output().isEmpty()
                    && tower.inlet().amount() == 0 && inlet.amount() == 0,
                "both machines finish exactly one batch after surplus collection");
            tower.inlet().insert("CrudeOil", 90, false);
            inlet.insert("Water", 60, false);
            test.expect(oil.extract("CrudeOil", 1000, false) == 90 && water.extract("Water", 1000, false) == 60,
                "gauges opened during work release the entire new feed after completion");
        });
    }
}
