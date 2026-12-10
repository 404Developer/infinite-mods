package com.hytaleinfinite.api.item;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.bench.ProcessingBench;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Sets the game's benches that work by themselves, furnaces and the like, to work when a chute or a
 * machine fills them, or makes room in them: in the game only a player does. One set to work this
 * way stops again when it has nothing left to work on, so that it doesn't burn its fuel for
 * nothing. The world remembers which they are, saved.
 */
public final class Benches implements Resource<ChunkStore> {
    public static final String ID = "InfiniteBenches";

    public static final BuilderCodec<Benches> CODEC = BuilderCodec.builder(Benches.class, Benches::new)
        .documentation("The benches that chutes and machines have set to work.")
        .append(new KeyedCodec<>("Started", Codec.INT_ARRAY), Benches::load, Benches::save)
        .documentation("Where they are: each one's x, y and z.")
        .add()
        .build();

    /** How often the benches set to work this way are looked at, in ticks. */
    private static final int LOOK_EVERY = 10;

    private static ResourceType<ChunkStore, Benches> type;

    /** The benches set to work this way, packed (see {@link BlockPos}). */
    private final LongOpenHashSet started = new LongOpenHashSet();

    public Benches() {}

    static void setup(@Nonnull JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerResource(Benches.class, ID, CODEC);
        WorldTicks.register(Benches::tick);
    }

    /** Something has gone into the bench here or come out of it: sets it to work, if now it can. */
    static void changed(World world, int x, int y, int z) {
        ProcessingBenchBlock bench = bench(world, x, y, z);
        if (bench == null || bench.isActive() || !hasFuel(bench) || !hasWork(bench, world, x, y, z) || !hasRoom(bench)) {
            return;
        }
        if (setActive(bench, true, world, x, y, z)) {
            of(world).started.add(BlockPos.pack(x, y, z));
        }
    }

    /** Once a world tick, on the world's thread. */
    private static void tick(World world) {
        LongOpenHashSet started = of(world).started;
        if (started.isEmpty() || world.getTick() % LOOK_EVERY != 0) {
            return;
        }
        for (long pos : started.toLongArray()) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            ProcessingBenchBlock bench = bench(world, x, y, z);
            if (bench == null) {
                // Gone, unless it's only asleep, with no player near.
                BlockType block = Blocks.type(world, x, y, z);
                if (block != null && !(block.getBench() instanceof ProcessingBench)) {
                    started.remove(pos);
                }
            } else if (!bench.isActive()) {
                started.remove(pos);
            } else if (!hasWork(bench, world, x, y, z)) {
                setActive(bench, false, world, x, y, z);
                started.remove(pos);
            }
        }
    }

    private static Benches of(World world) {
        return world.getChunkStore().getStore().getResource(type);
    }

    @Nullable
    private static ProcessingBenchBlock bench(World world, int x, int y, int z) {
        return BlockModule.getComponent(ProcessingBenchBlock.getComponentType(), world, x, y, z);
    }

    private static boolean hasFuel(ProcessingBenchBlock bench) {
        ItemContainer fuel = bench.getFuelContainer();
        return fuel == null || fuel.getCapacity() == 0 || !fuel.isEmpty() || bench.getFuelTime() > 0;
    }

    /** Whether a bench holds enough of something to make a thing of it. */
    private static boolean hasWork(ProcessingBenchBlock bench, World world, int x, int y, int z) {
        BenchBlock block = BlockModule.getComponent(BenchBlock.getComponentType(), world, x, y, z);
        if (block == null || bench.getInputContainer() == null || bench.getInputContainer().isEmpty()) {
            return false;
        }
        bench.checkForRecipeUpdate(block);
        return bench.getRecipe() != null;
    }

    /** Whether a bench with work has somewhere to put what it makes. */
    private static boolean hasRoom(ProcessingBenchBlock bench) {
        ItemContainer output = bench.getOutputContainer();
        return output == null || output.canAddItemStacks(CraftingManager.getOutputItemStacks(bench.getRecipe()), false, false);
    }

    private static boolean setActive(ProcessingBenchBlock bench, boolean active, World world, int x, int y, int z) {
        BenchBlock block = BlockModule.getComponent(BenchBlock.getComponentType(), world, x, y, z);
        BlockModule.BlockStateInfo info = BlockModule.getComponent(BlockModule.BlockStateInfo.getComponentType(), world, x, y, z);
        return block != null && info != null && bench.setActive(active, block, info);
    }

    private static void load(Benches benches, int[] saved) {
        benches.started.clear();
        for (int i = 0; i + 2 < saved.length; i += 3) {
            benches.started.add(BlockPos.pack(saved[i], saved[i + 1], saved[i + 2]));
        }
    }

    private static int[] save(Benches benches) {
        int[] saved = new int[benches.started.size() * 3];
        int i = 0;
        for (long pos : benches.started) {
            saved[i++] = BlockPos.x(pos);
            saved[i++] = BlockPos.y(pos);
            saved[i++] = BlockPos.z(pos);
        }
        return saved;
    }

    @Override
    public Benches clone() {
        Benches copy = new Benches();
        copy.started.addAll(started);
        return copy;
    }
}
