package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.bearing.BlockMasks;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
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
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;
import static com.hytaleinfinite.kinetic.mobile.MobileWorkshop.*;

/** World-thread pictures of committed gantry loads. Only the real blocks own collision and storage. */
public final class GantryDisplays {
    static final String SLIDING = "Sliding";
    static final Set<String> PARTS = Set.of(CARRIAGE, CHASSIS, ADHESIVE, CAR, DRILL, SAW, HARVESTER, DEPLOYER,
        CHEST, TANK, ITEMS, FLUID);
    private static final long[] NO_SCENERY = new long[0];
    private static final Map<World, GantryDisplays> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());

    // Positions in the two frames are distinct keys even when the same prop crosses into its neighbour.
    private Long2ObjectLinkedOpenHashMap<Prop> previous = new Long2ObjectLinkedOpenHashMap<>();
    private Long2ObjectLinkedOpenHashMap<Prop> current = new Long2ObjectLinkedOpenHashMap<>();
    private final LongOpenHashSet uncover = new LongOpenHashSet();
    private long frame;

    private GantryDisplays() {}

    static void setup() {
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

    /** A tool or hold can change its real data while its normal model is covered. */
    public static boolean hidden(World world, long pos) {
        Prop prop = display(world, pos);
        return prop != null && !prop.scenery();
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
        var free = previous;
        previous = current;
        current = free;
    }

    /** Place each picture at its committed cell plus the screw's signed fraction along its axis. */
    static void show(World world, long[] load, Direction axis, double offset) {
        GantryDisplays scene = of(world);
        if (load.length == 0 || scene.current.containsKey(load[0])) {
            return;
        }
        long car = load[0];
        // After a step the picture trails its new real cell. Transfer the whole group from
        // the same previous carriage, including when two identical neighbouring holds shift.
        Prop previousHere = scene.previous.get(car);
        int delta = previousHere != null && previousHere.car == car ? 0 : (int) Math.signum(offset);
        long oldCar = LinearMotion.offset(car, axis, delta);
        boolean complete = false;
        try {
            if (!Double.isFinite(offset) || Math.abs(offset) > 1 || !loaded(world, car)) {
                return;
            }
            int sceneryCount = 0;
            for (long pos : load) {
                String name = id(world, pos);
                if (name.isEmpty() || BlockType.EMPTY_KEY.equals(name) || scene.current.containsKey(pos)
                    || pos == car && !CARRIAGE.equals(name) && !CAR.equals(name)) {
                    return;
                }
                boolean scenery = !PARTS.contains(name);
                if (scenery) {
                    sceneryCount++;
                }
                long old = LinearMotion.offset(pos, axis, delta);
                Prop prop = scene.previous.get(old);
                if (prop == null || prop.frame == scene.frame || prop.car != oldCar || prop.scenery() != scenery) {
                    prop = new Prop(scenery);
                }
                prop.car = car;
                prop.frame = scene.frame;
                scene.current.put(pos, prop);
                if (!prop.move(world, pos, name, axis, offset)) {
                    return;
                }
            }
            // Only hardware has a real Sliding state. Mask ordinary cells for viewers alone.
            long[] scenery = sceneryCount == 0 ? NO_SCENERY : new long[sceneryCount];
            int next = 0;
            for (long pos : load) {
                if (scene.current.get(pos).scenery()) {
                    scenery[next++] = pos;
                } else if (!Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), SLIDING)) {
                    return;
                }
            }
            scene.current.get(car).updateCover(world, scenery);
            complete = true;
        } finally {
            if (!complete) {
                for (long pos : load) {
                    Prop prop = scene.current.get(pos);
                    if (prop != null && prop.car == car) {
                        scene.current.remove(pos);
                        prop.remove(world);
                    }
                }
                reveal(world, load);
            }
        }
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
                prop.remove(world);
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
        // Retire every old cover first. A new carriage can now occupy some of those cells.
        for (Prop prop : current.values()) {
            if (prop.cover != null) {
                // A native block update from the commit can arrive after the first mask.
                prop.cover.mask.hide(world, frame == prop.cover.refreshAt);
            }
        }
    }

    private void restore(World world, long pos) {
        if (current.containsKey(pos) || !loaded(world, pos)) {
            return;
        }
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!SLIDING.equals(Blocks.state(world, x, y, z))) {
            return;
        }
        String name = id(world, pos);
        if (PARTS.contains(name)) {
            String state = MobileWorkshop.attachment(name) ? MobileWorkshop.displayState(world, pos) : Blocks.DEFAULT_STATE;
            Blocks.setState(world, x, y, z, state);
        }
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
    private record Cover(long[] cells, BlockMasks.Frame mask, long refreshAt) {}

    /** No strong reference from a cached scene back to the world or its entity store. */
    private static final class Prop {
        long car;
        long frame;
        private final BlockProp block;
        private Cover cover;
        private UUID uuid;
        private WeakReference<Ref<EntityStore>> reference;
        private String part;
        private boolean full;
        private RotationTuple rotation;
        private Pose pose;

        Prop(boolean scenery) {
            block = scenery ? new BlockProp() : null;
        }

        boolean scenery() {
            return block != null;
        }

        void updateCover(World world, long[] cells) {
            if (cover != null && !Arrays.equals(cover.cells, cells)) {
                cover.mask.restore(world);
                cover = null;
            }
            if (cover == null && cells.length > 0) {
                cover = new Cover(cells, new BlockMasks.Frame(cells), frame + 1);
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

        boolean move(World world, long pos, String name, Direction axis, double offset) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var center = new Vector3d(x + .5 + axis.dx * offset, y + .5 + axis.dy * offset, z + .5 + axis.dz * offset);
            var orientation = Blocks.rotation(world, x, y, z);
            if (block != null) {
                var type = Blocks.type(world, x, y, z);
                return type != null && block.move(world, type.getId(), orientation.index(), center, 0);
            }
            boolean filled = false;
            if (MobileWorkshop.cargo(name)) {
                var hold = MobileHold.at(world, x, y, z);
                if (hold == null) {
                    return false;
                }
                filled = hold.filled();
            }
            var store = world.getEntityStore().getStore();
            var ref = live(world);
            if (ref == null || !name.equals(part) || !orientation.equals(rotation) || filled != full) {
                if (!orientation.equals(rotation)) {
                    pose = Pose.of(orientation);
                }
                if (pose == null) {
                    return false;
                }
                String key = "Kinetic_Sliding_" + name.substring("Kinetic_".length()) + (filled ? "_Full_" : "_") + pose.suffix;
                Item item = Item.getAssetMap().getAsset(key);
                if (item == null || !key.equals(item.getId()) || !item.isVariant() || item.hasBlockType()
                    || item.getModel() == null || item.getTexture() == null) {
                    return false;
                }
                var stack = new ItemStack(key, 1);
                if (ref == null) {
                    var shown = new ItemDisplays.Shown(stack, center, pose.turn.yaw(), pose.turn.pitch(), 2f);
                    ref = ItemDisplays.spawn(store, shown);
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
                } else {
                    var component = store.getComponent(ref, ItemComponent.getComponentType());
                    if (component == null) {
                        return false;
                    }
                    stack.setOverrideDroppedItemAnimation(true);
                    component.setItemStack(stack);
                }
                part = name;
                rotation = orientation;
                full = filled;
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
