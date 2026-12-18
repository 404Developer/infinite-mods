package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.BlockProp;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A wagon keeps its display key and each attached block keeps its entity through rail joints. */
public final class WagonDisplays {
    private static final class Models {
        static final Models COMPACT = new Models("Kinetic_", 8, 6);
        static final Models STANDARD = new Models("Kinetic_Standard_", 11, 8);
        static final Models WIDE = new Models("Kinetic_Wide_", 11, 8);
        static final ItemStack MOUNT = new ItemStack("Kinetic_Sliding_Piston_Head_Up", 1);

        static final ItemStack CHEST = new ItemStack(CartWorks.CHEST + "_Frame", 1);
        static final ItemStack FURNACE = new ItemStack(CartWorks.FURNACE + "_Frame", 1);
        final ItemStack empty, loaded, axle, bogie, cart, wheel, riser;
        final double axleY, spacing;

        Models(String prefix, int axleHeight, int axleOffset) {
            empty = new ItemStack(prefix + "Cargo_Wagon_Empty", 1);
            loaded = new ItemStack(prefix + "Cargo_Wagon_Loaded", 1);
            axle = new ItemStack(prefix + "Rail_Wheel", 1);
            bogie = new ItemStack(prefix + "Train_Bogie_Frame", 1);
            cart = new ItemStack(prefix + "Workshop_Cart_Frame", 1);
            wheel = new ItemStack(prefix + "Bogie_Wheel", 1);
            riser = new ItemStack(prefix + "Bogie_Riser", 1);
            // Model dimensions are measured from the floor. The pose pivots at the block centre.
            axleY = axleHeight / 32.0 - .5;
            spacing = axleOffset / 32.0;
        }
    }

    private static final ItemDisplays PARTS = new ItemDisplays();
    private static final AtomicLong IDS = new AtomicLong();
    // A native grid holds its world. Keep these views on the world's store so unloading it releases them.
    private static ResourceType<EntityStore, Bodies> bodyType;
    public static final class Bodies implements Resource<EntityStore> {
        private final Long2ObjectOpenHashMap<WagonBodyView> views = new Long2ObjectOpenHashMap<>();
        @Override public Bodies clone() { return new Bodies(); }
    }

    static void setup(JavaPlugin plugin) {
        bodyType = plugin.getEntityStoreRegistry().registerResource(Bodies.class, Bodies::new);
    }

    private static Long2ObjectOpenHashMap<WagonBodyView> bodies(World world) {
        return world.getEntityStore().getStore().getResource(bodyType).views;
    }

    private WagonDisplays() {}

    /** The uncollectable chassis, two rolling axles and optional mounting plate. */
    public static List<ItemStack> shown(World world, int x, int y, int z) {
        Rail rail = Rail.at(world, x, y, z);
        if (rail == null) return List.of();
        long key = rail.car == null ? GateTransit.views(world).display(pack(x, y, z))
            : rail.car.display;
        if (key == 0) return List.of();
        return PARTS.shown(world, x(key), y(key), z(key)).stream().filter(s -> !ItemStack.isEmpty(s)).toList();
    }

    /** Displays in part order. Several tiles may share a native carrier. Only the wagon owns recoverable items. */
    public static List<Ref<EntityStore>> bodyEntities(World world, int x, int y, int z) {
        var bodies = bodies(world);
        Rail rail = Rail.at(world, x, y, z);
        if (rail == null || rail.car == null || rail.car.spacer || rail.car.body == null) return List.of();
        var view = bodies.get(rail.car.display);
        if (view == null || view.body != rail.car.body) return List.of();
        var refs = new ArrayList<Ref<EntityStore>>(view.size());
        for (int i = 0; i < view.size(); i++) {
            var ref = view.live(world, i);
            if (ref == null) return List.of();
            refs.add(ref);
        }
        return List.copyOf(refs);
    }

    /** Retire the native props as soon as disassembly restores the real blocks. */
    @SuppressWarnings("deprecation") // An interaction during ECS processing must leave removal to the rail tick.
    static void clearBody(World world, Wagon wagon) {
        RailPlatforms.clear(world, wagon);
        if (world.getEntityStore().getStore().isProcessing()) return;
        var bodies = bodies(world);
        var view = bodies.remove(wagon.display);
        if (view != null) view.remove(world);
    }

    /** Directly fitted seats are owned by the riders. Use the same native prop transform as glued seats. */
    static boolean showFitting(World world, BlockProp prop, String id, WagonPose physical) {
        var center = RailSeat.fitted(physical);
        if (!loaded(world, center, null)) {
            prop.remove(world);
            return false;
        }
        return WagonBodyView.move(world, prop, id, center, physical.rotation(RailSeat.FRONT));
    }

    static void show(World world, long[] cars, GateViews gates) {
        var bodies = bodies(world);
        var sections = new Long2ByteOpenHashMap();
        RailPlatforms.begin(world);
        // Reset at the start so even an interrupted pass cannot keep a retired wagon alive.
        for (var view : bodies.values()) view.seen = false;
        int count = gates.count();
        long[] active = new long[cars.length + count];
        if (count > 0) gates.keep(world, active, bodies);
        for (long pos : cars) {
            Rail rail = Railways.at(world, pos);
            if (rail == null || rail.car == null || rail.car.spacer || gates.hidden(rail.car)) continue;
            Wagon w = rail.car;
            if (w.display == 0) w.display = IDS.incrementAndGet();
            w.displayPos = pos;
            active[count++] = w.display;
            // Both bogies keep turning on their own rails. Only the owner displays the shared body.
            var bogie = WagonPose.physical(world, pos, w);
            if (w.index == 0) w.effects.show(world, w, bogie);
            var body = w.body == null ? bogie : WagonPose.loadedBody(world, pos, w);
            boolean mounted = w.buddy != 0 || w.fitting != null || w.body != null;
            boolean deck = w.body == null ? mounted : body != null && showBody(world, bodies, sections, w, body);
            var models = w.extended ? LongBogies.show(world, pos, w, bogie, rail.gauge())
                : chassis(w, bogie, mounted, rail.gauge());
            for (int i = 0; i < models.length; i++) {
                if (models[i] != null && !loaded(world, models[i].at(), sections)) models[i] = null;
            }
            PARTS.show(world, w.display, models);
            RailPlatforms.show(world, w, bogie, body == null ? bogie : body, deck, rail.gauge());
        }
        RailPlatforms.finish(world);
        PARTS.keep(world, count == active.length ? active : Arrays.copyOf(active, count));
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

    private static boolean showBody(World world, Long2ObjectOpenHashMap<WagonBodyView> bodies,
                                    Long2ByteOpenHashMap sections, Wagon wagon, WagonPose pose) {
        long key = wagon.display;
        var body = wagon.body;
        var parts = body.parts(); // Excludes any blocks already restored during an interrupted disassembly.
        if (parts.isEmpty() || parts.size() > WagonBody.LIMIT) return false;
        var view = bodies.get(key);
        if (view == null || view.size() != parts.size()) {
            if (view != null) view.remove(world);
            view = new WagonBodyView(parts.size());
            bodies.put(key, view);
        }
        view.seen = true;
        return view.update(world, sections, wagon, pose);
    }

    /** Check a section once per display pass, even when it contains thousands of carried blocks. */
    static boolean loaded(World world, Vector3d center, @Nullable Long2ByteOpenHashMap sections) {
        if (!center.isFinite()) return false;
        int x = (int) Math.floor(center.x), y = (int) Math.floor(center.y), z = (int) Math.floor(center.z);
        if (sections == null) return Blocks.sectionRef(world, x, y, z) != null;
        long section = pack(ChunkUtil.chunkCoordinate(x), ChunkUtil.indexSection(y), ChunkUtil.chunkCoordinate(z));
        byte state = sections.get(section);
        if (state != 0) return state > 0;
        boolean present = Blocks.sectionRef(world, x, y, z) != null;
        sections.put(section, (byte) (present ? 1 : -1));
        return present;
    }

    /** Fixed slots keep the same chassis and wheel entities when only the mount changes. */
    static ItemDisplays.Shown[] chassis(Wagon wagon, WagonPose pose, boolean mounted, int gauge) {
        if (wagon.spacer) return new ItemDisplays.Shown[0];
        Models models = switch (gauge) {
            case Rail.WIDE -> Models.WIDE;
            case Rail.STANDARD -> Models.STANDARD;
            default -> Models.COMPACT;
        };
        // Rolling, turning and pitching all use the physical front. Reversing travel leaves the lamps in place.
        float yaw = (float) pose.turn(Direction.NORTH);
        float pitch = (float) pose.pitch();
        float spin = (float) (wagon.wheel + pose.pitch());
        var center = pose.center(0, -.25, 0, Direction.NORTH);
        var front = pose.center(0, models.axleY, -models.spacing, Direction.NORTH);
        var rear = pose.center(0, models.axleY, models.spacing, Direction.NORTH);
        ItemStack chassis, wheel;
        ItemDisplays.Shown support = null;
        if (CartWorks.rolling(wagon)) {
            chassis = CartWorks.isBogie(wagon.frame.getItemId()) ? models.bogie : models.cart;
            if (gauge == Rail.COMPACT && CartWorks.CHEST.equals(wagon.frame.getItemId())) chassis = Models.CHEST;
            if (gauge == Rail.COMPACT && CartWorks.FURNACE.equals(wagon.frame.getItemId())) chassis = Models.FURNACE;
            wheel = models.wheel;
            if (mounted) support = new ItemDisplays.Shown(models.riser, center, yaw, pitch, 2f);
        } else {
            // The mounting shaft occupies the display crate. The manifest stays on the wagon.
            chassis = mounted || wagon.cargo == null ? models.empty : models.loaded;
            wheel = models.axle;
            if (mounted && gauge != Rail.COMPACT) {
                support = new ItemDisplays.Shown(models.riser, center, yaw, pitch, 2f);
            } else if (mounted) {
                var plate = pose.center(0, .25, 0, Direction.NORTH);
                support = new ItemDisplays.Shown(Models.MOUNT, plate, yaw, pitch, 1f);
            }
        }
        return new ItemDisplays.Shown[] {
            new ItemDisplays.Shown(chassis, center, yaw, pitch, 2f),
            new ItemDisplays.Shown(wheel, front, yaw, spin, 2f),
            new ItemDisplays.Shown(wheel, rear, yaw, spin, 2f), support
        };
    }
}
