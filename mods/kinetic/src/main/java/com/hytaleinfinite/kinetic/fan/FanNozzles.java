package com.hytaleinfinite.kinetic.fan;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import org.joml.Vector3d;

/** A fan blowing into the spherical manifold exchanges its straight stream for radial airflow. */
public final class FanNozzles {
    public static final String BLOCK = "Kinetic_Fan_Nozzle";
    private static final double INTAKE_GAP = 1.5;
    private static final double EPSILON = 1e-7;
    private static ComponentType<ChunkStore, Nozzle> type;

    private FanNozzles() {}

    /** Transient observations belong to this particular loaded nozzle and are discarded on removal. */
    public static final class Nozzle implements Component<ChunkStore> {
        private float speed;
        private int refresh;
        private List<Ref<EntityStore>> nearby = List.of();

        @Override
        public Nozzle clone() {
            return new Nozzle();
        }
    }

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(Nozzle.class, "KineticFanNozzle",
            BuilderCodec.builder(Nozzle.class, Nozzle::new).build());
        IdleStock.register(type, false, nozzle -> nozzle.speed == 0 && nozzle.nearby.isEmpty(), BLOCK);
        Inspector.register(FanNozzles::inspect);
    }

    public static void start(JavaPlugin plugin) {
        BlockTracker nozzles = new BlockTracker(type) {};
        plugin.getChunkStoreRegistry().registerSystem(nozzles);
        WorldTicks.register(world -> {
            long[] positions = nozzles.positions(world);
            if (positions.length == 0) {
                return;
            }
            Arrays.sort(positions);
            var networks = KineticNetworks.of(world);
            for (long pos : positions) {
                tick(world, networks, pos);
            }
        });
    }

    static boolean inFront(World world, int x, int y, int z, Direction front) {
        return type != null && BlockEntities.get(type, world, x + front.dx, y + front.dy, z + front.dz) != null;
    }

    private static void tick(World world, KineticNetworks networks, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        Nozzle nozzle = BlockEntities.get(type, world, x, y, z);
        if (nozzle == null) {
            return;
        }
        // Any face can accept the fan. The fastest wins and ties follow the same face order every tick.
        float speed = 0;
        for (Direction d : Direction.ALL) {
            int fx = x + d.dx, fy = y + d.dy, fz = z + d.dz;
            if (Fans.at(world, fx, fy, fz) == null || Fans.front(world, fx, fy, fz) != d.opposite()) {
                continue;
            }
            float rpm = networks.speed(fx, fy, fz);
            if (Math.abs(rpm) > Math.abs(speed)) {
                speed = rpm;
            }
        }
        if (speed != nozzle.speed) {
            nozzle.nearby = List.of();
            nozzle.refresh = 0;
            nozzle.speed = speed;
        }
        Blocks.setState(world, x, y, z, speed == 0 ? Blocks.DEFAULT_STATE : speed > 0 ? "Blow" : "Draw");
        if (speed == 0) {
            return;
        }
        double reach = AirStream.reach(speed);
        Vector3d centre = new Vector3d(x + .5, y + .5, z + .5);
        var store = world.getEntityStore().getStore();
        if (--nozzle.refresh <= 0) {
            double r = reach / 2;
            nozzle.nearby = Fans.search(world, store, new Vector3d(centre).sub(r, r, r), new Vector3d(centre).add(r, r, r));
            nozzle.refresh = Math.max(1, Math.round(world.getTps() * .25f));
        }
        boolean pushing = speed > 0;
        long turn = world.getTick() + (pos ^ (pos >>> 32));
        for (var entity : nozzle.nearby) {
            if (entity.isValid()) {
                move(world, store, entity, centre, reach, pushing, turn);
            }
        }
        if (turn % Math.max(2, 14 - (int) (reach * .65)) == 0) {
            wisp(centre, store, pushing);
        }
    }

    private static void move(World world, Store<EntityStore> store, Ref<EntityStore> entity, Vector3d centre,
                             double reach, boolean pushing, long turn) {
        var transform = store.getComponent(entity, TransformComponent.getComponentType());
        if (transform == null || store.getComponent(entity, PreventPickup.getComponentType()) != null) {
            return;
        }
        boolean item = store.getComponent(entity, ItemComponent.getComponentType()) != null;
        var states = item ? null : Pushing.states(store, entity);
        if (states != null && (states.flying || states.passenger || states.mounting || states.crouching)) {
            return;
        }
        Vector3d point = new Vector3d(transform.getPosition()).add(0, item ? .125 : .5, 0);
        Vector3d ray = new Vector3d(point).sub(centre);
        double distance = ray.length();
        if (!Double.isFinite(distance) || distance < (pushing ? .5 : INTAKE_GAP) || distance >= reach ||
                Math.max(Math.abs(ray.x), Math.max(Math.abs(ray.y), Math.abs(ray.z))) > reach / 2 + (item ? .125 : .5)
                || !visible(world, centre, ray)) {
            return;
        }
        // An item level with the nozzle should slide along the ground, not be driven into it.
        if (Math.abs(ray.y) <= .5) {
            ray.y = 0;
        }
        double force = (reach - distance) * (pushing ? 1 : -1) / distance;
        if (item) {
            ray.mul(force * 1.25);
            Fans.drift(world, store, entity, transform, ray.x, ray.y, ray.z, turn);
        } else {
            ray.mul(Math.copySign(Math.min(Fans.MOST_PUSH, Math.abs(force) * distance * 1.6), force) / distance);
            Pushing.push(world, entity, ray, !Pushing.isMoving(store, entity));
        }
    }

    /** Visit each crossed cell once, stopping at an unloaded section or a shape the ray touches. */
    private static boolean visible(World world, Vector3d centre, Vector3d ray) {
        int x = (int) Math.floor(centre.x), y = (int) Math.floor(centre.y), z = (int) Math.floor(centre.z);
        int dx = (int) Math.signum(ray.x), dy = (int) Math.signum(ray.y), dz = (int) Math.signum(ray.z);
        double sx = 1 / Math.abs(ray.x), sy = 1 / Math.abs(ray.y), sz = 1 / Math.abs(ray.z);
        double tx = sx * .5, ty = sy * .5, tz = sz * .5;
        while (true) {
            double next = Math.min(tx, Math.min(ty, tz));
            if (next >= 1 - EPSILON) {
                return true;
            }
            if (tx <= next + EPSILON) {
                tx += sx;
                x += dx;
            }
            if (ty <= next + EPSILON) {
                ty += sy;
                y += dy;
            }
            if (tz <= next + EPSILON) {
                tz += sz;
                z += dz;
            }
            var block = Blocks.type(world, x, y, z);
            if (block == null) {
                return false;
            }
            if (Blocks.isClear(block)) {
                continue;
            }
            for (Box box : Blocks.boxes(world, x, y, z)) {
                if (intersects(centre, ray, x, y, z, box)) {
                    return false;
                }
            }
        }
    }

    private static boolean intersects(Vector3d centre, Vector3d ray, int x, int y, int z, Box box) {
        double near = 0, far = 1;
        for (int i = 0; i < 3; i++) {
            double p = centre.get(i) - (i == 0 ? x : i == 1 ? y : z);
            double v = ray.get(i);
            double lo = box.min.get(i), hi = box.max.get(i);
            if (Math.abs(v) < EPSILON) {
                if (p <= lo || p >= hi) {
                    return false;
                }
                continue;
            }
            double a = (lo - p) / v, b = (hi - p) / v;
            near = Math.max(near, Math.min(a, b));
            far = Math.min(far, Math.max(a, b));
            if (near >= far - EPSILON) {
                return false;
            }
        }
        return true;
    }

    private static void wisp(Vector3d centre, Store<EntityStore> store, boolean pushing) {
        var random = ThreadLocalRandom.current();
        Direction face = Direction.ALL[random.nextInt(Direction.ALL.length)];
        Direction movement = pushing ? face : face.opposite();
        String way = movement.name().charAt(0) + movement.name().substring(1).toLowerCase(Locale.ROOT);
        double offset = pushing ? .56 : 1.38;
        Vector3d at = new Vector3d(centre).add(face.dx * offset, face.dy * offset, face.dz * offset);
        ParticleUtil.spawnParticleEffect(Fans.WISP + way + "_Slow", at, store);
    }

    static void inspect(World world, int x, int y, int z, List<String> lines) {
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (block == null) {
            return;
        }
        Airing catalyst = Airing.screen(block.getId());
        if (catalyst != null) {
            lines.add(switch (catalyst) {
                case WASHING -> "Washing · flour becomes dough, crushed metals yield bars";
                case SMOKING -> "Smoking · dough becomes bread, raw pies bake";
                case BLASTING -> "Blasting · smelts ore, destroys items it cannot smelt";
                case HAUNTING -> "Haunting · sand becomes ash, stone turns mossy";
            });
            lines.add("Blow a fan through here toward a depot or belt");
            return;
        }
        if (!BLOCK.equals(block.getId())) {
            return;
        }
        Nozzle nozzle = BlockEntities.get(type, world, x, y, z);
        if (nozzle == null || nozzle.speed == 0) {
            lines.add("Nozzle idle · aim a running fan into this block");
            return;
        }
        String radius = Format.number((float) AirStream.reach(nozzle.speed) / 2);
        lines.add("Nozzle " + (nozzle.speed > 0 ? "blowing outward" : "drawing inward") + " · " + radius + " blocks per side");
        lines.add("Reverse the fan to change direction. Crouch to resist");
    }
}
