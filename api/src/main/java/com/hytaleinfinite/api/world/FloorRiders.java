package com.hytaleinfinite.api.world;

import com.hypixel.hytale.builtin.blockphysics.BlockPhysicsUtil;
import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.teleport.PendingTeleport;
import com.hypixel.hytale.server.core.modules.entity.teleport.Teleport;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.item.DroppedItems;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One world-thread trip on or beside a mounted load, committed only after the blocks land. */
final class FloorRiders {
    private static final double CONTACT = .09;
    private static final double EPS = 1e-6;
    private record Ride(Ref<EntityStore> ref, Vector3d start, Vector3d end, Box bounds, boolean item, @Nullable Long seat, boolean pushed) {}

    private final LongOpenHashSet checked = new LongOpenHashSet();
    private final List<Ride> rides = new ArrayList<>();
    private final Set<Ref<EntityStore>> aboard = new HashSet<>();

    @Nullable private Map<Long, Long> seats;

    private FloorRiders() {}

    @Nullable
    static FloorRiders plan(World world, Map<Long, Long> moves, Direction axis, int step, Map<Long, Long> platforms,
                            Set<Long> swept) {
        var result = new FloorRiders();
        var low = new Vector3d(Double.POSITIVE_INFINITY);
        var high = new Vector3d(Double.NEGATIVE_INFINITY);
        for (long p : moves.keySet()) {
            low.x = Math.min(low.x, x(p));
            low.y = Math.min(low.y, y(p) - CONTACT);
            low.z = Math.min(low.z, z(p));
            high.x = Math.max(high.x, x(p) + 1);
            high.y = Math.max(high.y, y(p) + 1.5);
            high.z = Math.max(high.z, z(p) + 1);
        }
        boolean turning = (step & 3) != 0 && !swept.isEmpty();
        if (turning) for (long p : swept) {
            low.x = Math.min(low.x, x(p));
            low.y = Math.min(low.y, y(p));
            low.z = Math.min(low.z, z(p));
            high.x = Math.max(high.x, x(p) + 1);
            high.y = Math.max(high.y, y(p) + 1);
            high.z = Math.max(high.z, z(p) + 1);
        }
        Direction sweep = step == 0 ? slide(moves) : null;
        if (sweep != null) {
            low.add(Math.min(0, sweep.dx), -1, Math.min(0, sweep.dz));
            high.add(Math.max(0, sweep.dx), 0, Math.max(0, sweep.dz));
        }
        // Never turn a malformed or disconnected selection into an unbounded spatial query.
        if (high.x - low.x > 512 || high.y - low.y > 512 || high.z - low.z > 512) return null;
        if (BlockMotion.seats != null) {
            var seated = BlockMotion.seats.riders(world, moves.keySet());
            if (seated == null) return null;
            if (!seated.isEmpty()) {
                result.seats = new HashMap<>();
                for (var seat : seated.entrySet()) {
                    long p = seat.getKey();
                    if (axis.dy == 0 && (step & 3) != 0 && !platforms.containsKey(p)) return null;
                    var ref = seat.getValue();
                    if (!ref.isValid() || !result.aboard.add(ref)) return null;
                    var component = ref.getStore().getComponent(ref, BoundingBox.getComponentType());
                    if (component == null) return null;
                    var box = new Box(component.getBoundingBox());
                    box.max.y = Math.max(2, box.max.y);
                    if (box.max.x - box.min.x > 6 || box.max.y - box.min.y > 8 || box.max.z - box.min.z > 6) return null;
                    long to = moves.get(p);
                    var start = new Vector3d(x(p) + .5, y(p), z(p) + .5);
                    var end = new Vector3d(x(to) + .5, y(to), z(to) + .5);
                    result.rides.add(new Ride(ref, start, end, box, false, to, false));
                    result.seats.put(p, to);
                }
            }
        }
        var entities = new LinkedHashSet<>(Creatures.touching(world, low, high));
        var store = world.getEntityStore().getStore();
        for (var player : world.getPlayerRefs()) {
            var ref = player.getReference();
            if (ref != null && ref.isValid() && ref.getStore() == store) entities.add(ref);
        }
        for (var ref : entities) {
            if (!result.aboard.contains(ref) && !result.consider(world, ref, moves, axis, step, platforms, false)) return null;
        }
        List<Ref<EntityStore>> loose = turning || axis.dy != 0 || step == 0 || !platforms.isEmpty()
            ? DroppedItems.within(world, low, high) : List.of();
        for (var ref : loose) result.consider(world, ref, moves, axis, step, platforms, true);
        var landings = new HashMap<Long, Long>();
        moves.forEach((from, to) -> landings.put(to, from));
        if (turning || sweep == Direction.DOWN) {
            Set<Long> danger = turning ? swept : new LongOpenHashSet();
            if (!turning) for (var entry : moves.entrySet()) {
                long from = entry.getKey(), to = entry.getValue();
                if (moves.containsKey(to)) continue;
                var block = Blocks.type(world, x(from), y(from), z(from));
                if (block != null && block.getMaterial() == BlockMaterial.Solid) danger.add(to);
            }
            for (var ref : entities) if (!result.aboard.contains(ref) && ref.isValid()
                && Creatures.isIn(store, ref, low, high) && !result.evade(world, ref, moves, landings, danger, false)) return null;
            for (var ref : loose) if (!result.aboard.contains(ref)
                && !result.evade(world, ref, moves, landings, danger, true)) return null;
        } else if (sweep != null) {
            for (var ref : entities) if (!result.aboard.contains(ref) && ref.isValid()
                && Creatures.isIn(store, ref, low, high)) result.push(world, ref, moves, sweep, false);
            for (var ref : loose) if (!result.aboard.contains(ref)) result.push(world, ref, moves, sweep, true);
        }
        if (result.rides.isEmpty()) return result;
        for (var iterator = result.rides.iterator(); iterator.hasNext();) {
            var ride = iterator.next();
            if (!result.clear(world, moves, landings, ride, axis, step, platforms)) {
                if (!ride.item || ride.pushed) return null;
                iterator.remove();
            }
        }
        return result;
    }

    /** One-cell translations have a common leading face. Rising floors take their riders along. */
    @Nullable private static Direction slide(Map<Long, Long> moves) {
        Direction way = null;
        for (var entry : moves.entrySet()) {
            long p = entry.getKey(), q = entry.getValue();
            if (way == null) {
                way = Direction.of(x(q) - x(p), y(q) - y(p), z(q) - z(p));
                if (way == null || way == Direction.UP) return null;
            }
            if (offset(p, way) != q) return null;
        }
        return way;
    }

    /** Resolve only the penetration of the leading face. A blocked exit cancels the entire write. */
    private void push(World world, Ref<EntityStore> ref, Map<Long, Long> moves, Direction way, boolean item) {
        if (!ref.isValid() || !item && !standing(ref)) return;
        var store = ref.getStore();
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        if (pose == null || !pose.getPosition().isFinite()) return;
        var at = pose.getPosition();
        var bounds = store.getComponent(ref, BoundingBox.getComponentType());
        var box = bounds == null ? null : bounds.getBoundingBox();
        if (box == null && !item) return;
        var low = box == null ? new Vector3d(at) : new Vector3d(at).add(box.min);
        var high = box == null ? new Vector3d(at).add(.01, .01, .01) : new Vector3d(at).add(box.max);
        if (!low.isFinite() || !high.isFinite() || high.x - low.x > 6 || high.y - low.y > 8 || high.z - low.z > 6) return;
        double distance = 0;
        var back = way.opposite();
        for (int i = floor(low.x); i <= floor(high.x - EPS); i++)
            for (int j = floor(low.y + EPS); j <= floor(high.y - EPS); j++)
                for (int k = floor(low.z); k <= floor(high.z - EPS); k++) {
                    long to = pack(i, j, k), from = offset(to, back);
                    if (moves.containsKey(to) || !moves.containsKey(from)) continue;
                    var block = Blocks.type(world, x(from), y(from), z(from));
                    if (block == null || block.getMaterial() != BlockMaterial.Solid) continue;
                    double need = switch (way) {
                        case EAST -> i + 1 - low.x;
                        case WEST -> high.x - i;
                        case SOUTH -> k + 1 - low.z;
                        case NORTH -> high.z - k;
                        default -> 0;
                    };
                    distance = Math.max(distance, need);
                }
        if (distance <= 0 || distance > 1 + EPS) return;
        var end = new Vector3d(at).add(way.dx * (distance + .005), 0, way.dz * (distance + .005));
        if (!item) {
            int level = (int) Math.round(low.y);
            if (Math.abs(low.y - level) > CONTACT || !top(world, pack(floor(end.x), level - 1, floor(end.z)))) return;
        }
        if (aboard.add(ref)) rides.add(new Ride(ref, new Vector3d(at), end, box, item, null, true));
    }

    @Nullable
    static Runnable stepAside(World world, Set<Long> swept, Set<Ref<EntityStore>> bystanders) {
        var result = new FloorRiders();
        var store = world.getEntityStore().getStore();
        for (var ref : bystanders) {
            if (!ref.isValid() || ref.getStore() != store) return null;
            boolean item = store.getComponent(ref, ItemComponent.getComponentType()) != null;
            if (!result.evade(world, ref, Map.of(), Map.of(), swept, item) || !result.aboard(ref)) return null;
        }
        long tick = world.getTick();
        return () -> {
            if (world.isInThread() && world.getTick() == tick) result.land(world);
        };
    }

    /** Move sideways only as far as needed to leave the footprint. Test each exit before moving anyone. */
    private boolean evade(World world, Ref<EntityStore> ref, Map<Long, Long> moves, Map<Long, Long> landings,
                          Set<Long> danger, boolean item) {
        if (!ref.isValid()) return true;
        var store = ref.getStore();
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        if (pose == null || !pose.getPosition().isFinite()) return true;
        var at = pose.getPosition();
        var bounds = store.getComponent(ref, BoundingBox.getComponentType());
        var box = bounds == null ? null : bounds.getBoundingBox();
        var low = box == null ? new Vector3d(at) : new Vector3d(at).add(box.min);
        var high = box == null ? new Vector3d(at).add(.01, .01, .01) : new Vector3d(at).add(box.max);
        if (!low.isFinite() || !high.isFinite() || high.x - low.x > 6 || high.y - low.y > 8 || high.z - low.z > 6) return false;
        int west = Integer.MAX_VALUE, east = Integer.MIN_VALUE, north = west, south = east;
        for (int i = floor(low.x + EPS); i <= floor(high.x - EPS); i++)
            for (int j = floor(low.y + EPS); j <= floor(high.y - EPS); j++)
                for (int k = floor(low.z + EPS); k <= floor(high.z - EPS); k++) {
                    if (!danger.contains(pack(i, j, k))) continue;
                    west = Math.min(west, i);
                    east = Math.max(east, i + 1);
                    north = Math.min(north, k);
                    south = Math.max(south, k + 1);
                }
        if (west == Integer.MAX_VALUE) return true;
        int level = (int) Math.round(low.y);
        if (!item && (box == null || !standing(ref) || Math.abs(low.y - level) > CONTACT)) return false;
        Ride best = null;
        double shortest = 1 + EPS;
        aboard.add(ref);
        for (var way : Direction.ALL) {
            if (way.dy != 0) continue;
            double distance = switch (way) {
                case NORTH -> high.z - north;
                case SOUTH -> south - low.z;
                case WEST -> high.x - west;
                case EAST -> east - low.x;
                default -> 0;
            };
            if (distance <= 0 || distance >= shortest) continue;
            var delta = new Vector3d(way.dx * (distance + .005), 0, way.dz * (distance + .005));
            var end = new Vector3d(at).add(delta);
            var floor = pack(floor(end.x), level - 1, floor(end.z));
            if (!item && (moves.containsKey(floor) || !top(world, floor))) continue;
            var targetMin = new Vector3d(low).add(delta);
            var targetMax = new Vector3d(high).add(delta);
            if (unsafe(danger, targetMin, targetMax, item)) continue;
            var candidate = new Ride(ref, new Vector3d(at), end, box, item, null, true);
            if (!clear(world, moves, landings, candidate, Direction.UP, 0, Map.of())) continue;
            shortest = distance;
            best = candidate;
        }
        if (best == null) return false;
        rides.add(best);
        return true;
    }

    private boolean unsafe(Set<Long> danger, Vector3d min, Vector3d max, boolean item) {
        for (int i = floor(min.x + EPS); i <= floor(max.x - EPS); i++)
            for (int j = floor(min.y + EPS); j <= floor(max.y - EPS); j++)
                for (int k = floor(min.z + EPS); k <= floor(max.z - EPS); k++)
                    if (danger.contains(pack(i, j, k))) return true;
        if (item) return false;
        for (var other : rides) {
            if (other.item || other.bounds == null) continue;
            var end = other.end;
            var box = other.bounds;
            if (end.x + box.max.x > min.x && end.x + box.min.x < max.x
                    && end.y + box.max.y > min.y && end.y + box.min.y < max.y
                    && end.z + box.max.z > min.z && end.z + box.min.z < max.z) return true;
        }
        return false;
    }

    private static boolean standing(Ref<EntityStore> ref) {
        var store = ref.getStore();
        var player = store.getComponent(ref, Player.getComponentType());
        if (player != null && player.getMountEntityId() > 0
            || MountPlugin.getInstance() != null && MountedComponent.getComponentType() != null
                && store.getComponent(ref, MountedComponent.getComponentType()) != null
            || store.getComponent(ref, Teleport.getComponentType()) != null
            || store.getComponent(ref, PendingTeleport.getComponentType()) != null
            || store.getComponent(ref, DeathComponent.getComponentType()) != null) return false;
        var states = Pushing.states(store, ref);
        return states == null || !(states.flying || states.jumping || states.climbing || states.swimming
            || states.gliding || states.mantling || states.sleeping || states.mounting || states.passenger
            || states.sitting || states.rolling || states.fallingFar);
    }

    private static boolean top(World world, long p) {
        var block = Blocks.type(world, x(p), y(p), z(p));
        var rotation = Blocks.rotation(world, x(p), y(p), z(p));
        if (block == null || rotation == null) return false;
        var faces = block.getSupporting(rotation.index());
        return faces != null && BlockPhysicsUtil.doesMatchFaceType(new Vector3i(), "Full", BlockFace.UP, faces);
    }

    /** A full cube presents the same level top at either end of a wall-mounted turn. */
    private static boolean cube(World world, long p) {
        var boxes = Blocks.boxes(world, x(p), y(p), z(p));
        if (boxes.length != 1) return false;
        var box = boxes[0];
        return Math.abs(box.min.x) <= EPS && Math.abs(box.min.y) <= EPS && Math.abs(box.min.z) <= EPS
            && Math.abs(box.max.x - 1) <= EPS && Math.abs(box.max.y - 1) <= EPS && Math.abs(box.max.z - 1) <= EPS;
    }

    /** A flat lower deck must cover the cell. Never treat the high side of a stair or a post as a floor. */
    private static double lowerTop(World world, long p) {
        int x = x(p), y = y(p), z = z(p);
        var block = Blocks.type(world, x, y, z);
        if (block == null || block.getMaterial() != BlockMaterial.Solid) return Double.POSITIVE_INFINITY;
        var boxes = Blocks.boxes(world, x, y, z);
        if (boxes.length != 1) return Double.POSITIVE_INFINITY;
        var b = boxes[0];
        if (b.min.x > EPS || b.min.z > EPS || b.max.x < 1 - EPS || b.max.z < 1 - EPS
                || b.max.y <= EPS || b.max.y >= 1 - EPS) return Double.POSITIVE_INFINITY;
        return y + b.max.y;
    }

    private boolean consider(World world, Ref<EntityStore> ref, Map<Long, Long> moves,
                             Direction axis, int step, Map<Long, Long> platforms, boolean item) {
        if (!ref.isValid()) return true;
        var store = ref.getStore();
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        if (pose == null || !pose.getPosition().isFinite()) return true;
        var at = pose.getPosition();
        var component = store.getComponent(ref, BoundingBox.getComponentType());
        var box = component == null ? null : component.getBoundingBox();
        double feet = at.y + (box == null ? 0 : box.min.y);
        double tolerance = item ? .22 : CONTACT;
        double level = Math.rint(feet);
        long p = pack(floor(at.x), (int) level - 1, floor(at.z));
        Long dest = moves.get(p);
        if (dest == null || Math.abs(feet - level) > tolerance || !top(world, p)) {
            p = pack(floor(at.x), floor(feet), floor(at.z));
            dest = moves.get(p);
            if (dest == null) return true;
            level = lowerTop(world, p);
            if (Math.abs(feet - level) > tolerance) return true;
        }
        boolean levelDeck = platforms.containsKey(p);
        if (axis.dy == 0 && (step & 3) != 0 && !levelDeck && !cube(world, p)) return item;
        if (!item && (box == null || !standing(ref))) return false;
        int turn = levelDeck ? 0 : axis.dy * step & 3;
        var velocity = store.getComponent(ref, Velocity.getComponentType());
        if (velocity != null && Math.abs(velocity.getY()) > .75) return item;
        if (box != null && (box.max.x - box.min.x > 6 || box.max.y - box.min.y > 8 || box.max.z - box.min.z > 6)) return false;
        double dx = at.x - x(p) - .5, dz = at.z - z(p) - .5;
        double rx = switch (turn) { case 1 -> dz; case 2 -> -dx; case 3 -> -dz; default -> dx; };
        double rz = switch (turn) { case 1 -> -dx; case 2 -> -dz; case 3 -> dx; default -> dz; };
        var end = new Vector3d(x(dest) + .5 + rx, at.y + y(dest) - y(p) + (item ? 0 : level - feet), z(dest) + .5 + rz);
        if (aboard.add(ref)) rides.add(new Ride(ref, new Vector3d(at), end, box, item, null, false));
        return true;
    }

    /** Bound the entire passenger path, including the outside of a curved sweep. */
    private boolean clear(World world, Map<Long, Long> moves, Map<Long, Long> landings, Ride ride,
                          Direction axis, int step, Map<Long, Long> platforms) {
        var a = ride.start;
        var b = ride.end;
        double distance = a.distance(b);
        if (!Double.isFinite(distance) || distance > 192) return false;
        int samples = Math.max(1, (int) Math.ceil(distance * 12));
        int turn = ride.pushed ? 0 : step & 3;
        int sign = turn == 1 ? 1 : turn == 3 ? -1 : 0;
        // The pivot is halfway along the chord plus half a perpendicular chord on quarter turns.
        // A level cabin on a wall wheel follows that arc without tilting the rider.
        var normal = new Vector3d(axis.dx, axis.dy, axis.dz);
        var center = new Vector3d(a).add(b).fma(sign, normal.cross(new Vector3d(b).sub(a))).mul(.5);
        for (int i = 1; i <= samples; i++) {
            double f = i / (double) samples;
            var point = new Vector3d(a).lerp(b, f);
            if (turn != 0 && i != samples) {
                double t = (turn == 3 ? -1 : turn) * f * Math.PI / 2;
                point.set(a).sub(center).rotateAxis(t, axis.dx, axis.dy, axis.dz).add(center);
            }
            var box = ride.bounds;
            var min = box == null ? new Vector3d(point) : new Vector3d(point).add(box.min);
            var max = box == null ? new Vector3d(point).add(.01, .01, .01) : new Vector3d(point).add(box.max);
            if (Math.abs(min.y - Math.rint(min.y)) < CONTACT) min.y = Math.rint(min.y);
            for (int x = floor(min.x + EPS); x <= floor(max.x - EPS); x++) {
                for (int y = floor(min.y + EPS); y <= floor(max.y - EPS); y++) {
                    for (int z = floor(min.z + EPS); z <= floor(max.z - EPS); z++) {
                        long pos = pack(x, y, z);
                        if (i == samples && (ride.seat == null || ride.seat != pos)) {
                            Long source = landings.get(pos);
                            if (source != null) {
                                // Feet on a lower slab share its cell, including either side of a seam.
                                if (turn != 0 && axis.dy == 0 && !platforms.containsKey(source)) return false;
                                if (lowerTop(world, source) + y - y(source) > min.y + EPS) return false;
                            }
                        }
                        if (!moves.containsKey(pos) && !Blocks.isClear(Blocks.type(world, x, y, z))
                                && lowerTop(world, pos) > min.y + EPS) return false;
                        if (!ride.item && !checked.contains(pos)) {
                            if (BlockMotion.occupied(world, pos, this)) return false;
                            checked.add(pos);
                        }
                    }
                }
            }
        }
        return true;
    }

    private static int floor(double value) { return (int) Math.floor(value); }

    boolean aboard(Ref<EntityStore> ref) { return aboard.contains(ref); }

    void land(World world) {
        if (seats != null) BlockMotion.seats.land(world, seats);
        for (var ride : rides) {
            if (ride.seat != null) continue;
            if (!ride.ref.isValid() || ride.start.distanceSquared(ride.end) < EPS) continue;
            if (ride.item) {
                var pose = ride.ref.getStore().getComponent(ride.ref, TransformComponent.getComponentType());
                if (pose != null) pose.teleportPosition(ride.end);
            } else {
                Creatures.put(world, ride.ref, ride.end);
            }
        }
    }
}
