package com.hytaleinfinite.kinetic.power;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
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
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.glue.Bonds;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Windmills. A bearing, used, takes up the sails built on the block in front of it, joined side to
 * side on the plane across its axis, and turns, carrying them round: 1 RPM for every
 * {@value #SAILS_PER_RPM} sails, at least 1 and at most {@value #MOST_RPM}, the way a wrench last set
 * it. It needs enough sails within the configured spindle radius and room for them to turn, with nothing in
 * the way of them as they go round, as the API's networks work it out. As it starts, the sail on its
 * axis runs an axle out to it, and each sail locks on in turn, out from the middle, before they turn.
 * Used again, it stops and puts them down where they were built. A sail broken while it turns is
 * gone from it; with fewer than {@value #LEAST_SAILS} left it stops, and so it does if something
 * gets in the way of its sails.
 */
public final class Windmills {
    /** The fewest sails a windmill turns with. */
    public static final int LEAST_SAILS = 8;
    /** Sails for each RPM. */
    public static final int SAILS_PER_RPM = 8;
    /** The fastest a windmill turns, however many sails it has. */
    public static final int MOST_RPM = 16;

    static int least() { return KineticSettings.current().minimumSails(); }
    private static int perRpm() { return KineticSettings.current().sailsPerRpm(); }
    private static int maximum() {
        return Math.min(KineticSource.maxSpeed(), KineticSettings.current().windmillMaxRpm());
    }
    /** How often each windmill counts its sails, in ticks. Windmills take turns. */
    public static final int CHECK_EVERY = 20;
    /** How long the sail on the axis takes to run its axle out to the bearing, in seconds: as long as its Connect animation. */
    static final double CONNECT_SECONDS = 0.5;
    /** How long after that the sails a block further out lock on, in seconds. */
    static final double LOCK_SECONDS_PER_BLOCK = 0.06;
    /** How long a windmill waits after its last sail's locked on before it turns, in seconds. */
    static final double SETTLE_SECONDS = 0.15;
    /** The state the sail on the axis is in while it runs its axle out. */
    static final String CONNECT_STATE = "Connect";
    /** The puff of dust where a sail locks on, or comes off. */
    static final String LOCK_PARTICLES = "Kinetic_Windmill_Lock";
    static final String START_SOUND = "SFX_Kinetic_Windmill_Start";
    static final String STOP_SOUND = "SFX_Kinetic_Windmill_Stop";
    /** The red outline at something in the way of a windmill's sails. */
    static final String IN_THE_WAY = "Infinite_Outline_In_The_Way";
    /** The most outlines a player's shown at once. */
    private static final int MOST_OUTLINES = 48;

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
        WindmillRotor.keep(world, positions);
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
            if (mill.startsAt != 0) {
                assemble(world, x, y, z, mill, tick);
                continue;
            }
            if (mill.rotor != WindmillRotor.EMPTY) {
                turnRotor(world, x, y, z, mill);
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
            KineticNetworks.Carry carry = networks.carrying(x, y, z);
            long[] blocked = carry == null || mill.through ? new long[0] : networks.inTheWay(carry.sweep());
            if (count < least() || blocked.length > 0) {
                if (blocked.length > 0) mill.problem(world, blocked[0], "Rotor path blocked");
                showInTheWay(world, blocked, null);
                stop(world, x, y, z, mill);
            } else {
                KineticSource.set(world, x, y, z, speed(count, mill.clockwise));
            }
        }
    }

    private static void turnRotor(World world, int x, int y, int z, Windmill mill) {
        long pivot = BlockPos.pack(x, y, z);
        var face = front(world, x, y, z);
        var status = face == null ? WindmillRotor.Status.CHANGED : mill.rotor.run(world, pivot, face, mill);
        switch (status) {
            case RUNNING -> KineticSource.set(world, x, y, z, speed(mill.sailCount(), mill.clockwise));
            case DOCKED -> KineticSource.set(world, x, y, z, 0);
            case CHANGED -> stop(world, x, y, z, mill);
            case UNLOADED -> {
                WindmillRotor.clear(world, pivot);
                KineticSource.set(world, x, y, z, 0);
            }
        }
    }

    public static boolean carries(World world, long source) {
        return WindmillRotor.carries(world, source);
    }

    /** Number of ordinary block displays in an active custom rotor. */
    public static int displayed(World world, int x, int y, int z) {
        return WindmillRotor.shown(world, BlockPos.pack(x, y, z));
    }

    public static List<Ref<EntityStore>> contacts(World world, long pivot) {
        return WindmillRotor.contacts(world, pivot);
    }

    /** One moving frame member, indexed by its original world cell. */
    @Nullable
    public static Ref<EntityStore> display(World world, long pivot, long source) {
        return WindmillRotor.at(world, pivot, source);
    }

    /**
     * A windmill starting: the sail on its axis runs its axle out to the bearing, then each sail
     * locks on, with a puff of dust, the further out the later; then it takes them up and turns.
     */
    private static void assemble(World world, int x, int y, int z, Windmill mill, long tick) {
        long[] sails = mill.sails(x, y, z);
        Direction front = front(world, x, y, z);
        int tps = Math.max(1, world.getTps());
        if (front != null) {
            for (long pos : sails) {
                long at = mill.assembledAt + lockTicks(x, y, z, pos, front, tps);
                if (at > mill.stepped && at <= tick && isLoadedSail(world, pos)) {
                    puff(world, pos, BlockPos.x(pos) == x + front.dx && BlockPos.y(pos) == y + front.dy && BlockPos.z(pos) == z + front.dz ? front : null);
                }
            }
        }
        mill.stepped = tick;
        if (tick < mill.startsAt) {
            return;
        }
        mill.startsAt = 0;
        if (mill.rotor != WindmillRotor.EMPTY) {
            mill.pickup = KineticNetworks.of(world).angleNow(x, y, z);
            BlockEntities.markChanged(world, x, y, z);
            turnRotor(world, x, y, z, mill);
            return;
        }
        if (!loaded(world, sails)) {
            return; // it'll take them up once they're there
        }
        KineticNetworks networks = KineticNetworks.of(world);
        double pickup = networks.angleNow(x, y, z);
        long[] carried = networks.carry(x, y, z, sails, !mill.clockwise, pickup);
        KineticNetworks.Carry carry = networks.carrying(x, y, z);
        long[] blocked = carry == null || mill.through ? new long[0] : networks.inTheWay(carry.sweep());
        if (carried.length < least() || blocked.length > 0) {
            if (blocked.length > 0) mill.problem(world, blocked[0], "Rotor path blocked");
            showInTheWay(world, blocked, null);
            stop(world, x, y, z, mill);
            return;
        }
        mill.setSails(x, y, z, carried);
        mill.pickup = pickup;
        BlockEntities.markChanged(world, x, y, z);
        KineticSource.set(world, x, y, z, speed(carried.length, mill.clockwise));
    }

    /**
     * How long after a windmill starts the sail at {@code pos} locks on, in ticks: the one on the
     * axis as its axle reaches the bearing, the rest after it by how far they are from the axis.
     */
    static int lockTicks(int x, int y, int z, long pos, Direction front, int tps) {
        int[] off = {BlockPos.x(pos) - x, BlockPos.y(pos) - y, BlockPos.z(pos) - z};
        off[front.axis()] = 0;
        double far = Math.sqrt(off[0] * off[0] + off[1] * off[1] + off[2] * off[2]);
        return (int) Math.round((CONNECT_SECONDS + LOCK_SECONDS_PER_BLOCK * far) * tps);
    }

    /** How long a windmill takes to start, in ticks: until its last sail's locked on, and a moment after. */
    static int startTicks(int x, int y, int z, long[] sails, Direction front, int tps) {
        int last = 0;
        for (long pos : sails) {
            last = Math.max(last, lockTicks(x, y, z, pos, front, tps));
        }
        return last + (int) Math.round(SETTLE_SECONDS * tps);
    }

    /**
     * A player uses a windmill's bearing: it starts, takes up its sails and turns, or stops and puts
     * them down. Returns what to tell them, or null for nothing.
     */
    @Nullable
    public static Message use(@Nonnull World world, int x, int y, int z) {
        return use(world, x, y, z, null);
    }

    /**
     * A player uses a windmill's bearing, as {@link #use(World, int, int, int)}; if something's in
     * the way of its sails, they're shown where, in red.
     */
    @Nullable
    public static Message use(@Nonnull World world, int x, int y, int z, @Nullable Ref<EntityStore> player) {
        Windmill mill = at(world, x, y, z);
        if (mill == null) {
            return null;
        }
        mill.issue = null;
        if (mill.isTurning()) {
            stop(world, x, y, z, mill);
            return null;
        }
        return start(world, x, y, z, mill, player);
    }

    /** Whether the windmill's bearing at x, y, z is starting: its sails locking on, before it turns. */
    public static boolean isStarting(@Nonnull World world, int x, int y, int z) {
        Windmill mill = at(world, x, y, z);
        return mill != null && mill.startsAt != 0;
    }

    /** RPM a windmill with so many sails turns at, counterclockwise from its front unless {@code clockwise}. */
    public static float speed(int sails, boolean clockwise) {
        int rpm = Math.max(1, Math.min(maximum(), sails / perRpm()));
        return clockwise ? -rpm : rpm;
    }

    /**
     * Starts the windmill: the sail on its axis runs its axle out to the bearing, and the rest lock
     * on, before it takes them up and turns (see {@link #assemble}). Or says why it can't.
     */
    @Nullable
    private static Message start(World world, int x, int y, int z, Windmill mill, @Nullable Ref<EntityStore> player) {
        Direction front = front(world, x, y, z);
        if (front == null) {
            return null;
        }
        long pivot = BlockPos.pack(x, y, z);
        long[] joined = Bonds.group(world, BlockPos.offset(pivot, front));
        var rotor = joined.length <= 1 ? WindmillRotor.EMPTY : WindmillRotor.select(mill, world, pivot, front, joined, false);
        if (rotor == null) return Message.translation(MESSAGES + "invalidRotor");
        Found found = rotor == WindmillRotor.EMPTY ? sails(world, x, y, z, front)
            : new Found(rotor.sails(world, pivot), null);
        if (found.beyond() != null) {
            mill.problem(world, found.beyond(), "Outside the sail radius");
            return Message.translation(MESSAGES + "tooFar").param("reach", KineticSettings.current().bearingRadius());
        }
        if (found.sails().length > KineticSettings.current().movingBlocks()) {
            int limit = KineticSettings.current().movingBlocks();
            mill.problem(world, found.sails()[limit], "Rotor exceeds " + limit + " blocks");
            return Message.translation(MESSAGES + "invalidRotor");
        }
        if (found.sails().length == 0) {
            mill.problem(world, BlockPos.offset(pivot, front), "Start the sails here");
            return Message.translation(MESSAGES + "noSails");
        }
        if (found.sails().length < least()) {
            mill.problem(world, found.sails()[0], "Add " + (least() - found.sails().length) + " more sails");
            return Message.translation(MESSAGES + "fewSails").param("sails", found.sails().length).param("least", least());
        }
        KineticNetworks networks = KineticNetworks.of(world);
        if (rotor == WindmillRotor.EMPTY) {
            // A loose sail bank must never tear off part of an adjacent glued build.
            boolean displays = false;
            for (long sail : found.sails()) {
                if (Bonds.group(world, sail).length != 1) {
                    mill.problem(world, sail, "Glue this sail to the hub");
                    return Message.translation(MESSAGES + "glueHub");
                }
                if (displays) continue;
                int reach = KineticAnimation.ORBIT_REACH;
                displays = wool(world, sail) || shaded(world, sail)
                    || Math.abs(BlockPos.x(sail) - x) > reach || Math.abs(BlockPos.y(sail) - y) > reach
                    || Math.abs(BlockPos.z(sail) - z) > reach;
                if (!displays) for (var d : Direction.ALL) {
                    if (BlockMotion.attachedTo(world, BlockPos.offset(sail, d), sail)) {
                        displays = true;
                        break;
                    }
                }
            }
            // Keep every panel in phase when any one of them needs a display or exceeds the built-in orbit states.
            if (displays) {
                rotor = WindmillRotor.select(mill, world, pivot, front, found.sails(), true);
                if (rotor == null) return Message.translation(MESSAGES + "invalidRotor");
            }
        }
        long[] sweep = networks.sweep(x, y, z, rotor == WindmillRotor.EMPTY ? found.sails() : rotor.positions(pivot));
        if (rotor != WindmillRotor.EMPTY) for (long cell : sweep) {
            if (Blocks.sectionRef(world, BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell)) == null) {
                mill.problem(world, cell, "Section unloaded");
                return Message.translation(MESSAGES + "unloaded");
            }
        }
        for (long cell : sweep) {
            if (networks.isSwept(BlockPos.x(cell), BlockPos.y(cell), BlockPos.z(cell))) {
                mill.problem(world, cell, "Rotor paths overlap");
                return Message.translation(MESSAGES + "otherRotor");
            }
        }
        long[] blocked = mill.through ? new long[0] : networks.inTheWay(sweep);
        if (blocked.length > 0) {
            mill.problem(world, blocked[0], "Rotor path blocked");
            showInTheWay(world, blocked, player);
            return Message.translation(MESSAGES + "blocked");
        }
        long tick = world.getTick();
        int tps = Math.max(1, world.getTps());
        mill.setSails(x, y, z, found.sails());
        mill.rotor = rotor;
        mill.pickup = networks.angleNow(x, y, z);
        mill.assembledAt = tick;
        mill.stepped = tick;
        mill.startsAt = tick + startTicks(x, y, z, found.sails(), front, tps);
        BlockEntities.markChanged(world, x, y, z);
        play(world, START_SOUND, x, y, z);
        // A glued build retains every original block, rotation and glue face.
        if (rotor != WindmillRotor.EMPTY) return null;
        long hub = found.sails()[0];
        int hx = BlockPos.x(hub);
        int hy = BlockPos.y(hub);
        int hz = BlockPos.z(hub);
        if (Blocks.withoutState(Blocks.type(world, hx, hy, hz)).getBlockForState(CONNECT_STATE) != null) {
            Blocks.setState(world, hx, hy, hz, CONNECT_STATE);
            networks.playOnce(hx, hy, hz, (double) (mill.startsAt - tick) / tps + 1);
        }
        return null;
    }

    /** Stops and puts its sails down where they were built, with a puff of dust at each. */
    private static void stop(World world, int x, int y, int z, Windmill mill) {
        long[] sails = mill.sails(x, y, z);
        KineticNetworks networks = KineticNetworks.of(world);
        networks.release(x, y, z);
        WindmillRotor.clear(world, BlockPos.pack(x, y, z));
        mill.rotor = WindmillRotor.EMPTY;
        mill.sails = new int[0];
        mill.startsAt = 0;
        BlockEntities.markChanged(world, x, y, z);
        KineticSource.set(world, x, y, z, 0);
        putDown(world, networks, sails);
        play(world, STOP_SOUND, x, y, z);
    }

    /**
     * After its bearing's let them go: the sail on the axis goes back to standing as it was built if
     * it was still running its axle out, and each sail puffs dust as it's put down.
     */
    private static void putDown(World world, KineticNetworks networks, long[] sails) {
        for (long pos : sails) {
            int sx = BlockPos.x(pos);
            int sy = BlockPos.y(pos);
            int sz = BlockPos.z(pos);
            if (!isLoadedSail(world, pos)) {
                continue;
            }
            if (CONNECT_STATE.equals(Blocks.state(world, sx, sy, sz))) {
                Blocks.setState(world, sx, sy, sz, Blocks.DEFAULT_STATE);
                networks.stopPlaying(sx, sy, sz);
            }
            puff(world, pos, null);
        }
    }

    /** The way the bearing at x, y, z faces, toward its sails; null if it isn't kinetic. */
    @Nullable
    private static Direction front(World world, int x, int y, int z) {
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, y, z));
        return block == null ? null : block.front(Blocks.rotation(world, x, y, z));
    }

    /** Whether the block at {@code pos} is loaded, and a sail. */
    private static boolean isLoadedSail(World world, long pos) {
        int x = BlockPos.x(pos);
        int y = BlockPos.y(pos);
        int z = BlockPos.z(pos);
        if (Blocks.sectionRef(world, x, y, z) == null) {
            return false;
        }
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, y, z));
        return block != null && block.carried();
    }

    /**
     * A puff of dust at a sail: in its middle; or, at the sail on the axis as its axle reaches the
     * bearing, where the two meet, on the bearing's face toward it ({@code bearingFront}).
     */
    private static void puff(World world, long pos, @Nullable Direction bearingFront) {
        double px = BlockPos.x(pos) + 0.5;
        double py = BlockPos.y(pos) + 0.5;
        double pz = BlockPos.z(pos) + 0.5;
        if (bearingFront != null) {
            px -= bearingFront.dx * 0.5;
            py -= bearingFront.dy * 0.5;
            pz -= bearingFront.dz * 0.5;
        }
        ParticleUtil.spawnParticleEffect(LOCK_PARTICLES, new Vector3d(px, py, pz), world.getEntityStore().getStore());
    }

    private static void play(World world, String name, int x, int y, int z) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault(name, -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + 0.5, y + 0.5, z + 0.5, world.getEntityStore().getStore());
        }
    }

    /**
     * Shows where something's in the way of a windmill's sails, outlined in red: to a player who
     * tried to start it, or, if none, to everyone near.
     */
    private static void showInTheWay(World world, long[] blocked, @Nullable Ref<EntityStore> player) {
        if (blocked.length == 0) {
            return;
        }
        boolean toPlayer = player != null && player.isValid();
        Store<EntityStore> store = toPlayer ? player.getStore() : world.getEntityStore().getStore();
        for (int i = 0; i < Math.min(blocked.length, MOST_OUTLINES); i++) {
            long pos = blocked[i];
            Vector3d middle = new Vector3d(BlockPos.x(pos) + 0.5, BlockPos.y(pos) + 0.5, BlockPos.z(pos) + 0.5);
            if (toPlayer) {
                ParticleUtil.spawnParticleEffect(IN_THE_WAY, middle, List.of(player), store);
            } else {
                ParticleUtil.spawnParticleEffect(IN_THE_WAY, middle, store);
            }
        }
    }

    /**
     * The sails a bearing at x, y, z would take up: the one on the block in front of it, and those
     * joined to it side by side, on the plane across its axis. Use the same radius as glued rotors.
     */
    private record Found(long[] sails, @Nullable Long beyond) {}

    static boolean shaded(World world, long pos) {
        return Blocks.state(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).startsWith("Tint");
    }

    public static boolean wool(World world, long pos) {
        var type = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return type != null && type.getId().startsWith("Cloth_Block_Wool_") && type.isCubeDrawType();
    }

    static long[] sheet(World world, long pivot, Direction front) {
        var found = sails(world, BlockPos.x(pivot), BlockPos.y(pivot), BlockPos.z(pivot), front);
        return found.beyond() != null ? new long[0] : found.sails();
    }

    private static Found sails(World world, int x, int y, int z, Direction front) {
        int axis = front.axis();
        long first = BlockPos.pack(x + front.dx, y + front.dy, z + front.dz);
        if (!isSail(world, first, axis)) {
            return new Found(new long[0], null);
        }
        LongArrayList found = new LongArrayList();
        LongOpenHashSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        seen.add(first);
        found.add(first);
        queue.enqueue(first);
        var settings = KineticSettings.current();
        int radius = settings.bearingRadius();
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
                if (off[0] * off[0] + off[1] * off[1] + off[2] * off[2] > radius * radius) {
                    return new Found(new long[0], next);
                }
                found.add(next);
                if (found.size() > settings.movingBlocks()) return new Found(found.toLongArray(), null);
                queue.enqueue(next);
            }
        }
        return new Found(found.toLongArray(), null);
    }

    /** Whether the block at {@code pos} is a sail facing along this axis, and nothing carries it yet. */
    private static boolean isSail(World world, long pos, int axis) {
        int x = BlockPos.x(pos);
        int y = BlockPos.y(pos);
        int z = BlockPos.z(pos);
        if (wool(world, pos)) return !KineticNetworks.of(world).isCarried(x, y, z);
        KineticBlock block = KineticBlock.of(Blocks.withoutState(Blocks.type(world, x, y, z)));
        if (block == null || !block.carried()) return false;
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
        if (at(world, block.x, block.y, block.z) == null || !WindmillInteraction.nearby(commandBuffer, player, block)) return false;
        var movement = commandBuffer.getComponent(player, MovementStatesComponent.getComponentType());
        if (movement != null && movement.getMovementStates().crouching) {
            var through = clearance(world, block.x, block.y, block.z);
            if (through == null) return false;
            var ref = commandBuffer.getComponent(player, PlayerRef.getComponentType());
            if (ref != null) ref.sendMessage(Message.translation(MESSAGES + (through ? "through" : "clear")));
            return true;
        }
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
        if (mill.isTurning() && mill.startsAt == 0) {
            if (mill.rotor != WindmillRotor.EMPTY) {
                if (displayed(world, x, y, z) > 0 && !WindmillRotor.docked(world, BlockPos.pack(x, y, z))) {
                    KineticSource.set(world, x, y, z, speed(mill.sailCount(), mill.clockwise));
                }
                return mill.clockwise;
            }
            KineticNetworks networks = KineticNetworks.of(world);
            long[] carried = networks.carry(x, y, z, mill.sails(x, y, z), !mill.clockwise, mill.pickup);
            mill.setSails(x, y, z, carried);
            KineticSource.set(world, x, y, z, speed(carried.length, mill.clockwise));
        }
        return mill.clockwise;
    }

    @Nullable
    public static Boolean clearance(World world, int x, int y, int z) {
        var mill = at(world, x, y, z);
        if (mill == null) return null;
        mill.through = !mill.through;
        BlockEntities.markChanged(world, x, y, z);
        return mill.through;
    }

    /** What a probe shows of a windmill's bearing. */
    public static void inspect(@Nonnull World world, int x, int y, int z, @Nonnull List<String> lines) {
        Windmill mill = at(world, x, y, z);
        if (mill == null) {
            return;
        }
        if (mill.issue != null) {
            lines.add(mill.issue.summary());
            lines.add(mill.issue.location());
        }
        lines.add((mill.through ? "Through terrain" : "Clear arc") + " · crouch + wrench to switch");
        String way = mill.clockwise ? "clockwise" : "counterclockwise";
        if (mill.startsAt != 0) {
            lines.add("Starting: its " + mill.sails.length / 3 + " sails are locking on, to turn " + way);
        } else if (mill.isTurning()) {
            int sails = mill.rotor == WindmillRotor.EMPTY ? KineticNetworks.of(world).carriedCount(x, y, z) : mill.sailCount();
            if (mill.rotor != WindmillRotor.EMPTY) {
                lines.add(displayed(world, x, y, z) == 0 ? "Waiting for the rotor to load"
                    : WindmillRotor.docked(world, BlockPos.pack(x, y, z)) ? "Docked · waiting for transfer to finish"
                    : "Glued rotor · " + mill.rotorSize() + " blocks · F to put it down");
            }
            lines.add("Sails: " + sails + ", for " + Format.number(Math.abs(speed(sails, false))) + " RPM " + way
                + " (1 RPM for every " + perRpm() + ", up to " + maximum() + ")");
        } else {
            lines.add("Stopped: use it to take up the sails in front of it and turn " + way
                + " (it needs " + least() + " at least)");
            lines.add("Glue sails, wool and spokes to the block in front for a custom rotor");
        }
    }

    /** Puts a windmill's sails down when its bearing goes, as when it's broken. */
    public static final class Breaking extends RefSystem<ChunkStore> {
        private final ComponentType<ChunkStore, Windmill> type;
        private final Query<ChunkStore> query;

        public Breaking(@Nonnull ComponentType<ChunkStore, Windmill> type) {
            this.type = type;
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
            Windmill mill = commandBuffer.getComponent(ref, type);
            long[] sails = mill == null ? new long[0] : mill.sails(pos.x, pos.y, pos.z);
            // Blocks go while the world's entities are being worked through: the rest waits until after.
            World world = commandBuffer.getExternalData().getWorld();
            world.execute(() -> {
                if (at(world, pos.x, pos.y, pos.z) == null) {
                    KineticNetworks networks = KineticNetworks.of(world);
                    WindmillRotor.clear(world, BlockPos.pack(pos.x, pos.y, pos.z));
                    networks.release(pos.x, pos.y, pos.z);
                    putDown(world, networks, sails);
                }
            });
        }
    }
}
