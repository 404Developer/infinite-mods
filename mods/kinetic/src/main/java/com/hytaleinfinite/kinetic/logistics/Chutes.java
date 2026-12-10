package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongArrays;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Chutes: each takes items from the block above it, or ones dropped on top of it, and hands them to
 * the block below: a chest, a machine, or another chute. Over open space they fall out; over
 * anything else they stay where they are. A column of chutes takes only what the block at the
 * bottom of it wants, so a machine's chute leaves the rest in the chest.
 */
public final class Chutes {
    /** How long items take to fall through one chute, in ticks: four blocks a second. */
    public static final int FALL_TICKS = 8;
    /** How long a chute with nothing to take, or nowhere to put it, waits before it looks again, in ticks. */
    static final int RETRY_TICKS = 8;

    private static ComponentType<ChunkStore, Chute> type;

    private final BlockTracker chutes;

    public Chutes(@Nonnull ComponentType<ChunkStore, Chute> componentType, @Nonnull BlockTracker chutes) {
        type = componentType;
        this.chutes = chutes;
    }

    /** The chute at a block, or null if there's none. */
    @Nullable
    public static Chute at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    public void tick(@Nonnull World world) {
        long[] positions = chutes.positions(world);
        if (positions.length == 0) {
            return;
        }
        // From the bottom up, so that a full column of chutes moves down together.
        LongArrays.quickSort(positions, (a, b) -> Integer.compare(BlockPos.y(a), BlockPos.y(b)));
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Chute chute = at(world, x, y, z);
            if (chute == null) {
                continue;
            }
            if (chute.wait > 0) {
                chute.wait--;
                continue;
            }
            if (chute.isEmpty() ? fill(world, x, y, z, chute) : empty(world, x, y, z, chute)) {
                BlockEntities.markChanged(world, x, y, z);
            }
        }
    }

    /** Takes items into an empty chute, if there are any to take. Returns whether it did. */
    private static boolean fill(World world, int x, int y, int z, Chute chute) {
        chute.wait = RETRY_TICKS;
        if (at(world, x, y + 1, z) != null) {
            return false; // A chute above hands its own down.
        }
        Predicate<ItemStack> wanted = wanted(world, x, y, z);
        if (wanted == null) {
            return false;
        }
        ItemPort above = ItemLookup.find(world, x, y + 1, z, Direction.DOWN);
        if (above != null) {
            ItemStack items = above.canExtract() ? above.extract(Chute.CARRIES, wanted, false) : null;
            if (items == null) {
                return false;
            }
            chute.take(items);
            return true;
        }
        if (!Blocks.isClear(Blocks.type(world, x, y + 1, z))) {
            return false;
        }
        return DroppedItems.collect(world, new Vector3d(x, y + 0.9, z), new Vector3d(x + 1, y + 1.5, z + 1), new Mouth(chute, wanted)) > 0;
    }

    /** Hands a chute's items to what's below it. Returns whether any went. */
    private static boolean empty(World world, int x, int y, int z, Chute chute) {
        Chute below = at(world, x, y - 1, z);
        if (below != null) {
            if (!below.isEmpty()) {
                return false;
            }
            below.take(chute.items());
            chute.give(Integer.MAX_VALUE);
            BlockEntities.markChanged(world, x, y - 1, z);
            return true;
        }
        ItemPort port = ItemLookup.find(world, x, y - 1, z, Direction.UP);
        if (port != null) {
            int taken = port.canInsert() ? port.insert(chute.items(), false) : 0;
            chute.give(taken);
            if (!chute.isEmpty()) {
                chute.wait = RETRY_TICKS;
            }
            return taken > 0;
        }
        if (Blocks.isClear(Blocks.type(world, x, y - 1, z))) {
            DroppedItems.drop(world, x + 0.5, y - 0.4, z + 0.5, chute.items());
            chute.give(Integer.MAX_VALUE);
            return true;
        }
        chute.wait = RETRY_TICKS;
        return false;
    }

    /**
     * Which items the bottom of the column of chutes here has somewhere to go with: what the block
     * below it takes, or anything if it's open underneath. Null if it's stopped up.
     */
    @Nullable
    private static Predicate<ItemStack> wanted(World world, int x, int y, int z) {
        int below = y - 1;
        while (at(world, x, below, z) != null) {
            below--;
        }
        ItemPort port = ItemLookup.find(world, x, below, z, Direction.UP);
        if (port != null) {
            return port.canInsert() ? stack -> port.insert(stack.withQuantity(1), true) > 0 : null;
        }
        return Blocks.isClear(Blocks.type(world, x, below, z)) ? stack -> true : null;
    }

    /** What the probe says of a chute. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Chute chute = at(world, x, y, z);
        if (chute != null) {
            lines.add(chute.isEmpty() ? "Empty" : "Carries: " + Format.items(chute.items()));
        }
    }

    /** The top of a chute, for items dropped on it: takes only what's wanted at the bottom. */
    private record Mouth(Chute chute, Predicate<ItemStack> wanted) implements ItemPort {
        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            return wanted.test(stack) ? chute.port(Direction.UP).insert(stack, simulate) : 0;
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return null;
        }
    }
}
