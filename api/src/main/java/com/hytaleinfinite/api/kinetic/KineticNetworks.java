package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.blockanimation.BlockAnimationModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockAnimations;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2FloatMap;
import it.unimi.dsi.fastutil.longs.Long2FloatMaps;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongLists;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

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
 *   <li>Cogs side by side on the same axis mesh and turn opposite ways. A machine with a cog round
 *       it ({@link KineticShape#BACK_COG}, {@link KineticShape#FACE_COG}) meshes as a cog does.
 *   <li>A cog and a large cog on the same axis, one block apart diagonally across it, mesh: the cog
 *       turns twice as fast, the other way.
 *   <li>Two large cogs on axes at right angles, one block apart along each one's axis, mesh where
 *       their rims meet.
 *   <li>Blocks linked to each other, as a belt's are ({@link KineticBlock#links()}), turn together.
 *   <li>Blocks a bearing carries round its axis, as a windmill's sails ({@link #carry}), turn with
 *       it, about its axis.
 * </ul>
 */
public final class KineticNetworks {
    /** @deprecated Check {@link DriveRules#overLimit} against the active server settings. */
    @Deprecated
    public static final int MAX_NETWORK_SIZE = Integer.MAX_VALUE;

    private static final float EPSILON = 1.0e-4f;
    /** The twelve blocks that share an edge with a block: one step along each of two axes. */
    private static final int[][] EDGE_NEIGHBOURS = edgeNeighbours();
    private static final WorldCache<KineticNetworks> WORLDS = new WorldCache<>();
    /**
     * How long after a network changes its angles are all sent again, in nanoseconds. A block just
     * placed, or switched to its Reverse state, gets a new model in each player's game, which may
     * still be building when the block's angle arrives; so the angles go again a moment later, and
     * once more to be sure.
     */
    private static final long[] RESEND_AFTER = {250_000_000L, 1_000_000_000L};
    /**
     * How far a block and a spot it sweeps past may overlap, in blocks, and the spot still be clear
     * of it: less than a texel, too little to see.
     */
    private static final double SWEEP_GRAZE = 0.02;
    /** How often to look for parked blocks whose chunk has gone, in nanoseconds. */
    private static final long PARKED_CHECK_NANOS = 2_000_000_000L;

    private final World world;
    private final LongOpenHashSet dirty = new LongOpenHashSet();
    /** Open clutches touching a changed line. Draw their two ends after both lines have been solved. */
    private final LongOpenHashSet openEnds = new LongOpenHashSet();
    /** Blocks whose angle to send again, for players just sent their chunk. Filled from any thread. */
    private final LongOpenHashSet toRefresh = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<Node> nodes = new Long2ObjectOpenHashMap<>();
    /** Blocks whose next solve must send them everything, as new blocks show nothing yet. */
    private final LongOpenHashSet fresh = new LongOpenHashSet();
    /** Resolve newly placed chain housings together before walking any of their networks. */
    private final LongOpenHashSet newChains = new LongOpenHashSet();
    /** Each gauge's needle: the reading it shows now, on its way to the one solved. */
    private final Long2IntOpenHashMap shown = new Long2IntOpenHashMap();
    /** When each gauge was last sent its angle, on {@link System#nanoTime}. */
    private final Long2LongOpenHashMap gaugeSentAt = new Long2LongOpenHashMap();
    /** The blocks with an arm that strikes. */
    private final Long2ObjectOpenHashMap<Striker> strikers = new Long2ObjectOpenHashMap<>();
    /** The blocks with a head that dips. */
    private final Long2ObjectOpenHashMap<Dipper> dippers = new Long2ObjectOpenHashMap<>();
    /** What each block that carries blocks round its axis carries, by where it is. */
    private final Long2ObjectOpenHashMap<Carry> carries = new Long2ObjectOpenHashMap<>();
    /** What carries each carried block. */
    private final Long2LongOpenHashMap carriers = new Long2LongOpenHashMap();
    /** The spots carried blocks sweep through as they turn: how many carriers' blocks sweep each. */
    private final Long2IntOpenHashMap swept = new Long2IntOpenHashMap();
    private final Long2ObjectOpenHashMap<long[]> orbits = new Long2ObjectOpenHashMap<>();
    /** Blocks playing an animation of their own once, and until when, on {@link System#nanoTime}. */
    private final Long2LongOpenHashMap playing = new Long2LongOpenHashMap();
    /** Networks whose angles are to be sent again, and when. */
    private final ArrayList<Resend> resends = new ArrayList<>();
    /**
     * Blocks whose block entity went with its section: unloaded, or put to sleep with no player
     * near. Their nodes are kept until their chunk is gone, so a block that only slept carries on
     * from the angle it stood at.
     */
    private final LongOpenHashSet parked = new LongOpenHashSet();
    /** Last drive data across an unloaded section boundary, only while part of the drive stays live. */
    private final Long2ObjectOpenHashMap<Network> unloaded = new Long2ObjectOpenHashMap<>();
    private long parkedCheckedAt = System.nanoTime();
    private long solves;
    private long angleSends;

    private KineticNetworks(World world) {
        this.world = world;
    }

    @Nonnull
    public static KineticNetworks of(@Nonnull World world) {
        return WORLDS.computeIfAbsent(world, KineticNetworks::new);
    }

    /** Called from a world tick when a part first connects or its motion or drive status changes. */
    @FunctionalInterface
    public interface ChangeListener {
        void changed(World world, long pos, Direction front, @Nullable Node before, Node after);
    }

    private static final java.util.List<ChangeListener> LISTENERS = new java.util.concurrent.CopyOnWriteArrayList<>();

    public static void onChange(ChangeListener listener) {
        LISTENERS.add(listener);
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
        /** Its gears would turn some block faster than {@link KineticSource#maxSpeed()} RPM. */
        TOO_FAST,
        /** It exceeds the configured server limit. */
        TOO_LARGE
    }

    /** A solved network, shared by all its blocks. */
    public static final class Network {
        private final Status status;
        private final float stress;
        private final float capacity;
        private final LongList blocks;
        private final long firstTooFast;
        private final Long2ObjectOpenHashMap<Part> parts;
        private final double driveAt;
        private final double since;
        private final double turnsPerSecond;

        Network(Status status, float stress, float capacity, LongList blocks, double driveAt, double since,
                double turnsPerSecond, long firstTooFast, Long2ObjectOpenHashMap<Part> parts) {
            this.parts = parts;
            this.firstTooFast = firstTooFast;
            this.status = status;
            this.stress = stress;
            this.capacity = capacity;
            this.blocks = blocks;
            this.driveAt = driveAt;
            this.since = since;
            this.turnsPerSecond = turnsPerSecond;
        }

        /** First member beyond the server limit in traversal order. Only valid when the status is TOO_FAST. */
        public long firstTooFast() {
            if (status != Status.TOO_FAST) throw new IllegalStateException("This drive has no overspeed fault");
            return firstTooFast;
        }

        /** Compare the inputs that actually changed, independent of the speed propagated to neighbors. */
        public boolean inputChanged(Network before, long pos) {
            var old = before.parts.get(pos);
            var part = parts.get(pos);
            return old != null && part != null && (old.speed() != part.speed()
                || old.shifted() != part.shifted() || old.front() != part.front()
                || !java.util.Objects.equals(old.control(), part.control())
                || !java.util.Objects.equals(old.chain(), part.chain()));
        }

        public Status status() {
            return status;
        }

        /** Stress its machines put on it, in SU. */
        public float stress() {
            return stress;
        }

        /** Stress its sources can carry, in SU. */
        public float capacity() {
            return capacity;
        }

        /** Where its blocks are, packed by {@link BlockPos#pack}. */
        public LongList blocks() {
            return blocks;
        }

        /** How many blocks it has. */
        public int size() {
            return blocks.size();
        }

        /**
         * How many turns the network has made by {@code seconds} on {@link KineticAnimation#seconds}:
         * the measure its blocks' angles follow. It carries on from the network it replaced, and
         * stands still while the network does.
         */
        public double drive(double seconds) {
            return driveAt + turnsPerSecond * (seconds - since);
        }

        /** When it was solved, in seconds on {@link KineticAnimation#seconds}. */
        public double solvedAt() {
            return since;
        }
    }

    /**
     * A solved block.
     *
     * @param speed RPM about its own axis: positive is counterclockwise looking at its front. A
     *     gearbox's is that of the two sides its model's X axis points through, each looked at from
     *     outside (the other two turn the other way).
     * @param network the network it belongs to
     * @param rest its angle when its network's drive stands at 0, in turns counterclockwise about
     *     the world's positive axis along its own, so that its teeth mesh with its neighbours'
     * @param ratio turns it makes about its front for each turn of its network's drive (a
     *     gearbox: of the sides its model's X axis points through, as for {@code speed})
     * @param reading what it shows if it's a gauge, 0 to {@link KineticAnimation#GAUGE_LEVELS};
     *     -1 for a block without one
     * @param stress this part’s contribution to the solved demand, even on a stalled network
     * @param capacity this source’s share of the network budget at its own set speed
     */
    public record Node(float speed, Network network, double rest, double ratio, int reading,
                       float stress, float capacity) {
        /** Compatibility constructor for externally supplied readings. */
        public Node(float speed, Network network, double rest, double ratio, int reading) {
            this(speed, network, rest, ratio, reading, 0, 0);
        }

        public boolean isTurning() {
            return speed != 0;
        }

        public boolean isGauge() {
            return reading >= 0;
        }
    }

    /** Marks a block as changed, so its network is solved again next tick. */
    public void markDirty(int x, int y, int z) {
        dirty.add(BlockPos.pack(x, y, z));
    }

    /** The switch position is part of the saved block state, independent of the spin direction. */
    public static boolean isShifted(@Nullable BlockType type) {
        KineticBlock block = KineticBlock.of(type);
        if (block == null || !block.shape().switchable()) {
            return false;
        }
        String state = type.getCurrentInteractionState();
        return state != null && (state.startsWith("Shifted") || state.startsWith("ReverseShifted"));
    }

    /**
     * Switch a clutch open or a gearshift into reverse. False restores straight drive.
     * Call on the world thread. Returns false if the block can't be switched.
     */
    public boolean setShifted(int x, int y, int z, boolean shifted) {
        BlockType type = Blocks.type(world, x, y, z);
        KineticBlock block = KineticBlock.of(type);
        if (block == null || !block.shape().switchable()) {
            return false;
        }
        if (isShifted(type) == shifted) {
            return true;
        }
        if (!Blocks.setState(world, x, y, z, shifted ? "Shifted" : Blocks.DEFAULT_STATE)) {
            return false;
        }
        controlChanged(x, y, z);
        return true;
    }

    /** A change in gearing can split a network and change the animation even at the same input RPM. */
    public void controlChanged(int x, int y, int z) {
        fresh.add(BlockPos.pack(x, y, z));
        markDirtyAround(x, y, z);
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

    /**
     * Parks a block whose block entity went with its section, without touching its network: its
     * node is kept until its chunk is gone, so if it comes back it carries on where it was.
     */
    void park(int x, int y, int z) {
        parked.add(BlockPos.pack(x, y, z));
    }

    /**
     * Marks a block whose block entity was just made, so its network is solved next tick and it is
     * sent its direction, speed and angle, though they may not have changed.
     */
    void markFresh(int x, int y, int z, boolean chain) {
        long pos = BlockPos.pack(x, y, z);
        if (chain) {
            newChains.add(pos);
        }
        fresh.add(pos);
        dirty.add(pos);
        parked.remove(pos);
        unloaded.remove(pos);
    }

    private void drop(long pos) {
        nodes.remove(pos);
        fresh.remove(pos);
        shown.remove(pos);
        gaugeSentAt.remove(pos);
        strikers.remove(pos);
        dippers.remove(pos);
    }

    /** The reading a gauge's needle shows at the moment, on its way to its node's; -1 if it isn't a gauge. */
    public int shownReading(int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        return shown.containsKey(pos) ? shown.get(pos) : -1;
    }

    /** Called once after a block move commits. A ram and a whisk have travel timed by their
     * shaft, independent of the block entity. Keep it with the machine across steps and turns. */
    public static void moved(World world, Map<Long, Long> destinations) {
        var networks = WORLDS.get(world);
        if (networks == null) return;
        transfer(networks.strikers, destinations);
        transfer(networks.dippers, destinations);
    }

    private static <T> void transfer(Long2ObjectOpenHashMap<T> arms, Map<Long, Long> destinations) {
        if (arms.isEmpty()) return;
        // Remove all origins before putting anything back. A line can slide into itself and a
        // turning platform can exchange identical machines without changing either block id.
        Long2ObjectOpenHashMap<T> moved = null;
        for (var entry : destinations.entrySet()) {
            long from = entry.getKey(), to = entry.getValue();
            if (from == to) continue;
            var arm = arms.remove(from);
            if (arm == null) continue;
            if (moved == null) moved = new Long2ObjectOpenHashMap<>();
            moved.put(to, arm);
        }
        if (moved != null) arms.putAll(moved);
    }

    /** A block with an arm that strikes as it turns. */
    private static final class Striker {
        /** How many turns a stroke takes. */
        final float stroke;
        /** How many turns it has made of its stroke, by {@code countedAt}; -1 if it's at none. */
        double turns = -1;
        /** In seconds, on {@link KineticAnimation#seconds}. */
        double countedAt;
        /** When it was last sent its angle, on {@link System#nanoTime}. */
        long sentAt;

        Striker(float stroke) {
            this.stroke = stroke;
        }

        /** How many turns of its stroke it has made by {@code seconds}, at {@code speed} RPM; -1 if it's at none. */
        double turns(float speed, double seconds) {
            return turns < 0 ? -1 : turns + Math.abs(speed) / 60.0 * (seconds - countedAt);
        }
    }

    /**
     * Has a block's arm strike, if its type has one ({@link KineticBlock#stroke()}): its stroke goes
     * as fast as it turns, and waits while it's still. Returns whether it began: not if the block is
     * still, or at a stroke already. On the world's thread.
     */
    public boolean strike(int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        Striker striker = strikers.get(pos);
        Node node = nodes.get(pos);
        Part part = striker == null || striker.turns >= 0 || node == null || !node.isTurning() ? null : read(pos);
        if (part == null) {
            return false;
        }
        striker.turns = 0;
        striker.countedAt = KineticAnimation.seconds();
        send(pos, part, node, false);
        return true;
    }

    /** How far through its stroke a block's arm is, from 0 to 1; -1 if it's at none. */
    public float stroke(int x, int y, int z) {
        Striker striker = strikers.get(BlockPos.pack(x, y, z));
        return striker == null || striker.turns < 0 ? -1 : (float) Math.min(1, striker.turns / striker.stroke);
    }

    /**
     * Moves each stroke on by as far as its block has turned since, and sends a block that ends one
     * the angle that shows its arm at rest; also one at rest, before the game plays on out of the
     * turns that its animation starts with.
     */
    private void moveStrikers() {
        if (strikers.isEmpty()) {
            return;
        }
        double seconds = KineticAnimation.seconds();
        long now = System.nanoTime();
        for (Long2ObjectMap.Entry<Striker> entry : strikers.long2ObjectEntrySet()) {
            long pos = entry.getLongKey();
            Striker striker = entry.getValue();
            Node node = nodes.get(pos);
            if (node == null) {
                continue;
            }
            boolean due;
            if (striker.turns >= 0) {
                striker.turns = striker.turns(node.speed(), seconds);
                striker.countedAt = seconds;
                due = striker.turns >= striker.stroke;
                if (due) {
                    striker.turns = -1;
                }
            } else {
                due = node.isTurning() && now - striker.sentAt > keepAlive(node.speed(), KineticAnimation.STROKE_IDLE_TURNS);
            }
            Part part = due ? read(pos) : null;
            if (part != null) {
                send(pos, part, node, false);
            }
        }
    }

    /** Where a block's head is, that goes down into what it works on ({@link KineticBlock#dip()}). */
    public enum Dip {
        /** Up, out of the way. */
        UP,
        /** On its way down. */
        LOWERING,
        /** Down, at work. */
        DOWN,
        /** On its way up. */
        RAISING
    }

    /** A block with a head that dips as its mod has it. */
    private static final class Dipper {
        /** How many turns a move takes. */
        final float dip;
        Dip where = Dip.UP;
        /** How many turns it has made of its move, by {@code countedAt}. */
        double turns;
        /** In seconds, on {@link KineticAnimation#seconds}. */
        double countedAt;
        /** When it was last sent its angle, on {@link System#nanoTime}. */
        long sentAt;

        Dipper(float dip) {
            this.dip = dip;
        }

        boolean isMoving() {
            return where == Dip.LOWERING || where == Dip.RAISING;
        }

        /** How many turns of its move it has made by {@code seconds}, at {@code speed} RPM. */
        double turns(float speed, double seconds) {
            return isMoving() ? turns + Math.abs(speed) / 60.0 * (seconds - countedAt) : 0;
        }
    }

    /**
     * Starts a block's head down, if its type has one that dips ({@link KineticBlock#dip()}): it
     * goes as fast as the block turns, and waits while it's still. Returns whether it began: not if
     * the block is still, or its head isn't up. On the world's thread.
     */
    public boolean lower(int x, int y, int z) {
        return move(x, y, z, Dip.UP, Dip.LOWERING);
    }

    /**
     * Starts a block's head up, if it's down, or turns it back if it's on its way down, from where
     * it's got to. Returns whether it did. On the world's thread.
     */
    public boolean raise(int x, int y, int z) {
        return move(x, y, z, Dip.DOWN, Dip.RAISING) || move(x, y, z, Dip.LOWERING, Dip.RAISING);
    }

    private boolean move(int x, int y, int z, Dip from, Dip to) {
        long pos = BlockPos.pack(x, y, z);
        Dipper dipper = dippers.get(pos);
        Node node = nodes.get(pos);
        if (dipper == null || dipper.where != from || node == null || !node.isTurning()) {
            return false;
        }
        Part part = read(pos);
        if (part == null) {
            return false;
        }
        double seconds = KineticAnimation.seconds();
        // Turning back on the way down, it has as far to go up as it came.
        dipper.turns = from == Dip.LOWERING ? Math.max(0, dipper.dip - dipper.turns(node.speed(), seconds)) : 0;
        dipper.countedAt = seconds;
        dipper.where = to;
        send(pos, part, node, false);
        return true;
    }

    /** Where a block's head is; null if it has none (or isn't part of a network yet). */
    @Nullable
    public Dip dip(int x, int y, int z) {
        Dipper dipper = dippers.get(BlockPos.pack(x, y, z));
        return dipper == null ? null : dipper.where;
    }

    /** How far down a block's head is, from 0 (up) to 1 (down); -1 if it has none. */
    public float depth(int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        Dipper dipper = dippers.get(pos);
        if (dipper == null) {
            return -1;
        }
        Node node = nodes.get(pos);
        double done = Math.min(1, dipper.turns(node == null ? 0 : node.speed(), KineticAnimation.seconds()) / dipper.dip);
        return (float) switch (dipper.where) {
            case UP -> 0;
            case LOWERING -> done;
            case DOWN -> 1;
            case RAISING -> 1 - done;
        };
    }

    /**
     * Moves each head on its way by as far as its block has turned since, and sends a block whose
     * head gets there the angle that shows it there; also one whose head is up or down, before the
     * game plays on out of that stretch of its animation.
     */
    private void moveDippers() {
        if (dippers.isEmpty()) {
            return;
        }
        double seconds = KineticAnimation.seconds();
        long now = System.nanoTime();
        for (Long2ObjectMap.Entry<Dipper> entry : dippers.long2ObjectEntrySet()) {
            long pos = entry.getLongKey();
            Dipper dipper = entry.getValue();
            Node node = nodes.get(pos);
            if (node == null) {
                continue;
            }
            boolean due;
            if (dipper.isMoving()) {
                dipper.turns = dipper.turns(node.speed(), seconds);
                dipper.countedAt = seconds;
                due = dipper.turns >= dipper.dip;
                if (due) {
                    dipper.where = dipper.where == Dip.LOWERING ? Dip.DOWN : Dip.UP;
                    dipper.turns = 0;
                }
            } else {
                due = node.isTurning() && now - dipper.sentAt > keepAlive(node.speed(), KineticAnimation.DIP_HOLD_TURNS);
            }
            Part part = due ? read(pos) : null;
            if (part != null) {
                send(pos, part, node, false);
            }
        }
    }

    /**
     * Blocks that a block carries round its axis, as a windmill's bearing carries its sails.
     *
     * @param blocks where they are
     * @param pickup the carrier's angle at which they stand where they are: in turns about the
     *     world's positive axis along its own, as {@link #angleNow} gives it
     * @param sweep the spots they sweep through as they turn ({@link #sweep})
     */
    public record Carry(long[] blocks, double pickup, long[] sweep) {}

    /**
     * The block's angle at this moment, in turns about the world's positive axis along its own,
     * from 0 up to 1: where a bearing stands as it picks blocks up, for {@link #carry}. 0 if it's
     * in no network yet.
     */
    public double angleNow(int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        Node node = nodes.get(pos);
        Part part = node == null ? null : read(pos);
        if (part == null) {
            return 0;
        }
        double angle = KineticAnimation.angle(node, part.front(), KineticAnimation.seconds()) * part.front().sign();
        return angle - Math.floor(angle);
    }

    /**
     * From now on the kinetic block at x, y, z carries these blocks round its axis, as a windmill's
     * bearing carries its sails: they turn with it, about its axis, at the angle it has turned
     * through since it stood at {@code pickup}. Each must be a {@link KineticBlock#carried() carried}
     * block at most {@link KineticAnimation#ORBIT_REACH} blocks from the axis either way across it,
     * and carried by nothing else; the rest are left as they are. Each is turned to face along the
     * axis, the way the carrier's front does if {@code ahead}, else the other way, and switched to
     * its state for where it is round it. A carried block plays its animation forward as it turns
     * counterclockwise from its own front, so a carrier that turns clockwise from its front should
     * carry blocks facing back. Blocks it carried before and doesn't now it puts down.
     *
     * <p>Call on the world's thread, outside block systems: a block that has to turn is placed
     * again. Carrying isn't kept with the world: a carrier's mod keeps what it carries, and carries
     * it again when the carrier is loaded, at the same {@code pickup}.
     *
     * @param pickup the carrier's angle at which they stand where they are: {@link #angleNow} as it
     *     first picks them up
     * @return the blocks it carries, in the order given
     */
    @Nonnull
    public long[] carry(int x, int y, int z, @Nonnull long[] blocks, boolean ahead, double pickup) {
        long carrier = BlockPos.pack(x, y, z);
        Carry old = carries.remove(carrier);
        if (old != null) {
            countSwept(old.sweep(), -1);
            for (long pos : old.blocks()) {
                if (carriers.containsKey(pos) && carriers.get(pos) == carrier) {
                    carriers.remove(pos);
                }
            }
        }
        Part by = read(carrier);
        LongOpenHashSet taken = new LongOpenHashSet();
        LongArrayList kept = new LongArrayList();
        if (by != null && !by.block().carried()) {
            Direction face = ahead ? by.front() : by.front().opposite();
            RotationTuple turned = RotationTuple.get(Blocks.rotationFacing(face));
            for (long pos : blocks) {
                if (pos == carrier || !taken.add(pos) || carriers.containsKey(pos)) {
                    continue;
                }
                int bx = BlockPos.x(pos);
                int bz = BlockPos.z(pos);
                int byY = BlockPos.y(pos);
                BlockType type = Blocks.type(world, bx, byY, bz);
                KineticBlock block = KineticBlock.of(type);
                BlockType base = block == null ? null : Blocks.withoutState(type);
                String state = base == null ? null : orbitStateAt(carrier, pos, turned, base);
                if (block == null || !block.carried() || state == null) {
                    continue; // not a carried block, or out of reach, or its type has no state for there
                }
                RotationTuple now = Blocks.rotation(world, bx, byY, bz);
                if (now == null || now.index() != turned.index()) {
                    Blocks.place(world, bx, byY, bz, base.getId(), turned);
                }
                Blocks.setState(world, bx, byY, bz, state);
                playing.remove(pos);
                kept.add(pos);
            }
        }
        long[] carried = kept.toLongArray();
        if (carried.length > 0) {
            long[] sweep = sweep(carrier, by.front(), carried);
            countSwept(sweep, 1);
            carries.put(carrier, new Carry(carried, pickup, sweep));
            for (long pos : carried) {
                carriers.put(pos, carrier);
                dirty.add(pos);
            }
        }
        if (old != null) {
            for (long pos : old.blocks()) {
                if (!carriers.containsKey(pos)) {
                    putDown(pos);
                }
            }
        }
        dirty.add(carrier);
        return carried;
    }

    /**
     * Puts down what the block at x, y, z carries: each block still there goes back to standing
     * where it was built, and stops. Call on the world's thread, outside block systems.
     */
    public void release(int x, int y, int z) {
        long carrier = BlockPos.pack(x, y, z);
        Carry carry = carries.remove(carrier);
        if (carry == null) {
            return;
        }
        countSwept(carry.sweep(), -1);
        for (long pos : carry.blocks()) {
            if (carriers.containsKey(pos) && carriers.get(pos) == carrier) {
                carriers.remove(pos);
                putDown(pos);
            }
        }
        dirty.add(carrier);
    }

    /** What the block at x, y, z carries round its axis; null if nothing. */
    @Nullable
    public Carry carrying(int x, int y, int z) {
        return carries.get(BlockPos.pack(x, y, z));
    }

    /** Include the drive, every carried cell, and the empty cells in the rotor sweep. */
    public boolean intersectsLoad(BlockMotion.LoadArea area) {
        return carries.keySet().longStream().anyMatch(area) || carriers.keySet().longStream().anyMatch(area)
            || swept.keySet().longStream().anyMatch(area);
    }

    /** Whether a block carries the block at x, y, z round its axis. */
    public boolean isCarried(int x, int y, int z) {
        return carriers.containsKey(BlockPos.pack(x, y, z));
    }

    /**
     * The spots that blocks would sweep through as the block at x, y, z carried them round its axis:
     * on each one's plane across the axis, every spot that one of them passes through as it goes
     * round. Not the blocks themselves. None if the block at x, y, z isn't kinetic.
     */
    @Nonnull
    public long[] sweep(int x, int y, int z, @Nonnull long[] blocks) {
        long carrier = BlockPos.pack(x, y, z);
        Part by = read(carrier);
        return by == null ? new long[0] : sweep(carrier, by.front(), blocks);
    }

    /** Reserve an additional rotating load independently of the carrier's own sails.
     * Replace its footprint on a rebuild and pass an empty array on removal. */
    public void reserveOrbit(long carrier, @Nonnull long[] cells) {
        long[] old = orbits.get(carrier);
        if (java.util.Arrays.equals(old, cells)) return;
        if (old != null) countSwept(old, -1);
        if (cells.length == 0) {
            orbits.remove(carrier);
        } else {
            orbits.put(carrier, cells.clone());
            countSwept(cells, 1);
        }
    }

    /** Whether blocks carried round an axis sweep through the spot at x, y, z as they turn. */
    public boolean isSwept(int x, int y, int z) {
        return swept.containsKey(BlockPos.pack(x, y, z));
    }

    /**
     * Of these spots, those that hold something blocks sweeping through them would hit: anything
     * that isn't clear, as {@link Blocks#isClear} says. Spots in chunks that aren't loaded are
     * taken to be clear.
     */
    @Nonnull
    public long[] inTheWay(@Nonnull long[] spots) {
        LongArrayList out = new LongArrayList();
        for (long pos : spots) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            if (Blocks.sectionRef(world, x, y, z) == null) {
                continue;
            }
            BlockType type = Blocks.type(world, x, y, z);
            if (type != null && !Blocks.isClear(type)) {
                out.add(pos);
            }
        }
        return out.toLongArray();
    }

    /**
     * Plays the animation of the state the block at x, y, z is in once, from its start, as the
     * game plays it: for a move a block makes at no angle it turns to, like a windmill's hub going
     * out to its sails. Give that state "Looping": false. For {@code seconds} the block's network
     * leaves its animation be; then it shows it as it turns again, unless it's been carried or put
     * down since. False if the game's animations took nothing.
     */
    public boolean playOnce(int x, int y, int z, double seconds) {
        BlockAnimationModule animations = BlockAnimationModule.get();
        if (animations == null) {
            return false;
        }
        playing.put(BlockPos.pack(x, y, z), System.nanoTime() + (long) (seconds * 1.0e9));
        boolean sent = animations.setBlockAnimationSpeed(world.getChunkStore(), x, y, z, 1f, 0f);
        if (sent && BlockAnimations.afterChange(world, x, y, z)) {
            animations.setBlockAnimationPhase(world.getChunkStore(), x, y, z, 0f);
            BlockAnimations.afterChange(world, x, y, z);
        }
        return sent;
    }

    /** Stops what {@link #playOnce} played, at once: the block shows as its network turns it again. */
    public void stopPlaying(int x, int y, int z) {
        long pos = BlockPos.pack(x, y, z);
        if (playing.containsKey(pos)) {
            playing.put(pos, System.nanoTime());
        }
    }

    /** How many of the blocks the block at x, y, z carries are still there, as it carries them. */
    public int carriedCount(int x, int y, int z) {
        long carrier = BlockPos.pack(x, y, z);
        Carry carry = carries.get(carrier);
        Part by = carry == null ? null : read(carrier);
        if (by == null) {
            return 0;
        }
        int count = 0;
        for (long pos : carry.blocks()) {
            Part part = read(pos);
            if (part != null && carriesAsBuilt(carrier, by, pos, part)) {
                count++;
            }
        }
        return count;
    }

    /** A block that was carried goes back to its state where it was built, if it's still there. */
    private void putDown(long pos) {
        int x = BlockPos.x(pos);
        int y = BlockPos.y(pos);
        int z = BlockPos.z(pos);
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, y, z));
        if (block != null && block.carried()) {
            Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE);
        }
        playing.remove(pos);
        dirty.add(pos);
    }

    /**
     * The spots blocks sweep through as they turn round the axis of {@code carrier}, which faces
     * {@code front}: on each block's plane across the axis, each spot that a block passes through
     * as it goes round, from as near the axis as it comes to as far as its farthest corner reaches.
     * Not the blocks themselves.
     */
    private static long[] sweep(long carrier, Direction front, long[] blocks) {
        int axis = front.axis();
        int[] at = {BlockPos.x(carrier), BlockPos.y(carrier), BlockPos.z(carrier)};
        int u = axis == 0 ? 1 : 0; // the two ways across the axis
        int v = axis == 2 ? 1 : 2;
        // Each plane's blocks: how near the axis each comes and how far it reaches, in blocks.
        Long2ObjectOpenHashMap<ArrayList<double[]>> planes = new Long2ObjectOpenHashMap<>();
        LongOpenHashSet own = new LongOpenHashSet(blocks);
        for (long pos : blocks) {
            int[] p = {BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)};
            planes.computeIfAbsent(p[axis] - at[axis], k -> new ArrayList<>()).add(reach(p[u] - at[u], p[v] - at[v]));
        }
        LongArrayList out = new LongArrayList();
        for (Long2ObjectMap.Entry<ArrayList<double[]>> plane : planes.long2ObjectEntrySet()) {
            double farthest = 0;
            for (double[] r : plane.getValue()) {
                farthest = Math.max(farthest, r[1]);
            }
            int span = (int) Math.ceil(farthest);
            for (int a = -span; a <= span; a++) {
                for (int b = -span; b <= span; b++) {
                    double[] spot = reach(a, b);
                    boolean hit = false;
                    for (double[] r : plane.getValue()) {
                        if (spot[0] < r[1] - SWEEP_GRAZE && spot[1] > r[0] + SWEEP_GRAZE) {
                            hit = true;
                            break;
                        }
                    }
                    if (!hit) {
                        continue;
                    }
                    int[] p = at.clone();
                    p[axis] += (int) plane.getLongKey();
                    p[u] += a;
                    p[v] += b;
                    long pos = BlockPos.pack(p[0], p[1], p[2]);
                    if (!own.contains(pos)) {
                        out.add(pos);
                    }
                }
            }
        }
        return out.toLongArray();
    }

    /** How near the axis a block a and b blocks from it comes, and how far its farthest corner is. */
    private static double[] reach(int a, int b) {
        double nearA = Math.max(Math.abs(a) - 0.5, 0);
        double nearB = Math.max(Math.abs(b) - 0.5, 0);
        double farA = Math.abs(a) + 0.5;
        double farB = Math.abs(b) + 0.5;
        return new double[] {Math.sqrt(nearA * nearA + nearB * nearB), Math.sqrt(farA * farA + farB * farB)};
    }

    private void countSwept(long[] spots, int by) {
        for (long pos : spots) {
            int n = swept.get(pos) + by;
            if (n > 0) {
                swept.put(pos, n);
            } else {
                swept.remove(pos);
            }
        }
    }

    /**
     * Whether the block at {@code carrier} carries {@code part}, at {@code pos}, as it was when it
     * took it up: a carried block, facing along its axis, in its state for where it is round it.
     * Not a block put in its place since.
     */
    private boolean carriesAsBuilt(long carrier, Part by, long pos, Part part) {
        if (!part.block().carried() || by.block().carried() || part.axis() != by.axis()) {
            return false;
        }
        int x = BlockPos.x(pos);
        int y = BlockPos.y(pos);
        int z = BlockPos.z(pos);
        BlockType type = Blocks.type(world, x, y, z);
        String state = type == null ? null : orbitStateAt(carrier, pos, part.rotation(), Blocks.withoutState(type));
        return state != null && state.equals(Blocks.state(world, x, y, z));
    }

    /**
     * The state that shows a carried block of type {@code base} at {@code pos}, turned as
     * {@code rotation} says, where it is round the axis of the block at {@code carrier}: its
     * {@link KineticAnimation#orbitState}, or on the axis its default state if it has no state of
     * its own there. Null if that's out of reach, or its type has no state for there.
     */
    @Nullable
    private static String orbitStateAt(long carrier, long pos, RotationTuple rotation, BlockType base) {
        int dx = BlockPos.x(pos) - BlockPos.x(carrier);
        int dy = BlockPos.y(pos) - BlockPos.y(carrier);
        int dz = BlockPos.z(pos) - BlockPos.z(carrier);
        Vector3i across = Blocks.rotate(rotation, 1, 0, 0);
        Vector3i other = Blocks.rotate(rotation, 0, 0, 1);
        int a = dx * across.x + dy * across.y + dz * across.z;
        int b = dx * other.x + dy * other.y + dz * other.z;
        if (Math.abs(a) > KineticAnimation.ORBIT_REACH || Math.abs(b) > KineticAnimation.ORBIT_REACH) {
            return null;
        }
        String state = KineticAnimation.orbitState(a, b);
        if (base.getBlockForState(state) != null) {
            return state;
        }
        return a == 0 && b == 0 ? Blocks.DEFAULT_STATE : null;
    }

    /** Something to do with each solved block. */
    @FunctionalInterface
    interface NodeAction {
        void accept(long pos, Node node);
    }

    /** Does {@code action} with every block in a network, on the world's thread. */
    void forEachNode(NodeAction action) {
        for (Long2ObjectMap.Entry<Node> entry : nodes.long2ObjectEntrySet()) {
            action.accept(entry.getLongKey(), entry.getValue());
        }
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
        moveStrikers();
        moveDippers();
        if (!newChains.isEmpty()) {
            long[] added = newChains.toLongArray();
            newChains.clear();
            java.util.Arrays.sort(added);
            for (long pos : added) {
                KineticChain.align(world, pos);
            }
        }
        if (!dirty.isEmpty()) {
            long[] pending = dirty.toLongArray();
            dirty.clear();
            LongOpenHashSet solved = new LongOpenHashSet();
            for (long pos : pending) {
                if (!solved.contains(pos)) {
                    solve(pos, solved);
                }
            }
            for (long pos : openEnds) {
                Part part = read(pos);
                Node node = nodes.get(pos);
                if (part != null && part.open() && node != null) {
                    send(pos, part, node, true);
                }
            }
            openEnds.clear();
        }
        moveGauges();
        endPlaying();
        forgetUnloaded();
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

    /** Shows each block that's done playing an animation of its own as its network turns it again. */
    private void endPlaying() {
        if (playing.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        LongArrayList done = new LongArrayList();
        for (Long2LongMap.Entry entry : playing.long2LongEntrySet()) {
            if (now - entry.getLongValue() >= 0) {
                done.add(entry.getLongKey());
            }
        }
        for (int i = 0; i < done.size(); i++) {
            long pos = done.getLong(i);
            playing.remove(pos);
            Node node = nodes.get(pos);
            Part part = node == null ? null : read(pos);
            if (part != null) {
                send(pos, part, node, true);
            }
        }
    }

    /** Forget a live display, keeping just the solved connection while a neighbour can still use it. */
    private void retire(long pos) {
        Node old = nodes.get(pos);
        if (old != null) unloaded.put(pos, old.network());
        drop(pos);
    }

    private boolean hasLiveMember(Network network) {
        var blocks = network.blocks();
        for (int i = 0; i < blocks.size(); i++) {
            var node = nodes.get(blocks.getLong(i));
            if (node != null && node.network() == network) return true;
        }
        return false;
    }

    private void forgetUnloaded() {
        if (parked.isEmpty() && unloaded.isEmpty()) return;
        long now = System.nanoTime();
        if (now - parkedCheckedAt < PARKED_CHECK_NANOS) return;
        parkedCheckedAt = now;
        for (LongIterator it = parked.iterator(); it.hasNext(); ) {
            long pos = it.nextLong();
            if (Blocks.sectionRef(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) == null) {
                retire(pos);
                it.remove();
            }
        }
        var active = new IdentityHashMap<Network, Boolean>();
        for (var it = unloaded.long2ObjectEntrySet().fastIterator(); it.hasNext(); ) {
            var entry = it.next();
            long pos = entry.getLongKey();
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            if (Blocks.sectionRef(world, x, y, z) != null) {
                // A section can come back with air where the missing endpoint used to be.
                it.remove();
                markDirtyAround(x, y, z);
            } else if (!active.computeIfAbsent(entry.getValue(), this::hasLiveMember)) {
                it.remove();
            }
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
            if (part != null) {
                send(pos, part, node, false);
            }
        }
    }

    /**
     * Sends a block its angle, and a gauge its needle's reading, and a block at a stroke how far it
     * has got with it: with its direction and speed too if {@code full}.
     */
    private void send(long pos, Part part, Node node, boolean full) {
        if (playing.containsKey(pos)) {
            if (System.nanoTime() - playing.get(pos) < 0) {
                return; // it shows a move of its own for now
            }
            playing.remove(pos);
        }
        int x = BlockPos.x(pos);
        int y = BlockPos.y(pos);
        int z = BlockPos.z(pos);
        if (BlockFrames.of(world).frame(x, y, z) >= 0) {
            // A held mechanism owns its pose while connected, including after a chunk resend.
            return;
        }
        Direction front = part.front();
        String variant = part.variant();
        if (part.open()) {
            // A clutch has no drive of its own while open. Its plates follow the shafts
            // beside them, without letting either source or its load cross the gap.
            Node a = shaftEnd(pos, front, front);
            Node b = shaftEnd(pos, front.opposite(), front);
            if (a != null) {
                node = a;
                if (b != null) {
                    variant += Math.signum(a.speed()) == Math.signum(b.speed()) ? "Both" : "Opposed";
                }
            } else if (b != null) {
                node = b;
                variant += "Back";
            }
        }
        int level = node.isGauge() ? shown.get(pos) : 0;
        double seconds = KineticAnimation.seconds();
        Striker striker = strikers.get(pos);
        double stroke = striker == null ? -1 : striker.turns(node.speed(), seconds);
        Dipper dipper = dippers.get(pos);
        KineticAnimation.Pose pose = dipper == null
            ? new KineticAnimation.Pose(level, stroke, null, 0)
            : new KineticAnimation.Pose(level, stroke, dipper.where, dipper.turns(node.speed(), seconds));
        boolean sent = full
            ? KineticAnimation.apply(world, x, y, z, front, node, pose, variant, part.chain() != null)
            : KineticAnimation.refresh(world, x, y, z, front, node, pose);
        if (sent && BlockAnimations.afterChange(world, x, y, z)) {
            // The game had started its count of the section's changes again, and setting it past
            // the old one dropped the angle just set: set it again.
            KineticAnimation.refresh(world, x, y, z, front, node, pose);
            BlockAnimations.afterChange(world, x, y, z);
        }
        if (sent) {
            angleSends++;
            if (node.isGauge()) {
                gaugeSentAt.put(pos, System.nanoTime());
            }
            if (striker != null) {
                striker.sentAt = System.nanoTime();
            }
            if (dipper != null) {
                dipper.sentAt = System.nanoTime();
            }
        }
    }

    /**
     * Moves each gauge's needle a step toward its reading: a reading a tick, two while it's far off,
     * so it swings across its whole dial in about a second. A turning gauge is also sent its angle
     * again before the game plays on out of its reading's stretch of the animation.
     */
    private void moveGauges() {
        if (shown.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        LongArrayList gone = null;
        for (Long2IntMap.Entry entry : shown.long2IntEntrySet()) {
            long pos = entry.getLongKey();
            Node node = nodes.get(pos);
            if (node == null || !node.isGauge()) {
                if (gone == null) {
                    gone = new LongArrayList();
                }
                gone.add(pos);
                continue;
            }
            int level = entry.getIntValue();
            int target = node.reading();
            boolean due;
            if (level != target) {
                int step = Math.abs(target - level) >= 8 ? 2 : 1;
                entry.setValue(level + Integer.signum(target - level) * step);
                due = true;
            } else {
                due = node.isTurning() && now - gaugeSentAt.get(pos) > keepAlive(node.speed(), KineticAnimation.GAUGE_TURNS);
            }
            if (due) {
                Part part = read(pos);
                if (part != null) {
                    send(pos, part, node, false);
                }
            }
        }
        if (gone != null) {
            for (int i = 0; i < gone.size(); i++) {
                shown.remove(gone.getLong(i));
                gaugeSentAt.remove(gone.getLong(i));
            }
        }
    }

    /**
     * How long a block turning at {@code speed} RPM can go without its angle, in nanoseconds, when
     * the game is to play {@code turns} turns of its animation and no more: half of them, which
     * leaves the other half as room for a late tick.
     */
    private static long keepAlive(float speed, int turns) {
        double turnsPerSecond = Math.abs(speed) / 60.0;
        return (long) (turns / 2.0 / turnsPerSecond * 1.0e9);
    }

    /** A network whose angles are to be sent again at {@code at}, on {@link System#nanoTime}. */
    private record Resend(long at, Network network) {}

    /**
     * What the solver needs to know about one block.
     *
     * @param front which way its axis points out of its front
     * @param side where its model's +X points, for a gearbox; null for the rest
     * @param speed RPM it drives its network at about its front, if it's a source; else 0
     * @param rotation how it's placed
     * @param shifted whether its clutch is open or its gearshift is reversing
     * @param axles which ends of a gear can transmit rotation along its axis
     * @param chain the axis and current ratio of the two side sprockets, or null for other blocks
     */
    record Part(String asset, float factor, KineticBlock block, Direction front, @Nullable Direction side, float speed, float capacity, float impact,
                        RotationTuple rotation, boolean shifted, KineticControl control, GearAxles axles, String fitting,
                        @Nullable KineticChain.Drive chain, KineticSpans.Links spans) {
        boolean open() {
            return shifted && shape() == KineticShape.CLUTCH || shape() == KineticShape.SEQUENCER && control.setting() == 0;
        }

        boolean drivesCrank(Direction face, Part shaft) {
            return block.crank() && front == face && shaft.block.crankshaft() && shaft.axis() != axis();
        }

        boolean output(Direction face) {
            return shape() == KineticShape.SEQUENCER && (face == front) != control.frontInput();
        }

        String variant() {
            if (chain != null) {
                return chain.variant();
            }
            if (shape() != KineticShape.SEQUENCER) {
                return !fitting.isEmpty() ? fitting + axles.variant() : shifted ? "Shifted" : axles.variant();
            }
            return switch (control.setting()) {
                case 1 -> "";
                case 0 -> "Idle";
                default -> (control.frontInput() ? "Front" : "Back") + switch (control.setting()) {
                    case 2 -> "Fast";
                    case -2 -> "FastReturn";
                    default -> "Return";
                };
            };
        }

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
        return read(pos, null);
    }

    @Nullable
    private Part read(long pos, @Nullable DriveArchive.Member saved) {
        int x = BlockPos.x(pos);
        int y = BlockPos.y(pos);
        int z = BlockPos.z(pos);
        BlockType type = saved == null ? Blocks.type(world, x, y, z) : BlockType.getAssetMap().getAsset(saved.block);
        KineticBlock block = KineticBlock.of(type);
        if (block == null) return null;
        RotationTuple rotation = saved == null ? Blocks.rotation(world, x, y, z) : RotationTuple.get(saved.rotation);
        block = block.drive(rotation);
        Direction front = block.front(rotation);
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
        var rules = DriveRules.current();
        String id = Blocks.withoutState(type).getId();
        float factor = 1;
        if (KineticSource.hasOwnSpeed(type)) {
            if (saved != null) {
                speed = Math.clamp(saved.speed, -rules.maxRpm(), rules.maxRpm());
                factor = saved.factor;
            } else {
                var source = KineticSource.read(world, x, y, z);
                speed = source == null ? 0 : source.speed();
                if (source != null) factor = source.factor();
            }
        }
        float capacity = rules.capacity(id, block.capacity()) * factor * Math.abs(speed);
        KineticControl control = saved == null ? KineticControl.read(block.shape(), world, x, y, z) : saved.control;
        if (saved != null && Math.abs(control.setting()) > (block.shape() == KineticShape.SEQUENCER ? 2 : rules.maxRpm()))
            control = KineticControl.OFF;
        GearAxles axles = block.shape().isGear() ? GearAxles.of(type) : GearAxles.FIXED;
        KineticChain.Drive chain = null;
        if (block.shape().isChain())
            chain = saved == null ? KineticChain.read(world, x, y, z, block.shape(), rotation) : saved.chain;
        return new Part(type.getId(), factor, block, front, side, speed, capacity, rules.impact(id, block.impact()),
            rotation, block.shape().switchable() && isShifted(type), control, axles,
            GearAxles.fitting(type), chain, saved == null ? KineticSpans.read(type, world, x, y, z) : saved.links());
    }

    /** A neighbour's turn expressed about the clutch's front, including a gearbox's side ratio. */
    @Nullable
    private Node shaftEnd(long pos, Direction toward, Direction front) {
        long other = BlockPos.offset(pos, toward);
        Node node = nodes.get(other);
        if (node == null || !node.isTurning()) {
            return null;
        }
        Part part = read(other);
        Direction face = toward.opposite();
        if (part == null || !connectsThrough(part, face)) {
            return null;
        }
        float sign = part.ownSign() * faceFactor(part, face) * front.sign();
        return new Node(node.speed() * sign, node.network(), node.rest(), node.ratio() * sign, -1,
            node.stress(), node.capacity());
    }

    /** RPM arriving at the chosen end from a neighbouring shaft, viewed along the block's front. */
    public float endSpeed(int x, int y, int z, boolean atFront) {
        long pos = BlockPos.pack(x, y, z);
        Part part = read(pos);
        return part == null ? 0 : endSpeed(pos, atFront ? part.front() : part.front().opposite(), part.front());
    }

    /** RPM of one end of an open clutch, viewed along its front. */
    float endSpeed(long pos, Direction toward, Direction front) {
        Node end = shaftEnd(pos, toward, front);
        return end == null ? 0 : end.speed();
    }

    /** Only a crosswise horizontal large cog fits the channel in the controller below. */
    public static boolean couples(KineticShape lower, @Nullable Direction shaft, KineticShape upper, @Nullable Direction cog) {
        return lower == KineticShape.CONTROLLER && upper == KineticShape.LARGE_COG
            && shaft != null && cog != null && shaft.dy == 0 && cog.dy == 0 && shaft.axis() != cog.axis();
    }

    /** Whether a part connects through the given face of its block, as a shaft would. */
    private static boolean connectsThrough(Part part, Direction face) {
        return !part.open() && part.axles().allows(face == part.front())
            && connectsThrough(part.shape(), part.front(), face);
    }

    /** Whether a block of this shape, its front toward {@code front}, connects through {@code face}. */
    static boolean connectsThrough(KineticShape shape, Direction front, Direction face) {
        return switch (shape) {
            case FACE, FACE_COG -> face == front;
            case BACK, BACK_COG -> face == front.opposite();
            case GEARBOX -> face.axis() != front.axis();
            case NONE -> false;
            default -> face.axis() == front.axis();
        };
    }

    /**
     * How fast what a part drives through this face turns, about the world's positive axis, per
     * unit of the part's own turn. A shifted gearshift has opposite signs on its two ends, so
     * the ratio is -1 whichever end is driven. Looking at each of a gearbox's sides from
     * outside, the two its model's X axis points through turn the way its own turn says and the
     * other two the other way; seen along the world's positive axis instead, a side facing down its
     * axis flips.
     */
    private static float faceFactor(Part part, Direction face) {
        if (part.output(face)) {
            return part.control().setting();
        }
        if (part.shape() == KineticShape.GEARSHIFT && part.shifted() && face != part.front()) {
            return -1;
        }
        if (part.shape() != KineticShape.GEARBOX) {
            return 1;
        }
        return face.axis() == part.side().axis() ? face.sign() : -face.sign();
    }

    /** Whether a part's linked to the block at this offset from it. */
    private static boolean linksTo(Part part, int dx, int dy, int dz) {
        for (Vector3i link : part.block().links()) {
            if (Blocks.rotate(part.rotation(), link.x, link.y, link.z).equals(dx, dy, dz)) {
                return true;
            }
        }
        return false;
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

    /** The drive inputs of a block whose position and rotation are local to one rigid body. */
    public record MountedPart(long position, String block, int rotation, @Nullable KineticSource source) {}

    /** Solve isolated machinery with exactly the same gears, limits and loads as a fixed installation.
     * No part of the walk may consult the terrain, loaded networks or their unloaded neighbours. */
    public Long2FloatMap mountedDrive(Iterable<MountedPart> blocks) {
        var local = new Long2ObjectLinkedOpenHashMap<Part>();
        for (var block : blocks) {
            var state = new DriveArchive.Member();
            state.block = block.block;
            state.rotation = block.rotation;
            if (block.source != null) {
                state.speed = block.source.speed();
                state.factor = block.source.factor();
            }
            if (!state.valid()) return Long2FloatMaps.EMPTY_MAP;
            var part = read(block.position, state);
            if (part == null || local.put(block.position, part) != null) return Long2FloatMaps.EMPTY_MAP;
        }
        var speeds = new Long2FloatOpenHashMap();
        for (long start : local.keySet()) {
            if (speeds.containsKey(start)) continue;
            var walk = new Walk(start, local.get(start), local);
            walk.run();
            var result = evaluate(walk);
            if (result.status == Status.TOO_LARGE) return Long2FloatMaps.EMPTY_MAP;
            for (long pos : walk.order) speeds.put(pos, result.status == Status.RUNNING
                ? result.rpm * walk.ratios.get(pos) * walk.parts.get(pos).ownSign() : 0);
        }
        return speeds;
    }

    private record Drive(float rpm, float stress, float capacity, Status status, long firstTooFast) {}

    private static Drive evaluate(Walk walk) {
        var order = walk.order;
        float rootSpeed = walk.drive();
        boolean anySource = rootSpeed != 0;
        boolean jammed = walk.jammed;

        float capacity = 0;
        float stress = 0;
        boolean tooFast = false;
        long firstTooFast = 0;
        if (anySource) {
            for (int i = 0; i < order.size(); i++) {
                long pos = order.getLong(i);
                Part part = walk.parts.get(pos);
                float rpm = Math.abs(rootSpeed * walk.ratios.get(pos));
                if (!tooFast && rpm > KineticSource.maxSpeed() * (1 + EPSILON)) {
                    firstTooFast = pos;
                    tooFast = true;
                }
                // A source carries stress for the speed it's set to, even if a faster one drives it.
                capacity += part.capacity();
                stress += part.impact() * rpm;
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
        return new Drive(rootSpeed, stress, capacity, status, firstTooFast);
    }

    private void solve(long start, LongOpenHashSet solved) {
        solved.add(start);
        Part first = read(start);
        if (first == null) {
            if (Blocks.sectionRef(world, BlockPos.x(start), BlockPos.y(start), BlockPos.z(start)) == null) {
                retire(start);
            } else {
                unloaded.remove(start);
                DriveArchive.of(world).forget(start);
                drop(start);
            }
            return;
        }
        solves++;
        Walk walk = new Walk(start, first);
        walk.run();
        LongArrayList order = walk.order;

        var result = evaluate(walk);
        float rootSpeed = result.rpm;
        Status status = result.status;
        boolean turning = status == Status.RUNNING;
        LongOpenHashSet flipped = walk.flips();
        double seconds = KineticAnimation.seconds();
        double drive = carriedDrive(walk, flipped, seconds, 0, order.size());
        Network network = new Network(status, result.stress, result.capacity, LongLists.unmodifiable(order),
            drive, seconds, turning ? rootSpeed / 60.0 : 0, result.firstTooFast, walk.parts);
        int stressReading = KineticAnimation.stressLevel(network);
        var archive = DriveArchive.of(world);
        boolean spanning = DriveArchive.crossesSections(order);

        // Every block is sent its angle at this one moment, the unchanged ones too: each player's
        // game plays a block on from the last angle it was sent, on a clock that can fall behind
        // ours, and the blocks already turning must meet the new ones where our clock says.
        int groupIndex = 0;
        double phase = 0;
        for (int i = 0; i < order.size(); i++) {
            // A variable transmission couples speeds without locking the two shaft angles.
            // Carry each side's angle through a reversal, restart or change of target RPM.
            if (walk.groups != null && groupIndex < walk.groups.size() && walk.groups.get(groupIndex).start == i) {
                Walk.Group group = walk.groups.get(groupIndex++);
                phase = carriedDrive(walk, flipped, seconds, group.start, group.end) - drive;
            }
            long pos = order.getLong(i);
            solved.add(pos);
            if (walk.remembered != null && walk.remembered.contains(pos)) {
                // No block entity, animation, effects, machine tick or chunk load for a missing member.
                unloaded.put(pos, network);
                drop(pos);
                continue;
            }
            unloaded.remove(pos);
            Part part = walk.parts.get(pos);
            if (spanning) archive.remember(pos, part);
            else archive.forget(pos);
            float speed = turning ? rootSpeed * walk.ratios.get(pos) * part.ownSign() : 0;
            if (speed == 0) {
                speed = 0; // no negative zero
            }
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            double ratio = walk.ratios.get(pos) * part.ownSign();
            double rest = rest(pos, part, walk, flipped) + phase * ratio * part.front().sign();
            int reading = switch (part.block().gauge()) {
                case NONE -> -1;
                case SPEED -> KineticAnimation.gaugeLevel(speed);
                case STRESS -> stressReading;
            };
            Node node = new Node(speed, network, rest, ratio, reading,
                part.impact() * Math.abs(rootSpeed * walk.ratios.get(pos)),
                rootSpeed != 0 ? part.capacity() : 0);
            Node old = nodes.put(pos, node);
            if (old == null || Math.abs(old.speed() - speed) > EPSILON || old.network().status() != status) {
                for (var listener : LISTENERS) listener.changed(world, pos, part.front(), old, node);
            }
            if (node.isGauge() && !shown.containsKey(pos)) {
                shown.put(pos, 0); // A new gauge's needle rises from the bottom of its scale.
            }
            if (part.block().stroke() > 0) {
                strikers.computeIfAbsent(pos, p -> new Striker(part.block().stroke()));
            }
            if (part.block().dip() > 0) {
                dippers.computeIfAbsent(pos, p -> new Dipper(part.block().dip()));
            }
            boolean changed = fresh.remove(pos)
                || old == null
                || Math.abs(old.speed() - speed) > EPSILON
                || old.rest() != rest;
            if (part.open()) {
                openEnds.add(pos);
            } else {
                send(pos, part, node, changed);
            }
        }
        long now = System.nanoTime();
        for (long after : RESEND_AFTER) {
            resends.add(new Resend(now + after, network));
        }
    }

    /**
     * The block's angle when its network's drive stands at 0, as {@link Node#rest} says. A carried
     * block's is its carrier's, less the angle it picked it up at, so it stands where it was built
     * when its carrier stands there; one that nothing carries rests at 0, where it was built.
     */
    private double rest(long pos, Part part, Walk walk, LongOpenHashSet flipped) {
        if (!part.block().carried()) {
            return restOf(pos, part, flipped);
        }
        long by = carriers.containsKey(pos) ? carriers.get(pos) : pos;
        Carry carry = by == pos ? null : carries.get(by);
        Part carrier = carry == null ? null : walk.parts.get(by);
        return carrier == null ? 0 : restOf(by, carrier, flipped) - carry.pickup();
    }

    /** The angle a block that carries nothing and isn't carried rests at, as {@link Node#rest} says. */
    private static double restOf(long pos, Part part, LongOpenHashSet flipped) {
        if (!part.block().links().isEmpty()) {
            return 0; // A belt runs on from each block to the next, so they all rest alike.
        }
        boolean offset = KineticAnimation.restsOffset(part.axis(), BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))
            != flipped.contains(pos);
        return offset ? KineticAnimation.halfTooth(part.block().teeth()) : 0;
    }

    /**
     * Where a network just walked starts its drive, so that it carries on from the one it replaces:
     * the drive that leaves the first of its blocks that was already shown at the angle it shows,
     * so neither it nor anything turning with it jumps. Blocks that come from other networks take
     * up this one's angle; a network of new blocks starts from 0.
     */
    private double carriedDrive(Walk walk, LongOpenHashSet flipped, double now, int start, int end) {
        LongArrayList order = walk.order;
        for (int i = start; i < end; i++) {
            long pos = order.getLong(i);
            Node old = nodes.get(pos);
            if (old == null) {
                continue;
            }
            Part part = walk.parts.get(pos);
            if (part.block().carried() && !carriers.containsKey(pos)) {
                continue; // put down: it stands as it was built, at whatever angle it was carried
            }
            double ratio = walk.ratios.get(pos) * part.ownSign();
            if (ratio == 0) {
                continue;
            }
            double sign = part.front().sign();
            double was = old.rest() * sign + old.ratio() * old.network().drive(now);
            return (was - rest(pos, part, walk, flipped) * sign) / ratio;
        }
        return 0;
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
        private LongOpenHashSet remembered;
        /** Large cogs meshed at right angles, each with its partners. */
        private final Long2ObjectOpenHashMap<LongArrayList> rightAngles = new Long2ObjectOpenHashMap<>();
        /** Large cogs meshed with a small cog, which needs them at their usual rest angle. */
        private final LongOpenHashSet heldBySmall = new LongOpenHashSet();
        boolean jammed;
        boolean tooLarge;

        // Fixed gearing on either side of a variable drive is solved independently. Only the
        // two ends need a lookup. Normal shaft networks allocate none of these extra tables.
        private record Outlet(long here, long across, int target, float multiplier) {}
        private static final class Group {
            int start;
            int end;
            float rpm;
            final ArrayList<Outlet> outlets = new ArrayList<>();
        }
        private Long2ObjectOpenHashMap<Group> ends;
        private ArrayList<Group> groups;
        private LongArrayList pending;
        private Group group;

        @Nullable private final Long2ObjectMap<Part> mounted;

        Walk(long start, Part first) {
            this(start, first, null);
        }

        Walk(long start, Part first, @Nullable Long2ObjectMap<Part> mounted) {
            this.mounted = mounted;
            parts.put(start, first);
            ratios.put(start, 1);
            order.add(start);
            queue.enqueue(start);
        }

        void run() {
            int next = 0;
            while (!tooLarge) {
                int start = order.size() - 1;
                followGears();
                if (group == null) {
                    return;
                }
                group.start = start;
                group.end = order.size();
                groups.add(group);
                while (next < pending.size() && parts.containsKey(pending.getLong(next))) {
                    next++;
                }
                if (next == pending.size()) {
                    return;
                }
                long pos = pending.getLong(next++);
                group = new Group();
                reach(pos, partAt(pos), 1);
            }
        }

        /** The fastest source in a run of fixed gearing drives it. Opposing sources jam. */
        private float source(int start, int end) {
            float rpm = 0;
            for (int i = start; i < end; i++) {
                long pos = order.getLong(i);
                Part part = parts.get(pos);
                if (part.speed() == 0) {
                    continue;
                }
                float wanted = part.speed() * part.ownSign() / ratios.get(pos);
                if (rpm != 0 && Math.signum(wanted) != Math.signum(rpm)) {
                    jammed = true;
                }
                if (Math.abs(wanted) > Math.abs(rpm)) {
                    rpm = wanted;
                }
            }
            return rpm;
        }

        /**
         * Start at actual sources, then drive across each regulator towards the unpowered side.
         * Finally express every speed relative to one drive for shared stress and animation.
         */
        float drive() {
            if (ends == null || tooLarge) {
                return source(0, order.size());
            }
            ArrayList<Group> driven = new ArrayList<>();
            for (Group g : groups) {
                g.rpm = source(g.start, g.end);
                if (g.rpm != 0) {
                    driven.add(g);
                }
            }
            if (driven.isEmpty()) {
                return 0;
            }
            float root = driven.getFirst().rpm;
            for (int i = 0; i < driven.size(); i++) {
                Group from = driven.get(i);
                for (Outlet outlet : from.outlets) {
                    Group to = ends.get(outlet.across());
                    float input = from.rpm * ratios.get(outlet.here());
                    float target = outlet.multiplier() == 0 ? outlet.target() : input * outlet.multiplier();
                    if (to.rpm == 0) {
                        to.rpm = target / ratios.get(outlet.across());
                        driven.add(to);
                    } else if (Math.abs(to.rpm * ratios.get(outlet.across()) - target) > EPSILON
                            && (outlet.multiplier() != 0 || Math.abs(input - target) > EPSILON)) {
                        jammed = true; // A second path bypasses the regulator at a conflicting speed.
                    }
                }
            }
            for (Group g : driven) {
                for (int i = g.start; i < g.end; i++) {
                    long pos = order.getLong(i);
                    ratios.put(pos, ratios.get(pos) * (g.rpm / root));
                }
            }
            return root;
        }

        private void outlet(long pos, long next, int target, float multiplier) {
            if (target == 0 && multiplier == 0) {
                return;
            }
            if (ends == null) {
                ends = new Long2ObjectOpenHashMap<>();
                groups = new ArrayList<>();
                pending = new LongArrayList();
                group = new Group();
            }
            ends.put(pos, group);
            group.outlets.add(new Outlet(pos, next, target, multiplier));
            pending.add(next);
        }

        private void followGears() {
            while (!queue.isEmpty() && !tooLarge) {
                long pos = queue.dequeueLong();
                Part part = parts.get(pos);
                float ratio = ratios.get(pos);
                if (part.open()) {
                    continue;
                }
                for (Direction face : Direction.ALL) {
                    long next = BlockPos.offset(pos, face);
                    Part other = partAt(next);
                    if (other == null) {
                        continue;
                    }
                    if (other.open() && face.axis() == other.axis() && connectsThrough(part, face)) {
                        openEnds.add(next);
                        continue;
                    }
                    float link;
                    if (connectsThrough(part, face) && connectsThrough(other, face.opposite())) {
                        link = faceFactor(part, face) / faceFactor(other, face.opposite());
                        if (part.output(face) || other.output(face.opposite())) {
                            outlet(pos, next, 0, link);
                            continue;
                        }
                    } else if (part.drivesCrank(face, other) || other.drivesCrank(face.opposite(), part)) {
                        // One crank revolution per shaft revolution, independent of the traversal direction.
                        link = 1;
                    } else if (part.chain() != null && other.chain() != null && part.axis() == other.axis()
                        && face.axis() != part.axis() && part.chain().axis() == face.axis() && other.chain().axis() == face.axis()) {
                        // The same moving chain passes both sprockets. Through shafts remain 1:1.
                        link = (float) part.chain().teeth() / other.chain().teeth();
                        if (part.shape() == KineticShape.ADJUSTABLE_CHAIN || other.shape() == KineticShape.ADJUSTABLE_CHAIN) {
                            // As the ratio changes, keep each shaft at the angle it had already reached.
                            outlet(pos, next, 0, link);
                            continue;
                        }
                    } else if (face == Direction.UP && couples(part.shape(), part.front(), other.shape(), other.front())) {
                        outlet(pos, next, part.control().setting(), 0);
                        continue;
                    } else if (face == Direction.DOWN && couples(other.shape(), other.front(), part.shape(), part.front())) {
                        outlet(pos, next, other.control().setting(), 0);
                        continue;
                    } else if (part.shape().isSmallGear() && other.shape().isSmallGear()
                        && face.axis() != part.axis() && other.axis() == part.axis()) {
                        link = -1; // Cogs side by side turn opposite ways.
                    } else {
                        continue;
                    }
                    reach(next, other, ratio * link);
                }
                for (Vector3i link : part.block().links()) {
                    Vector3i d = Blocks.rotate(part.rotation(), link.x, link.y, link.z);
                    long next = BlockPos.offset(pos, d.x, d.y, d.z);
                    Part other = partAt(next);
                    if (other != null && other.axis() == part.axis() && linksTo(other, -d.x, -d.y, -d.z)) {
                        reach(next, other, ratio);
                    }
                }
                for (int i = 0; i < part.spans().peers().size(); i++) {
                    long next = part.spans().peers().getLong(i);
                    Part other = partAt(next);
                    if (other != null && part.spans().accepts(other.spans(), other.axis() == part.axis())
                            && other.spans().peers().contains(pos)) {
                        reach(next, other, ratio);
                    }
                }
                // What it carries round its axis, and what carries it: each turns as the other
                // does about the world's axis, the same one.
                Carry carry = carries.get(pos);
                if (carry != null) {
                    for (long next : carry.blocks()) {
                        Part other = partAt(next);
                        if (other != null && carriesAsBuilt(pos, part, next, other)) {
                            reach(next, other, ratio);
                        }
                    }
                }
                if (carriers.containsKey(pos)) {
                    long next = carriers.get(pos);
                    Part other = partAt(next);
                    if (other != null && carriesAsBuilt(next, other, pos, part)) {
                        reach(next, other, ratio);
                    }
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
                    if (part.shape().isSmallGear() != other.shape().isSmallGear()) {
                        heldBySmall.add(other.shape().isSmallGear() ? pos : next);
                    } else {
                        rightAngles.computeIfAbsent(pos, k -> new LongArrayList()).add(next);
                    }
                    reach(next, other, ratio * link);
                }
            }
        }

        @Nullable
        private Part partAt(long pos) {
            if (mounted != null) return mounted.get(pos);
            Part part = parts.get(pos);
            if (part != null) {
                return part;
            }
            if (seen.containsKey(pos)) {
                return seen.get(pos);
            }
            part = read(pos);
            if (part == null) {
                var node = nodes.get(pos);
                var prior = node == null ? unloaded.get(pos) : node.network();
                if (Blocks.sectionRef(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) == null) {
                    if (prior != null) part = prior.parts.get(pos);
                    if (part == null) {
                        var saved = DriveArchive.of(world).get(pos);
                        if (saved != null) part = read(pos, saved);
                    }
                    if (part != null) {
                        if (remembered == null) remembered = new LongOpenHashSet();
                        remembered.add(pos);
                    }
                }
            }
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
            if (DriveRules.current().overLimit(order.size() + 1)) {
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
