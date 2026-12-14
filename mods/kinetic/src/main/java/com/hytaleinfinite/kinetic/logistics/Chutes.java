package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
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

    /** Shut the ports before belts or pipes can use them on the same tick. */
    public static void signal(World world, int x, int y, int z, int previous, int level) {
        Chute chute = at(world, x, y, z);
        if (chute != null && chute.smart()) {
            chute.powered = level > 0;
        }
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
            if (chute.smart()) {
                chute.powered = SignalInputs.level(world, x, y, z) > 0;
                Blocks.setState(world, x, y, z, chute.powered ? "Paused" : Blocks.DEFAULT_STATE);
                if (chute.powered) {
                    continue;
                }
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
        Predicate<ItemStack> wanted = wanted(world, x, y, z, chute);
        if (wanted == null) {
            return false;
        }
        ItemPort above = ItemLookup.find(world, x, y + 1, z, Direction.DOWN);
        if (above != null) {
            int limit = chute.amount();
            if (!above.canExtract()) {
                return false;
            }
            // A port can offer less than the stack it showed to the filter.
            if (chute.exact()) {
                ItemStack offer = above.extract(limit, wanted, true);
                if (ItemStack.isEmpty(offer) || offer.getQuantity() < limit) {
                    return false;
                }
            }
            ItemStack items = above.extract(limit, wanted, false);
            if (ItemStack.isEmpty(items)) {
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
        chute.falling = false;
        Chute below = at(world, x, y - 1, z);
        if (below != null) {
            int taken = below.port(Direction.UP).insert(chute.items(), false);
            if (taken == 0) {
                return false;
            }
            chute.give(taken);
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
    private static Predicate<ItemStack> wanted(World world, int x, int y, int z, Chute top) {
        // Check the whole route before removing anything. Different samples close the column.
        int below = y;
        String sample = null;
        for (Chute part = top; part != null; part = at(world, x, below, z)) {
            if (part.powered()) {
                return null;
            }
            if (part.sample() != null) {
                String id = part.sample().getItemId();
                if (sample != null && !sample.equals(id)) {
                    return null;
                }
                sample = id;
            }
            below--;
        }
        String match = sample;
        int minimum = top.exact() ? top.amount() : 1;
        Predicate<ItemStack> accepts = stack -> stack.getQuantity() >= minimum
            && (match == null || match.equals(stack.getItemId()));
        ItemPort port = ItemLookup.find(world, x, below, z, Direction.UP);
        if (port != null) {
            return port.canInsert() ? accepts.and(stack -> port.insert(stack.withQuantity(minimum), true) >= minimum) : null;
        }
        return Blocks.isClear(Blocks.type(world, x, below, z)) ? accepts : null;
    }

    /** What the probe says of a chute. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Chute chute = at(world, x, y, z);
        if (chute != null) {
            if (chute.smart()) {
                lines.add((chute.exact() ? "Exactly " : "Up to ") + chute.amount()
                    + (chute.powered() ? " · Paused by signal" : ""));
                lines.add(chute.sample() == null ? "Any item" : "Matches: " + Format.items(chute.sample()));
            }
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
