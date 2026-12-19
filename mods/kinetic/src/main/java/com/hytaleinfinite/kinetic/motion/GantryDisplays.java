package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockUpdate;
import com.hypixel.hytale.protocol.ComponentUpdate;
import com.hypixel.hytale.protocol.EntityUpdate;
import com.hypixel.hytale.protocol.ItemUpdate;
import com.hypixel.hytale.protocol.ToClientPacket;
import com.hypixel.hytale.protocol.packets.entities.EntityUpdates;
import com.hypixel.hytale.protocol.packets.world.ServerSetBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.EntityTrackerSystems;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.instruments.BellTravel;
import com.hytaleinfinite.kinetic.mobile.MovingFire;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.bearing.BlockMasks;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import com.hytaleinfinite.kinetic.glue.MovingHull;
import com.hytaleinfinite.kinetic.glue.MovingUse;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** Interpolated gantry surfaces. The real blocks retain storage and authority over each landing. */
public final class GantryDisplays {
    // All centred hardware meshes use 32 model units per block. Entity visuals use 64.
    static final float HARDWARE_SCALE = 2f;
    static final String SLIDING = "Sliding";
    static final List<String> MASKS = List.of(SLIDING, "SlidingLinked", "SlidingWorking", MotionControl.SLIDING_PAUSED);
    static final Set<String> PARTS = Set.of(CARRIAGE, CHASSIS, ADHESIVE, CONTROL, CAR, DRILL, SAW, HARVESTER,
        DEPLOYER, PLOUGH, ROLLER, CHEST, TANK, ITEMS, FLUID);
    private static final long[] NO_SCENERY = new long[0];
    // Keep the identity, never a second visible model, through a quick brake and restart.
    private static final int RESTART_TICKS = 2;
    private static final Map<World, GantryDisplays> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());

    // Positions in the two frames are distinct keys even when the same prop crosses into its neighbour.
    private Long2ObjectLinkedOpenHashMap<Prop> previous = new Long2ObjectLinkedOpenHashMap<>();
    private Long2ObjectLinkedOpenHashMap<Prop> current = new Long2ObjectLinkedOpenHashMap<>();
    // Landed pictures have no ownership of the block. They never count as a moving load.
    private final Long2ObjectLinkedOpenHashMap<Prop> landed = new Long2ObjectLinkedOpenHashMap<>();
    private final LongArrayList arrivals = new LongArrayList();
    private final LongOpenHashSet working = new LongOpenHashSet();
    private final LongOpenHashSet uncover = new LongOpenHashSet();
    private long frame;

    private GantryDisplays() {}

    static void setup() {
        Blocks.onReplaced(GantryDisplays::replaced);
        // The sole state of these inert parts is the visibility mask. Never register a cargo hold here.
        for (String name : List.of(CARRIAGE, CHASSIS, ADHESIVE, CAR)) {
            BlockMotion.registerRebuildable(name);
        }
    }

    static void start(KineticPlugin plugin) {
        plugin.getChunkStoreRegistry().registerSystem(new GantryMaskRecovery());
    }

    static GantryDisplays of(World world) {
        return WORLDS.computeIfAbsent(world, ignored -> new GantryDisplays());
    }

    @SuppressWarnings("deprecation") // Structural changes must wait for the current break event to finish.
    private static void replaced(World world, long pos) {
        GantryDisplays scene = WORLDS.get(world);
        if (scene == null) {
            return;
        }
        // A same-material replacement is still a different block. Atomic moves and state
        // updates do not fire this callback. Detach now so a restart cannot reclaim it.
        Prop prop = scene.landed.remove(pos);
        if (prop == null) {
            prop = scene.current.remove(pos);
        }
        if (prop == null) {
            prop = scene.previous.get(pos);
            if (prop == null || prop.frame == scene.frame) {
                return;
            }
            scene.previous.remove(pos);
        }
        if (world.getEntityStore().getStore().isProcessing()) {
            // Release the old viewer mask before a new carriage can cover the same cells.
            prop.updateCover(world, NO_SCENERY);
            Prop detached = prop;
            world.execute(() -> detached.remove(world));
        } else {
            prop.remove(world);
        }
    }

    /** A tool or hold can change its real data while its normal model is covered. */
    public static boolean hidden(World world, long pos) {
        Prop prop = display(world, pos);
        return prop != null && !prop.scenery();
    }

    /** At a stop the blocks are interactive, but the same mounted parts still draw them. */
    public static boolean mounted(World world, long pos) {
        var scene = WORLDS.get(world);
        Prop prop = scene == null ? null : scene.landed.get(pos);
        return prop != null && prop.mounted;
    }

    /** A bonded group can start its return stroke from a different carriage. */
    static long carrier(World world, long car) {
        Prop prop = display(world, car);
        if (prop == null) prop = of(world).landed.get(car);
        return prop == null ? car : prop.car;
    }

    @Nullable
    static long[] parkedLoad(World world, long car) {
        Prop root = of(world).landed.get(car);
        return root != null && root.car == car ? root.payload : null;
    }

    /** Attached hardware at a stop, in the same order as its last travel sample. */
    public static List<Ref<EntityStore>> parked(World world, long car) {
        long[] cells = parkedLoad(world, car);
        if (cells == null) return List.of();
        var scene = of(world);
        List<Ref<EntityStore>> result = new ArrayList<>();
        for (long pos : cells) {
            Prop prop = scene.landed.get(pos);
            if (prop != null && prop.car == car && !prop.scenery()) {
                var ref = prop.live(world);
                if (ref != null) result.add(ref);
            }
        }
        return List.copyOf(result);
    }

    /** Ordinary cells remain real blocks. Defer glue edits until their step settles. */
    public static boolean sceneryMoving(World world, long pos) {
        Prop prop = display(world, pos);
        return prop != null && prop.scenery();
    }

    @Nullable
    private static Prop display(World world, long pos) {
        GantryDisplays scene = WORLDS.get(world);
        if (scene == null) {
            return null;
        }
        Prop prop = scene.current.get(pos);
        return prop != null ? prop : scene.previous.get(pos);
    }

    public static List<Ref<EntityStore>> contacts(World world, long car) {
        var root = display(world, car);
        return root == null || root.hull == null ? List.of() : root.hull.entities(world);
    }

    /** Live hardware displays, in load order with the carriage first. Empty when settled. */
    public static List<Ref<EntityStore>> entities(World world, long car) {
        return displays(world, car, false);
    }

    /** Ordinary building blocks use their own native models, with no server-side state change. */
    public static List<Ref<EntityStore>> scenery(World world, long car) {
        return displays(world, car, true);
    }

    private static List<Ref<EntityStore>> displays(World world, long car, boolean scenery) {
        GantryDisplays scene = WORLDS.get(world);
        if (scene == null || !scene.current.containsKey(car)) {
            return List.of();
        }
        List<Ref<EntityStore>> result = new ArrayList<>();
        for (Prop prop : scene.current.values()) {
            if (prop.car == car && prop.scenery() == scenery) {
                var ref = prop.live(world);
                if (ref != null) {
                    result.add(ref);
                }
            }
        }
        return List.copyOf(result);
    }

    void begin() {
        frame++;
        arrivals.clear();
        var free = previous;
        previous = current;
        current = free;
    }

    /** Place each picture at its committed cell plus the screw's signed fraction along its axis. */
    static void show(World world, long[] sources, long[] load, Direction axis, double offset) {
        show(world, sources, load, axis, offset, true, true);
    }

    /** A piston or cable shares the same masks and oriented tool models without needing a carriage. */
    static void carry(World world, long[] sources, long[] load, Direction face, double offset) {
        show(world, sources, load, face, offset, true, false);
    }

    /** A piston or pulley renews this exact landing each tick while it still owns the load. */
    static void hold(World world, long[] sources, long[] load, Direction face) {
        if (load.length == 0) return;
        GantryDisplays scene = of(world);
        long root = load[0];
        Prop previous = scene.landed.get(root);
        boolean unchanged = previous != null && previous.linear && Arrays.equals(previous.payload, load)
            && Arrays.equals(sources, load);
        for (long pos : load) {
            Prop part = scene.landed.get(pos);
            // Two stationary drives can both discover a common attachment before either moves.
            if (scene.current.containsKey(pos) || part != null && part.frame == scene.frame) return;
            unchanged &= part != null && part.linear && part.car == root && part.matches(world, pos);
        }
        if (unchanged) {
            // finishLandings still samples the live action, cargo level and control latch.
            for (long pos : load) scene.landed.get(pos).frame = scene.frame;
            return;
        }
        show(world, sources, load, face, 0, false, false);
    }

    /** No need to keep entities on an unattended screw with only plain building materials. */
    static boolean keepRig(World world, long[] load) {
        if (load.length == 0 || Gantry.placeAtRest(world, load[0])) return false;
        boolean visible = false;
        for (long pos : load) {
            String part = id(world, pos);
            // At rest the child carriage needs its own display and can take a different path.
            if (GANTRY.equals(part) || isActuator(part)
                    || com.hytaleinfinite.kinetic.bearing.CarriedBearing.spindle(part)) return false;
            if (visible) continue;
            visible = CAR.equals(part) || CONTROL.equals(part) || MobileWorkshop.attachment(part);
            if (!visible) for (var viewer : world.getPlayerRefs()) {
                if (tracks(world, pos, viewer)) {
                    visible = true;
                    break;
                }
            }
        }
        return visible;
    }

    /** Attach new parts and release removed ones at rest without starting a trip or resetting a stroke. */
    static void fit(World world, long[] load, Direction axis) {
        var scene = of(world);
        long car = load[0];
        long[] old = parkedLoad(world, car);
        boolean unchanged = Arrays.equals(old, load);
        for (long pos : load) {
            if (display(world, pos) != null) return;
            Prop part = scene.landed.get(pos);
            if (part != null && (part.car != car || part.frame == scene.frame)) return;
            unchanged &= part != null && part.matches(world, pos);
        }
        if (unchanged) return;
        if (old != null) {
            LongOpenHashSet attached = new LongOpenHashSet(load);
            for (long pos : old) {
                Prop part = scene.landed.get(pos);
                if (part != null && part.car == car && !attached.contains(pos)) {
                    scene.landed.remove(pos);
                    scene.restore(world, pos);
                    part.remove(world);
                }
            }
        }
        show(world, load, load, axis, 0, false, true);
    }

    private static void show(World world, long[] sources, long[] load, Direction axis, double offset,
                             boolean moving, boolean carriage) {
        GantryDisplays scene = of(world);
        if (load.length == 0 || scene.current.containsKey(load[0])) {
            return;
        }
        long car = load[0];
        // Use the committed source mapping even across a pause. The destination may be
        // another identical chest's old cell, or a different carriage's last stop.
        long oldCar = sources[0];
        // A visible, supported load keeps drawing the same entities at the endpoint. In
        // particular, do not send a zero scale and wait for terrain packets on another channel.
        boolean mounted = carriage ? keepRig(world, load) : !moving;
        boolean complete = false;
        try {
            if (!Double.isFinite(offset) || Math.abs(offset) > 1 || !loaded(world, car)) {
                return;
            }
            int sceneryCount = 0;
            for (int i = 0; i < load.length; i++) {
                long pos = load[i];
                String name = id(world, pos);
                if (name.isEmpty() || BlockType.EMPTY_KEY.equals(name) || scene.current.containsKey(pos)
                    || carriage && pos == car && !CARRIAGE.equals(name) && !CAR.equals(name)) {
                    return;
                }
                boolean scenery = !PARTS.contains(name);
                if (scenery) {
                    sceneryCount++;
                }
                long old = sources[i];
                Prop prop = scene.previous.get(old);
                if (prop != null && prop.frame == scene.frame) prop = null;
                if (prop == null) {
                    Prop resting = scene.landed.get(old);
                    if (resting != null && resting.car == oldCar && name.equals(resting.part)) {
                        prop = scene.landed.remove(old);
                    }
                }
                if (prop == null || prop.car != oldCar || prop.scenery() != scenery) {
                    prop = new Prop(scenery);
                }
                prop.car = car;
                prop.linear = !carriage;
                prop.mounted = mounted;
                prop.payload = mounted && pos == car ? load : null;
                prop.frame = scene.frame;
                scene.current.put(pos, prop);
                var center = center(pos).add(axis.dx * offset, axis.dy * offset, axis.dz * offset);
                if (moving) RailRiders.carried(world, name, pos, center, 0);
                if (moving) MovingFire.follow(world, name, pos, center);
                if (Instruments.isBell(name)) BellTravel.show(world, pos, center);
                if (LinearMotion.CONTACT.equals(name)) MovingContacts.show(world, pos, center, null);
                if (!prop.move(world, pos, name, center, moving) || !prop.setParked(world, false)) {
                    return;
                }
                if (!moving) MovingUse.parked(prop.live(world));
            }
            var root = scene.current.get(car);
            if (moving) {
                if (root.hull == null) root.hull = new MovingHull();
                String[] ids = new String[load.length];
                int[] turns = new int[load.length];
                for (int i = 0; i < load.length; i++) {
                    var part = scene.current.get(load[i]);
                    ids[i] = part.scenery() ? part.visual : part.part;
                    turns[i] = part.rotation.index();
                }
                var origin = center(car).add(axis.dx * offset, axis.dy * offset, axis.dz * offset);
                if (!root.hull.show(world, car, load, ids, turns, origin, new Quaterniond(), Map.of(),
                        i -> scene.current.get(load[i]).live(world))) return;
            } else root.releaseSurface(world);
            // Only hardware has a real Sliding state. Mask ordinary cells for viewers alone.
            long[] scenery = sceneryCount == 0 ? NO_SCENERY : new long[sceneryCount];
            int next = 0;
            for (long pos : load) {
                if (scene.current.get(pos).scenery()) {
                    scenery[next++] = pos;
                } else if (moving) {
                    Prop prop = scene.current.get(pos);
                    String mask = CONTROL.equals(prop.part) && prop.full ? MotionControl.SLIDING_PAUSED : SLIDING;
                    if (!Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), mask)) return;
                }
            }
            if (moving) root.updateCover(world, load, scenery);
            else root.updateCover(world, scenery);
            if (!moving) {
                for (long pos : load) {
                    Prop old = scene.landed.put(pos, scene.current.remove(pos));
                    if (old != null) old.remove(world);
                }
            }
            complete = true;
        } finally {
            if (!complete) {
                for (long pos : load) {
                    Prop prop = scene.current.get(pos);
                    if (prop != null && prop.car == car) {
                        scene.current.remove(pos);
                        scene.restore(world, pos);
                        prop.remove(world);
                    }
                }
                reveal(world, load);
            }
        }
    }

    private static Vector3d center(long pos) {
        return new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5);
    }

    /** A different mechanism can inherit an already masked block during a transfer. */
    static void reveal(World world, long[] load) {
        GantryDisplays scene = of(world);
        for (long pos : load) {
            scene.restore(world, pos);
        }
    }

    void recovered(long pos) {
        uncover.add(pos);
    }

    void finish(World world) {
        // Clear the old table in one pass so a long train does not shrink and regrow it every tick.
        var entries = previous.long2ObjectEntrySet().fastIterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            long pos = entry.getLongKey();
            Prop prop = entry.getValue();
            if (prop.frame != frame) {
                // Park before revealing any part of this load. Otherwise the client can
                // interpolate the last moving sample over an already working or docked tool.
                if (!current.containsKey(pos) && !current.containsKey(prop.car) && prop.land(world, pos)) {
                    landed.put(pos, prop);
                    if (!prop.mounted) arrivals.add(pos);
                } else {
                    restore(world, pos);
                    prop.remove(world);
                }
                // Another piston may have taken a masked part one cell away as this load broke up.
                if (!prop.scenery()) {
                    for (Direction side : Direction.ALL) {
                        uncover.add(BlockPos.offset(pos, side));
                    }
                }
            }
            if (!prop.scenery() && !current.containsKey(pos)) {
                uncover.add(pos);
            }
        }
        previous.clear();
        for (long pos : uncover) {
            restore(world, pos);
        }
        uncover.clear();
        try {
            if (!arrivals.isEmpty()) publishStops(world);
        } finally {
            finishLandings(world);
        }
        // Retire every old cover first. A new carriage can now occupy some of those cells.
        for (Prop prop : current.values()) {
            if (prop.cover != null) {
                // A native block update from the commit can arrive after the first mask.
                prop.cover.mask.hide(world, frame == prop.cover.refreshAt);
            }
        }
    }

    private void restore(World world, long pos) {
        if (current.containsKey(pos) || mounted(world, pos) || !loaded(world, pos)) {
            return;
        }
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!MASKS.contains(Blocks.state(world, x, y, z))) {
            return;
        }
        String name = id(world, pos);
        if (PARTS.contains(name)) {
            String state = MobileWorkshop.attachment(name) ? MobileWorkshop.displayState(world, pos) : Blocks.DEFAULT_STATE;
            if (CONTROL.equals(name) && MotionControl.paused(world, pos)) state = MotionControl.PAUSED;
            if (!Blocks.setState(world, x, y, z, state)
                && !Blocks.setState(world, x, y, z, Blocks.DEFAULT_STATE)) {
                return;
            }
            Prop prop = landed.get(pos);
            // Normal stops send the whole assembly together. Recoveries have no moving
            // model to hide, but still need their live block before a section refresh.
            if (prop == null || prop.frame + 1 != frame) {
                publish(world, pos);
            }
            if (prop != null && "Working".equals(state)) {
                working.add(prop.car);
            }
        }
    }

    private void finishLandings(World world) {
        var entries = landed.long2ObjectEntrySet().fastIterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            long pos = entry.getLongKey();
            Prop prop = entry.getValue();
            if (prop.mounted) {
                // A stationary stroke is only valid while its actuator renews it. A carriage
                // can release at every stop or only on returning to its starting section.
                if (prop.linear && prop.frame != frame || current.containsKey(pos) || current.containsKey(prop.car)
                    || !mounted(world, prop.car) || !prop.matches(world, pos) || !prop.atRest(world, pos, frame)) {
                    entries.remove();
                    restore(world, pos);
                    prop.remove(world);
                }
                continue;
            }
            long age = frame - prop.frame - 1;
            if (age == 0) {
                // The carriage owns the scenery mask. Its moving parts are already hidden.
                prop.updateCover(world, NO_SCENERY);
                // A short tool stroke can take several screw ticks. Keep the same load
                // ready for the next step, out of sight while the real tool animates.
                boolean job = working.contains(prop.car);
                prop.retireAt = frame + (job ? Math.clamp(world.getTps(), RESTART_TICKS, 40) : RESTART_TICKS);
            }
            if (frame >= prop.retireAt || current.containsKey(pos) || current.containsKey(prop.car)
                || !prop.matches(world, pos) || !prop.refreshCargo(world, pos)) {
                entries.remove();
                prop.remove(world);
            }
        }
        working.clear();
    }

    /**
     * The tracker normally sends a scale change on its next pass. A direct block update
     * beats it by a tick, showing the interpolated tool over its stationary twin. Deliver
     * the same zero scale to existing viewers immediately before the new blocks.
     * Entity and terrain updates use separate channels, so each needs its own write.
     */
    private void publishStops(World world) {
        for (var viewer : world.getPlayerRefs()) {
            var player = viewer.getReference();
            var tracking = player == null || !player.isValid() ? null
                : player.getStore().getComponent(player, EntityTrackerSystems.EntityViewer.getComponentType());
            var hide = new ArrayList<EntityUpdate>();
            var batch = new ArrayList<ToClientPacket>();
            for (long pos : arrivals) {
                Prop prop = landed.get(pos);
                if (prop == null) continue;
                var ref = prop.live(world);
                if (tracking != null && ref != null && tracking.visible.contains(ref)) {
                    var update = prop.parkedUpdate(ref);
                    if (update != null) hide.add(update);
                }
                // Native scenery is revealed by the carriage's per-viewer cover.
                if (!prop.scenery()) {
                    var cell = liveCell(world, pos, viewer);
                    if (cell != null) batch.add(cell);
                }
            }
            if (!hide.isEmpty()) {
                viewer.getPacketHandler().writeNoCache(new EntityUpdates(null, hide.toArray(EntityUpdate[]::new)));
            }
            if (!batch.isEmpty()) viewer.getPacketHandler().write(batch.toArray(ToClientPacket[]::new));
        }
    }

    private static void publish(World world, long pos) {
        for (var viewer : world.getPlayerRefs()) {
            var cell = liveCell(world, pos, viewer);
            if (cell != null) viewer.getPacketHandler().writeNoCache(cell);
        }
    }

    private static boolean tracks(World world, long pos, PlayerRef viewer) {
        return viewer.getChunkTracker().isLoaded(world.getChunkStore(), ChunkUtil.chunkCoordinate(BlockPos.x(pos)),
            ChunkUtil.chunkCoordinate(BlockPos.y(pos)), ChunkUtil.chunkCoordinate(BlockPos.z(pos)));
    }

    @Nullable
    private static ServerSetBlock liveCell(World world, long pos, PlayerRef viewer) {
        if (!tracks(world, pos, viewer)) return null;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var chunks = world.getChunkStore();
        var section = Blocks.section(world, x, y, z);
        return section == null ? null : new ServerSetBlock(chunks.getNetworkId(), x, y, z,
            section.get(x, y, z), (short) section.getFiller(x, y, z), (byte) section.getRotationIndex(x, y, z));
    }

    /** Match both the working face and the twist of the placed block, independently of travel. */
    private record Pose(String suffix, Rotation3f turn) {
        private static final String[] FACES = {"Down", "Up", "North", "South", "West", "East"};

        // A dropped prop faces the other way in X/Z before the entity rotation is applied.
        // Convert the baked mesh axes here so the model and the placed block stay unchanged.
        private static Vector3d itemVector(int x, int y, int z) {
            return new Vector3d(-x, y, -z);
        }

        @Nullable
        static Pose of(RotationTuple rotation) {
            Direction face = Direction.of(Blocks.rotate(rotation, 0, 1, 0));
            var actual = Blocks.rotate(rotation, 1, 0, 0);
            var work = itemVector(face.dx, face.dy, face.dz);
            // The east/west meshes are turned about Z. The other four keep +X fixed.
            var right = face.axis() == 0 ? itemVector(0, -face.sign(), 0) : itemVector(1, 0, 0);
            for (int quarter : new int[]{0, 1, -1, 2}) {
                float angle = (float) (quarter * Math.PI / 2);
                // Horizontal faces need half a turn of yaw. Vertical faces can twist freely in yaw.
                var turn = new Rotation3f(face.axis() == 0 ? angle : 0, face.axis() == 1 ? angle : (float) Math.PI,
                    face.axis() == 2 ? angle : 0);
                if (turn.transform(new Vector3d(right)).distanceSquared(actual.x, actual.y, actual.z) < 1e-6
                    && turn.transform(new Vector3d(work)).distanceSquared(face.dx, face.dy, face.dz) < 1e-6) {
                    return new Pose(FACES[face.ordinal()], turn);
                }
            }
            return null;
        }
    }

    /** One viewer mask per carriage, retained between ticks of the same step. */
    private record Cover(long[] cells, BlockMasks.Frame mask, long refreshAt, @Nullable long[] parked) {}

    /** No strong reference from a cached scene back to the world or its entity store. */
    private static final class Prop {
        long car;
        long frame;
        private final BlockProp block;
        private Cover cover;
        private MovingHull hull;
        private UUID uuid;
        private WeakReference<Ref<EntityStore>> reference;
        private String part;
        private String visual;
        private boolean full;
        private long retireAt;
        private boolean parked;
        private boolean filler;
        private boolean mounted;
        private boolean linear;
        private long[] payload;
        private RotationTuple rotation;
        private Pose pose;

        Prop(boolean scenery) {
            block = scenery ? new BlockProp() : null;
        }

        boolean scenery() {
            return block != null;
        }

        void updateCover(World world, long[] cells) { updateCover(world, cells, null); }

        void releaseSurface(World world) {
            if (hull == null) return;
            hull.remove(world);
            hull = null;
        }

        void updateCover(World world, long[] cells, @Nullable long[] parkedCells) {
            if (cover != null && (!Arrays.equals(cover.cells, cells) || !Arrays.equals(cover.parked, parkedCells))) {
                cover.mask.restore(world);
                cover = null;
            }
            if (cover == null && cells.length > 0) {
                cover = new Cover(cells, new BlockMasks.Frame(cells, parkedCells != null), frame + 1, parkedCells);
            }
        }

        @Nullable
        Ref<EntityStore> live(World world) {
            if (block != null) {
                return block.live(world);
            }
            if (uuid == null) {
                return null;
            }
            var ref = reference.get();
            if (ref == null || !ref.isValid()) {
                ref = world.getEntityStore().getRefFromUUID(uuid);
            }
            return ref != null && ref.isValid() && ref.getStore() == world.getEntityStore().getStore() ? ref : null;
        }

        void remove(World world) {
            releaseSurface(world);
            updateCover(world, NO_SCENERY);
            if (block != null) {
                block.remove(world);
                return;
            }
            var ref = live(world);
            if (ref != null) {
                ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            }
        }

        boolean matches(World world, long pos) {
            if (!part.equals(id(world, pos)) || !rotation.equals(Blocks.rotation(world,
                BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)))) {
                return false;
            }
            String carriage = id(world, car);
            return (linear || CARRIAGE.equals(carriage) || CAR.equals(carriage)) && (filler || live(world) != null);
        }

        boolean land(World world, long pos) {
            // A detached tool hands its action back to the real block.
            if (!mounted && MobileWorkshop.tool(part)) return false;
            if (!matches(world, pos) || !mounted && !setParked(world, true)) {
                return false;
            }
            if (filler) return true;
            var ref = live(world);
            MovingUse.parked(ref);
            var transform = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) {
                return false;
            }
            releaseSurface(world);
            if (cover != null && cover.parked != null) updateCover(world, mounted ? cover.parked : NO_SCENERY);
            // Finish the last fraction at the exact endpoint, even on a sudden brake.
            transform.setPosition(center(pos));
            return true;
        }

        @Nullable
        EntityUpdate parkedUpdate(Ref<EntityStore> ref) {
            var store = ref.getStore();
            var network = store.getComponent(ref, NetworkId.getComponentType());
            if (network == null) return null;
            ComponentUpdate update;
            if (scenery()) {
                update = new BlockUpdate(BlockType.getAssetMap().getIndex(part), 0f);
            } else {
                var item = store.getComponent(ref, ItemComponent.getComponentType());
                if (item == null || ItemStack.isEmpty(item.getItemStack())) return null;
                update = new ItemUpdate(item.getItemStack().toPacket(), 0f);
            }
            return new EntityUpdate(network.getId(), null, new ComponentUpdate[]{update});
        }

        boolean atRest(World world, long pos, long tick) {
            if (pos == car) {
                if (!linear) {
                    if (((tick + car) & 7) == 0 && !keepRig(world, payload)) return false;
                    Direction side = facing(world, car);
                    long socket = BlockPos.offset(car, side.opposite());
                    if (!GANTRY.equals(id(world, socket)) || facing(world, socket).axis() == side.axis()) {
                        return false;
                    }
                }
                if (cover != null) cover.mask.hide(world, tick == cover.refreshAt);
            }
            if (scenery()) return true;
            if (!refreshCargo(world, pos)) return false;
            String mask = SLIDING;
            if (CONTROL.equals(part)) {
                // Keep the button clickable and its latched state authoritative through a stop.
                boolean paused = MotionControl.paused(world, pos);
                if (paused != full && !move(world, pos, part, center(pos), false)) return false;
                if (paused) mask = MotionControl.SLIDING_PAUSED;
            } else if (MobileWorkshop.tool(part)) {
                String action = MobileWorkshop.mountedAction(world, pos);
                var ref = live(world);
                if (ref == null || !MountedTool.pose(ref, action)) return false;
                // Preserve the real interface's extended collision and the cutters' particles.
                if ("Extending".equals(action) || "Linked".equals(action)) mask = "SlidingLinked";
                if ("Working".equals(action) && !DEPLOYER.equals(part)) mask = "SlidingWorking";
            }
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            return mask.equals(Blocks.state(world, x, y, z)) || Blocks.setState(world, x, y, z, mask);
        }

        boolean refreshCargo(World world, long pos) {
            if (!MobileWorkshop.cargo(part)) {
                return true;
            }
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var hold = MobileHold.at(world, x, y, z);
            if (hold == null) {
                return false;
            }
            if (hold.filled() != full) {
                // Arrival pickup or a port can change a hold during the handoff.
                if (!move(world, pos, part, center(pos), false)) {
                    return false;
                }
                if (mounted) return true;
                String state = full ? "Full" : Blocks.DEFAULT_STATE;
                if (!state.equals(Blocks.state(world, x, y, z)) && Blocks.setState(world, x, y, z, state)) {
                    publish(world, pos);
                }
            }
            return true;
        }

        boolean setParked(World world, boolean value) {
            if (filler || parked == value) {
                return true;
            }
            var ref = live(world);
            if (ref == null) {
                return false;
            }
            var scale = ref.getStore().getComponent(ref, EntityScaleComponent.getComponentType());
            float size = scenery() ? 1f : HARDWARE_SCALE;
            if (scale == null) {
                // Native scenery normally has no scale override. Add one on its first stop.
                scale = new EntityScaleComponent(size);
                ref.getStore().addComponent(ref, EntityScaleComponent.getComponentType(), scale);
            }
            scale.setScale(value ? 0f : size);
            parked = value;
            return true;
        }

        boolean move(World world, long pos, String name, Vector3d center, boolean moving) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var orientation = Blocks.rotation(world, x, y, z);
            if (block != null) {
                var type = Blocks.type(world, x, y, z);
                part = name;
                visual = type == null ? name : type.getId();
                rotation = orientation;
                filler = Blocks.origin(world, x, y, z) != pos;
                if (filler) {
                    block.remove(world);
                    parked = false;
                    return true;
                }
                return type != null && block.move(world, type.getId(), orientation.index(), center, 0);
            }
            boolean filled = CONTROL.equals(name) && MotionControl.paused(world, pos);
            if (MobileWorkshop.cargo(name)) {
                var hold = MobileHold.at(world, x, y, z);
                if (hold == null) {
                    return false;
                }
                filled = hold.filled();
            }
            var store = world.getEntityStore().getStore();
            var ref = live(world);
            boolean tool = MobileWorkshop.tool(name);
            if (ref == null || !name.equals(part) || !orientation.equals(rotation) || filled != full) {
                if (!orientation.equals(rotation)) {
                    pose = Pose.of(orientation);
                }
                if (pose == null) {
                    return false;
                }
                String state = !filled ? "_" : CONTROL.equals(name) ? "_Paused_" : "_Full_";
                String suffix = name.substring("Kinetic_".length()) + state + pose.suffix;
                if (tool) {
                    // A player turning the tool changes the baked direction. Stopping never does.
                    if (ref != null) store.removeEntity(ref, RemoveReason.REMOVE);
                    ref = MountedTool.spawn(store, "Kinetic_Mounted_" + suffix, center, pose.turn);
                } else {
                    String key = "Kinetic_Sliding_" + suffix;
                    Item item = Item.getAssetMap().getAsset(key);
                    if (item == null || !key.equals(item.getId()) || !item.isVariant() || item.hasBlockType()
                        || item.getModel() == null || item.getTexture() == null) {
                        return false;
                    }
                    var stack = new ItemStack(key, 1);
                    if (ref == null) {
                        var shown = new ItemDisplays.Shown(stack, center, pose.turn.yaw(), pose.turn.pitch(), HARDWARE_SCALE);
                        ref = ItemDisplays.spawn(store, shown);
                    } else {
                        var component = store.getComponent(ref, ItemComponent.getComponentType());
                        if (component == null) return false;
                        stack.setOverrideDroppedItemAnimation(true);
                        component.setItemStack(stack);
                    }
                }
                if (tool || uuid == null || reference.get() != ref) {
                    if (ref == null || !ref.isValid()) {
                        return false;
                    }
                    var identity = store.getComponent(ref, UUIDComponent.getComponentType());
                    if (identity == null) {
                        store.removeEntity(ref, RemoveReason.REMOVE);
                        return false;
                    }
                    uuid = identity.getUuid();
                    reference = new WeakReference<>(ref);
                }
                part = name;
                rotation = orientation;
                full = filled;
            }
            if (tool && moving && !MountedTool.pose(ref, MobileWorkshop.socket(name) ? Blocks.DEFAULT_STATE : "Moving")) {
                return false;
            }
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) {
                return false;
            }
            if (!transform.getRotation().equals(pose.turn)) {
                transform.setRotation(new Rotation3f(pose.turn));
            }
            if (!transform.getPosition().equals(center)) {
                transform.setPosition(center);
            }
            return true;
        }
    }
}
