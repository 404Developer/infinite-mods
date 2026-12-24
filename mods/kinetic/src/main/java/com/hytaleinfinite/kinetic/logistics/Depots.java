package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.OpenItems;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Depots, each tick: shows what's on each, takes in what has been dropped on it, and puts up posts
 * under a machine that stands over it.
 */
public final class Depots {
    /** The state of a depot with a machine over it: with posts that hold the machine up. */
    public static final String POSTS = "Posts";
    /** How often each depot looks for items dropped on it, in ticks. They take turns. */
    static final int LOOK_EVERY = 5;

    private static final ItemDisplays DISPLAYS = new ItemDisplays();
    private static ComponentType<ChunkStore, Depot> type;

    private final BlockTracker depots;

    public Depots(@Nonnull ComponentType<ChunkStore, Depot> componentType, @Nonnull BlockTracker depots) {
        type = componentType;
        this.depots = depots;
    }

    public static void registerStorage() {
        BlockMotion.registerStorage("Kinetic_Depot", 1 + Depot.MADE_SLOTS, new BlockMotion.StockStorage() {
            @Override public boolean detached(World world, long pos) { return Bonds.detached(world, pos); }

            @Override public boolean available(World world, int x, int y, int z) {
                var depot = at(world, x, y, z);
                return depot != null && depot.available() && !isUnderMachine(world, x, y, z);
            }

            @Override public boolean collectsDrops() { return true; }

            @Override public ItemContainer slots(World world, int x, int y, int z) {
                var depot = at(world, x, y, z);
                return depot == null ? null : depot.cargo();
            }
        });
    }

    /** The depot at a block, or null if there's none. */
    @Nullable
    public static Depot at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public void tick(@Nonnull World world) {
        long[] positions = depots.positions(world);
        DISPLAYS.keep(world, positions);
        long tick = world.getTick();
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Depot depot = at(world, x, y, z);
            if (depot == null) {
                continue;
            }
            depot.tick();
            boolean under = isUnderMachine(world, x, y, z);
            Blocks.setState(world, x, y, z, under ? POSTS : Blocks.DEFAULT_STATE);
            if (Math.floorMod(tick + (pos ^ (pos >>> 32)), LOOK_EVERY) == 0 && depot.hasRoom()
                && DroppedItems.collect(world, new Vector3d(x, y + 0.6, z), new Vector3d(x + 1, y + 1.2, z + 1), depot.port(null)) > 0) {
                BlockEntities.markChanged(world, x, y, z);
            }
            DISPLAYS.show(world, pos, depot.look(x, y, z, under));
        }
    }

    /** The things lying out on the depot at a block, for what blows over it; null if there's no depot. */
    @Nullable
    public static OpenItems open(@Nonnull World world, int x, int y, int z) {
        Depot depot = at(world, x, y, z);
        return depot == null ? null : () -> depot.lying(world, x, y, z);
    }

    /** What's seen lying on the depot at a block, in its places: null for nothing in one. The first is in the middle. */
    @Nonnull
    public static List<ItemStack> shown(@Nonnull World world, int x, int y, int z) {
        return DISPLAYS.shown(world, x, y, z);
    }

    /** Whether a machine that works from above stands over this block, with nothing between them. */
    private static boolean isUnderMachine(World world, int x, int y, int z) {
        KineticBlock over = KineticBlock.of(Blocks.type(world, x, y + 2, z));
        return over != null && over.overhead() && Blocks.isClear(Blocks.type(world, x, y + 1, z));
    }

    /**
     * Uses the depot at a block, holding {@code held}: takes everything off it, adding it to
     * {@code taken}, and puts as much as fits of what's held on it. Returns how many that was.
     */
    public static int use(@Nonnull World world, int x, int y, int z, @Nullable ItemStack held, @Nonnull List<ItemStack> taken) {
        Depot depot = at(world, x, y, z);
        if (depot == null) {
            return 0;
        }
        taken.addAll(depot.takeAll());
        int put = ItemStack.isEmpty(held) ? 0 : depot.port(null).insert(held, false);
        if (put > 0 || !taken.isEmpty()) {
            BlockEntities.markChanged(world, x, y, z);
        }
        return put;
    }

    /** What the probe says of a depot. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Depot depot = at(world, x, y, z);
        if (depot != null) {
            depot.inspect(lines);
        }
    }
}
