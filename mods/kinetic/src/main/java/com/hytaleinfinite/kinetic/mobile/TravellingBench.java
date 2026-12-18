package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;
import org.bson.BsonValue;

/** Carry the native bench save, including the unspent portion of a burning fuel item. */
public record TravellingBench(BsonValue saved) implements BlockMotion.Settings {

    public static void setup() {
        BlockMotion.registerMountedFitting("Bench_Campfire", TravellingBench::capture);
    }

    @Nullable
    private static BlockMotion.Settings capture(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var bench = BlockEntities.get(BenchBlock.getComponentType(), world, x, y, z);
        var processor = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, x, y, z);
        if (bench == null || !bench.getWindows().isEmpty() || processor == null || processor.getItemContainer() == null) return null;
        var saved = ProcessingBenchBlock.CODEC.encode(processor, new ExtraInfo());
        return new TravellingBench(saved);
    }

    @Override public boolean lift(World world, long pos) {
        var processor = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world,
            BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (processor == null || processor.getItemContainer() == null) return false;
        // Native removal pays out the bench contents even with NO_DROP_ITEMS set.
        processor.getItemContainer().clear();
        return processor.getItemContainer().isEmpty();
    }

    @Override public void withdraw(World world, long pos) {
        lift(world, pos);
    }

    @Override public boolean restore(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var bench = BlockEntities.get(BenchBlock.getComponentType(), world, x, y, z);
        var processor = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, x, y, z);
        var info = BlockEntities.get(BlockModule.BlockStateInfo.getComponentType(), world, x, y, z);
        var type = Blocks.type(world, x, y, z);
        if (processor == null || bench == null || info == null || type == null) return false;
        ProcessingBenchBlock.CODEC.decode(saved, processor, new ExtraInfo());
        if (!processor.initializeBenchConfig(type)) return false;
        processor.setupSlots(world, bench, info, x, y, z, type, Blocks.rotation(world, x, y, z).index());
        BlockEntities.markChanged(world, x, y, z);
        return processor.getItemContainer() != null;
    }
}
