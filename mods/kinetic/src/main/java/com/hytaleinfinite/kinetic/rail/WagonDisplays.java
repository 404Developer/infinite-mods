package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A wagon keeps its display key and each attached block keeps its entity through rail joints. */
public final class WagonDisplays {
    private static final class Models {
        static final ItemStack EMPTY = new ItemStack("Kinetic_Cargo_Wagon_Empty", 1);
        static final ItemStack LOADED = new ItemStack("Kinetic_Cargo_Wagon_Loaded", 1);
        static final ItemStack AXLE = new ItemStack("Kinetic_Rail_Wheel", 1);
        static final ItemStack MOUNT = new ItemStack("Kinetic_Sliding_Piston_Head_Up", 1);
        static final ItemStack BOGIE = new ItemStack("Kinetic_Train_Bogie_Frame", 1);
        static final ItemStack CART = new ItemStack("Kinetic_Workshop_Cart_Frame", 1);
        static final ItemStack WHEEL = new ItemStack("Kinetic_Bogie_Wheel", 1);
        static final ItemStack RISER = new ItemStack("Kinetic_Bogie_Riser", 1);
    }

    private static final ItemDisplays PARTS = new ItemDisplays();
    private static final AtomicLong IDS = new AtomicLong();
    private static final Map<World, Long2ObjectOpenHashMap<BodyView>> BODIES =
        Collections.synchronizedMap(new WeakHashMap<>());

    private WagonDisplays() {}

    /** The uncollectable chassis, two rolling axles and optional mounting plate. */
    public static List<ItemStack> shown(World world, int x, int y, int z) {
        Rail rail = Rail.at(world, x, y, z);
        if (rail == null || rail.car == null || rail.car.display == 0) return List.of();
        long key = rail.car.display;
        return PARTS.shown(world, x(key), y(key), z(key)).stream().filter(s -> !ItemStack.isEmpty(s)).toList();
    }

    /** Live block displays in carried-part order. The wagon owns the only recoverable items. */
    public static List<Ref<EntityStore>> bodyEntities(World world, int x, int y, int z) {
        var bodies = BODIES.get(world);
        if (bodies == null) return List.of();
        Rail rail = Rail.at(world, x, y, z);
        if (rail == null || rail.car == null || rail.car.body == null) return List.of();
        BodyView view = bodies.get(rail.car.display);
        if (view == null || view.body != rail.car.body) return List.of();
        var refs = new ArrayList<Ref<EntityStore>>(view.parts.length);
        for (BlockProp part : view.parts) {
            var ref = part.live(world);
            if (ref == null) return List.of();
            refs.add(ref);
        }
        return List.copyOf(refs);
    }

    /** Retire the native props as soon as disassembly restores the real blocks. */
    @SuppressWarnings("deprecation") // An interaction during ECS processing must leave removal to the rail tick.
    static void clearBody(World world, Wagon wagon) {
        RailPlatforms.clear(world, wagon);
        var bodies = BODIES.get(world);
        if (bodies == null || world.getEntityStore().getStore().isProcessing()) return;
        BodyView view = bodies.remove(wagon.display);
        if (view != null) view.remove(world);
    }

    static void show(World world, long[] cars) {
        var bodies = BODIES.computeIfAbsent(world, ignored -> new Long2ObjectOpenHashMap<>());
        RailPlatforms.begin(world);
        // Reset at the start so even an interrupted pass cannot keep a retired wagon alive.
        for (var view : bodies.values()) view.seen = false;
        int count = 0;
        for (long pos : cars) {
            Rail rail = Railways.at(world, pos);
            if (rail == null || rail.car == null) continue;
            Wagon w = rail.car;
            if (w.display == 0) w.display = IDS.incrementAndGet();
            w.displayPos = pos;
            cars[count++] = w.display;
            WagonPose pose = WagonPose.at(pos, w.in, w.out, w.phase);
            boolean mounted = w.fitting != null || w.body != null && showBody(world, bodies, w, pose);
            showChassis(world, w, pose.oriented(w), mounted);
            RailPlatforms.show(world, w, pose, mounted);
        }
        RailPlatforms.finish(world);
        PARTS.keep(world, count == cars.length ? cars : Arrays.copyOf(cars, count));
        // RailTraffic runs this pass even when the last wagon leaves its loaded chunk.
        var views = bodies.values().iterator();
        while (views.hasNext()) {
            var view = views.next();
            if (!view.seen) {
                view.remove(world);
                views.remove();
            }
        }
    }

    private static boolean showBody(World world, Long2ObjectOpenHashMap<BodyView> bodies, Wagon wagon, WagonPose pose) {
        long key = wagon.display;
        var body = wagon.body;
        var parts = body.parts(); // Excludes any blocks already restored during an interrupted disassembly.
        if (parts.isEmpty() || parts.size() > WagonBody.LIMIT) return false;
        BodyView view = bodies.get(key);
        if (view == null || view.parts.length != parts.size()) {
            if (view != null) view.remove(world);
            view = new BodyView(parts.size());
            bodies.put(key, view);
        }
        view.seen = true;
        boolean complete = false;
        try {
            complete = view.update(world, wagon, pose);
            return complete;
        } finally {
            if (!complete) view.remove(world);
        }
    }

    private static final class BodyView {
        final BlockProp[] parts;
        final Vector3d[] centers;
        WagonBody body;
        WagonPose pose;
        boolean seen;

        BodyView(int size) {
            parts = new BlockProp[size];
            Arrays.setAll(parts, i -> new BlockProp());
            centers = new Vector3d[size];
        }

        boolean update(World world, Wagon wagon, WagonPose at) {
            var next = wagon.body;
            var blocks = next.parts();
            if (next != body) {
                for (var block : blocks) {
                    var type = BlockType.getAssetMap().getAsset(block.id());
                    if (type == null || type == BlockType.EMPTY || type.isUnknown()) return false;
                }
            }
            if (next != body || !at.equals(pose)) {
                for (int i = 0; i < parts.length; i++) {
                    var p = blocks.get(i);
                    centers[i] = at.center(p.dx(), p.dy(), p.dz(), next.forward());
                }
                body = next;
                pose = at;
            }
            // A parked car can straddle a chunk boundary. Never respawn a partial body each tick.
            for (var p : centers) {
                int x = (int) Math.floor(p.x), y = (int) Math.floor(p.y), z = (int) Math.floor(p.z);
                if (Blocks.sectionRef(world, x, y, z) == null) return false;
            }
            double yaw = pose.turn(body.forward());
            for (int i = 0; i < parts.length; i++) {
                var p = blocks.get(i);
                boolean seat = RailRiders.isSeat(p.id());
                String id = seat ? RailRiders.visual(world, wagon, p) : p.id();
                if (!parts[i].move(world, id, p.rotation(), centers[i], yaw)) return false;
                if (seat) RailSeatTargets.attach(world, wagon, p, parts[i]);
            }
            return true;
        }

        void remove(World world) {
            for (var part : parts) part.remove(world);
        }
    }

    private static void showChassis(World world, Wagon w, WagonPose pose, boolean mounted) {
        Vector3d centre = new Vector3d(pose.x(), pose.y() - .25, pose.z());
        double dx = pose.dx(), dz = pose.dz();
        float yaw = (float) pose.turn(Direction.NORTH);
        final double spacing = 6 / 32.0;
        var front = new Vector3d(centre).add(dx * spacing, 0, dz * spacing);
        var rear = new Vector3d(centre).add(-dx * spacing, 0, -dz * spacing);
        if (CartWorks.rolling(w)) {
            var chassis = CartWorks.BOGIE.equals(w.frame.getItemId()) ? Models.BOGIE : Models.CART;
            PARTS.show(world, w.display,
                new ItemDisplays.Shown(chassis, centre, yaw, 2f),
                new ItemDisplays.Shown(Models.WHEEL, front, yaw, (float) w.wheel, 2f),
                new ItemDisplays.Shown(Models.WHEEL, rear, yaw, (float) w.wheel, 2f),
                mounted ? new ItemDisplays.Shown(Models.RISER, centre, yaw, 2f) : null);
            return;
        }
        // The deck is half a block below the body. The shaft and brass plate span this gap.
        var mount = mounted ? new ItemDisplays.Shown(Models.MOUNT, new Vector3d(centre).add(0, .5, 0), yaw, 1f) : null;
        // The mounting shaft occupies the ordinary wagon's display crate. The manifest stays on the wagon.
        var chassis = mounted || w.cargo == null ? Models.EMPTY : Models.LOADED;
        PARTS.show(world, w.display,
            new ItemDisplays.Shown(chassis, centre, yaw, 2f),
            new ItemDisplays.Shown(Models.AXLE, front, yaw, (float) w.wheel, 2f),
            new ItemDisplays.Shown(Models.AXLE, rear, yaw, (float) w.wheel, 2f), mount);
    }
}
