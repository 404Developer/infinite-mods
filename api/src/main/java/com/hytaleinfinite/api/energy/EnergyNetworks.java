package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2IntLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The cables of one world. Cables of one kind that touch make a network, and energy a block puts
 * into any of them goes straight to the other blocks the network touches: first to those that use
 * it, then what they leave to those that store it, split evenly between those with room. Cables
 * keep none and lose none.
 *
 * <p>Another kind of cable is just another block a network touches, so each kind keeps its own
 * limit on how much goes through it at once.
 *
 * <p>Networks are worked out again only when a block they touch is placed, broken, loaded or
 * unloaded. Runs on the world's thread.
 */
public final class EnergyNetworks {
    /** Networks of more cables than this carry nothing, to keep working one out cheap. */
    public static final int MAX_CABLES = 8192;
    /** How long a network's cables stay lit after energy last went through them, in ticks. */
    public static final int LIVE_TICKS = 30;

    /** How many cables change their look in a tick, at most. */
    private static final int LOOKS_PER_TICK = 512;
    /** How many ticks a network's rate is measured over. */
    private static final int RATE_TICKS = 30;
    /** No block's position: no block is so far down. */
    private static final long NOWHERE = BlockPos.pack(0, -2048, 0);

    private static final Map<World, EnergyNetworks> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());

    private final World world;
    /** Each cable's network, as last worked out. */
    private final Long2ObjectOpenHashMap<Network> networks = new Long2ObjectOpenHashMap<>();
    /** Blocks placed, broken, loaded or unloaded since the last tick. */
    private final LongOpenHashSet changed = new LongOpenHashSet();
    /** The spaces filled by each block with energy that fills more than one. */
    private final Long2ObjectOpenHashMap<long[]> spaces = new Long2ObjectOpenHashMap<>();
    /** Cables that may join other sides than they show. */
    private final LongLinkedOpenHashSet reshape = new LongLinkedOpenHashSet();
    /** Cables that may be lit when they show they aren't, or the other way round. */
    private final LongLinkedOpenHashSet relight = new LongLinkedOpenHashSet();
    /** Networks with energy going through them, or that had a moment ago. */
    private final Set<Network> live = Collections.newSetFromMap(new IdentityHashMap<>());
    private long tick;
    private long walks;

    private EnergyNetworks(World world) {
        this.world = world;
    }

    @Nonnull
    public static EnergyNetworks of(@Nonnull World world) {
        return WORLDS.computeIfAbsent(world, EnergyNetworks::new);
    }

    /** Cables joined together. */
    public static final class Network {
        private final long maxTransfer;
        private final LongArrayList cables = new LongArrayList();
        /** Where the blocks with energy its cables touch have their places, and the sides they touch. */
        private final Long2IntLinkedOpenHashMap ends = new Long2IntLinkedOpenHashMap();
        private boolean tooLarge;
        /** Whether something in it has changed since it was worked out. */
        private boolean stale;
        /** Whether it's passing energy on just now, so that none comes round to it again. */
        private boolean busy;

        /** What takes energy from it, as found on the tick {@code targetsAt}. */
        private final List<Target> users = new ArrayList<>();
        private final List<Target> stores = new ArrayList<>();
        private long targetsAt = -1;

        /** When energy last went through it, and how much did in each of the last few ticks. */
        private long movedAt = Long.MIN_VALUE / 2;
        private final long[] moved = new long[RATE_TICKS];
        private long movedTo;

        private Network(long maxTransfer) {
            this.maxTransfer = maxTransfer;
        }

        /** How many cables it has. */
        public int size() {
            return cables.size();
        }

        /** How many blocks it joins together. */
        public int joined() {
            return ends.size();
        }

        /** Whether it has too many cables to carry anything (see {@link #MAX_CABLES}). */
        public boolean isTooLarge() {
            return tooLarge;
        }

        private boolean isLive(long tick) {
            return tick - movedAt <= LIVE_TICKS;
        }

        private void moved(long tick, long amount) {
            forget(tick);
            moved[(int) (tick % RATE_TICKS)] += amount;
            movedAt = tick;
        }

        /** Forgets what moved longer ago than its rate is measured over. */
        private void forget(long tick) {
            if (tick - movedTo >= RATE_TICKS) {
                Arrays.fill(moved, 0);
            } else {
                for (long t = movedTo + 1; t <= tick; t++) {
                    moved[(int) (t % RATE_TICKS)] = 0;
                }
            }
            movedTo = tick;
        }

        private long rate(long tick) {
            forget(tick);
            long total = 0;
            for (long amount : moved) {
                total += amount;
            }
            return Math.round((double) total / RATE_TICKS);
        }
    }

    /** A block that takes energy, and where it is. */
    private record Target(long pos, EnergyStorage storage) {}

    /** A cable, as the block on one side of it finds it. */
    private record Port(EnergyNetworks networks, long pos, @Nullable Direction side) implements EnergyStorage {
        @Override
        public long insert(long amount, boolean simulate) {
            return networks.insert(pos, side, amount, simulate);
        }

        @Override
        public long extract(long amount, boolean simulate) {
            return 0;
        }

        @Override
        public long getAmount() {
            return 0;
        }

        @Override
        public long getCapacity() {
            return 0;
        }

        @Override
        public boolean canExtract() {
            return false;
        }
    }

    /** Finds the cable at a block, for {@link EnergyLookup}. */
    @Nullable
    static EnergyStorage port(@Nonnull World world, int x, int y, int z, @Nullable Direction side) {
        return EnergyCable.of(Blocks.type(world, x, y, z)) == null ? null : new Port(of(world), BlockPos.pack(x, y, z), side);
    }

    /** The network of the cable at a block, or null if there's no cable there. */
    @Nullable
    public Network network(int x, int y, int z) {
        return network(BlockPos.pack(x, y, z));
    }

    /** Energy going through a network each tick, over the last second. */
    public long rate(@Nonnull Network network) {
        return network.rate(tick);
    }

    /** How many networks have been worked out in this world so far: for profiling and tests. */
    public long walkCount() {
        return walks;
    }

    /**
     * Looks again, next tick, at what the cables at and beside a block join. Blocks with a block
     * entity are noticed as they come and go: call this for one that gains or loses its energy some
     * other way.
     */
    public void refresh(int x, int y, int z) {
        changed.add(BlockPos.pack(x, y, z));
    }

    /** Once a tick: works out what changed, and shows it. */
    void tick() {
        tick++;
        if (!changed.isEmpty()) {
            workOut();
        }
        if (!live.isEmpty()) {
            live.removeIf(network -> {
                if (network.isLive(tick)) {
                    return false;
                }
                relight.addAll(network.cables);
                return true;
            });
        }
        for (int left = LOOKS_PER_TICK; left > 0 && !reshape.isEmpty(); left--) {
            show(reshape.removeFirstLong(), true);
        }
        for (int left = LOOKS_PER_TICK; left > 0 && !relight.isEmpty(); left--) {
            show(relight.removeFirstLong(), false);
        }
    }

    // --- networks -----------------------------------------------------------------------------

    /** Works out again the networks of every cable at or beside a block that changed. */
    private void workOut() {
        long[] blocks = changed.toLongArray();
        changed.clear();
        LongOpenHashSet cables = new LongOpenHashSet();
        for (long pos : blocks) {
            checkRound(pos, cables);
            // Cables join a block at any space it fills: so too those of the one that was here.
            long[] before = spaces.remove(pos);
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            long[] now = Blocks.spaces(world, x, y, z);
            if (now.length > 1 && EnergyLookup.connects(world, x, y, z, null)) {
                spaces.put(pos, now);
                checkRound(now, cables);
            }
            if (before != null) {
                checkRound(before, cables);
            }
        }
        for (long pos : cables) {
            network(pos);
        }
        reshape.addAll(cables);
    }

    private void checkRound(long[] blocks, LongOpenHashSet cables) {
        for (long pos : blocks) {
            checkRound(pos, cables);
        }
    }

    /** Checks a block and the six it touches. */
    private void checkRound(long pos, LongOpenHashSet cables) {
        check(pos, cables);
        for (Direction d : Direction.ALL) {
            check(BlockPos.offset(pos, d), cables);
        }
    }

    /** Notes that what's known of a block is out of date; adds it to {@code cables} if it's a cable. */
    private void check(long pos, LongOpenHashSet cables) {
        Network known = networks.get(pos);
        if (known != null) {
            known.stale = true;
        }
        if (EnergyCable.of(type(pos)) != null) {
            cables.add(pos);
        } else if (known != null) {
            networks.remove(pos);
        }
    }

    @Nullable
    private Network network(long pos) {
        Network known = networks.get(pos);
        return known != null && !known.stale ? known : walk(pos);
    }

    /** Works out the network of the cable at a block, from cable to cable. */
    @Nullable
    private Network walk(long start) {
        BlockType type = type(start);
        EnergyCable cable = EnergyCable.of(type);
        if (cable == null) {
            networks.remove(start);
            return null;
        }
        walks++;
        String kind = kind(type);
        Network network = new Network(cable.maxTransfer());
        LongOpenHashSet found = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        found.add(start);
        queue.enqueue(start);
        while (!queue.isEmpty()) {
            long pos = queue.dequeueLong();
            network.cables.add(pos);
            for (Direction d : Direction.ALL) {
                long next = BlockPos.offset(pos, d);
                if (found.contains(next)) {
                    continue;
                }
                BlockType nextType = type(next);
                if (nextType == null) {
                    continue; // Not loaded: looked at again once it is.
                }
                if (kind(nextType).equals(kind)) {
                    if (found.size() < MAX_CABLES) {
                        found.add(next);
                        queue.enqueue(next);
                    } else {
                        network.tooLarge = true;
                    }
                } else if (EnergyLookup.connects(world, BlockPos.x(next), BlockPos.y(next), BlockPos.z(next), d.opposite())) {
                    long end = base(next);
                    network.ends.put(end, network.ends.get(end) | EnergyCable.bit(d.opposite()));
                }
            }
        }
        // Lit, if any network it's made from was.
        for (int i = 0; i < network.cables.size(); i++) {
            Network old = networks.put(network.cables.getLong(i), network);
            if (old != null) {
                network.movedAt = Math.max(network.movedAt, old.movedAt);
            }
        }
        if (network.isLive(tick)) {
            live.add(network);
            relight.addAll(network.cables);
        }
        return network;
    }

    @Nullable
    private BlockType type(long pos) {
        return Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** Where a block that fills several block spaces has its place. */
    private long base(long pos) {
        return Blocks.base(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** Which kind of block it is, whatever its state. */
    private static String kind(BlockType type) {
        return Blocks.withoutState(type).getId();
    }

    // --- carrying energy ----------------------------------------------------------------------

    /** Carries energy put into the cable at {@code pos} through {@code side} to what takes it. */
    private long insert(long pos, @Nullable Direction side, long amount, boolean simulate) {
        Network network = network(pos);
        if (network == null || network.busy || network.tooLarge) {
            return 0;
        }
        long most = Math.min(amount, network.maxTransfer);
        if (most <= 0) {
            return 0;
        }
        long from = side == null ? NOWHERE : base(BlockPos.offset(pos, side));
        network.busy = true;
        try {
            findTargets(network);
            long taken = EnergyLookup.share(except(network.users, from), most, simulate);
            if (taken < most) {
                taken += EnergyLookup.share(except(network.stores, from), most - taken, simulate);
            }
            if (taken > 0 && !simulate) {
                network.moved(tick, taken);
                if (live.add(network)) {
                    relight.addAll(network.cables);
                }
            }
            return taken;
        } finally {
            network.busy = false;
        }
    }

    /** Finds, once a tick, what takes energy from a network. */
    private void findTargets(Network network) {
        if (network.targetsAt == tick) {
            return;
        }
        network.targetsAt = tick;
        network.users.clear();
        network.stores.clear();
        Set<Network> others = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Long2IntMap.Entry end : network.ends.long2IntEntrySet()) {
            long pos = end.getLongKey();
            for (Direction side : Direction.ALL) {
                if ((end.getIntValue() & EnergyCable.bit(side)) == 0) {
                    continue;
                }
                EnergyStorage storage = EnergyLookup.find(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), side);
                if (storage == null || !storage.canInsert()) {
                    continue;
                }
                // Another kind of cable counts once, however many of its cables they touch.
                if (!(storage instanceof Port) || others.add(network(pos))) {
                    (storage.canExtract() ? network.stores : network.users).add(new Target(pos, storage));
                }
                break;
            }
        }
    }

    private static List<EnergyStorage> except(List<Target> targets, long pos) {
        List<EnergyStorage> rest = new ArrayList<>(targets.size());
        for (Target target : targets) {
            if (target.pos != pos) {
                rest.add(target.storage);
            }
        }
        return rest;
    }

    // --- looks --------------------------------------------------------------------------------

    /** Shows a cable lit or not, as it is; and with {@code sides}, what it joins. */
    private void show(long pos, boolean sides) {
        int x = BlockPos.x(pos);
        int y = BlockPos.y(pos);
        int z = BlockPos.z(pos);
        BlockType type = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (EnergyCable.of(type) == null || BlockEntities.get(EnergyCable.getComponentType(), world, x, y, z) == null) {
            return; // Gone; or asleep, with no player near, and looked at again when it wakes.
        }
        int shown = EnergyCable.sides(Blocks.state(world, x, y, z));
        int joined = sides || shown < 0 ? joined(x, y, z, Math.max(shown, 0)) : shown;
        Network network = networks.get(pos);
        String state = EnergyCable.state(joined, network != null && network.isLive(tick));
        if (type.getBlockForState(state) == null) {
            state = EnergyCable.state(joined, false);
        }
        if (type.getBlockForState(state) != null) {
            Blocks.setState(world, x, y, z, state);
        }
    }

    /**
     * The sides a cable joins something on, in its model's own space; the same as {@code shown}
     * where what's on that side isn't loaded.
     */
    private int joined(int x, int y, int z, int shown) {
        RotationTuple rotation = Blocks.rotation(world, x, y, z);
        int joined = 0;
        for (Direction side : Direction.ALL) {
            Direction way = Direction.of(Blocks.rotate(rotation, side.dx, side.dy, side.dz));
            if (way == null) {
                continue;
            }
            int nx = x + way.dx;
            int ny = y + way.dy;
            int nz = z + way.dz;
            boolean joins = Blocks.type(world, nx, ny, nz) == null
                ? (shown & EnergyCable.bit(side)) != 0
                : EnergyLookup.connects(world, nx, ny, nz, way.opposite());
            if (joins) {
                joined |= EnergyCable.bit(side);
            }
        }
        return joined;
    }
}
