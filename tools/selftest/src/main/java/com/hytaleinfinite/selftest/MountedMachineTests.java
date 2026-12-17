package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.machine.Saws;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.mobile.WorkshopStep;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MotionControl;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Shaft tools on an assembly keep their block identity and stop doing a job after the paid visit. */
record MountedMachineTests(SelfTest test, World world, int x, int y, int z) {
    void schedule() {
        test.step(2, this::clear);
        test.step(14, this::build);
        test.step(22, this::transfer);
        test.step(25, this::drills);
        test.step(172, this::clear);
    }

    private void clear() {
        for (int i = 0; i < 7; i++) for (int j = 0; j <= 4; j++) for (int k = 4; k >= -1; k--) {
            if (!Blocks.isClear(Blocks.type(world, x + i, y + k, z + j)))
                Blocks.place(world, x + i, y + k, z + j, "air", UP);
        }
    }

    private long at(int i, int j) {
        return BlockPos.pack(x + i, y, z + j);
    }

    private void build() {
        test.place(x + 1, y, z, MountedMachines.SAW, UP);
        test.place(x, y, z + 2, MobileWorkshop.CHEST, UP);
        test.place(x + 1, y, z + 2, MountedMachines.SAW, SOUTH);
        test.expect(Blocks.place(world, x + 3, y, z + 2, MountedMachines.HARVESTER, RotationTuple.NONE), "place a side shaft harvester");
        test.place(x + 1, y, z + 1, LinearMotion.CONTROL, NORTH);
        test.place(x + 1, y - 1, z + 3, "Soil_Dirt", UP);
        for (int i = 0; i < 3; i++) test.place(x + 1, y + i, z + 3, "Wood_Oak_Trunk", UP);
        test.place(x + 1, y + 3, z + 3, "Plant_Leaves_Oak", UP);
        test.place(x + 3, y - 1, z + 3, "Soil_Dirt", UP);
        test.place(x + 3, y, z + 3, "Plant_Crop_Wheat_Block_Eternal", UP);
    }

    private void drills() {
        for (int row : new int[]{1, 3}) {
            test.place(x + 5, y, z + row, MobileWorkshop.DRILL, UP);
            test.place(x + 5, y + 1, z + row, "Wood_Hardwood_Planks", UP);
            test.place(x + 5, y - 1, z + row, "Rock_Stone", UP);
        }
        long start = world.getTick();
        long[] finished = {0, 0};
        test.when(() -> {
            for (int i = 0; i < 2; i++) {
                if (finished[i] != 0) continue;
                int row = 2 * i + 1;
                long drill = at(5, row);
                WorkshopStep.run(world, new long[]{drill}, EAST, new LongOpenHashSet(), true, true, i == 0 ? 2 : 10);
                if (Blocks.isClear(Blocks.type(world, x + 5, y + 1, z + row))) finished[i] = world.getTick() - start;
            }
            return finished[0] > 0 && finished[1] > 0;
        }, 95, () -> {
            test.expect(finished[1] > 0 && finished[0] > finished[1],
                "faster moving drills cut ordinary hardwood planks sooner · " + finished[0] + " / " + finished[1]);
            DroppedItems.collect(world, new Vector3d(x + 4, 0, z),
                new Vector3d(x + 7, y + 5, z + 5), ContainerPort.of(new SimpleItemContainer((short) 8)));
        });
    }

    private void transfer() {
        var table = new Vector3i(x + 1, y, z);
        var hand = new ArrayList<ItemStack>();
        var stone = new ItemStack("Rock_Stone");
        test.expect(Saws.filter(world, table, new ItemStack("Rock_Stone_Half")) && Saws.use(world, table, stone, hand) == 1,
            "load an ordinary saw table with a filter");
        test.expect(!MobileWorkshop.translate(world, new long[]{at(1, 0)}, EAST)
            && Saws.at(world, x + 1, y, z).contents().equals(List.of(stone)), "a loaded table refuses travel without spending the stone");
        Saws.use(world, table, null, hand);
        test.expect(MobileWorkshop.translate(world, new long[]{at(1, 0)}, EAST)
            && "Rock_Stone_Half".equals(Saws.at(world, x + 2, y, z).filter()), "the emptied table takes its recipe filter with it");
        test.expect(Blocks.setState(world, x + 3, y, z + 3, "StageFinal"), "ripen the travelling reel test crop");
        long panel = at(1, 1);
        MotionControl.select(world, panel, MountedMachines.SAW);
        LinearMotion.adjust(world, x + 1, y, z + 1, false);
        test.expect(MobileWorkshop.SAW.equals(MotionControl.disabledTool(world, panel)),
            "a shaft saw sample selects the same panel family as a mobile saw");
        LinearMotion.adjust(world, x + 1, y, z + 1, false);
        long[] load = {at(0, 2), at(1, 2), at(3, 2), panel};
        test.when(() -> WorkshopStep.prepare(world, load, EAST, new LongOpenHashSet(), false, true, load[0]).ready(),
            118, () -> {
                var chest = MobileHold.at(world, x, y, z + 2);
                test.expect(Blocks.isClear(Blocks.type(world, x + 1, y, z + 3))
                    && Blocks.isClear(Blocks.type(world, x + 1, y + 2, z + 3)), "an ordinary saw on a moving frame fells the tree");
                test.expect("Stage1".equals(Blocks.state(world, x + 3, y, z + 3))
                    && chest != null && chest.contents().stream().anyMatch(s -> "Plant_Crop_Wheat_Item".equals(s.getItemId())),
                    "the normal reel harvests toward its actual front and sends wheat to the same chest");
                test.expect(MobileWorkshop.translate(world, load, EAST)
                    && Saws.at(world, x + 2, y, z + 2) != null
                    && MountedMachines.HARVESTER.equals(Blocks.type(world, x + 4, y, z + 2).getId()),
                    "ordinary machines stay ordinary machines after travel");
            });
    }
}
