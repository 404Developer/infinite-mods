package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.assembly.Deployers;
import com.hytaleinfinite.kinetic.elevator.CabinFrames;
import com.hytaleinfinite.kinetic.elevator.CabinGlue;
import com.hytaleinfinite.kinetic.elevator.Elevator;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Drill on one side and build on the other with one ordinary chest, up and down a live shaft. */
record LiftWorkshopTests(SelfTest test, World world, int x, int y, int z) {
    private static final String ROCK = "Rock_Stone", SUPPLY = "Rock_Basalt";

    int schedule() {
        test.step(0, () -> {
            for (int h = 10; h >= -1; h--) for (int dx = -2; dx <= 2; dx++) for (int dz = -3; dz <= 3; dz++) {
                if (Blocks.type(world, x + dx, y + h, z + dz) != BlockType.EMPTY)
                    test.place(x + dx, y + h, z + dz, "air", UP);
            }
        });
        test.step(8, () -> {
            test.place(x, y, z, Elevators.CONTROLS, UP);
            for (var side : List.of(NORTH, SOUTH, WEST)) test.place(x + side.dx, y, z + side.dz, Elevators.PLATFORM, UP);
            for (int h : new int[]{1, 5}) test.place(x + 2, y + h, z, Elevators.CONTACT, UP);
            test.place(x, y + 9, z, Elevators.PULLEY, UP);
            test.place(x - 1, y + 9, z, "Kinetic_Creative_Motor", EAST);
            test.place(x, y + 1, z - 1, MountedMachines.DRILL, NORTH);
            test.place(x, y + 2, z - 1, ROCK, UP);
            test.place(x, y + 3, z - 1, MountedMachines.DRILL, UP);
            test.place(x - 1, y - 1, z, MountedMachines.DRILL, DOWN);
            for (int h = 4; h <= 7; h++) test.place(x, y + h, z - 1, ROCK, UP);
            test.place(x, y + 1, z + 1, Deployer.BLOCK, NORTH);
            test.place(x - 1, y + 1, z, "Furniture_Crude_Chest_Small", UP);
            test.place(x, y, z + 3, ROCK, UP);
            for (int h = 1; h <= 5; h++) test.place(x, y + h, z - 2, ROCK, UP);
        });
        test.step(21, () -> {
            var arm = Deployer.at(world, x, y + 1, z + 1);
            var box = BlockMotion.storage(world, BlockPos.pack(x - 1, y + 1, z));
            var sample = new ItemStack(SUPPLY);
            int count = CabinGlue.apply(world, BlockPos.pack(x, y, z), false);
            test.expect(Bonds.join(world, BlockPos.pack(x - 1, y, z), BlockPos.pack(x - 1, y - 1, z)) == 1,
                "bond a downward cutter beneath the western platform");
            test.expect(count == 5 && arm != null && box != null && Deployers.filter(world, x, y + 1, z + 1, sample)
                    && arm.insert(sample, false) == 1, "glue the drill, hand and chest into the lift · " + count);
            if (box != null) box.setItemStackForSlot((short) 3, sample.withQuantity(3), false);
            test.place(x + 1, y, z, Elevators.PLATFORM, UP);
            for (int i = 1; i <= 2; i++) test.place(x + 1, y + i, z, "Kinetic_Creative_Motor", EAST);
            test.expect(KineticSource.set(world, x + 1, y + 1, z, -48) && KineticSource.set(world, x + 1, y + 2, z, 64)
                && Bonds.join(world, BlockPos.pack(x + 1, y, z), BlockPos.pack(x + 1, y + 2, z)) == 2,
                "bond two identical drive blocks with distinct settings beside the cabin controls");
            test.expect(KineticSource.set(world, x - 1, y + 9, z, Math.min(512, KineticSettings.current().maxRotationSpeed())),
                "power the elevator workshop");
        });
        test.step(36, () -> {
            Elevators.use(world, x + 2, y + 5, z, false);
            test.when(() -> {
                var lift = Elevator.at(world, x, y + 9, z);
                return lift != null && Math.abs(lift.height() - Math.rint(lift.height())) > .08;
            }, 6 * world.getTps(), this::inMotion);
        });
        int stop = 36 + 8 * world.getTps();
        test.step(stop, () -> {
            verify(5, 4, 4);
            for (int h = -1; h <= 2; h++) test.place(x - 1, y + h, z, ROCK, UP);
            Elevators.use(world, x + 2, y + 1, z, false);
        });
        int back = stop + 8 * world.getTps();
        test.step(back, () -> verify(1, 5, 8));
        return back;
    }

    private void inMotion() {
        var lift = Elevator.at(world, x, y + 9, z);
        long pulley = BlockPos.pack(x, y + 9, z);
        for (var cell : new int[][]{{0, 1, -1}, {0, 3, -1}, {-1, -1, 0}, {0, 1, 1}, {-1, 1, 0}, {1, 2, 0}}) {
            var ref = CabinFrames.custom(world, pulley, cell[0], cell[1], cell[2]);
            var pose = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            test.expect(pose != null && Math.abs(pose.getPosition().y - lift.height() - cell[1] + .5) < 1e-6,
                "moving workshop model follows the fractional lift height at " + java.util.Arrays.toString(cell));
        }
    }

    private void verify(int h, int count, int vertical) {
        var lift = Elevator.at(world, x, y + 9, z);
        var arm = Deployer.at(world, x, y + h, z + 1);
        var box = BlockMotion.storage(world, BlockPos.pack(x - 1, y + h, z));
        var drill = BlockPos.pack(x, y + h, z - 1);
        test.expect(lift != null && lift.height() == y + h && arm != null && arm.hand() == null
                && SUPPLY.equals(arm.supply()) && MobileWorkshop.face(world, drill) == NORTH,
            "elevator tools arrive with the same filter and aim at level " + h + " · "
                + (lift == null ? "missing" : lift.height() + " " + lift.status()));
        test.expect(Float.valueOf(-48).equals(KineticSource.get(world, x + 1, y + h, z))
            && Float.valueOf(64).equals(KineticSource.get(world, x + 1, y + h + 1, z)),
            "overlapping lift cells retain independent motor settings on arrival at " + h);
        var items = box == null ? List.of() : Containers.stacks(box);
        test.expect(MobileWorkshop.face(world, BlockPos.pack(x, y + h + 2, z - 1)) == UP
            && MobileWorkshop.face(world, BlockPos.pack(x - 1, y + h - 2, z)) == DOWN
            && Bonds.linked(world, BlockPos.pack(x - 1, y + h - 1, z), BlockPos.pack(x - 1, y + h - 2, z)),
            "both vertical cutters return attached and facing away from the platform");
        test.expect(items.equals(List.of(new ItemStack("Rock_Stone_Cobble", count + vertical))),
            "exact elevator drill returns after " + (count + vertical) + " cuts · " + items);
        boolean clear = true;
        for (int i = 1; i <= 5; i++) {
            clear &= (i <= count ? BlockType.EMPTY_KEY : ROCK).equals(Blocks.type(world, x, y + i, z - 2).getId());
            clear &= (i <= 4 ? SUPPLY : BlockType.EMPTY_KEY).equals(Blocks.type(world, x, y + i, z + 3).getId());
        }
        test.expect(clear, "the elevator works once per cell and stops placing at four paid blocks");
    }
}
