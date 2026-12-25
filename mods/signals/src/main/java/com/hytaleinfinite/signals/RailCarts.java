package com.hytaleinfinite.signals;

import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.builtin.mounts.vehicle.MinecartComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.physics.util.PhysicsMath;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/**
 * The game's own carts on our rails. An empty cart never moves by itself in the game, so once one of our
 * rails sets it going it rolls here, one signal step at a time and in the same way in every direction. A cart
 * with someone in it is moved by that player's game, which gets a push or a brake instead.
 */
final class RailCarts {
    // Blocks per signal step, which is a twentieth of a second.
    private static final double TOP = .4, BOOST = .06, PULL = .0078125, LOSS = .96, START = .02, STILL = .03, REST = .001;
    /** Centre to centre, for two carts that touch. */
    private static final double GAP = 1;
    private static final int TRACE = 4;

    private static final class Cart {
        final Ref<EntityStore> ref;
        final TransformComponent body;
        final List<Ref<EntityStore>> riders;
        @Nullable Velocity velocity;
        RailTrack track;
        double along;
        /** Toward the last end of the track, or away from it. */
        double speed;
        /** The same as a direction, before anything touched it. */
        Vector3d going;
        boolean blocked;

        Cart(Ref<EntityStore> ref, TransformComponent body, List<Ref<EntityStore>> riders) {
            this.ref = ref;
            this.body = body;
            this.riders = riders;
        }

        Vector3d at() { return body.getPosition(); }
    }

    private final Map<Ref<EntityStore>, ArrayDeque<Vector3d>> traces = new HashMap<>();

    private static double fine(double value) { return Math.rint(value * 1e6) / 1e6; }

    /** Every cart in the world, in order of place. */
    private static List<Cart> all(World world) {
        var store = world.getEntityStore().getStore();
        var kind = MinecartComponent.getComponentType();
        var found = new ArrayList<Cart>();
        if (store.getEntityCountFor(kind) == 0) return found;
        store.forEachChunk(kind, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var ref = chunk.getReferenceTo(i);
                var body = store.getComponent(ref, TransformComponent.getComponentType());
                if (body == null || !body.getPosition().isFinite()) continue;
                var cart = new Cart(ref, body, riders(store, ref));
                cart.velocity = store.getComponent(ref, Velocity.getComponentType());
                found.add(cart);
            }
        });
        found.sort(Comparator.<Cart>comparingDouble(c -> c.at().x).thenComparingDouble(c -> c.at().y).thenComparingDouble(c -> c.at().z));
        return found;
    }

    private static List<Ref<EntityStore>> riders(Store<EntityStore> store, Ref<EntityStore> cart) {
        var seats = store.getComponent(cart, MountedByComponent.getComponentType());
        var found = new ArrayList<Ref<EntityStore>>();
        if (seats != null) for (var rider : seats.getPassengers()) {
            var seat = rider.isValid() ? store.getComponent(rider, MountedComponent.getComponentType()) : null;
            if (seat != null && cart.equals(seat.getMountedToEntity())) found.add(rider);
        }
        return found;
    }

    /** The rail under a cart, which stands in its cell or, at the top of a slope, in the one above. */
    @Nullable
    private static RailTrack under(World world, Vector3d at, @Nullable Direction heading) {
        int x = (int) Math.floor(at.x), y = (int) Math.floor(at.y + .3), z = (int) Math.floor(at.z);
        RailTrack found = null;
        double nearest = .75;
        for (int h = y; h >= y - 1; h--) {
            var track = RailTrack.at(world, pack(x, h, z), heading);
            if (track == null) continue;
            double off = Math.abs(at.y - track.point(track.project(at)).y);
            if (off < nearest) {
                nearest = off;
                found = track;
            }
        }
        return found;
    }

    /** The cells of every rail that a cart touches now. */
    static void contacts(World world, LongOpenHashSet cells) {
        cells.clear();
        var store = world.getEntityStore().getStore();
        for (var cart : all(world)) {
            var at = cart.at();
            var bounds = store.getComponent(cart.ref, BoundingBox.getComponentType());
            var box = bounds == null ? new Box(-.28, 0, -.28, .28, .9, .28) : bounds.getBoundingBox();
            for (int x = (int) Math.floor(at.x + box.min.x); x < at.x + box.max.x; x++) {
                for (int z = (int) Math.floor(at.z + box.min.z); z < at.z + box.max.z; z++) {
                    for (int y = (int) Math.floor(at.y + .05); y < at.y + box.max.y - .05; y++) cells.add(pack(x, y, z));
                }
            }
            var track = under(world, at, null);
            if (track != null) cells.add(track.pos);
        }
    }

    void step(World world) {
        var carts = all(world);
        if (carts.isEmpty()) {
            traces.clear();
            return;
        }
        var store = world.getEntityStore().getStore();
        traces.keySet().removeIf(ref -> !ref.isValid());
        for (var cart : carts) read(world, cart);
        carts.removeIf(cart -> cart.track == null);
        touch(carts);
        for (var cart : carts) {
            String kind = RailPower.kind(Blocks.type(world, x(cart.track.pos), y(cart.track.pos), z(cart.track.pos)));
            boolean live = kind != null && RailPower.live(Blocks.state(world, x(cart.track.pos), y(cart.track.pos), z(cart.track.pos)));
            if (!cart.riders.isEmpty()) {
                if (RailPower.POWERED.equals(kind)) push(world, store, cart, live);
                if (RailPower.ACTIVATOR.equals(kind) && live) eject(world, store, cart);
            } else {
                roll(world, store, cart, RailPower.POWERED.equals(kind), live);
            }
        }
    }

    private void read(World world, Cart cart) {
        var speed = cart.velocity == null ? new Vector3d() : new Vector3d(cart.velocity.getX(), 0, cart.velocity.getZ()).div(SignalNetwork.STEPS_PER_SECOND);
        if (cart.riders.isEmpty()) {
            traces.remove(cart.ref);
        } else {
            // The rider's game moves this one. Several steps even out the packets.
            var trace = traces.computeIfAbsent(cart.ref, ref -> new ArrayDeque<>());
            trace.addLast(new Vector3d(cart.at()));
            if (trace.size() > TRACE) trace.removeFirst();
            speed = new Vector3d(cart.at()).sub(trace.getFirst()).div(Math.max(1, trace.size() - 1));
            speed.y = 0;
        }
        cart.track = under(world, cart.at(), speed.lengthSquared() < 1e-12 ? null
            : Math.abs(speed.x) > Math.abs(speed.z) ? Direction.of((int) Math.signum(speed.x), 0, 0) : Direction.of(0, 0, (int) Math.signum(speed.z)));
        if (cart.track == null) return;
        cart.along = fine(cart.track.project(cart.at()));
        var ahead = cart.track.ahead(cart.along);
        cart.speed = fine(speed.x * ahead.x + speed.z * ahead.z);
        cart.going = new Vector3d(ahead.x, 0, ahead.z).mul(cart.speed);
    }

    /** Carts that meet share their speed. One with a rider in it doesn't give way. */
    private static void touch(List<Cart> carts) {
        for (var cart : carts) {
            if (!cart.riders.isEmpty()) continue;
            var sum = new Vector3d(cart.going);
            int count = 1;
            boolean halted = false;
            for (var other : carts) {
                if (other == cart) continue;
                double dx = other.at().x - cart.at().x, dz = other.at().z - cart.at().z, far = Math.hypot(dx, dz);
                if (far < 1e-6 || far > GAP + 2 * TOP || Math.abs(other.at().y - cart.at().y) > 1.2) continue;
                double closing = ((cart.going.x - other.going.x) * dx + (cart.going.z - other.going.z) * dz) / far;
                if (closing < 1e-6 || far - closing >= GAP) continue;
                // Only along the line. A cart on the next track isn't in the way.
                var way = cart.track.ahead(cart.along);
                if (Math.abs(way.x * dz - way.z * dx) > .5) continue;
                cart.blocked |= cart.going.x * dx + cart.going.z * dz > 0;
                halted |= !other.riders.isEmpty();
                sum.add(other.going);
                count++;
            }
            if (count == 1) continue;
            var ahead = cart.track.ahead(cart.along);
            cart.speed = halted ? 0 : fine((sum.x * ahead.x + sum.z * ahead.z) / count);
        }
    }

    private void roll(World world, Store<EntityStore> store, Cart cart, boolean powered, boolean live) {
        double v = cart.speed;
        if (v == 0 && !(powered && live)) {
            if (cart.velocity != null && cart.velocity.getSpeed() > 0) cart.velocity.setZero();
            return;
        }
        double climb = cart.track.ahead(cart.along).y;
        if (Math.abs(climb) > .1) v -= PULL * Math.signum(climb);
        if (powered && !live) v = Math.abs(v) < STILL ? 0 : v * .5;
        cart.speed = v;
        if (!cart.blocked) move(world, cart);
        v = cart.speed * LOSS;
        if (powered && live) {
            if (Math.abs(v) > START / 2) {
                v += Math.signum(v) * BOOST;
            } else if (Math.abs(climb) < .1) {
                // At rest, only a solid block at one end tells it which way to go.
                boolean first = wall(world, cart.track, false), last = wall(world, cart.track, true);
                v = first == last ? 0 : first ? START : -START;
            }
        }
        if (Math.abs(v) < REST && Math.abs(cart.track.ahead(cart.along).y) < .1) v = 0;
        cart.speed = fine(v);
        show(store, cart);
    }

    private static boolean wall(World world, RailTrack track, boolean last) {
        var out = track.out(last);
        return SignalTerrain.solid(world, offset(track.pos, out));
    }

    /** Another mod's rail may take a cart that rolls onto it, and reads its speed. So the cart keeps that at the end of a line. */
    private static boolean handles(World world, long pos) {
        var type = Blocks.type(world, x(pos), y(pos), z(pos));
        return RailPower.kind(type) == null && !"Rail".equals(Blocks.withoutState(type).getId());
    }

    private static void move(World world, Cart cart) {
        double left = Math.min(TOP, Math.abs(cart.speed));
        boolean last = cart.speed > 0;
        for (int n = 0; n < 4 && left > 0; n++) {
            var track = cart.track;
            double room = last ? track.length() - cart.along : cart.along;
            RailTrack next = null;
            boolean asleep = false;
            for (long pos : track.beyond(last)) {
                if (!Controls.awake(world, pos)) {
                    asleep = true;
                    continue;
                }
                var other = RailTrack.at(world, pos, track.out(last));
                if (next == null && other != null && (other.end(false).equals(track.end(last)) || other.end(true).equals(track.end(last)))) next = other;
            }
            if (next == null) {
                // The line ends here. Stay in the middle of the last rail.
                room = Math.max(0, room - track.length() / 2);
                double go = Math.min(left, room);
                cart.along = fine(cart.along + (last ? go : -go));
                if (left >= room && !asleep && !handles(world, track.pos)) cart.speed = 0;
                return;
            }
            if (left < room) {
                cart.along = fine(cart.along + (last ? left : -left));
                return;
            }
            left -= room;
            boolean back = next.end(true).equals(track.end(last));
            cart.track = next;
            cart.along = back ? next.length() : 0;
            if (back == last) cart.speed = -cart.speed;
            last = !back;
        }
    }

    /** Put the cart where it has got to, facing along the rail the way it already looked. */
    private static void show(Store<EntityStore> store, Cart cart) {
        var ahead = cart.track.ahead(cart.along);
        var point = cart.track.point(cart.along);
        cart.at().set(point);
        var look = cart.body.getRotation();
        float yaw = PhysicsMath.headingFromDirection(ahead.x, ahead.z);
        boolean turned = Math.cos(yaw - look.yaw()) < -1e-4;
        look.setYaw(turned ? PhysicsMath.headingFromDirection(-ahead.x, -ahead.z) : yaw);
        look.setPitch(turned ? PhysicsMath.pitchFromDirection(-ahead.x, -ahead.y, -ahead.z) : PhysicsMath.pitchFromDirection(ahead.x, ahead.y, ahead.z));
        if (cart.velocity == null) {
            cart.velocity = new Velocity();
            store.putComponent(cart.ref, Velocity.getComponentType(), cart.velocity);
        }
        cart.velocity.set(new Vector3d(ahead).mul(cart.speed * SignalNetwork.STEPS_PER_SECOND));
    }

    /** Speeds go to the player who drives. Their game keeps the cart on the line. */
    private static void push(World world, Store<EntityStore> store, Cart cart, boolean live) {
        var driver = cart.riders.getFirst();
        var velocity = store.getComponent(driver, PlayerRef.getComponentType()) == null ? null : store.getComponent(driver, Velocity.getComponentType());
        if (velocity == null) return;
        var ahead = cart.track.ahead(cart.along);
        double v = cart.speed;
        if (!live) {
            if (Math.abs(v) >= STILL) velocity.addInstruction(ahead.mul(v * .5 * SignalNetwork.STEPS_PER_SECOND), null, ChangeVelocityType.Set);
            return;
        }
        double add;
        if (Math.abs(v) > START / 2) {
            add = Math.signum(v) * Math.min(BOOST, TOP - Math.abs(v));
            if (Math.abs(v) >= TOP) return;
        } else {
            boolean first = wall(world, cart.track, false), last = wall(world, cart.track, true);
            if (first == last || Math.abs(ahead.y) > .1) return;
            add = first ? START : -START;
        }
        velocity.addInstruction(ahead.mul(add * SignalNetwork.STEPS_PER_SECOND), null, ChangeVelocityType.Add);
    }

    /** Everyone gets out at the nearest free place, and the cart rolls on without them. */
    private static void eject(World world, Store<EntityStore> store, Cart cart) {
        var ahead = cart.track.ahead(cart.along);
        double facing = Math.cos(PhysicsMath.headingFromDirection(ahead.x, ahead.z) - cart.body.getRotation().yaw()) < -1e-4 ? -1 : 1;
        int dx = (int) Math.rint(ahead.x * facing), dz = (int) Math.rint(ahead.z * facing);
        for (var rider : cart.riders) {
            store.tryRemoveComponent(rider, MountedComponent.getComponentType());
            Creatures.put(world, rider, landing(world, store, rider, cart, dx, dz));
        }
        cart.riders.clear();
        show(store, cart);
    }

    // Right, left, then the corners behind and in front, and last the two ends. Ahead and to the right.
    private static final int[][] SIDES = {{0, 1}, {0, -1}, {-1, 1}, {-1, -1}, {1, 1}, {1, -1}, {-1, 0}, {1, 0}};

    private static Vector3d landing(World world, Store<EntityStore> store, Ref<EntityStore> rider, Cart cart, int dx, int dz) {
        var bounds = store.getComponent(rider, BoundingBox.getComponentType());
        var body = bounds == null ? new Box(-.3, 0, -.3, .3, 1.8, .3) : bounds.getBoundingBox();
        long cell = cart.track.pos;
        for (int h : new int[] {0, 1, -1}) {
            for (int[] side : SIDES) {
                int x = x(cell) + dx * side[0] - dz * side[1], z = z(cell) + dz * side[0] + dx * side[1], y = y(cell) + h;
                var at = new Vector3d(x + .5, y, z + .5);
                double floor = floor(world, x, y, z);
                if (Double.isNaN(floor)) continue;
                at.y = floor;
                if (free(world, body, at)) return at;
            }
        }
        return new Vector3d(cart.at()).add(0, .5, 0);
    }

    /** The top of whatever carries someone in this cell, or nothing. */
    private static double floor(World world, int x, int y, int z) {
        double top = Double.NaN;
        for (int h = y - 1; h <= y; h++) {
            var type = Blocks.type(world, x, h, z);
            if (type == null) return Double.NaN;
            if (Blocks.isClear(type)) continue;
            for (var box : Blocks.boxes(world, x, h, z)) {
                double up = h + box.max.y;
                if (up >= y - .01 && up <= y + .5 && !(up <= top)) top = up;
            }
        }
        return top;
    }

    private static boolean free(World world, Box body, Vector3d at) {
        for (int x = (int) Math.floor(at.x + body.min.x); x < at.x + body.max.x; x++) {
            for (int z = (int) Math.floor(at.z + body.min.z); z < at.z + body.max.z; z++) {
                for (int y = (int) Math.floor(at.y); y < at.y + body.max.y; y++) {
                    var type = Blocks.type(world, x, y, z);
                    if (type == null) return false;
                    if (Blocks.isClear(type)) continue;
                    for (var box : Blocks.boxes(world, x, y, z)) {
                        if (x + box.max.x > at.x + body.min.x && x + box.min.x < at.x + body.max.x
                            && z + box.max.z > at.z + body.min.z && z + box.min.z < at.z + body.max.z
                            && y + box.max.y > at.y + .01 && y + box.min.y < at.y + body.max.y) return false;
                    }
                }
            }
        }
        return true;
    }
}
