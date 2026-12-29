package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The cables of one world. Cables of one kind that touch make a network, and energy a block puts
 * into any of them goes straight to the other blocks the network touches: first to those that use
 * it, then what they leave to those that store it, split evenly between those with room. What's
 * left of it then stays in the cables, a little in each, and goes on as soon as there's room. They
 * lose none.
 *
 * <p>Blocks that store it can share it: those with sides players have set to let energy both in and
 * out there (see {@link BlockSides}). All of a network's hold what they have between them, as if it
 * were one store. Each tick the rest get what they need of it, and it's evened out, so that they
 * fill up and run down together. What others give goes into it last, after any store that's only
 * filled there.
 *
 * <p>A block that both gives energy to a network and takes it from there in some other way gives
 * only to blocks that use it: or two of them would pass it to each other for ever.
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
    /**
     * How long cables that hold no energy stay lit after some last went through them, in ticks. Those
     * of a network that holds some, or that joins blocks which share some, are always lit.
     */
    public static final int LIVE_TICKS = 30;

    /** How many cables change their look in a tick, at most. */
    private static final int LOOKS_PER_TICK = 512;
    /** No block's position: no block is so far down. */
    private static final long NOWHERE = BlockPos.pack(0, -2048, 0);

    private static final WorldCache<EnergyNetworks> WORLDS = new WorldCache<>();

    private final World world;
    /** Each cable's network, as last worked out. */
    private final Long2ObjectOpenHashMap<Network> networks = new Long2ObjectOpenHashMap<>();
    /** Blocks placed, broken, loaded or unloaded since the last tick. */
    private final LongOpenHashSet changed = new LongOpenHashSet();
    /** The spaces filled by each block with energy that fills more than one. */
    private final Long2ObjectOpenHashMap<long[]> spaces = new Long2ObjectOpenHashMap<>();
    /** Cables that may join other sides than they show, or have other signs. */
    private final LongLinkedOpenHashSet reshape = new LongLinkedOpenHashSet();
    /** The signs on each cable that has any (see {@link EnergyCable#sign}). */
    private final Long2IntOpenHashMap signs = new Long2IntOpenHashMap();
    /** Cables that may be lit when they show they aren't, or the other way round. */
    private final LongLinkedOpenHashSet relight = new LongLinkedOpenHashSet();
    /** Networks that are lit: with energy in them, or that had some a moment ago. */
    private final Set<Network> live = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Networks with blocks that share their energy. */
    private final Set<Network> sharing = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Who what goes through the cables just now is for. */
    private For going = For.ALL;
    /** What the cables taken out since the last tick held, by where they were. */
    private final Long2LongOpenHashMap takenOut = new Long2LongOpenHashMap();
    private long tick;
    // A policy may edit an outlet between the cable preview and its final receipt.
    private long sideRevision;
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
        /** The most each of its cables holds. */
        private final long eachHolds;
        private final LongArrayList cables = new LongArrayList();
        /** Those of its cables that hold energy: all but any asleep, with no player near. They fill up one after another. */
        private final LongArrayList holders = new LongArrayList();
        /** What they hold between them. */
        private long energy;
        /** One endpoint per machine, retaining the physical connections to all of its parts. */
        private final Long2ObjectLinkedOpenHashMap<Contact> ends = new Long2ObjectLinkedOpenHashMap<>();
        private boolean tooLarge;
        /** Whether something in it has changed since it was worked out. */
        private boolean stale;
        /** Whether it's passing energy on just now, so that none comes round to it again. */
        private boolean busy;

        /** What takes energy from it, as found on the tick {@code targetsAt}. */
        private final List<Target> users = new ArrayList<>();
        private final List<Target> stores = new ArrayList<>();
        /** Those of them that share what they hold. */
        private final List<Target> sharers = new ArrayList<>();
        private long targetsAt = -1;
        private long targetRevision;

        /** What those hold between them, and can hold, as of the last tick. */
        private long shared;
        private long canShare;

        /** When energy last went through it, and how much does. */
        private long movedAt = Long.MIN_VALUE / 2;
        private final EnergyRate rate = new EnergyRate();

        private Network(EnergyCable cable) {
            maxTransfer = cable.maxTransfer();
            eachHolds = cable.capacity();
        }

        /** How many cables it has. */
        public int size() {
            return cables.size();
        }

        /** How many blocks it joins together. */
        public int joined() {
            return ends.size();
        }

        /** Energy its cables hold between them. */
        public long energy() {
            return energy;
        }

        /** Most energy they can hold. */
        public long capacity() {
            return holders.size() * eachHolds;
        }

        /** Limit on one insertion into this kind of cable, shared by the loads it feeds. */
        long maxTransfer() {
            return maxTransfer;
        }

        /** What the blocks that share their energy by it hold between them, as of the last tick. */
        public long shared() {
            return shared;
        }

        /** Most energy those can hold; 0 if there are none. */
        public long sharedCapacity() {
            return canShare;
        }

        /** Whether it has too many cables to carry anything (see {@link #MAX_CABLES}). */
        public boolean isTooLarge() {
            return tooLarge;
        }

        private boolean isLive(long tick) {
            return energy > 0 || shared > 0 || tick - movedAt <= LIVE_TICKS;
        }

        private void moved(long tick, long amount) {
            rate.add(tick, amount);
            movedAt = tick;
        }
    }

    /** A block that takes energy, and where it is. */
    private record Target(long pos, EnergyStorage storage) {}

    private record Contact(long block, Direction side, Contact next, int faces) {
        Contact(long block, Direction side, Contact next) {
            this(block, side, next, EnergyCable.bit(side) | (next == null ? 0 : next.faces));
        }
    }

    /** Split a single machine's share over its inlets. Capacity and extraction remain common. */
    private record Inputs(EnergyStorage main, List<EnergyStorage> inlets) implements EnergyStorage {
        @Override public long getAmount() { return main.getAmount(); }
        @Override public long getCapacity() { return main.getCapacity(); }
        @Override public boolean canExtract() { return main.canExtract(); }
        @Override public long extract(long amount, boolean simulate) { return main.extract(amount, simulate); }

        @Override public long receive(long amount, Delivery payment) {
            long left = amount;
            for (var inlet : inlets) {
                if (left <= 0) break;
                left -= inlet.receive(left, payment);
            }
            return amount - left;
        }

        @Override public long insert(long amount, boolean simulate) {
            // Simulated inserts don't reduce the shared space for the next inlet.
            long available = Math.min(amount, Math.max(0, getCapacity() - getAmount()));
            long inserted = 0;
            for (var inlet : inlets) {
                if (inserted >= available) break;
                inserted += inlet.insert(available - inserted, simulate);
            }
            return inserted;
        }
    }

    /** Who energy is for: blocks that use it; those that store it, too; or those that share what they store as well. */
    private enum For {
        USERS,
        STORES,
        ALL
    }

    /**
     * A block opening a cable gets a handle to that cable. Internal links between cable tiers
     * follow the network and only forward energy to receivers, avoiding loops between buffers.
     */
    private record Port(EnergyNetworks networks, long pos, @Nullable Direction side, @Nullable EnergyCable owner)
            implements EnergyStorage {
        @Override
        public boolean canInsert() {
            return owner == null || networks.cable(pos) == owner;
        }

        @Override
        public long insert(long amount, boolean simulate) {
            return canInsert() ? networks.insert(pos, side, amount, simulate, owner != null, null) : 0;
        }

        @Override
        public long receive(long amount, Delivery payment) {
            var start = networks.cable(pos);
            if (start == null || owner != null && owner != start) return 0;
            long version = networks.sideRevision;
            return networks.insert(pos, side, amount, false, owner != null,
                (n, deposit) -> version == networks.sideRevision && networks.cable(pos) == start
                    ? payment.deliver(n, deposit) : 0);
        }

        @Override
        public long extract(long amount, boolean simulate) {
            return 0;
        }

        /** What its whole network holds. */
        @Override
        public long getAmount() {
            Network network = canInsert() ? networks.network(pos) : null;
            return network == null ? 0 : network.energy();
        }

        @Override
        public long getCapacity() {
            Network network = canInsert() ? networks.network(pos) : null;
            return network == null ? 0 : network.capacity();
        }

        @Override
        public boolean canExtract() {
            return false;
        }
    }

    /** Finds the cable at a block, for {@link EnergyLookup}. */
    @Nullable
    static EnergyStorage port(@Nonnull World world, int x, int y, int z, @Nullable Direction side) {
        if (EnergyCable.of(Blocks.type(world, x, y, z)) == null) return null;
        var networks = of(world);
        long pos = BlockPos.pack(x, y, z);
        var cable = networks.cable(pos);
        return cable == null ? null : new Port(networks, pos, side, cable);
    }

    /** The network of the cable at a block, or null if there's no cable there. */
    @Nullable
    public Network network(int x, int y, int z) {
        return network(BlockPos.pack(x, y, z));
    }

    /** Energy going through a network each tick, over the last second. */
    public float rate(@Nonnull Network network) {
        return network.rate.perTick(tick);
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

    /** A side setting belongs to one controller but can affect cables on several adjoining
     * assemblies. Follow only the loaded layers that explicitly delegate to this controller.
     * workOut will check every fitted cell, including arms that are currently withdrawn. */
    public void refreshSides(int x, int y, int z) {
        sideRevision++;
        refresh(x, y, z);
        if (EnergyLookup.resolver(Blocks.type(world, x, y, z)) == null) {
            return;
        }
        long host = BlockPos.pack(x, y, z);
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue layers = new LongArrayFIFOQueue();
        seen.add(host);
        layers.enqueue(host);
        while (!layers.isEmpty()) {
            long root = layers.dequeueLong();
            for (long cell : Blocks.spaces(world, BlockPos.x(root), BlockPos.y(root), BlockPos.z(root))) {
                for (Direction face : Direction.ALL) {
                    int nx = BlockPos.x(cell) + face.dx, ny = BlockPos.y(cell) + face.dy, nz = BlockPos.z(cell) + face.dz;
                    long next = Blocks.base(world, nx, ny, nz);
                    if (!seen.add(next)) continue;
                    int bx = BlockPos.x(next), by = BlockPos.y(next), bz = BlockPos.z(next);
                    if (EnergyLookup.resolver(Blocks.type(world, bx, by, bz)) == null) continue;
                    var owner = EnergyLookup.sideHost(world, bx, by, bz);
                    if (owner != null && owner.x == x && owner.y == y && owner.z == z) {
                        changed.add(next);
                        layers.enqueue(next);
                    }
                }
            }
        }
    }

    /** Notes what a cable held that's been taken out. */
    void removed(int x, int y, int z, @Nonnull EnergyCable cable) {
        long pos = BlockPos.pack(x, y, z);
        if (!moving(pos)) takenOut.put(pos, cable.energy());
    }

    /**
     * Gives a cable that's been put in what one taken out there just before it held: the game takes a
     * cable out and puts it back to change the sides it shows joined.
     */
    void placed(int x, int y, int z, @Nonnull EnergyCable cable) {
        long pos = BlockPos.pack(x, y, z);
        if (!moving(pos)) cable.hold(Math.min(cable.energy() + takenOut.remove(pos), cable.capacity()));
    }

    /** A move already carries the charge in the component. It can be followed by another
     * placement in the same tick, before the normal network rebuild or a change of model. */
    private boolean moving(long pos) {
        if (!StorageTransfer.moving(world, pos)) return false;
        takenOut.remove(pos);
        invalidate(pos);
        for (var face : Direction.ALL) invalidate(BlockPos.offset(pos, face));
        return true;
    }

    // Swapping two copies of the same block can replace its component without
    // removing the block. In that case neither cable lifecycle hook runs.
    void restored(long pos) {
        if (moving(pos)) changed.add(pos);
    }

    private void invalidate(long pos) {
        Network previous = networks.get(pos);
        if (previous != null) previous.stale = true;
    }

    /** Once a tick: works out what changed, moves on the energy that cables hold, and shows it all. */
    void tick() {
        tick++;
        takenOut.clear();
        if (!changed.isEmpty()) {
            workOut();
        }
        if (!live.isEmpty()) {
            for (Network network : live.toArray(new Network[0])) {
                if (isCurrent(network) && network.energy > 0) {
                    passOn(network);
                }
            }
        }
        for (Network network : sharing.toArray(new Network[0])) {
            if (isCurrent(network)) {
                shareOut(network);
            } else {
                sharing.remove(network);
            }
        }
        if (!live.isEmpty()) {
            live.removeIf(network -> {
                if (isCurrent(network) && network.isLive(tick)) {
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
            long pos = relight.removeFirstLong();
            if (!reshape.contains(pos)) { // That lights it too, when its turn comes.
                show(pos, false);
            }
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
        } else {
            networks.remove(pos);
            takeSigns(pos);
        }
    }

    @Nullable
    private Network network(long pos) {
        Network known = networks.get(pos);
        return known != null && !known.stale ? known : walk(pos);
    }

    /** Whether a network is still as it was worked out: not since broken up, or joined to another. */
    private boolean isCurrent(Network network) {
        return !network.stale && networks.get(network.cables.getLong(0)) == network;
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
        Network network = new Network(cable);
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
                    network.ends.put(end, new Contact(next, d.opposite(), network.ends.get(end)));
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
        gather(network);
        if (hasSharers(network)) {
            sharing.add(network);
        }
        if (network.isLive(tick)) {
            light(network);
        }
        return network;
    }

    /** Whether any block that a network touches may share its energy by it, even one that's asleep just now. */
    private boolean hasSharers(Network network) {
        for (var end : network.ends.long2ObjectEntrySet()) {
            long pos = end.getLongKey();
            for (Direction side : Direction.ALL) {
                if ((end.getValue().faces & EnergyCable.bit(side)) != 0
                    && BlockSides.energy(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), side) == SideMode.BOTH) {
                    return true;
                }
            }
        }
        return false;
    }

    @Nullable
    private BlockType type(long pos) {
        return Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** Where a block that fills several block spaces has its place. */
    private long base(long pos) {
        return Blocks.base(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** A network may use several casings of the same electrical tier. */
    private static String kind(BlockType type) {
        var cable = EnergyCable.of(type);
        String block = Blocks.withoutState(type).getId();
        return cable == null ? block : cable.network(block);
    }

    // --- carrying energy ----------------------------------------------------------------------

    /**
     * Carries energy put into the cable at {@code pos} through {@code side} to what takes it; and, with
     * {@code hold}, holds in the cables what that leaves.
     */
    private long insert(long pos, @Nullable Direction side, long amount, boolean simulate, boolean hold,
                        @Nullable EnergyStorage.Delivery payment) {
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
            boolean back = takes(network, from);
            long taken = give(network, from, most, back ? For.USERS : going, simulate, payment);
            if (taken > 0 && !simulate) {
                network.moved(tick, taken);
                light(network);
            }
            return hold && !back ? taken + hold(network, most - taken, simulate, payment) : taken;
        } finally {
            network.busy = false;
        }
    }

    /**
     * Gives energy from the block at {@code from} to the others that a network touches, and returns
     * how much they took.
     */
    private long give(Network network, long from, long amount, For who, boolean simulate,
                      @Nullable EnergyStorage.Delivery payment) {
        For before = going;
        going = who; // In any cables of another kind it goes on to, too.
        try {
            long taken = EnergyLookup.share(except(network.users, from), amount, simulate, payment);
            if (taken < amount && who != For.USERS) {
                taken += EnergyLookup.share(except(network.stores, from), amount - taken, simulate, payment);
            }
            if (taken < amount && who == For.ALL) {
                taken += SharedEnergy.insert(except(network.sharers, from), amount - taken, simulate, payment);
            }
            return taken;
        } finally {
            going = before;
        }
    }

    /**
     * Has the blocks that share their energy by a network give the others what they need of it, then
     * evens out what's left.
     */
    private void shareOut(Network network) {
        if (network.busy || network.tooLarge) {
            return;
        }
        network.busy = true;
        try {
            findTargets(network);
            List<EnergyStorage> sharers = except(network.sharers, NOWHERE);
            long most = EnergyLookup.combinedOffer(sharers, network.maxTransfer);
            long moved = most <= 0 ? 0 : give(network, NOWHERE, most, For.STORES, false, (request, deposit) -> {
                if (network.targetRevision != sideRevision || !isCurrent(network)) return 0;
                long offered = EnergyLookup.remainingOffer(sharers, request);
                if (offered <= 0) return 0;
                long taken = deposit.applyAsLong(offered);
                if (taken > 0) SharedEnergy.extract(sharers, taken);
                return taken;
            });
            if (sharers.size() > 1 && network.targetRevision == sideRevision && isCurrent(network)) {
                moved += SharedEnergy.even(sharers, network.maxTransfer - moved);
            }
            if (moved > 0) {
                network.moved(tick, moved);
            }
            network.shared = 0;
            network.canShare = 0;
            for (EnergyStorage sharer : sharers) {
                network.shared += sharer.getAmount();
                network.canShare += sharer.getCapacity();
            }
            if (network.isLive(tick)) {
                light(network);
            }
        } finally {
            network.busy = false;
        }
    }

    /** Whether a block that gives energy to a network stores what it takes from there too. */
    private static boolean takes(Network network, long pos) {
        for (Target store : network.stores) {
            if (store.pos == pos) {
                return true;
            }
        }
        for (Target sharer : network.sharers) {
            if (sharer.pos == pos) {
                return true;
            }
        }
        return false;
    }

    /** Finds, once a tick, what takes energy from a network. */
    private void findTargets(Network network) {
        if (network.targetsAt == tick && network.targetRevision == sideRevision) {
            return;
        }
        network.targetsAt = tick;
        network.targetRevision = sideRevision;
        network.users.clear();
        network.stores.clear();
        network.sharers.clear();
        Set<Network> others = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var end : network.ends.long2ObjectEntrySet()) {
            long pos = end.getLongKey();
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            EnergyStorage taker = null;
            boolean shares = false;
            for (Direction side : Direction.ALL) {
                if ((end.getValue().faces & EnergyCable.bit(side)) == 0) {
                    continue;
                }
                EnergyStorage storage = EnergyLookup.find(world, x, y, z, side);
                if (storage == null || !storage.canInsert()) {
                    continue;
                }
                if (storage instanceof Port) {
                    // Another kind of cable counts once, however many of its cables they touch.
                    if (others.add(network(pos))) {
                        network.users.add(new Target(pos, new Port(this, pos, side, null)));
                    }
                    taker = null;
                    break;
                }
                // Whatever the other sides it's joined on do, it shares its energy if one says so.
                shares = EnergyLookup.shares(world, x, y, z, side);
                if (shares || taker == null) {
                    taker = storage;
                }
                if (shares) {
                    break;
                }
            }
            if (taker != null) {
                // Whatever this side does, it's a store if it can give energy out again at all.
                EnergyStorage whole = EnergyLookup.find(world, x, y, z, null);
                boolean stores = whole != null && whole.canExtract();
                var contact = end.getValue();
                if ((contact.next != null || contact.block != pos) && EnergyLookup.separateInputs(whole)) {
                    // One cable touching more than one part still has only one insertion budget.
                    var sources = new LongOpenHashSet();
                    var inlets = new ArrayList<EnergyStorage>();
                    for (; contact != null; contact = contact.next) {
                        long cell = contact.block;
                        var inlet = EnergyLookup.find(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell), contact.side);
                        if (inlet != null && inlet.canInsert() && sources.add(BlockPos.offset(cell, contact.side))) {
                            inlets.add(inlet);
                        }
                    }
                    if (inlets.isEmpty()) continue;
                    taker = new Inputs(taker, inlets);
                }
                (shares ? network.sharers : stores ? network.stores : network.users).add(new Target(pos, taker));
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

    // --- holding energy -----------------------------------------------------------------------

    /** Adds up what the cables of a network hold. */
    private void gather(Network network) {
        if (network.tooLarge || network.eachHolds <= 0) {
            return;
        }
        for (int i = 0; i < network.cables.size(); i++) {
            long pos = network.cables.getLong(i);
            EnergyCable cable = cable(pos);
            if (cable != null) {
                network.holders.add(pos);
                network.energy += Math.max(0, Math.min(cable.energy(), network.eachHolds));
            }
        }
        spread(network, 0, network.holders.size());
    }

    /**
     * Holds energy in the cables of a network and, once they're full, in those of other kinds that
     * they touch. Returns how much there was room for.
     */
    private long hold(Network network, long amount, boolean simulate, @Nullable EnergyStorage.Delivery payment) {
        long held = Math.max(0, Math.min(amount, network.capacity() - network.energy));
        if (held > 0 && !simulate) {
            held = payment == null ? deposit(network, held) : payment.deliver(held, n -> deposit(network, n));
        }
        for (Target target : network.users) {
            Network other = held < amount && target.storage instanceof Port port ? network(port.pos) : null;
            if (other != null && !other.busy && !other.tooLarge) {
                other.busy = true;
                try {
                    findTargets(other);
                    held += hold(other, Math.min(amount - held, other.maxTransfer), simulate, payment);
                } finally {
                    other.busy = false;
                }
            }
        }
        return held;
    }

    private long deposit(Network network, long amount) {
        setEnergy(network, network.energy + amount);
        light(network);
        return amount;
    }

    /** Hands on what the cables of a network hold to the blocks that have room for it now. */
    private void passOn(Network network) {
        network.busy = true;
        try {
            findTargets(network);
            long taken = give(network, NOWHERE, Math.min(network.energy, network.maxTransfer), For.ALL, false, null);
            if (taken > 0) {
                setEnergy(network, network.energy - taken);
                network.moved(tick, taken);
            }
        } finally {
            network.busy = false;
        }
    }

    private void setEnergy(Network network, long energy) {
        long less = Math.min(energy, network.energy);
        long more = Math.max(energy, network.energy);
        network.energy = energy;
        spread(network, (int) (less / network.eachHolds), (int) ((more + network.eachHolds - 1) / network.eachHolds));
    }

    /** Puts its part of what a network holds in each of its cables from {@code first} up to {@code end}. */
    private void spread(Network network, int first, int end) {
        for (int i = first; i < end; i++) {
            long pos = network.holders.getLong(i);
            EnergyCable cable = cable(pos);
            long part = Math.max(0, Math.min(network.energy - i * network.eachHolds, network.eachHolds));
            if (cable != null && cable.energy() != part) {
                cable.hold(part);
                BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            }
        }
    }

    /** The cable at a block; null if it's gone, or asleep with no player near. */
    @Nullable
    private EnergyCable cable(long pos) {
        return BlockEntities.get(EnergyCable.getComponentType(), world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    // --- looks --------------------------------------------------------------------------------

    /** Lights a network's cables. */
    private void light(Network network) {
        if (live.add(network)) {
            relight.addAll(network.cables);
        }
    }

    /** Shows a cable lit or not, as its network is; and with {@code sides}, what it joins and its signs. */
    private void show(long pos, boolean sides) {
        int x = BlockPos.x(pos);
        int y = BlockPos.y(pos);
        int z = BlockPos.z(pos);
        BlockType type = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (EnergyCable.of(type) == null || BlockEntities.get(EnergyCable.getComponentType(), world, x, y, z) == null) {
            return; // Gone; or asleep, with no player near, and looked at again when it wakes.
        }
        Ends ends = new Ends(EnergyCable.sides(Blocks.state(world, x, y, z)), signs.get(pos));
        if (sides || ends.joined < 0) {
            ends = ends(x, y, z, Math.max(ends.joined, 0), ends.signs);
        }
        Network network = networks.get(pos);
        boolean live = network != null && network.isLive(tick);
        boolean signed = ends.signs != 0 && type.getBlockForState(EnergyCable.state(ends.joined, false, true)) != null;
        String state = EnergyCable.state(ends.joined, live, signed);
        if (type.getBlockForState(state) == null) {
            state = EnergyCable.state(ends.joined, false, signed);
        }
        if (type.getBlockForState(state) != null) {
            Blocks.setState(world, x, y, z, state);
        }
        if (signed) {
            signs.put(pos, ends.signs);
            BlockFrames.of(world).hold(x, y, z, EnergyCable.frame(ends.signs));
        } else {
            takeSigns(pos);
        }
    }

    /** Forgets the signs on a cable that has none now, or that's gone. */
    private void takeSigns(long pos) {
        if (signs.remove(pos) != 0) {
            BlockFrames.of(world).letGo(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        }
    }

    /** The sides a cable joins something on, in its model's own space, and the signs on them. */
    private record Ends(int joined, int signs) {}

    /**
     * What a cable joins; the same as it did, {@code joined} and with {@code signs}, where what's on
     * that side isn't loaded.
     */
    private Ends ends(int x, int y, int z, int joined, int signs) {
        RotationTuple rotation = Blocks.rotation(world, x, y, z);
        int joins = 0;
        int signed = 0;
        for (Direction side : Direction.ALL) {
            Direction way = Direction.of(Blocks.rotate(rotation, side.dx, side.dy, side.dz));
            if (way == null) {
                continue;
            }
            int nx = x + way.dx;
            int ny = y + way.dy;
            int nz = z + way.dz;
            if (Blocks.type(world, nx, ny, nz) == null) {
                joins |= joined & EnergyCable.bit(side);
                signed += EnergyCable.sign(signs, side);
            } else if (EnergyLookup.connects(world, nx, ny, nz, way.opposite())) {
                joins |= EnergyCable.bit(side);
                signed += EnergyCable.sign(side, way(nx, ny, nz, way.opposite()));
            }
        }
        return new Ends(joins, signed);
    }

    /** Which way energy goes through a side of a block that a cable joins; off if it's a cable too, or goes whichever way the block pleases. */
    private SideMode way(int x, int y, int z, Direction side) {
        if (EnergyCable.of(Blocks.type(world, x, y, z)) != null) {
            return SideMode.OFF;
        }
        SideMode set = BlockSides.energy(world, x, y, z, side);
        if (set != null) {
            return set;
        }
        EnergyStorage storage = EnergyLookup.find(world, x, y, z, side);
        if (storage == null || storage.canInsert() == storage.canExtract()) {
            return SideMode.OFF;
        }
        return storage.canInsert() ? SideMode.IMPORT : SideMode.EXPORT;
    }
}
