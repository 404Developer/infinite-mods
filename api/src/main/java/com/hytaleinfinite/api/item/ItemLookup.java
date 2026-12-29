package com.hytaleinfinite.api.item;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Where chutes and machines find each other's items, and the game's own: its chests, and its
 * furnaces and other benches that work by themselves, are found without any help. A mod makes its
 * blocks reachable either by registering a block component that implements {@link ItemPorts}, or by
 * registering an {@link ItemProvider}. Machines that work from above find the {@link Worktop}s
 * under them here too, and what blows over blocks finds the {@link OpenItems} lying out on them.
 */
public final class ItemLookup {
    private static final List<ComponentType<ChunkStore, ? extends Component<ChunkStore>>> COMPONENTS =
        new CopyOnWriteArrayList<>();
    private static final List<ComponentType<ChunkStore, ? extends Component<ChunkStore>>> STATIONS =
        new CopyOnWriteArrayList<>();
    private static final List<ItemProvider> PROVIDERS = new CopyOnWriteArrayList<>();
    private static final List<WorktopProvider> TOPS = new CopyOnWriteArrayList<>();
    private static final List<OpenProvider> OPEN = new CopyOnWriteArrayList<>();

    private ItemLookup() {}

    /** From the API plugin's setup. */
    public static void setup(@Nonnull JavaPlugin plugin) {
        Benches.setup(plugin);
    }

    /**
     * Blocks with this component take and give items, if it implements {@link ItemPorts}, hold
     * them out to be worked on, if it implements {@link Worktop}, are worked on from above some
     * other way, if it implements {@link Workplace}, and have them lying out in the open, if it
     * implements {@link OpenItems}.
     */
    public static void registerComponent(@Nonnull ComponentType<ChunkStore, ? extends Component<ChunkStore>> type) {
        com.hytaleinfinite.api.Registrations.add(COMPONENTS, type);
        if (ItemPorts.Station.class.isAssignableFrom(type.getTypeClass())) STATIONS.add(type);
    }

    public static void registerProvider(@Nonnull ItemProvider provider) {
        Registrations.add(PROVIDERS, provider);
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

    /** Finds the things lying out on blocks beyond the block components that have them. */
    @FunctionalInterface
    public interface OpenProvider {
        /** The things lying out on a block, or null if it has no place for any. */
        @Nullable
        OpenItems find(@Nonnull World world, int x, int y, int z);
    }

    /** For things lying out that aren't on a block component, as along a belt. Saving what changes is up to each. */
    public static void registerOpen(@Nonnull OpenProvider provider) {
        OPEN.add(provider);
    }

    /**
     * The things lying out in the open on a block, or null if it has no place for any. Changes made
     * through them are saved with the block's chunk. Call on the world's thread.
     */
    @Nullable
    public static OpenItems open(@Nonnull World world, int x, int y, int z) {
        for (ComponentType<ChunkStore, ? extends Component<ChunkStore>> type : COMPONENTS) {
            Component<ChunkStore> component = BlockModule.getComponent(type, world, x, y, z);
            if (component instanceof OpenItems open) {
                return new SavedOpen(open, world, x, y, z);
            }
        }
        for (OpenProvider provider : OPEN) {
            OpenItems open = provider.find(world, x, y, z);
            if (open != null) {
                return open;
            }
        }
        return null;
    }

    /** Things lying out on a block, that flag its chunk for saving whenever one becomes something else. */
    private record SavedOpen(OpenItems open, World world, int x, int y, int z) implements OpenItems {
        @Override
        @Nonnull
        public List<Lying> lying() {
            List<Lying> lying = open.lying();
            List<Lying> saved = new ArrayList<>(lying.size());
            for (Lying one : lying) {
                saved.add(new Lying() {
                    @Override
                    @Nonnull
                    public ItemStack stack() {
                        return one.stack();
                    }

                    @Override
                    @Nonnull
                    public Treated treated() {
                        return one.treated();
                    }

                    @Override
                    @Nonnull
                    public Vector3d where() {
                        return one.where();
                    }

                    @Override
                    public void become(@Nonnull List<ItemStack> things) {
                        one.become(things);
                        BlockEntities.markChanged(world, x, y, z);
                    }
                });
            }
            return saved;
        }
    }

    /** Contact is local. Never redirect a hand to a linked store, adjacent inventory or neighbouring crafter. */
    @Nullable
    public static ItemPort hand(World world, int x, int y, int z, Direction side, @Nullable ItemStack held) {
        if (!world.isInThread() || Blocks.base(world, x, y, z) != BlockPos.pack(x, y, z)
                || !Assemblies.isReady(world, x, y, z)) return null;
        for (var type : STATIONS) {
            var part = BlockModule.getComponent(type, world, x, y, z);
            if (part instanceof ItemPorts.Station station) {
                var port = station.handPort(side, held);
                return port == null ? null : new Saved(port, world, x, y, z, type, part);
            }
        }
        return null;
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
                ItemPort port = ports.port(world, bx, by, bz, side);
                return port == null ? null : new Saved(port, world, bx, by, bz, type, component);
            }
        }
        ItemPort port = GameItems.find(world, bx, by, bz, side);
        if (port != null) {
            return port;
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
     * Whether a machine that works from above works on this block: whether it's a
     * {@link Workplace}, such as a worktop. Call on the world's thread.
     */
    public static boolean isWorkplace(@Nonnull World world, int x, int y, int z) {
        for (ComponentType<ChunkStore, ? extends Component<ChunkStore>> type : COMPONENTS) {
            if (BlockModule.getComponent(type, world, x, y, z) instanceof Workplace) {
                return true;
            }
        }
        return worktop(world, x, y, z) != null;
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

    /** A component-backed port expires on removal, replacement or disassembly.
     * An old tray can otherwise still contain cargo already dropped into the world. */
    record Saved(ItemPort port, World world, int x, int y, int z,
                 ComponentType<ChunkStore, ? extends Component<ChunkStore>> type,
                 Component<ChunkStore> owner) implements ItemPort {
        private boolean available() {
            return BlockModule.getComponent(type, world, x, y, z) == owner && Assemblies.isReady(world, x, y, z);
        }

        @Override @Nonnull
        public ItemPort outputsOnly() {
            var products = port.outputsOnly();
            return products == port ? this : new Saved(products, world, x, y, z, type, owner);
        }

        @Override
        public long storageBase(long adjacentBase) {
            return port.storageBase(BlockPos.pack(x, y, z));
        }

        @Override
        public Object storageKey(long adjacentBase) {
            return port.storageKey(BlockPos.pack(x, y, z));
        }

        @Override @Nonnull
        public List<ItemPort> stockSources() {
            if (!available()) return List.of();
            var sources = port.stockSources();
            if (sources.size() == 1 && sources.getFirst() == port) return List.of(this);
            return sources.stream().<ItemPort>map(source -> new Saved(source, world, x, y, z, type, owner)).toList();
        }

        @Override @Nonnull
        public List<ItemPort> stockInputs(@Nonnull ItemStack sample) {
            if (!available()) return List.of();
            var inputs = port.stockInputs(sample);
            if (inputs.size() == 1 && inputs.getFirst() == port) return List.of(this);
            return inputs.stream().<ItemPort>map(input -> new Saved(input, world, x, y, z, type, owner)).toList();
        }

        @Override public StockStamp stockStamp() { return available() ? port.stockStamp() : null; }
        @Override public boolean bulkStock() { return available() && port.bulkStock(); }
        @Override public boolean designated(@Nonnull ItemStack sample) { return available() && port.designated(sample); }

        @Override public void visitStock(@Nonnull java.util.function.BiConsumer<ItemStack, Long> sink) {
            if (available()) port.visitStock((item, n) -> { if (available()) sink.accept(item, n); });
        }

        @Override public int insertStock(@Nonnull ItemStack sample, int count, boolean simulate) {
            if (!available()) return 0;
            int moved = port.insertStock(sample, count, simulate);
            if (!simulate && moved > 0) BlockEntities.markChanged(world, x, y, z);
            return moved;
        }

        @Override public int extractStock(@Nonnull ItemStack sample, int count, boolean simulate) {
            if (!available()) return 0;
            int moved = port.extractStock(sample, count, simulate);
            if (!simulate && moved > 0) BlockEntities.markChanged(world, x, y, z);
            return moved;
        }

        @Override public int minimumInsert() { return port.minimumInsert(); }

        @Override
        public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
            return available() && port.canInsertAll(stacks);
        }

        @Override
        public int previewInsertFrom(@Nonnull ItemPort source, @Nonnull ItemStack offer) {
            if (!available()) return 0;
            // Only sibling trays of this live component need the underlying
            // port identity. Leave other ports' lifetime checks in place.
            if (source instanceof Saved other && world == other.world && owner == other.owner) {
                if (!other.available()) return 0;
                source = other.port;
            }
            return port.previewInsertFrom(source, offer);
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (!available()) {
                return 0;
            }
            int done = port.insert(stack, simulate);
            if (!simulate && done > 0) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return done;
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            if (!available()) {
                return null;
            }
            ItemStack taken = port.extract(max, item -> filter.test(item) && available(), simulate);
            if (!simulate && taken != null) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return taken;
        }

        @Override
        public boolean canInsert() {
            return available() && port.canInsert();
        }

        @Override
        public boolean canExtract() {
            return available() && port.canExtract();
        }
    }
}
