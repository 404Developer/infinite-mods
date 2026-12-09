package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * The rotation networks of one world. Blocks that change mark themselves dirty; once a tick every
 * network touching a dirty block is worked out again from scratch: which blocks connect, how fast
 * each turns, and whether its sources can carry the load. Runs on the world's thread.
 */
public final class KineticNetworks {
    /** Networks bigger than this stop instead of being solved, to keep a tick cheap. */
    public static final int MAX_NETWORK_SIZE = 4096;

    private static final float EPSILON = 1.0e-4f;
    private static final Map<World, KineticNetworks> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());

    private final World world;
    private final LongOpenHashSet dirty = new LongOpenHashSet();
    private final Long2ObjectOpenHashMap<Node> nodes = new Long2ObjectOpenHashMap<>();
    private long solves;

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
        /** It has more than {@link #MAX_NETWORK_SIZE} blocks. */
        TOO_LARGE
    }

    /** A solved network, shared by all its blocks. */
    public record Network(Status status, int size, float stress, float capacity) {}

    /**
     * A solved block: its speed in RPM about its own axis (positive is counterclockwise looking at
     * its front), and the network it belongs to.
     */
    public record Node(float speed, Network network) {
        public boolean isTurning() {
            return speed != 0;
        }
    }

    /** Marks a block as changed, so its network is solved again next tick. */
    public void markDirty(int x, int y, int z) {
        dirty.add(BlockPos.pack(x, y, z));
    }

    /** Marks a block and its six neighbours as changed. */
    public void markDirtyAround(int x, int y, int z) {
        markDirty(x, y, z);
        for (Direction d : Direction.ALL) {
            markDirty(x + d.dx, y + d.dy, z + d.dz);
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

    /** Solves every network with a dirty block. Called once per tick. */
    void tick() {
        if (dirty.isEmpty()) {
            return;
        }
        long[] pending = dirty.toLongArray();
        dirty.clear();
        LongOpenHashSet solved = new LongOpenHashSet();
        for (long pos : pending) {
            if (!solved.contains(pos)) {
                solve(pos, solved);
            }
        }
    }

    /** What the solver needs to know about one block. */
    private record Part(KineticBlock block, Direction front) {}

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
        Vector3i up = Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0);
        Direction front = Direction.of(up);
        return front == null ? null : new Part(block, front);
    }

    /** Whether a part connects through the given face of its block. */
    private static boolean connectsThrough(Part part, Direction face) {
        if (face == part.front) {
            return part.block.shape().connectsAt(true);
        }
        if (face == part.front.opposite()) {
            return part.block.shape().connectsAt(false);
        }
        return false;
    }

    private void solve(long start, LongOpenHashSet solved) {
        solved.add(start);
        Part first = read(start);
        if (first == null) {
            nodes.remove(start);
            return;
        }
        solves++;

        // Walk the network. ratio[p] is how fast p turns about the +world axis per unit of the start's turn.
        Long2ObjectOpenHashMap<Part> parts = new Long2ObjectOpenHashMap<>();
        Long2ObjectOpenHashMap<float[]> ratios = new Long2ObjectOpenHashMap<>();
        LongArrayList order = new LongArrayList();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        parts.put(start, first);
        ratios.put(start, new float[] {1});
        order.add(start);
        queue.enqueue(start);
        boolean jammed = false;
        boolean tooLarge = false;

        while (!queue.isEmpty() && !tooLarge) {
            long pos = queue.dequeueLong();
            Part part = parts.get(pos);
            float ratio = ratios.get(pos)[0];
            for (Direction face : Direction.ALL) {
                boolean alongAxis = face.axis() == part.front.axis();
                float link;
                if (alongAxis) {
                    if (!connectsThrough(part, face)) {
                        continue;
                    }
                    link = 1; // A shaft passes its turn straight on.
                } else if (part.block.shape() == KineticShape.COG) {
                    link = -1; // Meshed cogs turn opposite ways.
                } else {
                    continue;
                }
                long next = BlockPos.offset(pos, face);
                Part other = parts.get(next);
                if (other == null) {
                    other = read(next);
                    if (other == null) {
                        continue;
                    }
                }
                boolean linked = alongAxis
                    ? connectsThrough(other, face.opposite())
                    : other.block.shape() == KineticShape.COG && other.front.axis() == part.front.axis();
                if (!linked) {
                    continue;
                }
                float expected = ratio * link;
                float[] known = ratios.get(next);
                if (known != null) {
                    if (Math.abs(known[0] - expected) > EPSILON) {
                        jammed = true;
                    }
                    continue;
                }
                if (order.size() >= MAX_NETWORK_SIZE) {
                    tooLarge = true;
                    break;
                }
                parts.put(next, other);
                ratios.put(next, new float[] {expected});
                order.add(next);
                queue.enqueue(next);
            }
        }

        // Find the speed of the start block about its world axis, from the sources.
        float rootSpeed = 0;
        boolean anySource = false;
        for (int i = 0; i < order.size(); i++) {
            long pos = order.getLong(i);
            Part part = parts.get(pos);
            if (!part.block.isSource()) {
                continue;
            }
            float wanted = part.block.speed() * part.front.sign() / ratios.get(pos)[0];
            if (anySource && Math.signum(wanted) != Math.signum(rootSpeed)) {
                jammed = true;
            }
            if (!anySource || Math.abs(wanted) > Math.abs(rootSpeed)) {
                rootSpeed = wanted;
            }
            anySource = true;
        }

        float capacity = 0;
        float stress = 0;
        if (anySource) {
            for (int i = 0; i < order.size(); i++) {
                long pos = order.getLong(i);
                Part part = parts.get(pos);
                float rpm = Math.abs(rootSpeed * ratios.get(pos)[0]);
                if (part.block.isSource()) {
                    capacity += part.block.capacity() * rpm;
                }
                stress += part.block.impact() * rpm;
            }
        }

        Status status;
        if (tooLarge) {
            status = Status.TOO_LARGE;
        } else if (jammed) {
            status = Status.JAMMED;
        } else if (!anySource) {
            status = Status.IDLE;
        } else if (stress > capacity + EPSILON) {
            status = Status.OVERSTRESSED;
        } else {
            status = Status.RUNNING;
        }
        boolean turning = status == Status.RUNNING;
        Network network = new Network(status, order.size(), stress, capacity);

        for (int i = 0; i < order.size(); i++) {
            long pos = order.getLong(i);
            solved.add(pos);
            Part part = parts.get(pos);
            float speed = turning ? rootSpeed * ratios.get(pos)[0] * part.front.sign() : 0;
            if (speed == 0) {
                speed = 0; // no negative zero
            }
            Node old = nodes.put(pos, new Node(speed, network));
            if (old == null || Math.abs(old.speed() - speed) > EPSILON) {
                KineticAnimation.apply(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), part.block, speed, old == null);
            }
        }
    }
}
