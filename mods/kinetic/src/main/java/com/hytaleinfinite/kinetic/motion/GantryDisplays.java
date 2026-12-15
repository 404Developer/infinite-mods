package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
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
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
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
        GantryDisplays scene = WORLDS.get(world);
        return scene != null && (scene.current.containsKey(pos) || scene.previous.containsKey(pos));
    }

    /** Live display references, in load order with the carriage first. Empty when settled. */
    public static List<Ref<EntityStore>> entities(World world, long car) {
        GantryDisplays scene = WORLDS.get(world);
        if (scene == null || !scene.current.containsKey(car)) {
            return List.of();
        }
        List<Ref<EntityStore>> result = new ArrayList<>();
        for (Prop prop : scene.current.values()) {
            if (prop.car == car) {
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
            for (long pos : load) {
                String name = id(world, pos);
                if (name.isEmpty() || scene.current.containsKey(pos)
                    || pos == car && !CARRIAGE.equals(name) && !CAR.equals(name)) {
                    return;
                }
                if (!PARTS.contains(name)) {
                    // Ordinary building materials have no matching mask. Leave them visible.
                    continue;
                }
                long old = LinearMotion.offset(pos, axis, delta);
                Prop prop = scene.previous.get(old);
                if (prop == null || prop.frame == scene.frame || prop.car != oldCar) {
                    prop = new Prop();
                }
                prop.car = car;
                prop.frame = scene.frame;
                scene.current.put(pos, prop);
                if (!prop.move(world, pos, name, axis, offset)) {
                    return;
                }
            }
            // Do not hide any hardware until the entire set of native props is available.
            for (long pos : load) {
                if (scene.current.containsKey(pos)
                    && !Blocks.setState(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), SLIDING)) {
                    return;
                }
            }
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
                for (Direction side : Direction.ALL) {
                    uncover.add(BlockPos.offset(pos, side));
                }
            }
            if (!current.containsKey(pos)) {
                uncover.add(pos);
            }
        }
        previous.clear();
        for (long pos : uncover) {
            restore(world, pos);
        }
        uncover.clear();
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

    /** Each model already faces along local +Y. Match any additional turn about that axis. */
    private record Pose(String suffix, Rotation3f turn) {
        private static final String[] FACES = {"Down", "Up", "North", "South", "West", "East"};

        @Nullable
        static Pose of(RotationTuple rotation) {
            Direction face = Direction.of(Blocks.rotate(rotation, 0, 1, 0));
            var actual = Blocks.rotate(rotation, 1, 0, 0);
            // The east/west meshes are turned about Z. The other four keep +X fixed.
            var right = face.axis() == 0 ? new Vector3d(0, -face.sign(), 0) : new Vector3d(1, 0, 0);
            for (int quarter : new int[]{0, 1, -1, 2}) {
                float angle = (float) (quarter * Math.PI / 2);
                var turn = new Rotation3f(face.axis() == 0 ? angle : 0, face.axis() == 1 ? angle : 0,
                    face.axis() == 2 ? angle : 0);
                var vector = turn.transform(new Vector3d(right));
                if (vector.distanceSquared(actual.x, actual.y, actual.z) < 1e-6) {
                    return new Pose(FACES[face.ordinal()], turn);
                }
            }
            return null;
        }
    }

    /** No strong reference from a cached scene back to the world or its entity store. */
    private static final class Prop {
        long car;
        long frame;
        private UUID uuid;
        private WeakReference<Ref<EntityStore>> reference;
        private String part;
        private boolean full;
        private RotationTuple rotation;
        private Pose pose;

        @Nullable
        Ref<EntityStore> live(World world) {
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
            var ref = live(world);
            if (ref != null) {
                ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            }
        }

        boolean move(World world, long pos, String name, Direction axis, double offset) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var center = new Vector3d(x + .5 + axis.dx * offset, y + .5 + axis.dy * offset, z + .5 + axis.dz * offset);
            var orientation = Blocks.rotation(world, x, y, z);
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
