package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.IChunkSaver;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.signals.SignalLogic;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ForkJoinPool;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/**
 * Torches under a block, as an older save holds them. They go to disk before the network ever sees them,
 * and come back with the real section. One hangs from a block in the section above, which stays unloaded.
 */
final class OldTorchTests {
    private static final String TORCH = "Signals_Torch", STONE = "Rock_Stone";
    /** The last layer of one section. */
    private static final int TOP = 255;

    private final SelfTest test;
    private final World world;
    private final int x, z;
    private CompletableFuture<Ref<ChunkStore>> lower, upper;
    private CompletableFuture<Void> saved;
    private WorldChunk column;
    private int phase, waited;

    OldTorchTests(SelfTest test, World world, int x, int z) {
        this.test = test;
        this.world = world;
        this.x = (x & ~ChunkUtil.SIZE_MASK) + 8;
        this.z = (z & ~ChunkUtil.SIZE_MASK) - 312;
    }

    void schedule() {
        test.step(1, () -> {
            lower = load(TOP);
            upper = load(TOP + 1);
        });
        for (int t = 2; t < 430; t++) test.step(t, this::tick);
        test.step(430, () -> {
            test.expect(phase == 5, "old torches went to disk and back, phase " + phase);
            if (column != null) column.removeKeepLoaded();
        });
    }

    private CompletableFuture<Ref<ChunkStore>> load(int y) {
        return world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x, y, z);
    }

    private CompletableFuture<Void> save(Ref<ChunkStore> ref, int y) { return save(world, ref, x, y, z); }

    static CompletableFuture<Void> save(World world, Ref<ChunkStore> ref, int x, int y, int z) {
        var saver = (IChunkSaver.Cubic) world.getChunkStore().getSaver();
        int cx = ChunkUtil.chunkCoordinate(x), cy = ChunkUtil.chunkCoordinate(y), cz = ChunkUtil.chunkCoordinate(z);
        return CompletableFuture.allOf(
            saver.saveSection(cx, cy, cz, ref.getStore(), ref, ForkJoinPool.commonPool(), () -> { }),
            saver.saveBlockComponentSection(cx, cy, cz, ref.getStore(),
                ref.getStore().getComponent(ref, BlockComponentSection.getComponentType()), ForkJoinPool.commonPool(), () -> { }));
    }

    /** Wake a section, as a player who comes near does. Its parts stay asleep until then. */
    static void near(CompletableFuture<Ref<ChunkStore>> section) {
        var ref = section.join();
        ref.getStore().tryRemoveComponent(ref, ChunkStore.REGISTRY.getNonTickingComponentType());
    }

    private void tick() {
        var chunks = world.getChunkStore();
        switch (phase) {
            case 0 -> {
                if (!lower.isDone() || !upper.isDone()) return;
                column = chunks.getChunkComponent(ChunkUtil.indexChunkFromBlock(x, z), WorldChunk.getComponentType());
                column.addKeepLoaded();
                // Free-standing for now, which is left alone. Their blocks arrive in the tick that they go to disk.
                test.place(x, TOP - 6, z, TORCH, DOWN);
                // Catches what comes off. On a busy computer it would fall out of reach in the time this waits.
                for (int a = -2; a <= 7; a++) for (int b = -2; b <= 2; b++) test.place(x + a, TOP - 9, z + b, STONE, UP);
                test.place(x + 4, TOP, z, TORCH, DOWN);
                test.place(x + 8, TOP - 6, z, STONE, UP);
                test.place(x + 9, TOP - 6, z, TORCH, EAST);
                phase++;
            }
            case 1 -> {
                near(lower);
                near(upper);
                if (++waited < 12) return;
                test.expect(SignalLogic.at(world, x, TOP - 6, z) != null && SignalLogic.at(world, x + 4, TOP, z) != null
                    && SignalLogic.at(world, x + 9, TOP - 6, z) != null, "three torches stand before they go to disk");
                test.place(x, TOP - 5, z, STONE, UP);
                test.place(x + 4, TOP + 1, z, STONE, UP);
                saved = CompletableFuture.allOf(save(lower.join(), TOP), save(upper.join(), TOP + 1));
                chunks.removeSection(lower.join(), RemoveReason.UNLOAD);
                chunks.removeSection(upper.join(), RemoveReason.UNLOAD);
                waited = 0;
                phase++;
            }
            case 2 -> {
                if (!saved.isDone() || ++waited < 10) return;
                test.expect(!saved.isCompletedExceptionally() && Blocks.sectionRef(world, x, TOP, z) == null, "the section left the world");
                lower = load(TOP);
                waited = 0;
                phase++;
            }
            case 3 -> {
                if (!lower.isDone()) return;
                near(lower);
                if (++waited < 20) return;
                test.expect(is(x, TOP - 5, STONE) && Blocks.sectionRef(world, x, TOP + 1, z) == null, "only the saved lower section is back");
                test.expect(is(x + 9, TOP - 6, TORCH), "an old torch on a wall stays");
                test.expect(!is(x, TOP - 6, TORCH), "an old torch under a block comes off when its section loads");
                test.expect(!is(x + 4, TOP, TORCH), "so does one whose block is in a section that isn't loaded yet");
                int items = DroppedItems.collect(world, new Vector3d(x - 2, TOP - 12, z - 2), new Vector3d(x + 7, TOP + 2, z + 3),
                    ContainerPort.of(new SimpleItemContainer((short) 4)));
                test.expect(items == 2, "each comes back as one item, found " + items);
                upper = load(TOP + 1);
                waited = 0;
                phase++;
            }
            case 4 -> {
                if (!upper.isDone()) return;
                near(lower);
                near(upper);
                if (++waited < 20) return;
                test.expect(is(x + 4, TOP + 1, STONE) && !is(x + 4, TOP, TORCH) && is(x + 9, TOP - 6, TORCH), "nothing changes once the rest has loaded");
                for (int i : new int[] {x, x + 4, x + 8, x + 9}) {
                    for (int y : new int[] {TOP - 6, TOP - 5, TOP, TOP + 1}) test.place(i, y, z, "air", UP);
                }
                phase++;
            }
            default -> { }
        }
    }

    private boolean is(int i, int y, String id) {
        var type = Blocks.withoutState(Blocks.type(world, i, y, z));
        return type != null && id.equals(type.getId());
    }
}
