package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Windmills. A bearing, used, takes up the sails built on the block in front of it, joined side to
 * side on the plane across its axis, and turns, carrying them round: 1 RPM for every
 * {@value #SAILS_PER_RPM} sails, at least 1 and at most {@value #MOST_RPM}, the way a wrench last set
 * it. It needs {@value #LEAST_SAILS} sails at least, all within
 * {@value KineticAnimation#ORBIT_REACH} blocks of its axis. Used again, it stops and puts them down
 * where they were built. A sail broken while it turns is gone from it; with fewer than
 * {@value #LEAST_SAILS} left it stops.
 */
public final class Windmills {
    /** The fewest sails a windmill turns with. */
    public static final int LEAST_SAILS = 8;
    /** Sails for each RPM. */
    public static final int SAILS_PER_RPM = 8;
    /** The fastest a windmill turns, however many sails it has. */
    public static final int MOST_RPM = 16;
    /** How often each windmill counts its sails, in ticks. Windmills take turns. */
    static final int CHECK_EVERY = 20;

    /** What it tells players, in kinetic.lang. */
    private static final String MESSAGES = "kinetic.windmill.";

    private static ComponentType<ChunkStore, Windmill> type;

    private final BlockTracker windmills;

    public Windmills(@Nonnull ComponentType<ChunkStore, Windmill> componentType, @Nonnull BlockTracker windmills) {
        type = componentType;
        this.windmills = windmills;
    }

    /** The windmill's bearing at x, y, z, or null if there's none. */
    @Nullable
    public static Windmill at(@Nonnull World world, int x, int y, int z) {
        return type == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    /**
     * Takes each turning windmill's sails up again once they're all loaded, if its networks have
     * forgotten them (as the world started), and has it count them now and then.
     */
    public void tick(@Nonnull World world) {
        long[] positions = windmills.positions(world);
        if (positions.length == 0) {
            return;
        }
        KineticNetworks networks = KineticNetworks.of(world);
        long tick = world.getTick();
        for (long pos : positions) {
            int x = BlockPos.x(pos);
            int y = BlockPos.y(pos);
            int z = BlockPos.z(pos);
            Windmill mill = at(world, x, y, z);
            if (mill == null || !mill.isTurning()) {
                continue;
            }
            boolean carried = networks.carrying(x, y, z) != null;
            if (carried && Math.floorMod(tick + (pos ^ (pos >>> 32)), CHECK_EVERY) != 0) {
                continue;
            }
            long[] sails = mill.sails(x, y, z);
            if (!loaded(world, sails)) {
                continue;
            }
            if (!carried) {
                networks.carry(x, y, z, sails, !mill.clockwise, mill.pickup);
            }
            int count = networks.carriedCount(x, y, z);
            if (count < LEAST_SAILS) {
                stop(world, x, y, z, mill);
            } else {
                KineticSource.set(world, x, y, z, speed(count, mill.clockwise));
            }
        }
    }

    /**
     * A player uses a windmill's bearing: it takes up its sails and turns, or stops and puts them
     * down. Returns what to tell them, or null for nothing.
     */
    @Nullable
    public static Message use(@Nonnull World world, int x, int y, int z) {
        Windmill mill = at(world, x, y, z);
        if (mill == null) {
            return null;
        }
        if (mill.isTurning()) {
            stop(world, x, y, z, mill);
            return null;
        }
        return start(world, x, y, z, mill);
    }

    /** RPM a windmill with so many sails turns at, counterclockwise from its front unless {@code clockwise}. */
    public static float speed(int sails, boolean clockwise) {
        int rpm = Math.max(1, Math.min(MOST_RPM, sails / SAILS_PER_RPM));
        return clockwise ? -rpm : rpm;
    }

    /** Takes up the sails in front of the bearing and turns; or says why it can't. */
    @Nullable
    private static Message start(World world, int x, int y, int z, Windmill mill) {
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, y, z));
        Direction front = block == null ? null : block.front(Blocks.rotation(world, x, y, z));
        if (front == null) {
            return null;
        }
        Found found = sails(world, x, y, z, front);
        if (found.tooFar()) {
            return Message.translation(MESSAGES + "tooFar").param("reach", KineticAnimation.ORBIT_REACH);
        }
        if (found.sails().length == 0) {
            return Message.translation(MESSAGES + "noSails");
        }
        KineticNetworks networks = KineticNetworks.of(world);
        double pickup = networks.angleNow(x, y, z);
        long[] carried = found.sails().length < LEAST_SAILS ? found.sails() : networks.carry(x, y, z, found.sails(), !mill.clockwise, pickup);
        if (carried.length < LEAST_SAILS) {
            networks.release(x, y, z);
            return Message.translation(MESSAGES + "fewSails").param("sails", carried.length).param("least", LEAST_SAILS);
        }
        mill.setSails(x, y, z, carried);
        mill.pickup = pickup;
        BlockEntities.markChanged(world, x, y, z);
        KineticSource.set(world, x, y, z, speed(carried.length, mill.clockwise));
        return null;
    }

    /** Stops and puts its sails down where they were built. */
    private static void stop(World world, int x, int y, int z, Windmill mill) {
        KineticNetworks.of(world).release(x, y, z);
        mill.sails = new int[0];
        BlockEntities.markChanged(world, x, y, z);
        KineticSource.set(world, x, y, z, 0);
    }

    /**
     * The sails a bearing at x, y, z would take up: the one on the block in front of it, and those
     * joined to it side by side, on the plane across its axis, each facing along it. Too far if any
     * is more than {@link KineticAnimation#ORBIT_REACH} blocks from the axis either way across it.
     */
    private record Found(long[] sails, boolean tooFar) {}

    private static Found sails(World world, int x, int y, int z, Direction front) {
        int axis = front.axis();
        long first = BlockPos.pack(x + front.dx, y + front.dy, z + front.dz);
        if (!isSail(world, first, axis)) {
            return new Found(new long[0], false);
        }
        LongArrayList found = new LongArrayList();
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        seen.add(first);
        found.add(first);
        queue.enqueue(first);
        boolean tooFar = false;
        while (!queue.isEmpty()) {
            long pos = queue.dequeueLong();
            for (Direction d : Direction.ALL) {
                if (d.axis() == axis) {
                    continue;
                }
                long next = BlockPos.offset(pos, d);
                if (!seen.add(next) || !isSail(world, next, axis)) {
                    continue;
                }
                int[] off = {BlockPos.x(next) - x, BlockPos.y(next) - y, BlockPos.z(next) - z};
                off[axis] = 0;
                if (Math.max(Math.abs(off[0]), Math.max(Math.abs(off[1]), Math.abs(off[2]))) > KineticAnimation.ORBIT_REACH) {
                    tooFar = true;
                    continue;
                }
                found.add(next);
                queue.enqueue(next);
            }
        }
        return new Found(found.toLongArray(), tooFar);
    }

    /** Whether the block at {@code pos} is a sail facing along this axis, and nothing carries it yet. */
    private static boolean isSail(World world, long pos, int axis) {
        int x = BlockPos.x(pos);
        int y = BlockPos.y(pos);
        int z = BlockPos.z(pos);
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, y, z));
        if (block == null || !block.carried()) {
            return false;
        }
        Direction front = block.front(Blocks.rotation(world, x, y, z));
        return front != null && front.axis() == axis && !KineticNetworks.of(world).isCarried(x, y, z);
    }

    /** Whether every one of these blocks is in a loaded chunk. */
    private static boolean loaded(World world, long[] blocks) {
        for (long pos : blocks) {
            if (Blocks.sectionRef(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) == null) {
                return false;
            }
        }
        return true;
    }

    /** A player uses a wrench on a block: on a windmill's bearing, it turns the way it doesn't, from now on. */
    public static boolean wrench(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> player, @Nonnull Vector3i block) {
        Boolean clockwise = reverse(world, block.x, block.y, block.z);
        if (clockwise == null) {
            return false;
        }
        PlayerRef ref = commandBuffer.getComponent(player, PlayerRef.getComponentType());
        if (ref != null) {
            ref.sendMessage(Message.translation(MESSAGES + (clockwise ? "clockwise" : "counterclockwise")));
        }
        return true;
    }

    /**
     * Turns a windmill's bearing the way it doesn't, from now on; turning, its sails turn about to
     * face the way that carries them forward. Returns whether it turns clockwise now; null if it
     * isn't a windmill's bearing.
     */
    @Nullable
    public static Boolean reverse(@Nonnull World world, int x, int y, int z) {
        Windmill mill = at(world, x, y, z);
        if (mill == null) {
            return null;
        }
        mill.clockwise = !mill.clockwise;
        BlockEntities.markChanged(world, x, y, z);
        if (mill.isTurning()) {
            KineticNetworks networks = KineticNetworks.of(world);
            long[] carried = networks.carry(x, y, z, mill.sails(x, y, z), !mill.clockwise, mill.pickup);
            mill.setSails(x, y, z, carried);
            KineticSource.set(world, x, y, z, speed(carried.length, mill.clockwise));
        }
        return mill.clockwise;
    }

    /** What a probe shows of a windmill's bearing. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Windmill mill = at(world, x, y, z);
        if (mill == null) {
            return;
        }
        String way = mill.clockwise ? "clockwise" : "counterclockwise";
        if (mill.isTurning()) {
            int sails = KineticNetworks.of(world).carriedCount(x, y, z);
            lines.add("Sails: " + sails + ", for " + Format.number(Math.abs(speed(sails, false))) + " RPM " + way
                + " (1 RPM for every " + SAILS_PER_RPM + ", up to " + MOST_RPM + ")");
        } else {
            lines.add("Stopped: use it to take up the sails in front of it and turn " + way
                + " (it needs " + LEAST_SAILS + " at least)");
        }
    }

    /** Puts a windmill's sails down when its bearing goes, as when it's broken. */
    public static final class Breaking extends RefSystem<ChunkStore> {
        private final Query<ChunkStore> query;

        public Breaking(@Nonnull ComponentType<ChunkStore, Windmill> type) {
            this.query = Query.and(BlockModule.BlockStateInfo.getComponentType(), type);
        }

        @Override
        public Query<ChunkStore> getQuery() {
            return query;
        }

        @Override
        public void onEntityAdded(
            @Nonnull Ref<ChunkStore> ref,
            @Nonnull AddReason reason,
            @Nonnull Store<ChunkStore> store,
            @Nonnull CommandBuffer<ChunkStore> commandBuffer
        ) {}

        @Override
        public void onEntityRemove(
            @Nonnull Ref<ChunkStore> ref,
            @Nonnull RemoveReason reason,
            @Nonnull Store<ChunkStore> store,
            @Nonnull CommandBuffer<ChunkStore> commandBuffer
        ) {
            if (reason != RemoveReason.REMOVE) {
                return;
            }
            Vector3i pos = BlockEntities.position(ref, commandBuffer);
            if (pos == null) {
                return;
            }
            // Blocks go while the world's entities are being worked through: the rest waits until after.
            World world = commandBuffer.getExternalData().getWorld();
            world.execute(() -> {
                if (at(world, pos.x, pos.y, pos.z) == null) {
                    KineticNetworks.of(world).release(pos.x, pos.y, pos.z);
                }
            });
        }
    }
}
