package com.hytaleinfinite.circuitry.transmission;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemDisplays.Shown;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.WorldCache;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** World props shared by nearby players. Each moving part keeps one network identity for its trip. */
final class TransmissionDisplays {
    private static final WorldCache<TransmissionDisplays> WORLDS = new WorldCache<>();
    private static final float BLOCK_SCALE = 2f;
    private static final int ZAP_RANGE = 48;
    private static final int ZAPS_PER_TICK = 2;
    record Route(long start, long end, long key) {}
    record Segment(Shown cold, Shown live, Vector3d start, Vector3d end, int strand) {}
    private final Map<Route, Group> groups = new HashMap<>();
    private int zaps;

    static TransmissionDisplays of(World world) {
        return WORLDS.computeIfAbsent(world, ignored -> new TransmissionDisplays());
    }

    void begin() {
        zaps = 0;
        groups.values().forEach(group -> group.visible = false);
    }

    void conductors(java.util.function.BiConsumer<Route, Segment[]> visitor) {
        groups.forEach((route, group) -> {
            if (group.fixed != null) visitor.accept(route, group.fixed);
        });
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
    private record Part(UUID id, WeakReference<Ref<EntityStore>> ref, String itemId) {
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
        final Segment[] fixed;
        boolean visible;
        double zapWait;

        Group(Segment[] fixed) {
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
            var at = shown.at();
            String itemId = shown.item().getItemId();
            var store = world.getEntityStore().getStore();
            var ref = entity(world, slot);
            if (ref == null) {
                entities[slot] = null;
                ref = ItemDisplays.spawn(store, shown);
                if (ref == null || !ref.isValid()) {
                    return;
                }
                var uuid = store.getComponent(ref, UUIDComponent.getComponentType());
                if (uuid == null) {
                    store.removeEntity(ref, RemoveReason.REMOVE);
                    return;
                }
                entities[slot] = new Part(uuid.getUuid(), new WeakReference<>(ref), itemId);
            } else if (!itemId.equals(entities[slot].itemId)) {
                // Keep both the network identity and the prop's no-bobbing flag across power edges.
                var item = store.getComponent(ref, ItemComponent.getComponentType());
                if (item == null) {
                    remove(world, slot);
                    return;
                }
                var stack = new ItemStack(itemId, 1);
                stack.setOverrideDroppedItemAnimation(true);
                item.setItemStack(stack);
                var old = entities[slot];
                entities[slot] = new Part(old.id, old.ref, itemId);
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

    private static boolean loaded(World world, Vector3d at) {
        return Blocks.sectionRef(world, (int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z)) != null;
    }

    void span(World world, long from, boolean terminalA, long to, boolean terminalB, long key,
              boolean energized, boolean transferring) {
        var group = groups.computeIfAbsent(new Route(from, to, key),
            ignored -> new Group(wires(world, from, terminalA, to, terminalB)));
        group.visible = true;
        for (int i = 0; i < group.fixed.length; i++) {
            var segment = group.fixed[i];
            var shown = energized ? segment.live : segment.cold;
            if (loaded(world, shown.at())) {
                group.show(world, i, shown);
            } else {
                group.remove(world, i);
            }
        }
        group.zapWait -= (transferring ? 3.0 : 1.0) / Math.max(1, world.getTps());
        if (energized && group.zapWait <= 0) {
            zap(world, group, key);
        }
    }

    /** One short discharge on a visible conductor. A long span costs the same as a short one. */
    private void zap(World world, Group group, long key) {
        var random = new SplittableRandom(key ^ world.getTick());
        group.zapWait = random.nextDouble(1.5, 2.7);
        if (zaps >= ZAPS_PER_TICK || group.fixed.length == 0 || world.getPlayerRefs().isEmpty()) {
            return;
        }
        var store = world.getEntityStore().getStore();
        var players = store.getResource(EntityModule.get().getPlayerSpatialResourceType()).getSpatialStructure();
        List<Ref<EntityStore>> nearby = new ArrayList<>();
        int first = random.nextInt(group.fixed.length);
        for (int i = 0; i < group.fixed.length; i++) {
            int slot = (first + i) % group.fixed.length;
            if (group.entities[slot] == null) {
                continue;
            }
            var segment = group.fixed[slot];
            var at = new Vector3d(segment.start).lerp(segment.end, random.nextDouble(.1, .9));
            if (!loaded(world, at)) {
                continue;
            }
            players.collect(at, ZAP_RANGE, nearby);
            nearby.removeIf(ref -> !ref.isValid() || ref.getStore() != store);
            if (!nearby.isEmpty()) {
                ParticleUtil.spawnParticleEffect("Circuitry_Line_Zap", at, nearby, store);
                zaps++;
                return;
            }
        }
    }

    private static Vector3i turned(World world, long pos, int x, int z) {
        var rotation = Blocks.rotation(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return Blocks.rotate(rotation, x, 0, z);
    }

    private static Vector3d centre(long pos, double height) {
        return new Vector3d(BlockPos.x(pos) + .5, BlockPos.y(pos) + height, BlockPos.z(pos) + .5);
    }

    private static Segment[] wires(World world, long from, boolean terminalA, long to, boolean terminalB) {
        List<Segment> segments = new ArrayList<>();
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
        } else if (terminalA && terminalB) {
            // Two sockets on the same vertical axis otherwise put every segment on its twin.
            offset.x = .20;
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
                    String id = "Circuitry_Transmission_Span_" + mesh;
                    float scale = (float) (BLOCK_SCALE * 1.02 * size / mesh);
                    segments.add(new Segment(
                        new Shown(new ItemStack(id, 1), middle, angles.yaw(), angles.pitch(), scale),
                        new Shown(new ItemStack(id + "_Live", 1), middle, angles.yaw(), angles.pitch(), scale),
                        previous, next, side));
                }
                previous = next;
            }
        }
        return segments.toArray(Segment[]::new);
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
        return centre(pos, DronePose.DECK).add(offset.x, 0, offset.z);
    }

    private static double facing(World world, long pos) {
        var direction = turned(world, pos, 0, 1);
        return Math.atan2(direction.x, direction.z);
    }

    void flight(World world, long from, long to, DroneStation pad) {
        double duration = pad.duration();
        var pose = DronePose.at(deck(world, from), facing(world, from), deck(world, to), facing(world, to),
            pad.progress() * duration, duration);
        showFlight(world, new Route(from, to, pad.active), pad, pose);
    }

    /** Only the local half of a world crossing is visible. No lookup touches another world's deck. */
    void crossing(World world, long pos, DroneStation pad) {
        boolean departure = pad.departing();
        if (!pad.foreign() || departure && pad.progress() >= .5 || !departure && (!pad.receiving() || pad.progress() < .5)) return;
        double yaw = facing(world, pos);
        var pier = deck(world, pos);
        var sky = new Vector3d(pier).add(8 * Math.sin(yaw), 16, 8 * Math.cos(yaw));
        double seconds = pad.duration();
        var pose = DronePose.at(departure ? pier : sky, yaw, departure ? sky : pier, yaw, seconds * pad.progress(), seconds);
        showFlight(world, new Route(pos, pos, pad.key(pad.selected())), pad, pose);
    }

    private void showFlight(World world, Route route, DroneStation pad, DronePose pose) {
        var at = pose.pivot();
        double yaw = pose.yaw();
        var parts = new Shown[6];
        parts[0] = new Shown(new ItemStack("Circuitry_Cargo_Drone", 1), at, (float) yaw, BLOCK_SCALE);
        var rotor = new ItemStack("Circuitry_Drone_Rotor", 1);
        for (int i = 0; i < 4; i++) {
            int sx = (i & 1) == 0 ? -1 : 1;
            int sz = (i & 2) == 0 ? -1 : 1;
            var spindle = new Vector3d(sx * .5, 10.0 / 32, sz * 14.0 / 32).rotateY(yaw).add(at);
            float angle = (float) Math.IEEEremainder(yaw + sx * sz * pose.spin(), Math.PI * 2);
            parts[i + 1] = new Shown(rotor, spindle, angle, BLOCK_SCALE);
        }
        var sling = new Vector3d(at).add(0, -7.5 / 32, 0);
        var cargo = pad.cargo();
        if (ItemStack.isEmpty(cargo)) {
            var canister = new ItemStack(com.hytaleinfinite.api.fluid.FluidContainers.EMPTY);
            cargo = com.hytaleinfinite.api.fluid.FluidContainers.fill(canister, pad.fluidType());
            if (ItemStack.isEmpty(cargo)) cargo = canister;
        }
        parts[5] = new Shown(cargo, sling, (float) yaw, .5f);

        // Never leave a free rotor or cargo sample at the edge of a sleeping section.
        for (var part : parts) {
            if (!loaded(world, part.at())) {
                return;
            }
        }
        var group = groups.computeIfAbsent(route, ignored -> new Group(null));
        group.visible = true;
        for (int i = 0; i < parts.length; i++) {
            group.show(world, i, parts[i]);
        }
    }
}
