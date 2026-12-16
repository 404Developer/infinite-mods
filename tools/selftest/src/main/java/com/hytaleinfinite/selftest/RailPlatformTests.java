package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.CollisionType;
import com.hypixel.hytale.protocol.packets.player.ClientTeleport;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollision;
import com.hypixel.hytale.server.core.modules.entity.hitboxcollision.HitboxCollisionConfig;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailPlatforms;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** A two-block deck follows a quarter circle in both directions. Independent sidings exercise player contact. */
final class RailPlatformTests {
    private static final String STONE = "Rock_Stone", PLANK = "Wood_Hardwood_Planks", BRICK = "Rock_Stone_Brick";
    private static final int FIRST = 4, CORNER = 12, LAST = 4, DECK = 20, BARE = 24;
    private static final double EPSILON = 1e-5;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final long start, bend, end, stop, deck, bare;
    private final long[] route = new long[17];
    private List<Ref<EntityStore>> contacts = List.of();
    private int chassisId, floorId;
    private int outward, homeward, frames;
    private String fault;

    RailPlatformTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 2;
        this.z = z;
        start = pos(FIRST, CORNER);
        bend = pos(CORNER, CORNER);
        end = pos(CORNER, LAST);
        stop = offset(start, 2, 1, 1);
        deck = pos(FIRST, DECK);
        bare = pos(FIRST, BARE);
        int at = 0;
        for (int i = FIRST; i <= CORNER; i++) route[at++] = pos(i, CORNER);
        for (int j = CORNER - 1; j >= LAST; j--) route[at++] = pos(CORNER, j);
    }

    int schedule() {
        test.step(0, () -> clear(2, 26));
        test.step(6, this::build);
        test.step(14, this::assemble);
        test.step(21, this::startTrip);
        test.step(52, this::unblock);
        for (int tick = 22; tick <= 462; tick++) test.step(tick, this::observe);
        // Check the displayed pose before changing the route. The next rail pass publishes the new body.
        test.step(250, this::reverse);
        test.step(258, () -> action(end, null, false, RELEASED));
        test.step(466, this::unload);
        test.step(475, this::recover);
        test.step(481, this::checkRemoved);
        test.step(485, () -> clear(2, 16));
        test.step(494, () -> sweep(2, 16));
        return 496;
    }

    private long pos(int i, int j) { return pack(x + i, y, z + j); }
    private Rail rail(long p) { return Rail.at(world, x(p), y, z(p)); }
    private List<Ref<EntityStore>> surfaces(long p) { return RailPlatforms.entities(world, x(p), y, z(p)); }
    private void put(long p, String id) { test.place(x(p), y(p), z(p), id, UP); }
    private boolean air(long p) { return Blocks.type(world, x(p), y(p), z(p)) == BlockType.EMPTY; }

    private void clear(int from, int to) {
        for (int i = 2; i <= 16; i++) {
            for (int j = from; j <= to; j++) {
                for (int h = 5; h >= -1; h--) {
                    long p = offset(pos(i, j), 0, h, 0);
                    if (!air(p)) Blocks.place(world, x(p), y(p), z(p), "air", UP);
                    if (Fluids.fluid(world, x(p), y(p), z(p)) != null) Fluids.set(world, x(p), y(p), z(p), null, 0);
                }
            }
        }
    }

    private void sweep(int from, int to) {
        DroppedItems.collect(world, new Vector3d(x + 2, y - 1, z + from), new Vector3d(x + 17, y + 6, z + to + 1),
            ContainerPort.of(new SimpleItemContainer((short) 48)));
    }

    private void track(long p, Direction facing) {
        put(offset(p, DOWN), STONE);
        int kind = p == bend ? Rail.CURVE : Rail.STRAIGHT;
        var rotation = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == facing).findFirst().orElseThrow();
        test.expect(Blocks.place(world, x(p), y, z(p), Railways.TRACK.get(kind), rotation),
            "platform track at " + x(p) + ", " + z(p) + " facing " + facing);
    }

    private void build() {
        sweep(2, 26);
        for (long p : route) track(p, p == bend ? WEST : z(p) == z(bend) ? EAST : NORTH);
        put(stop, STONE);
        for (int i = FIRST; i <= FIRST + 5; i++) {
            track(pos(i, DECK), EAST);
            track(pos(i, BARE), EAST);
        }
    }

    private ItemStack action(long p, ItemStack held, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (held != null) hand.setItemStackForSlot((short) 0, held);
        var actual = RailOrders.use(world, x(p), y, z(p), hand, (short) 0, crouch);
        test.expect(actual == expected, "platform action " + expected + " at " + x(p) + ", " + z(p) + " got " + actual);
        return hand.getItemStack((short) 0);
    }

    private void assemble() {
        for (long p : new long[]{start, deck, bare}) {
            var frame = new ItemStack(CartWorks.BOGIE, 1);
            test.expect(ItemStack.isEmpty(action(p, frame, true, PARKED)) && frame.equals(rail(p).frame()),
                "one paid bogie parked on line " + z(p));
            if (p == bare) continue;
            long middle = offset(p, UP), wing = offset(middle, SOUTH);
            put(middle, PLANK);
            put(wing, BRICK);
            test.expect(Bonds.join(world, middle, wing) == 1 && WagonBody.attach(world, p, false) == 2
                && air(middle) && air(wing), "lift two glued floor blocks on line " + z(p));
        }
    }

    private static int network(Ref<EntityStore> ref) {
        var id = ref.isValid() ? ref.getStore().getComponent(ref, NetworkId.getComponentType()) : null;
        return id == null ? -1 : id.getId();
    }

    private void startTrip() {
        contacts = surfaces(start);
        if (test.expect(contacts.size() == 2, "bogie has a chassis and one continuous two-block walking surface")) {
            chassisId = network(contacts.getFirst());
            floorId = network(contacts.getLast());
            test.expect(chassisId >= 0 && floorId >= 0 && chassisId != floorId,
                "chassis and glued decking have separate network identities");
        }
        test.expect(surfaces(bare).size() == 1 && surfaces(deck).size() == 2
            && surfaces(deck).stream().noneMatch(contacts::contains), "each parked vehicle owns its own contacts");
        action(start, null, false, RELEASED);
    }

    private void unblock() {
        var before = rail(offset(start, EAST));
        test.expect(before.occupied() && before.phase() == 0 && !before.parked() && !air(stop),
            "a solid obstacle in the swept path of only the overhang holds the whole bogie");
        put(stop, "air");
    }

    private void reverse() {
        var far = rail(end);
        test.expect(far.occupied() && far.phase() == 0 && far.heading() == NORTH && !far.reversed(),
            "the walkable bogie reaches the end of the curved track");
        action(end, null, false, PARKED);
        test.expect(RailOrders.wrench(world, x(end), y, z(end), false) == REVERSED
            && far.heading() == SOUTH && far.reversed() && far.parked(),
            "reverse the parked vehicle without turning the walking surface");
    }

    private void observe() {
        if (fault != null) return;
        long current = 0;
        int cars = 0;
        for (long p : route) {
            var r = rail(p);
            if (r != null && r.occupied()) {
                current = p;
                cars++;
            }
        }
        if (cars != 1) {
            fault = "found " + cars + " bogies";
            return;
        }
        var r = rail(current);
        var active = surfaces(current);
        if (r.body() == null || active.size() != 2 || !contacts.equals(active)
            || network(active.getFirst()) != chassisId || network(active.getLast()) != floorId) {
            fault = "changed contact identity at " + x(current) + ", " + z(current) + " phase " + r.phase();
            return;
        }

        // Independent arc construction. The axle has radius .5 and the outside block centre has radius 1.5.
        double angle, cx, cz;
        if (current == bend) {
            int phase = r.phase() + 6;
            if (r.reversed()) homeward |= 1 << phase;
            else outward |= 1 << phase;
            angle = (r.reversed() ? 12 - phase : phase) * Math.PI / 24;
            cx = x(bend) + .5 * Math.sin(angle);
            cz = z(bend) + .5 * Math.cos(angle);
        } else {
            angle = z(current) == z(bend) ? 0 : Math.PI / 2;
            cx = x(current) + .5 + r.phase() * r.heading().dx / 12.0;
            cz = z(current) + .5 + r.phase() * r.heading().dz / 12.0;
        }
        var chassis = new Vector3d(cx, y + .125, cz);
        var floor = new Vector3d(cx + .5 * Math.sin(angle), y + 1, cz + .5 * Math.cos(angle));
        var shown = WagonDisplays.bodyEntities(world, x(current), y, z(current));
        if (shown.size() != 2) {
            fault = "missing visible floor during contact";
            return;
        }
        for (int i = 0; i < shown.size(); i++) {
            var part = r.body().parts().get(i);
            var visual = shown.get(i);
            var at = visual.getStore().getComponent(visual, TransformComponent.getComponentType());
            // Each block centre lies half a block either side of the merged contact's centre.
            double distance = part.dz() - .5;
            var expected = new Vector3d(floor).add(distance * Math.sin(angle), .5, distance * Math.cos(angle));
            if (at == null || !at.getPosition().equals(expected, EPSILON)) {
                fault = "visible " + part.id() + " drifted away from the walking surface at phase " + r.phase();
                return;
            }
        }
        String problem = contact(active.getFirst(), chassis, angle - Math.PI / 2, .25, .625, 9.0 / 32);
        if (problem == null) {
            problem = contact(active.getLast(), floor, angle, .5, 1, 1);
            if (problem != null) problem = "deck " + problem;
        } else problem = "chassis " + problem;
        if (problem != null) {
            fault = problem + " at " + x(current) + ", " + z(current) + " phase " + r.phase();
        } else frames++;
    }

    /** Verify what the native client receives in addition to the server's entity and model components. */
    private String contact(Ref<EntityStore> ref, Vector3d base, double yaw, double width, double height, double length) {
        var store = world.getEntityStore().getStore();
        if (!ref.isValid() || ref.getStore() != store) return "missing entity";
        var at = store.getComponent(ref, TransformComponent.getComponentType());
        if (at == null || !at.getPosition().equals(base, EPSILON)
            || Math.cos(at.getRotation().yaw() - yaw) < 1 - EPSILON) {
            return "wrong pose, expected " + base + " yaw " + yaw + " got "
                + (at == null ? "none" : at.getPosition() + " yaw " + at.getRotation().yaw());
        }
        if (store.getComponent(ref, Intangible.getComponentType()) != null
            || store.getComponent(ref, ItemComponent.getComponentType()) != null
            || store.getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) == null) {
            return "contact is intangible, collectable or saved";
        }
        var hit = store.getComponent(ref, HitboxCollision.getComponentType());
        if (hit == null || hit.getHitboxCollisionConfigIndex() < 0) return "missing collision profile";
        var profile = HitboxCollisionConfig.getAssetMap().getAsset(hit.getHitboxCollisionConfigIndex());
        if (profile == null || profile.getCollisionType() != CollisionType.Hard
            || !profile.getAllowEntityAnchoring() || !profile.getRotateHitbox()) return "cannot stand on a rotating surface";
        var settings = profile.toPacket();
        if (settings.collisionType != CollisionType.Hard || !settings.allowEntityAnchoring || !settings.rotateHitbox) {
            return "client collision settings differ from server";
        }
        var body = store.getComponent(ref, BoundingBox.getComponentType());
        var model = store.getComponent(ref, ModelComponent.getComponentType());
        if (body == null || body.getBoundingBox() == null || model == null || model.getModel() == null) {
            return "missing bounds";
        }
        var local = model.getModel().getBoundingBox();
        var packet = model.getModel().toPacket().hitbox;
        if (local == null || !local.min.equals(new Vector3d(-width, 0, -length), EPSILON)
            || !local.max.equals(new Vector3d(width, height, length), EPSILON) || packet == null
            || packet.minX != -width || packet.minY != 0 || packet.minZ != -length
            || packet.maxX != width || packet.maxY != height || packet.maxZ != length) {
            return "incorrect server or packet hitbox " + local;
        }
        return null;
    }

    private void unload() {
        test.expect(fault == null && frames == 441, "platform contacts remain aligned for " + frames
            + " consecutive ticks including both stops" + (fault == null ? "" : " · " + fault));
        test.expect(outward == 4095 && homeward == 4095,
            "all twelve bend contacts in each direction · " + outward + " / " + homeward);
        test.expect(rail(start).occupied() && rail(start).phase() == 0 && rail(start).reversed(),
            "the same vehicle returns with original chassis orientation");
        action(start, null, false, PARKED);
        long a = offset(start, UP), b = offset(a, SOUTH);
        test.expect(WagonBody.attach(world, start, true) == 2 && Bonds.linked(world, a, b)
            && PLANK.equals(Blocks.type(world, x(a), y(a), z(a)).getId())
            && BRICK.equals(Blocks.type(world, x(b), y(b), z(b)).getId()),
            "set down both real blocks on the original side and restore their bond");
    }

    private void recover() {
        var live = surfaces(start);
        test.expect(contacts.size() == 2 && live.size() == 1 && live.getFirst().equals(contacts.getFirst())
            && live.getFirst().isValid() && !contacts.getLast().isValid()
            && WagonDisplays.bodyEntities(world, x(start), y, z(start)).isEmpty(),
            "only the original chassis contact survives unloading the glued floor");
        var frame = action(start, null, true, RECOVERED);
        test.expect(new ItemStack(CartWorks.BOGIE, 1).equals(frame), "return one paid bogie after platform removal");
    }

    private void checkRemoved() {
        test.expect(contacts.stream().noneMatch(Ref::isValid)
            && Arrays.stream(route).allMatch(p -> !rail(p).occupied() && surfaces(p).isEmpty()),
            "recovering the bogie retires every native contact on its route");
    }

    /** The visitor positions feet like a client on a platform. The server must never mount or warp them. */
    void use(PretendPlayer player, Runnable then) {
        var actor = player.ref().getReference();
        var built = surfaces(deck);
        var frame = surfaces(bare);
        long ceiling = offset(deck, 1, 3, 1);
        var teleports = new AtomicInteger();
        var uuid = player.ref().getUuid();
        var watcher = PacketAdapters.registerOutbound((PlayerPacketWatcher) (who, packet) -> {
            if (uuid.equals(who.getUuid()) && packet instanceof ClientTeleport) teleports.incrementAndGet();
        });
        double cx = x(deck) + .5;
        double wing = z(deck) + 1.5;
        player.stand(cx, y + 1.75, wing);
        action(deck, null, false, RELEASED);
        test.later(5, () -> {
            test.expect(still(deck) && free(actor), "player inside the glued overhang blocks movement");
            put(ceiling, STONE);
            player.stand(cx, y + 2, wing);
        });
        test.later(10, () -> {
            test.expect(still(deck) && free(actor), "low headroom ahead holds the bogie with a standing passenger");
            put(ceiling, "air");
            // At the same horizontal point, a small rounding error at foot level must not count as penetration.
            player.stand(cx, y + 2 - 1.0 / 32, wing);
        });
        test.later(14, () -> {
            test.expect(rolling(deck) && free(actor), "standing on the glued wing permits free travel without a seat");
            player.stand(cx + 2, y + 1, wing);
        });
        test.later(33, () -> {
            test.expect(still(offset(deck, EAST)) && free(actor),
                "a person ahead of the moving wing stops it before the next rail");
            player.stand(cx, y + .25, z(bare) + .5);
            action(bare, null, false, RELEASED);
        });
        test.later(38, () -> {
            test.expect(still(bare) && free(actor), "the uncovered chassis stops for a player at rail height");
            player.stand(cx, y + .75, z(bare) + .5);
        });
        test.later(41, () -> {
            PacketAdapters.deregisterOutbound(watcher);
            test.expect(rolling(bare) && free(actor) && teleports.get() == 0,
                "bare bogie carries a standing player with no forced mount or teleport");
            player.stand(x + 2.5, y + 1, z + 18.5);
        });
        test.later(110, () -> {
            test.expect(rail(offset(deck, 5, 0, 0)).occupied() && rail(offset(bare, 5, 0, 0)).occupied(),
                "both sidings resume and reach their ends when the player steps away");
            test.expect(built.size() == 2 && frame.size() == 1
                && received(player, built.getFirst(), .125, DECK + .5)
                && received(player, built.getLast(), 1, DECK + 1)
                && received(player, frame.getFirst(), .125, BARE + .5),
                "visitor receives both chassis and the glued walking surface at the end of the sidings");
            clear(18, 26);
        });
        test.later(117, () -> {
            test.expect(built.stream().noneMatch(Ref::isValid) && frame.stream().noneMatch(Ref::isValid),
                "removing the occupied rails leaves no walkable ghost platform");
            sweep(18, 26);
            then.run();
        });
    }

    private boolean free(Ref<EntityStore> actor) {
        return actor.isValid() && !RailRiders.riding(world, actor)
            && actor.getStore().getComponent(actor, MountedComponent.getComponentType()) == null;
    }

    private boolean still(long p) {
        var car = rail(p);
        return car != null && car.occupied() && !car.parked() && car.phase() == 0;
    }

    private boolean rolling(long p) {
        var car = rail(p);
        return car != null && car.occupied() && !car.parked() && car.phase() > 0;
    }

    private boolean received(PretendPlayer player, Ref<EntityStore> surface, double height, double line) {
        var at = player.position(network(surface));
        return at != null && Math.abs(at.x - (x + FIRST + 5.5)) < .01
            && Math.abs(at.y - (y + height)) < .01 && Math.abs(at.z - (z + line)) < .01;
    }
}
