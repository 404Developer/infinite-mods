package com.hytaleinfinite.api.item;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Where chutes and machines find each other's items, and the game's own: its chests, and its
 * furnaces and other benches that work by themselves, are found without any help. A mod makes its
 * blocks reachable either by registering a block component that implements {@link ItemPorts}, or by
 * registering an {@link ItemProvider}. Machines that work from above find the {@link Worktop}s
 * under them here too.
 */
public final class ItemLookup {
    private static final List<ComponentType<ChunkStore, ? extends Component<ChunkStore>>> COMPONENTS =
        new CopyOnWriteArrayList<>();
    private static final List<ItemProvider> PROVIDERS = new CopyOnWriteArrayList<>();
    private static final List<WorktopProvider> TOPS = new CopyOnWriteArrayList<>();

    private ItemLookup() {}

    /** From the API plugin's setup. */
    public static void setup(@Nonnull JavaPlugin plugin) {
        Benches.setup(plugin);
    }

    /**
     * Blocks with this component take and give items, if it implements {@link ItemPorts}, and hold
     * them out to be worked on, if it implements {@link Worktop}.
     */
    public static void registerComponent(@Nonnull ComponentType<ChunkStore, ? extends Component<ChunkStore>> type) {
        COMPONENTS.add(type);
    }

    public static void registerProvider(@Nonnull ItemProvider provider) {
        PROVIDERS.add(provider);
    }

    /** Finds the worktops there are beyond the block components that are one. */
    @FunctionalInterface
    public interface WorktopProvider {
        /** The worktop at a block, or null if it isn't one of these. */
        @Nullable
        Worktop find(@Nonnull World world, int x, int y, int z);
    }

    /** For worktops that aren't block components, as a place along a belt. Saving what changes is up to each. */
    public static void registerWorktops(@Nonnull WorktopProvider provider) {
        TOPS.add(provider);
    }

    /**
     * The block's port as seen through {@code side} (null: the block as a whole), or null if it has
     * none. Changes made through it are saved with the block's chunk. Call on the world's thread.
     */
    @Nullable
    public static ItemPort find(@Nonnull World world, int x, int y, int z, @Nullable Direction side) {
        long base = Blocks.base(world, x, y, z);
        int bx = BlockPos.x(base);
        int by = BlockPos.y(base);
        int bz = BlockPos.z(base);
        if (!Assemblies.isReady(world, bx, by, bz)) {
            return null; // A machine that isn't built of all its parts yet.
        }
        for (ComponentType<ChunkStore, ? extends Component<ChunkStore>> type : COMPONENTS) {
            Component<ChunkStore> component = BlockModule.getComponent(type, world, bx, by, bz);
            if (component instanceof ItemPorts ports) {
                ItemPort port = ports.port(side);
                return port == null ? null : new Saved(port, world, bx, by, bz);
            }
        }
        ItemPort port = GameItems.find(world, bx, by, bz, side);
        if (port != null) {
            return new Saved(port, world, bx, by, bz);
        }
        for (ItemProvider provider : PROVIDERS) {
            port = provider.find(world, bx, by, bz, side);
            if (port != null) {
                return port;
            }
        }
        return null;
    }

    /**
     * The worktop at a block, or null if it isn't one. Changes made through it are saved with the
     * block's chunk. Call on the world's thread.
     */
    @Nullable
    public static Worktop worktop(@Nonnull World world, int x, int y, int z) {
        for (ComponentType<ChunkStore, ? extends Component<ChunkStore>> type : COMPONENTS) {
            Component<ChunkStore> component = BlockModule.getComponent(type, world, x, y, z);
            if (component instanceof Worktop worktop) {
                return new SavedTop(worktop, world, x, y, z);
            }
        }
        for (WorktopProvider provider : TOPS) {
            Worktop worktop = provider.find(world, x, y, z);
            if (worktop != null) {
                return worktop;
            }
        }
        return null;
    }

    /** A worktop that flags its block's chunk for saving whenever it changes. */
    private record SavedTop(Worktop top, World world, int x, int y, int z) implements Worktop {
        @Override
        @Nullable
        public ItemStack held() {
            return top.held();
        }

        @Override
        public boolean make(int count, @Nonnull List<ItemStack> made, boolean simulate) {
            boolean done = top.make(count, made, simulate);
            if (done && !simulate) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return done;
        }

        @Override
        public void claim(boolean starting) {
            top.claim(starting);
        }
    }

    /** A port that flags its block's chunk for saving whenever it changes. */
    private record Saved(ItemPort port, World world, int x, int y, int z) implements ItemPort {
        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            int done = port.insert(stack, simulate);
            if (!simulate && done > 0) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return done;
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            ItemStack taken = port.extract(max, filter, simulate);
            if (!simulate && taken != null) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return taken;
        }

        @Override
        public boolean canInsert() {
            return port.canInsert();
        }

        @Override
        public boolean canExtract() {
            return port.canExtract();
        }
    }
}
