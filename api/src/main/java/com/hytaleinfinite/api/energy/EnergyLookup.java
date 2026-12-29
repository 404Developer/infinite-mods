package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Where generators, cables and machines find each other's energy storage. A mod makes its blocks
 * reachable either by registering a block component that implements {@link EnergyStorage}, or by
 * registering an {@link EnergyProvider} (for example an adapter to another energy system).
 */
public final class EnergyLookup {
    private static final List<ComponentType<ChunkStore, ? extends Component<ChunkStore>>> COMPONENTS =
        new CopyOnWriteArrayList<>();
    private static final List<EnergyProvider> PROVIDERS = new CopyOnWriteArrayList<>();
    private static final Map<String, SideHost> SIDE_HOSTS = new ConcurrentHashMap<>();

    private EnergyLookup() {}

    /** An assembly that uses another controller's settings. Return null when the link isn't ready. */
    @FunctionalInterface
    public interface SideHost {
        @Nullable Vector3i controller(@Nonnull World world, int x, int y, int z);
    }

    /** Register the controllers of each joined layer, including the one that stores the settings. */
    public static void registerSideHost(@Nonnull String id, @Nonnull SideHost resolver) {
        if (SIDE_HOSTS.putIfAbsent(id, resolver) != null) {
            throw new IllegalArgumentException("Energy side host already registered for " + id);
        }
    }

    @Nullable
    static SideHost resolver(@Nullable BlockType type) {
        BlockType base = Blocks.withoutState(type);
        return base == null || base.getId() == null ? null : SIDE_HOSTS.get(base.getId());
    }

    /** Resolve the physical cell through its assembly, then through any linked layers.
     * Only settings follow the link. Transfers still have to reach a real socket at the cell. */
    @Nullable
    public static Vector3i sideHost(@Nonnull World world, int x, int y, int z) {
        long base = Blocks.base(world, x, y, z);
        int bx = BlockPos.x(base), by = BlockPos.y(base), bz = BlockPos.z(base);
        BlockType type = Blocks.type(world, bx, by, bz);
        if (type == null) {
            return null;
        }
        SideHost linked = resolver(type);
        if (linked == null) {
            return new Vector3i(bx, by, bz);
        }
        if (Blocks.type(world, x, y, z) == null || !Assemblies.isReady(world, bx, by, bz)) {
            return null;
        }
        return linked.controller(world, x, y, z);
    }

    /**
     * Optional fixed sockets on a multiblock controller. A part can still open the screen and
     * report the whole store. Only the controller can exchange power through these faces.
     * Called on the component template as well, so use only the block's layout and rotation.
     */
    public interface ControllerPorts {
        boolean hasPort(World world, int x, int y, int z, Direction face);
    }

    /** Optional input budget for each neighbouring source, even when a part forwards to a controller. */
    public interface InputPorts {
        long insertFrom(long neighbour, long amount, boolean simulate);

        /** Opt in to independent budgets for distinct cable blocks on the same network. */
        default boolean separateInputs() { return false; }
    }

    /** For outlets that can draw on several stores while getAmount() reports only the local share. */
    public interface SharedOutput {
        /** What remains after serving the outlet's direct neighbours in the same pass. */
        long sharingLimit();

        /** Simulate a draw at this outlet, reserving each contributing store's share in the budget. */
        long offer(long limit, @Nonnull OutputBudget budget);
    }

    /** One cable estimate. Multiple outlets can use the same source up to its actual stock. */
    public static final class OutputBudget {
        private final IdentityHashMap<EnergyStorage, Long> used = new IdentityHashMap<>();

        private OutputBudget() {}

        /** Use the underlying store itself as the key, regardless of which outlet reaches it. */
        public long reserve(@Nonnull EnergyStorage source, long limit) {
            long prior = used.getOrDefault(source, 0L);
            long amount = Math.max(0, Math.min(limit, source.getAmount() - prior));
            if (amount > 0) used.put(source, prior + amount);
            return amount;
        }
    }

    /** Hold back direct demand during both cable settlement and local balancing. */
    private static final class Limited implements EnergyStorage {
        private final EnergyStorage source;
        private long remaining;

        Limited(EnergyStorage source, long remaining) {
            this.source = source;
            this.remaining = remaining;
        }

        @Override public long getAmount() { return source.getAmount(); }
        @Override public long getCapacity() { return source.getCapacity(); }
        @Override public long insert(long amount, boolean simulate) { return source.insert(amount, simulate); }
        @Override public long receive(long amount, Delivery payment) { return source.receive(amount, payment); }

        @Override public long extract(long amount, boolean simulate) {
            long n = source.extract(Math.min(remaining, amount), simulate);
            if (!simulate) remaining -= n;
            return n;
        }
    }

    /** Limit this pass's scratch list to each outlet's allowance and total its available stock. */
    static long combinedOffer(List<EnergyStorage> stores, long limit) {
        return combinedOffer(stores, limit, true);
    }

    /** A receiver may have drawn from the same stores while authorizing the request.
     * Reuse the original outlet limits, with a fresh ledger of the remaining physical charge. */
    static long remainingOffer(List<EnergyStorage> stores, long limit) {
        return combinedOffer(stores, limit, false);
    }

    private static long combinedOffer(List<EnergyStorage> stores, long limit, boolean prepare) {
        OutputBudget budget = null;
        long total = 0;
        for (int i = 0; i < stores.size(); i++) {
            EnergyStorage store = stores.get(i);
            EnergyStorage unit = store instanceof Limited limiter ? limiter.source : store;
            EnergyStorage raw = unit instanceof Saved saved ? saved.storage : unit;
            if (raw instanceof SharedOutput linked) {
                if (unit instanceof Saved saved && !saved.available()) continue;
                long available = prepare ? linked.sharingLimit()
                    : store instanceof Limited cap ? cap.remaining : limit;
                if (prepare && available < raw.getCapacity()) stores.set(i, new Limited(store, available));
                if (available <= 0 || total >= limit) continue;
                if (budget == null) budget = new OutputBudget();
                total += linked.offer(Math.min(limit - total, available), budget);
            } else if (total < limit) {
                total += store.extract(limit - total, true);
            }
        }
        return Math.min(limit, total);
    }

    static boolean separateInputs(@Nullable EnergyStorage whole) {
        return whole instanceof Saved saved && saved.storage instanceof InputPorts ports && ports.separateInputs();
    }

    private static boolean accessible(Component<ChunkStore> component, World world,
                                      int x, int y, int z, long base, @Nullable Direction side) {
        return side == null || !(component instanceof ControllerPorts sockets)
            || base == BlockPos.pack(x, y, z) && sockets.hasPort(world, x, y, z, side);
    }

    /** Blocks with this component are storage: the component must implement {@link EnergyStorage}. */
    public static void registerComponent(@Nonnull ComponentType<ChunkStore, ? extends Component<ChunkStore>> type) {
        COMPONENTS.add(type);
    }

    public static void registerProvider(@Nonnull EnergyProvider provider) {
        com.hytaleinfinite.api.Registrations.add(PROVIDERS, provider);
    }

    /**
     * The block's storage as seen through {@code side} (null: the block as a whole), or null. If
     * players have set what that side does (see {@link BlockSides}), that's all it can be used for.
     * Changes made through it are saved with the block's chunk. A block that fills several block
     * spaces is found from any of them, and a machine built from parts from any of those; until it's
     * built, it isn't found at all. Call on the world's thread.
     */
    @Nullable
    public static EnergyStorage find(@Nonnull World world, int x, int y, int z, @Nullable Direction side) {
        EnergyStorage storage = findWhole(world, x, y, z, side);
        SideMode mode = storage == null || side == null ? null : BlockSides.energy(world, x, y, z, side);
        if (mode == null || mode == SideMode.BOTH) {
            return storage;
        }
        return mode == SideMode.OFF ? null : new OneWay(storage, mode == SideMode.IMPORT);
    }

    /**
     * Whether a block shares its energy through a side: players have set it to let energy both in
     * and out there, and it can do both.
     */
    static boolean shares(@Nonnull World world, int x, int y, int z, @Nonnull Direction side) {
        if (BlockSides.energy(world, x, y, z, side) != SideMode.BOTH) {
            return false;
        }
        EnergyStorage storage = findWhole(world, x, y, z, side);
        return storage != null && storage.canInsert() && storage.canExtract();
    }

    /** A closed side can still be reached with a wrench. A blank face of a fixed-port machine cannot. */
    @Nullable
    public static EnergyStorage forWrench(@Nonnull World world, int x, int y, int z, @Nonnull Direction side) {
        return findWhole(world, x, y, z, side, true);
    }

    /** The block's storage, whatever its sides are set to. */
    @Nullable
    private static EnergyStorage findWhole(World world, int x, int y, int z, @Nullable Direction side) {
        return findWhole(world, x, y, z, side, false);
    }

    @Nullable
    private static EnergyStorage findWhole(World world, int x, int y, int z, @Nullable Direction side, boolean configuring) {
        long base = Blocks.base(world, x, y, z);
        int bx = BlockPos.x(base);
        int by = BlockPos.y(base);
        int bz = BlockPos.z(base);
        if (!Assemblies.isReady(world, bx, by, bz)) {
            return null;
        }
        for (ComponentType<ChunkStore, ? extends Component<ChunkStore>> type : COMPONENTS) {
            Component<ChunkStore> component = BlockModule.getComponent(type, world, bx, by, bz);
            if (component instanceof EnergyStorage storage) {
                if (!accessible(component, world, x, y, z, base, side)) return null;
                long source = side == null ? base : BlockPos.pack(x + side.dx, y + side.dy, z + side.dz);
                return new Saved(storage, world, bx, by, bz, type, source, side);
            }
        }
        // A linked layer may filter its own sided view using its host's current setting.
        Direction port = configuring ? null : side;
        for (EnergyProvider provider : PROVIDERS) {
            EnergyStorage storage = provider.find(world, bx, by, bz, port);
            if (storage != null) {
                return storage;
            }
        }
        return null;
    }

    /**
     * Whether a cable on {@code side} of the block joins it: whether the block has energy, and players
     * haven't set that side to let none through. It goes by the block's type where it can, so it's
     * the same for one asleep, with no player near.
     */
    public static boolean connects(@Nonnull World world, int x, int y, int z, @Nullable Direction side) {
        return hasEnergy(world, x, y, z, side)
            && (side == null || BlockSides.energy(world, x, y, z, side) != SideMode.OFF);
    }

    private static boolean hasEnergy(World world, int x, int y, int z, @Nullable Direction side) {
        long base = Blocks.base(world, x, y, z);
        BlockType type = Blocks.type(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        if (type == null || resolver(type) != null && sideHost(world, x, y, z) == null) {
            return false;
        }
        for (ComponentType<ChunkStore, ? extends Component<ChunkStore>> component : COMPONENTS) {
            var template = Blocks.template(type, component);
            if (template != null) {
                return accessible(template, world, x, y, z, base, side);
            }
        }
        for (EnergyProvider provider : PROVIDERS) {
            if (provider.find(world, x, y, z, side) != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Offers up to {@code amount} from the block that has its place at x, y, z to the blocks that
     * touch it, splitting it evenly, and returns how much they took. If players can set the block's
     * sides (see {@link BlockSides}), only to those on sides that let energy out. Through one that
     * lets it both in and out, a block that does so too is given no more than leaves the two as full
     * as each other; and cables nothing, as they take what their network needs themselves.
     */
    public static long pushToNeighbours(@Nonnull World world, int x, int y, int z, long amount) {
        return pushFromController(world, x, y, z, amount, null);
    }

    /** Limit delivery to the controller's physical sockets, or use the whole machine if unspecified. */
    public static long pushFromController(@Nonnull World world, int x, int y, int z, long amount,
                                          @Nullable ControllerPorts ports) {
        return pushFromController(world, x, y, z, amount, ports, false, null);
    }

    /** Preview the same neighbouring loads a direct delivery would reach, without moving energy. */
    public static long previewToNeighbours(@Nonnull World world, int x, int y, int z, long amount) {
        return pushFromController(world, x, y, z, amount, null, true, null);
    }

    /**
     * Deliver from a finite store. Recheck the sender after each downstream policy and
     * settle each receipt before another port can call back into the source.
     */
    public static long distribute(World world, int x, int y, int z, long amount, EnergyStorage source,
                                  BooleanSupplier installed) {
        if (amount <= 0) return 0;
        return pushFromController(world, x, y, z, amount,
            source instanceof ControllerPorts ports ? ports : null, false, payment(source, installed));
    }

    /** Used also by multilevel controllers that discover their own outlets. */
    public static EnergyStorage.Delivery payment(EnergyStorage source, BooleanSupplier installed) {
        return (requested, deposit) -> {
            if (requested <= 0 || !installed.getAsBoolean()) return 0;
            long available = source.extract(requested, true);
            if (available <= 0) return 0;
            long taken = deposit.applyAsLong(available);
            if (taken > 0) source.extract(taken, false);
            return taken;
        };
    }

    /** Invalidate an earlier quote if the outlet is closed or redirected during approval. */
    public static EnergyStorage outlet(World world, int x, int y, int z, Direction side, @Nullable SideMode mode,
                                       EnergyStorage target, EnergyStorage.Delivery payment) {
        return new Outlet(target, (request, deposit) -> BlockSides.energy(world, x, y, z, side) == mode
            ? payment.deliver(request, deposit) : 0);
    }

    private record Outlet(EnergyStorage target, Delivery payment) implements EnergyStorage {
        @Override public long insert(long amount, boolean simulate) {
            return simulate ? target.insert(amount, true) : target.receive(amount, payment);
        }
        @Override public long extract(long amount, boolean simulate) { return 0; }
        @Override public long getAmount() { return target.getAmount(); }
        @Override public long getCapacity() { return target.getCapacity(); }
        @Override public boolean canExtract() { return false; }
    }

    private static long pushFromController(World world, int x, int y, int z, long amount,
                                           @Nullable ControllerPorts ports, boolean simulate,
                                           @Nullable EnergyStorage.Delivery payment) {
        if (amount <= 0) {
            return 0;
        }
        long[] spaces = ports == null ? Blocks.spaces(world, x, y, z) : new long[]{BlockPos.pack(x, y, z)};
        LongOpenHashSet done = new LongOpenHashSet(spaces); // Its own spaces, and the blocks offered some.
        List<EnergyStorage> targets = new ArrayList<>(Direction.ALL.length);
        for (Direction d : Direction.ALL) {
            if (ports != null && !ports.hasPort(world, x, y, z, d)) {
                continue;
            }
            SideMode mode = BlockSides.energy(world, x, y, z, d);
            if (mode != null && !mode.out()) {
                continue;
            }
            EnergyStorage shared = shares(world, x, y, z, d) ? find(world, x, y, z, d) : null;
            for (long space : spaces) {
                int nx = BlockPos.x(space) + d.dx;
                int ny = BlockPos.y(space) + d.dy;
                int nz = BlockPos.z(space) + d.dz;
                if (done.contains(BlockPos.pack(nx, ny, nz)) || shared != null && EnergyCable.of(Blocks.type(world, nx, ny, nz)) != null) {
                    continue;
                }
                EnergyStorage target = find(world, nx, ny, nz, d.opposite());
                if (target != null && target.canInsert() && done.add(Blocks.base(world, nx, ny, nz))) {
                    var sink = shared != null && target.canExtract() ? new Evened(target, shared) : target;
                    targets.add(payment == null ? sink : outlet(world, x, y, z, d, mode, sink, payment));
                }
            }
        }
        return share(targets, amount, simulate);
    }

    /**
     * Splits up to {@code amount} evenly between storages, what one has no room for going to the
     * rest, and returns how much they took. With {@code simulate}, nothing changes: it only reports
     * how much they would take.
     */
    public static long share(@Nonnull List<? extends EnergyStorage> targets, long amount, boolean simulate) {
        return share(targets, amount, simulate, null);
    }

    static long share(List<? extends EnergyStorage> targets, long amount, boolean simulate,
                      @Nullable EnergyStorage.Delivery payment) {
        if (amount <= 0) return 0;
        EnergyStorage[] takers = new EnergyStorage[targets.size()];
        long[] rooms = new long[targets.size()];
        long total = 0;
        int count = 0;
        for (EnergyStorage target : targets) {
            long room = target.insert(amount, true);
            if (room <= 0) {
                continue;
            }
            // Multiple unlimited loads can each accept Long.MAX_VALUE. A preview cannot
            // accept more than the source offered, even when the sum of rooms overflows.
            total += Math.min(room, amount - total);
            // Least room first: each takes an even share of what's left by then.
            int i = count++;
            for (; i > 0 && rooms[i - 1] > room; i--) {
                rooms[i] = rooms[i - 1];
                takers[i] = takers[i - 1];
            }
            rooms[i] = room;
            takers[i] = target;
        }
        if (simulate) {
            return Math.min(total, amount);
        }
        long left = amount;
        for (int i = 0; i < count && left > 0; i++) {
            long part = Math.min(rooms[i], left / (count - i));
            if (part > 0) {
                left -= payment == null ? takers[i].insert(part, false) : takers[i].receive(part, payment);
            }
        }
        return amount - left;
    }

    /** A block's storage, as seen through a side that players have set to let energy in only, or out only. */
    private record OneWay(EnergyStorage storage, boolean in) implements EnergyStorage {
        @Override public long receive(long amount, Delivery payment) {
            return in ? storage.receive(amount, payment) : 0;
        }

        @Override
        public long insert(long amount, boolean simulate) {
            return in ? storage.insert(amount, simulate) : 0;
        }

        @Override
        public long extract(long amount, boolean simulate) {
            return in ? 0 : storage.extract(amount, simulate);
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
            return in && storage.canInsert();
        }

        @Override
        public boolean canExtract() {
            return !in && storage.canExtract();
        }
    }

    /** A block's storage, as the block beside it finds it that shares energy with it: it takes none once it's as full as that. */
    private record Evened(EnergyStorage storage, EnergyStorage from) implements EnergyStorage {
        @Override public long receive(long amount, Delivery payment) {
            long most = Math.min(amount, SharedEnergy.spare(from, storage));
            return most <= 0 ? 0 : storage.receive(most, payment);
        }

        @Override
        public long insert(long amount, boolean simulate) {
            long most = Math.min(amount, SharedEnergy.spare(from, storage));
            return most <= 0 ? 0 : storage.insert(most, simulate);
        }

        @Override
        public long extract(long amount, boolean simulate) {
            return storage.extract(amount, simulate);
        }

        @Override
        public long getAmount() {
            return storage.getAmount();
        }

        @Override
        public long getCapacity() {
            return storage.getCapacity();
        }
    }

    /** A block component's storage that flags the block's chunk for saving whenever it changes. */
    private record Saved(EnergyStorage storage, World world, int x, int y, int z,
                         ComponentType<ChunkStore, ? extends Component<ChunkStore>> type, long source,
                         @Nullable Direction side) implements EnergyStorage {
        // A moving or rebuilt machine leaves its former store detached, even if the next
        // machine to occupy this cell has the same block id.
        private boolean available() {
            // A wrench can rotate a fixed socket without replacing the component.
            return BlockEntities.get(type, world, x, y, z) == storage && Assemblies.isReady(world, x, y, z)
                && (side == null || !(storage instanceof ControllerPorts ports) || ports.hasPort(world, x, y, z, side));
        }

        @Override
        public long insert(long amount, boolean simulate) {
            if (!available()) return 0;
            long done = storage instanceof InputPorts ports
                ? ports.insertFrom(source, amount, simulate) : storage.insert(amount, simulate);
            if (!simulate && done > 0) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return done;
        }

        @Override
        public long extract(long amount, boolean simulate) {
            if (!available()) return 0;
            long done = storage.extract(amount, simulate);
            if (!simulate && done > 0) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return done;
        }

        @Override
        public long getAmount() {
            return available() ? storage.getAmount() : 0;
        }

        @Override
        public long getCapacity() {
            return available() ? storage.getCapacity() : 0;
        }

        @Override
        public boolean canInsert() {
            return available() && storage.canInsert();
        }

        @Override
        public boolean canExtract() {
            return available() && storage.canExtract();
        }
    }
}
