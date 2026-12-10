package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongLists;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The rotation networks of one world. Blocks that change mark themselves dirty; once a tick every
 * network touching a dirty block is worked out again from scratch: which blocks connect, how fast
 * each turns, and whether its sources can carry the load. Runs on the world's thread.
 *
 * <p>How blocks connect, by {@link KineticShape}:
 * <ul>
 *   <li>Along an axis, through the faces each block connects at: shafts and gears at both ends,
 *       faces at the front, gearboxes on their four sides. A shaft passes its turn straight on; a
 *       gearbox turns it round a corner (see {@link KineticShape#GEARBOX}).
 *   <li>Cogs side by side on the same axis mesh and turn opposite ways.
 *   <li>A cog and a large cog on the same axis, one block apart diagonally across it, mesh: the cog
 *       turns twice as fast, the other way.
 *   <li>Two large cogs on axes at right angles, one block apart along each one's axis, mesh where
 *       their rims meet.
 * </ul>
 */
public final class KineticNetworks {
    /** Networks bigger than this stop instead of being solved, to keep a tick cheap. */
    public static final int MAX_NETWORK_SIZE = 4096;

    private static final float EPSILON = 1.0e-4f;
    /** The twelve blocks that share an edge with a block: one step along each of two axes. */
    private static final int[][] EDGE_NEIGHBOURS = edgeNeighbours();
    private static final Map<World, KineticNetworks> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());
    /**
     * How long after a network changes its angles are all sent again, in nanoseconds. A block just
     * placed, or switched to its Reverse state, gets a new model in each player's game, which may
     * still be building when the block's angle arrives; so the angles go again a moment later, and
     * once more to be sure.
     */
    private static final long[] RESEND_AFTER = {250_000_000L, 1_000_000_000L};

    private final World world;
    private final LongOpenHashSet dirty = new LongOpenHashSet();
    /** Blocks whose angle to send again, for players just sent their chunk. Filled from any thread. */
    private final LongOpenHashSet toRefresh = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<Node> nodes = new Long2ObjectOpenHashMap<>();
    /** Networks whose angles are to be sent again, and when. */
    private final ArrayList<Resend> resends = new ArrayList<>();
    private long solves;
    private long angleSends;

    private KineticNetworks(World world) {
        this.world = world;
    }

    @Nonnull
    public static KineticNetworks of(@Nonnull World world) {
        return WORLDS.computeIfAbsent(world, KineticNetworks::new);
    }

    /** Why a network is or isn't turning. */
    public enum Status {
        /** Turning. */
        RUNNING,
        /** Nothing drives it. */
        IDLE,
        /** Its machines need more stress than its sources can carry. */
        OVERSTRESSED,
        /** Two sources or connections disagree about which way or how fast it turns. */
        JAMMED,
        /** Its gears would turn some block faster than {@link KineticSource#MAX_SPEED} RPM. */
        TOO_FAST,
        /** It has more than {@link #MAX_NETWORK_SIZE} blocks. */
        TOO_LARGE
    }

    /**
     * A solved network, shared by all its blocks.
     *
     * @param blocks where its blocks are, packed by {@link BlockPos#pack}
     */
    public record Network(Status status, float stress, float capacity, LongList blocks) {
        /** How many blocks it has. */
        public int size() {
            return blocks.size();
        }
    }

    /**
     * A solved block.
     *
     * @param speed RPM about its own axis: positive is counterclockwise looking at its front. A
     *     gearbox's is that of the two sides its model's X axis points through, each looked at from
     *     outside (the other two turn the other way).
     * @param network the network it belongs to
     * @param rest the angle it stands at when still, in turns counterclockwise about the world's
     *     positive axis along its own, so that its teeth mesh with its neighbours'
     * @param reading what it shows if it's a gauge, 0 to {@link KineticAnimation#GAUGE_LEVELS}
     */
    public record Node(float speed, Network network, double rest, int reading) {
        public boolean isTurning() {
            return speed != 0;
        }
    }

    /** Marks a block as changed, so its network is solved again next tick. */
    public void markDirty(int x, int y, int z) {
        dirty.add(BlockPos.pack(x, y, z));
    }

    /**
     * Marks a block and every block it could connect to as changed: its six neighbours, and the
     * twelve that share an edge with it, where gears mesh.
     */
    public void markDirtyAround(int x, int y, int z) {
        markDirty(x, y, z);
        for (Direction d : Direction.ALL) {
            markDirty(x + d.dx, y + d.dy, z + d.dz);
        }
        for (int[] d : EDGE_NEIGHBOURS) {
            markDirty(x + d[0], y + d[1], z + d[2]);
        }
    }

    /**
     * Sends the angles of the block's network again next tick, if it's part of one: for a player who
     * is just being sent its chunk. The whole network's, at one moment, so the block meets the parts
     * of it in chunks the player already has. Safe to call from any thread.
     */
    public void refreshLater(int x, int y, int z) {
        synchronized (toRefresh) {
            toRefresh.add(BlockPos.pack(x, y, z));
        }
    }

    /** Forgets a block whose chunk unloaded, without touching its network. */
    void forget(int x, int y, int z) {
        nodes.remove(BlockPos.pack(x, y, z));
    }

    /** The block's solved state, or null if it isn't part of a network (yet). */
    @Nullable
    public Node node(int x, int y, int z) {
        return nodes.get(BlockPos.pack(x, y, z));
    }

    /** RPM the block turns at about its own axis; 0 if it is still or not kinetic. */
    public float speed(int x, int y, int z) {
        Node node = node(x, y, z);
        return node == null ? 0 : node.speed();
    }

    /** How many networks have been walked in this world so far: for profiling and tests. */
    public long solveCount() {
        return solves;
    }

    /** How many block angles the game's animations have taken in this world so far: for tests. */
    public long angleSendCount() {
        return angleSends;
    }

    /**
     * Solves every network with a dirty block, then sends again the angles that are due: of networks
     * that changed a moment ago, and of those with blocks in chunks just sent to a player. Called
     * once per tick.
     */
    void tick() {
        if (!dirty.isEmpty()) {
            long[] pending = dirty.toLongArray();
            dirty.clear();
            LongOpenHashSet solved = new LongOpenHashSet();
            for (long pos : pending) {
                if (!solved.contains(pos)) {
                    solve(pos, solved);
                }
            }
        }
        long[] refresh;
        synchronized (toRefresh) {
            refresh = toRefresh.toLongArray();
            toRefresh.clear();
        }
        if (refresh.length == 0 && resends.isEmpty()) {
            return;
        }
        Set<Network> due = Collections.newSetFromMap(new IdentityHashMap<>());
        if (!resends.isEmpty()) {
            long now = System.nanoTime();
            resends.removeIf(resend -> {
                if (now - resend.at() < 0) {
                    return false;
                }
                due.add(resend.network());
                return true;
            });
        }
        for (long pos : refresh) {
            Node node = nodes.get(pos);
            if (node != null) {
                due.add(node.network());
            }
        }
        for (Network network : due) {
            resend(network);
        }
    }

    /** Sends every block still in the network its angle again, all at this moment. */
    private void resend(Network network) {
        LongList blocks = network.blocks();
        for (int i = 0; i < blocks.size(); i++) {
            long pos = blocks.getLong(i);
            Node node = nodes.get(pos);
            if (node == null || node.network() != network) {
                continue; // Solved again since (and sent its angle then), or unloaded.
            }
            Part part = read(pos);
            if (part != null && KineticAnimation.refresh(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), part.front(), node)) {
                angleSends++;
            }
        }
    }

    /** A network whose angles are to be sent again at {@code at}, on {@link System#nanoTime}. */
    private record Resend(long at, Network network) {}

    /**
     * What the solver needs to know about one block.
     *
     * @param front where its model's +Y points
     * @param side where its model's +X points, for a gearbox; null for the rest
     * @param speed RPM it drives its network at about its front, if it's a source; else 0
     */
    private record Part(KineticBlock block, Direction front, @Nullable Direction side, float speed) {
        KineticShape shape() {
            return block.shape();
        }

        int axis() {
            return front.axis();
        }

        /**
         * From how fast the block turns about the world's positive axis along its own to its speed:
         * the sign of its front. A gearbox's speed is its own already.
         */
        int ownSign() {
            return shape() == KineticShape.GEARBOX ? 1 : front.sign();
        }
    }

    @Nullable
    private Part read(long pos) {
        int x = BlockPos.x(pos);
        int y = BlockPos.y(pos);
        int z = BlockPos.z(pos);
        BlockType type = Blocks.type(world, x, y, z);
        KineticBlock block = KineticBlock.of(type);
        if (block == null) {
            return null;
        }
        RotationTuple rotation = Blocks.rotation(world, x, y, z);
        Direction front = Direction.of(Blocks.rotate(rotation, 0, 1, 0));
        if (front == null) {
            return null;
        }
        Direction side = null;
        if (block.shape() == KineticShape.GEARBOX) {
            side = Direction.of(Blocks.rotate(rotation, 1, 0, 0));
            if (side == null) {
                return null;
            }
        }
        float speed = block.speed();
        if (KineticSource.hasOwnSpeed(type)) {
            Float own = KineticSource.get(world, x, y, z);
            speed = own == null ? 0 : own;
        }
        return new Part(block, front, side, speed);
    }

    /** Whether a part connects through the given face of its block, as a shaft would. */
    private static boolean connectsThrough(Part part, Direction face) {
        return switch (part.shape()) {
            case FACE -> face == part.front();
            case BACK -> face == part.front().opposite();
            case GEARBOX -> face.axis() != part.axis();
            default -> face.axis() == part.axis();
        };
    }

    /**
     * How fast what a part drives through this face turns, about the world's positive axis, per
     * unit of the part's own turn: 1, except on a gearbox. Looking at each of a gearbox's sides from
     * outside, the two its model's X axis points through turn the way its own turn says and the
     * other two the other way; seen along the world's positive axis instead, a side facing down its
     * axis flips.
     */
    private static float faceFactor(Part part, Direction face) {
        if (part.shape() != KineticShape.GEARBOX) {
            return 1;
        }
        return face.axis() == part.side().axis() ? face.sign() : -face.sign();
    }

    /**
     * How fast gear {@code b}, at offset {@code d} from gear {@code a} along one edge, turns about
     * the world's positive axis along its own per unit of {@code a}'s turn about its own; 0 if they
     * don't mesh.
     */
    private static float gearLink(Part a, Part b, int[] d) {
        boolean aLarge = a.shape() == KineticShape.LARGE_COG;
        boolean bLarge = b.shape() == KineticShape.LARGE_COG;
        int aAxis = a.axis();
        int bAxis = b.axis();
        if (aAxis == bAxis) {
            // A cog and a large cog on the same axis, diagonally across it: the small one turns
            // twice as fast, the other way.
            if (aLarge == bLarge || d[aAxis] != 0) {
                return 0;
            }
            return aLarge ? -2 : -0.5f;
        }
        // Two large cogs at right angles, one step apart along each one's axis: their rims meet at
        // the point between them, which both carry the same way.
        if (!aLarge || !bLarge || d[aAxis] == 0 || d[bAxis] == 0) {
            return 0;
        }
        return (d[aAxis] > 0) == (d[bAxis] > 0) ? 1 : -1;
    }

    private void solve(long start, LongOpenHashSet solved) {
        solved.add(start);
        Part first = read(start);
        if (first == null) {
            nodes.remove(start);
            return;
        }
        solves++;
        Walk walk = new Walk(start, first);
        walk.run();
        LongArrayList order = walk.order;

        // Find how fast the start block turns about its world axis, from the sources.
        float rootSpeed = 0;
        boolean anySource = false;
        boolean jammed = walk.jammed;
        for (int i = 0; i < order.size(); i++) {
            long pos = order.getLong(i);
            Part part = walk.parts.get(pos);
            if (part.speed() == 0) {
                continue;
            }
            float wanted = part.speed() * part.ownSign() / walk.ratios.get(pos);
            if (anySource && Math.signum(wanted) != Math.signum(rootSpeed)) {
                jammed = true;
            }
            if (!anySource || Math.abs(wanted) > Math.abs(rootSpeed)) {
                rootSpeed = wanted; // The fastest source drives the rest.
            }
            anySource = true;
        }

        float capacity = 0;
        float stress = 0;
        boolean tooFast = false;
        if (anySource) {
            for (int i = 0; i < order.size(); i++) {
                long pos = order.getLong(i);
                Part part = walk.parts.get(pos);
                float rpm = Math.abs(rootSpeed * walk.ratios.get(pos));
                if (rpm > KineticSource.MAX_SPEED * (1 + EPSILON)) {
                    tooFast = true;
                }
                // A source carries stress for the speed it's set to, even if a faster one drives it.
                capacity += part.block().capacity() * Math.abs(part.speed());
                stress += part.block().impact() * rpm;
            }
        }

        Status status;
        if (walk.tooLarge) {
            status = Status.TOO_LARGE;
        } else if (jammed) {
            status = Status.JAMMED;
        } else if (tooFast) {
            status = Status.TOO_FAST;
        } else if (!anySource) {
            status = Status.IDLE;
        } else if (stress > capacity + EPSILON) {
            status = Status.OVERSTRESSED;
        } else {
            status = Status.RUNNING;
        }
        boolean turning = status == Status.RUNNING;
        Network network = new Network(status, stress, capacity, LongLists.unmodifiable(order));
        int stressReading = KineticAnimation.stressLevel(network);
        LongOpenHashSet flipped = walk.flips();

        // Every block is sent its angle at this one moment, the unchanged ones too: each player's
        // game plays a block on from the last angle it was sent, on a clock that can fall behind
        // ours, and the blocks already turning must meet the new ones where our clock says.
        for (int i = 0; i < order.size(); i++) {
            long pos = order.getLong(i);
            solved.add(pos);
            Part part = walk.parts.get(pos);
            float speed = turning ? rootSpeed * walk.ratios.get(pos) * part.ownSign() : 0;
            if (speed == 0) {
                speed = 0; // no negative zero
            }
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            int teeth = part.block().teeth();
            boolean offset = KineticAnimation.restsOffset(part.axis(), x, y, z) != flipped.contains(pos);
            double rest = offset ? KineticAnimation.halfTooth(teeth) : 0;
            int reading = part.block().gauge() == KineticBlock.Gauge.STRESS ? stressReading : KineticAnimation.gaugeLevel(speed);
            Node node = new Node(speed, network, rest, reading);
            Node old = nodes.put(pos, node);
            boolean changed = old == null
                || Math.abs(old.speed() - speed) > EPSILON
                || old.reading() != reading
                || old.rest() != rest;
            boolean sent = changed
                ? KineticAnimation.apply(world, x, y, z, part.front(), node)
                : KineticAnimation.refresh(world, x, y, z, part.front(), node);
            if (sent) {
                angleSends++;
            }
        }
        long now = System.nanoTime();
        for (long after : RESEND_AFTER) {
            resends.add(new Resend(now + after, network));
        }
    }

    /** One walk of a network from a block: which blocks it has, and how fast each turns against the first. */
    private final class Walk {
        final Long2ObjectOpenHashMap<Part> parts = new Long2ObjectOpenHashMap<>();
        /**
         * How fast each block turns about the world's positive axis along its own (a gearbox: its own
         * turn), per unit of the first block's turn.
         */
        final Long2FloatOpenHashMap ratios = new Long2FloatOpenHashMap();
        final LongArrayList order = new LongArrayList();
        private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        /** Blocks looked at but not (yet) in the network: what they are, or null for nothing kinetic. */
        private final Long2ObjectOpenHashMap<Part> seen = new Long2ObjectOpenHashMap<>();
        /** Large cogs meshed at right angles, each with its partners. */
        private final Long2ObjectOpenHashMap<LongArrayList> rightAngles = new Long2ObjectOpenHashMap<>();
        /** Large cogs meshed with a small cog, which needs them at their usual rest angle. */
        private final LongOpenHashSet heldBySmall = new LongOpenHashSet();
        boolean jammed;
        boolean tooLarge;

        Walk(long start, Part first) {
            parts.put(start, first);
            ratios.put(start, 1);
            order.add(start);
            queue.enqueue(start);
        }

        void run() {
            while (!queue.isEmpty() && !tooLarge) {
                long pos = queue.dequeueLong();
                Part part = parts.get(pos);
                float ratio = ratios.get(pos);
                for (Direction face : Direction.ALL) {
                    long next = BlockPos.offset(pos, face);
                    Part other = partAt(next);
                    if (other == null) {
                        continue;
                    }
                    float link;
                    if (connectsThrough(part, face) && connectsThrough(other, face.opposite())) {
                        link = faceFactor(part, face) * faceFactor(other, face.opposite());
                    } else if (part.shape() == KineticShape.COG && other.shape() == KineticShape.COG
                        && face.axis() != part.axis() && other.axis() == part.axis()) {
                        link = -1; // Cogs side by side turn opposite ways.
                    } else {
                        continue;
                    }
                    reach(next, other, ratio * link);
                }
                if (!part.shape().isGear()) {
                    continue;
                }
                for (int[] d : EDGE_NEIGHBOURS) {
                    long next = BlockPos.offset(pos, d[0], d[1], d[2]);
                    Part other = partAt(next);
                    if (other == null || !other.shape().isGear()) {
                        continue;
                    }
                    float link = gearLink(part, other, d);
                    if (link == 0) {
                        continue;
                    }
                    if (part.shape() != other.shape()) {
                        heldBySmall.add(part.shape() == KineticShape.LARGE_COG ? pos : next);
                    } else {
                        rightAngles.computeIfAbsent(pos, k -> new LongArrayList()).add(next);
                    }
                    reach(next, other, ratio * link);
                }
            }
        }

        @Nullable
        private Part partAt(long pos) {
            Part part = parts.get(pos);
            if (part != null) {
                return part;
            }
            if (seen.containsKey(pos)) {
                return seen.get(pos);
            }
            part = read(pos);
            seen.put(pos, part);
            return part;
        }

        /** A block the walk reached, turning at {@code ratio}: added, or checked against what it already has. */
        private void reach(long pos, Part part, float ratio) {
            if (ratios.containsKey(pos)) {
                if (Math.abs(ratios.get(pos) - ratio) > EPSILON * Math.max(1, Math.abs(ratio))) {
                    jammed = true;
                }
                return;
            }
            if (order.size() >= MAX_NETWORK_SIZE) {
                tooLarge = true;
                return;
            }
            parts.put(pos, part);
            ratios.put(pos, ratio);
            order.add(pos);
            queue.enqueue(pos);
        }

        /**
         * The large cogs to stand half a tooth round from their usual rest angle, so that those
         * meshed at right angles interlock. Two such cogs interlock when just one of them stands half
         * a tooth round, which the usual rest angles give at only half the places they can meet. A
         * large cog meshed with a small one keeps its usual angle, which the small one needs; the
         * others take the angle their partner needs, and where a ring of them can't all agree, the
         * last ones stay as they are.
         */
        LongOpenHashSet flips() {
            LongOpenHashSet flipped = new LongOpenHashSet();
            if (rightAngles.isEmpty()) {
                return flipped;
            }
            Long2BooleanOpenHashMap offsets = new Long2BooleanOpenHashMap();
            LongArrayList starts = new LongArrayList();
            for (long pos : rightAngles.keySet()) {
                if (heldBySmall.contains(pos)) {
                    starts.add(pos);
                }
            }
            for (long pos : rightAngles.keySet()) {
                if (!heldBySmall.contains(pos)) {
                    starts.add(pos);
                }
            }
            LongArrayFIFOQueue pending = new LongArrayFIFOQueue();
            for (int i = 0; i < starts.size(); i++) {
                long start = starts.getLong(i);
                if (offsets.containsKey(start)) {
                    continue;
                }
                offsets.put(start, usualOffset(start));
                pending.enqueue(start);
                while (!pending.isEmpty()) {
                    long pos = pending.dequeueLong();
                    boolean mine = offsets.get(pos);
                    LongArrayList partners = rightAngles.get(pos);
                    if (partners == null) {
                        continue;
                    }
                    for (int j = 0; j < partners.size(); j++) {
                        long other = partners.getLong(j);
                        if (offsets.containsKey(other) || !parts.containsKey(other)) {
                            continue;
                        }
                        offsets.put(other, heldBySmall.contains(other) ? usualOffset(other) : !mine);
                        pending.enqueue(other);
                    }
                }
            }
            for (var entry : offsets.long2BooleanEntrySet()) {
                if (entry.getBooleanValue() != usualOffset(entry.getLongKey())) {
                    flipped.add(entry.getLongKey());
                }
            }
            return flipped;
        }

        private boolean usualOffset(long pos) {
            return KineticAnimation.restsOffset(parts.get(pos).axis(), BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        }
    }

    private static int[][] edgeNeighbours() {
        int[][] out = new int[12][];
        int n = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx * dx + dy * dy + dz * dz == 2) {
                        out[n++] = new int[] {dx, dy, dz};
                    }
                }
            }
        }
        return out;
    }
}
