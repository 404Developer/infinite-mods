package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mobile.MovingFire;
import java.util.LinkedHashMap;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

record HearthTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BLOCKED = "SelfTest_Blocked_Mount";

    private ProcessingBenchBlock fire(int dx) {
        return BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, x + dx, y + 1, z);
    }

    void schedule() {
        boolean[] tried = {false};
        BlockMotion.registerFitting(BLOCKED, (w, from) -> (land, to) -> {
            if (to == from) return true;
            tried[0] = true;
            return false;
        });
        test.step(4, () -> {
            test.place(x, y, z + 1, BLOCKED, UP);
            test.place(x, y, z, "Rock_Stone", UP);
            test.place(x, y + 1, z, "Bench_Campfire", UP);
        });
        test.step(8, () -> {
            var processor = fire(0);
            var bench = BlockEntities.get(BenchBlock.getComponentType(), world, x, y + 1, z);
            var info = BlockEntities.get(BlockModule.BlockStateInfo.getComponentType(), world, x, y + 1, z);
            test.expect(processor != null && bench != null && info != null
                && ItemStack.isEmpty(processor.getFuelContainer().addItemStack(new ItemStack("Ingredient_Charcoal", 4)).getRemainder())
                && ItemStack.isEmpty(processor.getInputContainer().addItemStack(new ItemStack("Food_Wildmeat_Raw", 2)).getRemainder())
                && processor.setActive(true, bench, info), "light a travelling cooking fire with two meals");
        });
        test.step(19, () -> carry(tried));
    }

    private void carry(boolean[] tried) {
        long base = BlockPos.pack(x, y, z), top = BlockPos.offset(base, UP);
        var before = fire(0);
        if (!test.expect(before != null && MovingFire.lit(Blocks.type(world, x, y + 1, z))
            && BlockMotion.attachedTo(world, top, base) && !BlockMotion.carry(world, new long[]{base}, EAST)
            && !BlockMotion.carry(world, new long[]{top}, EAST), "a cooking fire travels only with its base")) return;
        float heat = before.getFuelTime(), progress = before.getInputProgress();
        var items = Containers.stacks(before.getItemContainer());
        var trip = new LinkedHashMap<Long, Long>();
        for (long part : new long[]{base, top, BlockPos.offset(base, SOUTH)}) trip.put(part, BlockPos.offset(part, EAST));
        var old = fire(0);
        test.expect(!BlockMotion.carry(world, trip, UP, 0) && tried[0] && fire(1) == null && fire(0) != null && old != fire(0)
            && fire(0).isActive() && fire(0).getFuelTime() == heat && fire(0).getInputProgress() == progress
            && items.equals(Containers.stacks(fire(0).getItemContainer())), "late mounting failure restores the original cooking fire once");
        if (!test.expect(BlockMotion.carry(world, new long[]{base, top}, EAST) && fire(0) == null
            && fire(1) != null, "move a cooking fire without unloading it")) return;
        var after = fire(1);
        test.expect(after.isActive() && heat > 0 && heat == after.getFuelTime() && progress == after.getInputProgress()
            && items.equals(Containers.stacks(after.getItemContainer())), "a cooking fire keeps meals, fuel and partial progress · "
            + heat + " / " + after.getFuelTime() + " · " + progress + " / " + after.getInputProgress() + " · "
            + after.isActive() + " · " + items + " / " + Containers.stacks(after.getItemContainer()));
        test.later(10, () -> {
            var hot = fire(1);
            test.expect(hot != null && hot.isActive() && hot.getFuelTime() < heat && hot.getInputProgress() > progress
                && MovingFire.lit(Blocks.type(world, x + 1, y + 1, z)), "the cooking fire keeps cooking on its new floor");
            var loose = new SimpleItemContainer((short) 8);
            DroppedItems.collect(world, new Vector3d(x - 2, y - 6, z - 2), new Vector3d(x + 4, y + 4, z + 2),
                ContainerPort.of(loose));
            test.expect(Containers.stacks(loose).isEmpty(), "a cooking fire spills no loose copies · " + Containers.stacks(loose));
        });
    }
}
