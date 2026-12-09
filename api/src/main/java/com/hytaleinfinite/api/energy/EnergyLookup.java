package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Where generators, cables and machines find each other's energy storage. A mod makes its blocks
 * reachable either by registering a block component that implements {@link EnergyStorage}, or by
 * registering an {@link EnergyProvider} (for example an adapter to another energy system).
 */
public final class EnergyLookup {
    private static final List<ComponentType<ChunkStore, ? extends Component<ChunkStore>>> COMPONENTS =
        new CopyOnWriteArrayList<>();
    private static final List<EnergyProvider> PROVIDERS = new CopyOnWriteArrayList<>();

    private EnergyLookup() {}

    /** Blocks with this component are storage: the component must implement {@link EnergyStorage}. */
    public static void registerComponent(@Nonnull ComponentType<ChunkStore, ? extends Component<ChunkStore>> type) {
        COMPONENTS.add(type);
    }

    public static void registerProvider(@Nonnull EnergyProvider provider) {
        PROVIDERS.add(provider);
    }

    /**
     * The block's storage as seen through {@code side} (null: the block as a whole), or null. Changes
     * made through it are saved with the block's chunk. Call on the world's thread.
     */
    @Nullable
    public static EnergyStorage find(@Nonnull World world, int x, int y, int z, @Nullable Direction side) {
        for (ComponentType<ChunkStore, ? extends Component<ChunkStore>> type : COMPONENTS) {
            Component<ChunkStore> component = BlockModule.getComponent(type, world, x, y, z);
            if (component instanceof EnergyStorage storage) {
                return new Saved(storage, world, x, y, z);
            }
        }
        for (EnergyProvider provider : PROVIDERS) {
            EnergyStorage storage = provider.find(world, x, y, z, side);
            if (storage != null) {
                return storage;
            }
        }
        return null;
    }

    /**
     * Offers up to {@code amount} from the block at x, y, z to its six neighbours, splitting it
     * evenly, and returns how much they took.
     */
    public static long pushToNeighbours(@Nonnull World world, int x, int y, int z, long amount) {
        if (amount <= 0) {
            return 0;
        }
        EnergyStorage[] targets = new EnergyStorage[Direction.ALL.length];
        int count = 0;
        for (Direction d : Direction.ALL) {
            EnergyStorage target = find(world, x + d.dx, y + d.dy, z + d.dz, d.opposite());
            if (target != null && target.canInsert() && target.insert(amount, true) > 0) {
                targets[count++] = target;
            }
        }
        long moved = 0;
        for (int i = 0; i < count && moved < amount; i++) {
            long share = (amount - moved) / (count - i);
            moved += targets[i].insert(Math.max(share, 1), false);
        }
        return moved;
    }

    /** A block component's storage that flags the block's chunk for saving whenever it changes. */
    private record Saved(EnergyStorage storage, World world, int x, int y, int z) implements EnergyStorage {
        @Override
        public long insert(long amount, boolean simulate) {
            long done = storage.insert(amount, simulate);
            if (!simulate && done > 0) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return done;
        }

        @Override
        public long extract(long amount, boolean simulate) {
            long done = storage.extract(amount, simulate);
            if (!simulate && done > 0) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return done;
        }

        @Override
        public long getAmount() {
            return storage.getAmount();
        }

        @Override
        public long getCapacity() {
            return storage.getCapacity();
        }

        @Override
        public boolean canInsert() {
            return storage.canInsert();
        }

        @Override
        public boolean canExtract() {
            return storage.canExtract();
        }
    }
}
