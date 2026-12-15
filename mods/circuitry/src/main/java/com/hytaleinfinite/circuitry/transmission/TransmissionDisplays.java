package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemDisplays.Shown;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** World props shared by nearby players. Each moving part keeps one network identity for its trip. */
final class TransmissionDisplays {
    private static final Map<World, TransmissionDisplays> WORLDS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final float BLOCK_SCALE = 2f;
    private record Route(long start, long end, long key) {}
    private final Map<Route, Group> groups = new HashMap<>();

    static TransmissionDisplays of(World world) {
        return WORLDS.computeIfAbsent(world, ignored -> new TransmissionDisplays());
    }

    void begin() {
        groups.values().forEach(group -> group.visible = false);
    }

    void finish(World world) {
        groups.values().removeIf(group -> {
            if (group.visible) {
                return false;
            }
            for (int i = 0; i < group.entities.length; i++) {
                group.remove(world, i);
            }
            return true;
        });
    }

    /** Never retain a world through an entity reference. Fall back to its ID if the reference expires. */
    private record Part(UUID id, WeakReference<Ref<EntityStore>> ref) {
        private Ref<EntityStore> live(World world) {
            Ref<EntityStore> entity = ref.get();
            if (entity == null || !entity.isValid()) {
                entity = world.getEntityStore().getRefFromUUID(id);
            }
            return entity != null && entity.isValid() && entity.getStore() == world.getEntityStore().getStore() ? entity : null;
        }
    }

    private static final class Group {
        final Part[] entities;
        final Shown[] fixed;
        boolean visible;

        Group(Shown[] fixed) {
            this.fixed = fixed;
            entities = new Part[fixed == null ? 6 : fixed.length];
        }

        private Ref<EntityStore> entity(World world, int slot) {
            var part = entities[slot];
            return part == null ? null : part.live(world);
        }

        void remove(World world, int slot) {
            var ref = entity(world, slot);
            if (ref != null) {
                ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
            }
            entities[slot] = null;
        }

        void show(World world, int slot, Shown shown) {
            visible = true;
            var at = shown.at();
            if (Blocks.sectionRef(world, (int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z)) == null) {
                remove(world, slot);
                return;
            }
            var store = world.getEntityStore().getStore();
            var ref = entity(world, slot);
            if (ref == null) {
                ref = ItemDisplays.spawn(store, shown);
                if (ref == null || !ref.isValid()) {
                    return;
                }
                var uuid = store.getComponent(ref, UUIDComponent.getComponentType());
                if (uuid == null) {
                    store.removeEntity(ref, RemoveReason.REMOVE);
                    return;
                }
                entities[slot] = new Part(uuid.getUuid(), new WeakReference<>(ref));
            }
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) {
                remove(world, slot);
                return;
            }
            if (!transform.getPosition().equals(at)) {
                transform.setPosition(new Vector3d(at));
            }
            var rotation = transform.getRotation();
            if (rotation.yaw() != shown.yaw() || rotation.pitch() != shown.pitch()) {
                transform.setRotation(new Rotation3f(shown.pitch(), shown.yaw(), 0));
                var head = store.getComponent(ref, HeadRotation.getComponentType());
                if (head != null) {
                    head.setRotation(new Rotation3f(0, shown.yaw(), 0));
                }
            }
        }
    }

    void span(World world, long from, boolean terminalA, long to, boolean terminalB, long key) {
        var group = groups.computeIfAbsent(new Route(from, to, key),
            ignored -> new Group(wires(world, from, terminalA, to, terminalB)));
        for (int i = 0; i < group.fixed.length; i++) {
            group.show(world, i, group.fixed[i]);
        }
    }

    private static Vector3i turned(World world, long pos, int x, int z) {
        var rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return Blocks.rotate(rotation, x, 0, z);
    }

    private static Vector3d centre(long pos, double height) {
        return new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + height, BlockPos.z(pos) + .5);
    }

    private static Shown[] wires(World world, long from, boolean terminalA, long to, boolean terminalB) {
        List<Shown> segments = new ArrayList<>();
        var a = turned(world, from, terminalA ? 0 : 1, 0);
        var b = turned(world, to, terminalB ? 0 : 1, 0);
        // When two poles face one another, connect the nearest arms without crossing the wires.
        if (a.x * b.x + a.z * b.z < 0) {
            b.negate();
        }
        // Along a crossbar both lines would coincide. Give each a little lateral clearance.
        var offset = new Vector3d(BlockPos.z(from) - BlockPos.z(to), 0, BlockPos.x(to) - BlockPos.x(from));
        var arm = terminalA ? b : a;
        if (offset.lengthSquared() > 0) {
            offset.normalize();
            offset.mul(.20 * Math.max(0, 1 - 4 * Math.abs(arm.x * offset.x + arm.z * offset.z)));
        }
        for (int side : new int[]{-1, 1}) {
            var start = centre(from, .85).add(a.x * side, 0, a.z * side);
            var end = centre(to, .85).add(b.x * side, 0, b.z * side);
            double length = start.distance(end);
            int steps = Math.clamp((int) Math.ceil(length), 2, 12);
            double sag = sag(world, start, end, steps, length);
            Vector3d previous = start;
            for (int i = 1; i <= steps; i++) {
                double t = (double) i / steps;
                double bend = 4 * t * (1 - t);
                var next = new Vector3d(start).lerp(end, t).add(side * bend * offset.x, -bend * sag, side * bend * offset.z);
                double size = previous.distance(next);
                if (size > .001) {
                    // Pick a close mesh length so uniform entity scaling keeps the wire gauge stable.
                    int mesh = 1;
                    while (mesh < 64 && size > mesh * Math.sqrt(2)) {
                        mesh *= 2;
                    }
                    var angles = Rotation3f.lookAt(previous, next);
                    var middle = new Vector3d(previous).lerp(next, .5);
                    segments.add(new Shown(new ItemStack("Circuitry_Transmission_Span_" + mesh, 1),
                        middle, angles.yaw(), angles.pitch(), (float) (BLOCK_SCALE * 1.02 * size / mesh)));
                }
                previous = next;
            }
        }
        return segments.toArray(Shown[]::new);
    }

    /** Keep a low span above a solid floor, but let a line across a valley hang freely. */
    private static double sag(World world, Vector3d start, Vector3d end, int steps, double length) {
        double drop = Math.min(4, length * .05);
        for (int i = 1; i < steps; i++) {
            double t = (double) i / steps;
            double bend = 4 * t * (1 - t);
            var at = new Vector3d(start).lerp(end, t);
            int lowest = (int) Math.floor(at.y - drop * bend - .12);
            for (int y = (int) Math.floor(at.y) - 1; y >= lowest; y--) {
                var below = Blocks.type(world, (int) Math.floor(at.x), y, (int) Math.floor(at.z));
                if (below != null && !Blocks.isClear(below)) {
                    drop = Math.clamp((at.y - y - 1.12) / bend, 0, drop);
                    break;
                }
            }
        }
        return drop;
    }

    static Vector3d deck(World world, long pos) {
        Vector3i offset = turned(world, pos, 0, -1);
        return centre(pos, 1.25).add(offset.x, 0, offset.z);
    }

    private static double facing(World world, long pos) {
        var direction = turned(world, pos, 0, 1);
        return Math.atan2(direction.x, direction.z);
    }

    private static double ease(double t) {
        t = Math.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    private static double turn(double from, double to, double amount) {
        return from + Math.IEEEremainder(to - from, 2 * Math.PI) * amount;
    }

    void flight(World world, long from, long to, DroneStation pad) {
        var group = groups.computeIfAbsent(new Route(from, to, pad.links.key(0)), ignored -> new Group(null));
        var start = deck(world, from);
        var end = deck(world, to);
        double t = pad.progress();
        double duration = pad.duration();
        double rise = ease(t * duration);
        double descent = ease((1 - t) * duration);
        double cruise = ease((t * duration - .75) / (duration - 1.5));
        double clearance = Math.min(6, 2.25 + .06 * start.distance(end));
        var at = new Vector3d(start).lerp(end, cruise).add(0, clearance * rise * descent, 0);
        double course = Math.atan2(end.x - start.x, end.z - start.z);
        double yaw = turn(turn(facing(world, from), course, rise), facing(world, to), 1 - descent);
        group.show(world, 0, new Shown(new ItemStack("Circuitry_Cargo_Drone", 1), at, (float) yaw, BLOCK_SCALE));
        double spin = (world.getTick() % 60) * Math.PI * 7 / 30;
        for (int i = 0; i < 4; i++) {
            int sx = (i & 1) == 0 ? -1 : 1;
            int sz = (i & 2) == 0 ? -1 : 1;
            var spindle = new Vector3d(sx * .5, 10.0 / 32, sz * 14.0 / 32).rotateY(yaw).add(at);
            float angle = (float) Math.IEEEremainder(yaw + sx * sz * spin, Math.PI * 2);
            group.show(world, i + 1, new Shown(new ItemStack("Circuitry_Drone_Rotor", 1), spindle, angle, BLOCK_SCALE));
        }
        var sling = new Vector3d(at).add(0, -7.5 / 32, 0);
        group.show(world, 5, new Shown(pad.cargo(), sling, (float) yaw, .5f));
    }
}
