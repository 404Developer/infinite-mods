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
 * registering an {@link ItemProvider}.
 */
public final class ItemLookup {
    private static final List<ComponentType<ChunkStore, ? extends Component<ChunkStore>>> COMPONENTS =
        new CopyOnWriteArrayList<>();
    private static final List<ItemProvider> PROVIDERS = new CopyOnWriteArrayList<>();

    private ItemLookup() {}

    /** From the API plugin's setup. */
    public static void setup(@Nonnull JavaPlugin plugin) {
        Benches.setup(plugin);
    }

    /** Blocks with this component take and give items: the component must implement {@link ItemPorts}. */
    public static void registerComponent(@Nonnull ComponentType<ChunkStore, ? extends Component<ChunkStore>> type) {
        COMPONENTS.add(type);
    }

    public static void registerProvider(@Nonnull ItemProvider provider) {
        PROVIDERS.add(provider);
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
