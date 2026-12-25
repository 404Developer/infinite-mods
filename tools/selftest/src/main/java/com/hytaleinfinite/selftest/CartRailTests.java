package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.builtin.mounts.vehicle.MinecartComponent;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.NonSerialized;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementControllerType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3f;

import static com.hytaleinfinite.api.world.Direction.*;

/** The three rails for the game's own carts, laid the same way in four directions. */
final class CartRailTests {
    private static final String POWERED = "Signals_Powered_Rail", DETECTOR = "Signals_Detector_Rail", ACTIVATOR = "Signals_Activator_Rail",
        RAIL = "Rail", STONE = "Rock_Stone", POWER = "Signals_Constant", LEVER = "Signals_Lever", LAMP = "Signals_Lamp", AIR = "air";
    // Lanes across the yard, seen from above with the line running ahead.
    private static final int LINE = -12, HILL = -9, MIDDLE = -6, LAUNCH = -2, SHUTTLE = 1, BEND = 4, SENSE = 10;
    private static final int LAST = 330;

    private final SelfTest test;
    private final World world;
    private final List<Rig> rigs = new ArrayList<>();
    private final List<List<Ref<EntityStore>>> carts = new ArrayList<>();
    private final int[] passes, strays;
    private final long[][] lit;

    CartRailTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        for (var front : List.of(EAST, SOUTH, WEST, NORTH)) {
            rigs.add(new Rig(test, world, x + 16, y + rigs.size() * 7, z + 16, front));
            carts.add(new ArrayList<>());
        }
        passes = new int[rigs.size()];
        strays = new int[rigs.size()];
        lit = new long[rigs.size()][2];
    }

    int schedule() {
        for (var rig : rigs) test.step(2, () -> build(rig));
        test.step(16, () -> {
            for (int i = 0; i < rigs.size(); i++) {
                var rig = rigs.get(i);
                for (int[] at : new int[][] {{-11, LAUNCH}, {-5, SHUTTLE}, {-12, BEND}, {-10, SENSE}, {1, SENSE}, {5, SENSE}}) {
                    carts.get(i).add(cart(rig, at[0], 0, at[1]));
                }
            }
        });
        test.step(24, () -> each(rig -> {
            line(rig, "before its lever", POWERED, LINE, -11, 1, 0, 0);
            expect(rig, live(rig, -11, 0, HILL) && live(rig, -9, 0, HILL) && live(rig, -8, 1, HILL) && live(rig, -7, 1, HILL)
                && live(rig, -6, 0, HILL) && live(rig, -5, 0, HILL), "power climbs one slope and goes down the next", -9, HILL);
            line(rig, "either side of a rail that is powered itself", POWERED, MIDDLE, -10, 10, -8, 8);
            expect(rig, !live(rig, 11, 0, MIDDLE), "power stays out of a rail of the other kind", 11, MIDDLE);
            expect(rig, near(rig, 0, -11, LAUNCH), "a cart waits on a dead powered rail", -11, LAUNCH);
        }));
        long[] flipped = new long[2];
        test.step(30, () -> each(rig -> rig.use(-12, 0, LINE)));
        for (int t = 31; t < 36; t++) {
            test.step(t, () -> each(rig -> {
                // The last rail of nine changes in the same step as the lamp beside the lever.
                boolean lamp = rig.input(-12, 0, LINE + 1) > 0;
                expect(rig, live(rig, -11, 0, LINE) == lamp && live(rig, -3, 0, LINE) == lamp, "the whole line switches in one step", -3, LINE);
            }));
        }
        test.step(40, () -> each(rig -> {
            line(rig, "past its lever", POWERED, LINE, -11, 1, -11, -3);
            lay(rig, -8, 0, LINE, RAIL, EAST);
        }));
        test.step(46, () -> each(rig -> {
            line(rig, "up to a gap", POWERED, LINE, -11, -9, -11, -9);
            line(rig, "after a gap", POWERED, LINE, -7, 1, 0, -1);
            lay(rig, -8, 0, LINE, POWERED, EAST);
        }));
        test.step(52, () -> each(rig -> {
            line(rig, "once mended", POWERED, LINE, -11, 1, -11, -3);
            rig.use(-12, 0, LINE);
        }));
        test.step(58, () -> each(rig -> line(rig, "with its lever off", POWERED, LINE, -11, 1, 0, -1)));

        // Off goes the launcher, past a detector and onto a dead powered rail.
        test.step(30, () -> each(rig -> rig.put(-11, 0, LAUNCH - 1, POWER)));
        for (int t = 31; t < LAST; t++) test.step(t, this::watch);
        test.step(150, () -> each(rig -> {
            expect(rig, near(rig, 0, -1, LAUNCH), "a dead powered rail stops the cart, which is at " + where(rig, 0), -1, LAUNCH);
            rig.put(-1, 0, LAUNCH - 1, POWER);
        }));
        test.step(180, () -> each(rig -> {
            expect(rig, near(rig, 0, -1, LAUNCH), "without a block beside it a powered rail leaves a resting cart alone, it is at " + where(rig, 0), -1, LAUNCH);
            rig.put(-1, 0, LAUNCH - 1, AIR);
            rig.put(-2, 0, LAUNCH, STONE);
            rig.put(-1, 0, LAUNCH - 1, POWER);
        }));
        test.step(260, () -> each(rig -> expect(rig, near(rig, 0, 4, LAUNCH),
            "a cart launched off a block stops at the end of the line, it is at " + where(rig, 0), 4, LAUNCH)));
        test.step(LAST, () -> {
            for (int i = 0; i < rigs.size(); i++) {
                var rig = rigs.get(i);
                expect(rig, passes[i] >= 3, "a cart keeps running between two powered ends, " + passes[i] + " passes", 0, SHUTTLE);
                expect(rig, strays[i] == 0, "every cart keeps the same place as in the other directions, " + strays[i] + " steps apart", 0, 0);
                var bend = at(rig, 2);
                expect(rig, bend != null && Math.abs(bend.x + 2) < .05 && Math.abs(bend.z - BEND - 6) < .05 && Math.abs(bend.y - 1.1) < .05,
                    "a cart climbs a slope, takes a bend and stops on the last rail, it is at " + where(rig, 2), -2, BEND + 6);
                var first = at(rig, 4);
                var second = at(rig, 5);
                expect(rig, first != null && second != null && second.x > 5.4 && second.x - first.x > .9 && second.x - first.x < 6,
                    "a cart pushes the one it meets, they are at " + where(rig, 4) + " and " + where(rig, 5), 5, SENSE);
            }
        });
        sense();
        test.step(LAST + 2, () -> {
            for (var held : carts) for (var ref : held) if (ref.isValid()) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
        });
        return LAST + 4;
    }

    private interface Check { void run(Rig rig); }

    private void each(Check check) { for (var rig : rigs) check.run(rig); }

    private void expect(Rig rig, boolean good, String what, int a, int l) { test.expect(good, what + " · " + rig.where(a, 0, l)); }

    /** A rail with a stone below it. A slope rises toward the way given. */
    private void lay(Rig rig, int a, int h, int l, String id, Direction way) {
        if (!rig.is(a, h - 1, l, POWER) && !rig.is(a, h - 1, l, STONE)) rig.put(a, h - 1, l, STONE);
        rig.aim(a, h, l, id, way);
    }

    private void slope(Rig rig, int a, int h, int l, String id, Direction rise) {
        lay(rig, a, h, l, id, rise.opposite());
        test.expect(Blocks.setState(world, rig.x(a, l), rig.oy + h, rig.z(a, l), "Slope"), "tilt " + id);
    }

    private void build(Rig rig) {
        rig.floor(-12, 0, LINE, LEVER);
        rig.put(-12, 0, LINE + 1, LAMP);
        for (int a = -11; a <= 1; a++) lay(rig, a, 0, LINE, POWERED, EAST);

        rig.put(-12, 0, HILL, POWER);
        for (int a : new int[] {-11, -10, -5}) lay(rig, a, 0, HILL, POWERED, EAST);
        slope(rig, -9, 0, HILL, POWERED, EAST);
        slope(rig, -6, 0, HILL, POWERED, WEST);
        for (int a : new int[] {-8, -7}) {
            rig.put(a, 0, HILL, STONE);
            rig.aim(a, 1, HILL, POWERED, EAST);
        }

        for (int a = -10; a <= 10; a++) lay(rig, a, 0, MIDDLE, POWERED, EAST);
        lay(rig, 11, 0, MIDDLE, ACTIVATOR, EAST);
        rig.put(0, 0, MIDDLE + 1, POWER);

        rig.put(-12, 0, LAUNCH, STONE);
        for (int a = -11; a <= 4; a++) lay(rig, a, 0, LAUNCH, a <= -10 || a == -1 ? POWERED : a == -3 ? DETECTOR : RAIL, EAST);
        rig.put(5, 0, LAUNCH, STONE);

        rig.put(-6, 0, SHUTTLE, STONE);
        rig.put(6, 0, SHUTTLE, STONE);
        for (int end : new int[] {-5, 5}) rig.put(end, -1, SHUTTLE, POWER);
        for (int a = -5; a <= 5; a++) lay(rig, a, 0, SHUTTLE, Math.abs(a) >= 4 ? POWERED : a == 0 ? DETECTOR : RAIL, EAST);

        rig.put(-13, 0, BEND, STONE);
        rig.put(-12, -1, BEND, POWER);
        for (int a = -12; a <= -8; a++) lay(rig, a, 0, BEND, a <= -10 ? POWERED : RAIL, EAST);
        slope(rig, -7, 0, BEND, RAIL, EAST);
        rig.put(-5, 0, BEND, POWER);
        for (int a = -6; a <= -3; a++) lay(rig, a, 1, BEND, a == -5 || a == -4 ? POWERED : RAIL, EAST);
        lay(rig, -2, 1, BEND, RAIL, WEST);
        test.expect(Blocks.setState(world, rig.x(-2, BEND), rig.oy + 1, rig.z(-2, BEND), "Corner_Left"), "bend a rail");
        for (int l = BEND + 1; l <= BEND + 6; l++) lay(rig, -2, 1, l, RAIL, NORTH);

        lay(rig, -10, 0, SENSE, DETECTOR, EAST);
        rig.put(-10, -2, SENSE, LAMP);
        rig.put(-10, 0, SENSE + 1, LAMP);
        rig.put(-9, -1, SENSE, STONE);
        rig.aim(-9, 0, SENSE, "Signals_Comparator", EAST);

        rig.put(0, 0, SENSE, STONE);
        rig.put(1, -1, SENSE, POWER);
        for (int a = 1; a <= 12; a++) lay(rig, a, 0, SENSE, a <= 2 ? POWERED : RAIL, EAST);
    }

    private void line(Rig rig, String what, String id, int l, int from, int to, int first, int last) {
        var wrong = new ArrayList<Integer>();
        for (int a = from; a <= to; a++) {
            if (!rig.is(a, 0, l, id) || live(rig, a, 0, l) != (a >= first && a <= last && first != last || first == last && first != 0 && a == first)) wrong.add(a);
        }
        expect(rig, wrong.isEmpty(), "power reaches eight more rails " + what + ", wrong at " + wrong, from, l);
    }

    private boolean live(Rig rig, int a, int h, int l) {
        return Blocks.state(world, rig.x(a, l), rig.oy + h, rig.z(a, l)).endsWith("High");
    }

    // --- Carts ------------------------------------------------------------------------------------

    private Ref<EntityStore> cart(Rig rig, int a, int h, int l) {
        var entity = EntityStore.REGISTRY.newHolder();
        entity.addComponent(TransformComponent.getComponentType(), new TransformComponent(rig.middle(a, h + .1, l), new Rotation3f()));
        entity.addComponent(MinecartComponent.getComponentType(), new MinecartComponent("Rail_Kart"));
        entity.addComponent(BoundingBox.getComponentType(), new BoundingBox(new Box(-.28, 0, -.28, .28, .9, .28)));
        entity.addComponent(UUIDComponent.getComponentType(), UUIDComponent.randomUUID());
        entity.addComponent(EntityStore.REGISTRY.getNonSerializedComponentType(), NonSerialized.get());
        return world.getEntityStore().getStore().addEntity(entity, AddReason.SPAWN);
    }

    /** Where a cart is in its own rig: ahead, up and to the left of the middle. */
    private Vector3d at(Rig rig, int cart) {
        var ref = carts.get(rigs.indexOf(rig)).get(cart);
        if (!ref.isValid()) return null;
        var p = ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition();
        double dx = p.x - rig.ox - .5, dz = p.z - rig.oz - .5;
        return new Vector3d(dx * rig.front.dx + dz * rig.front.dz, p.y - rig.oy, dx * rig.front.dz - dz * rig.front.dx);
    }

    private String where(Rig rig, int cart) {
        var p = at(rig, cart);
        return p == null ? "nowhere" : "%.2f, %.2f, %.2f".formatted(p.x, p.y, p.z);
    }

    private boolean near(Rig rig, int cart, int a, int l) {
        var p = at(rig, cart);
        return p != null && Math.abs(p.x - a) < .75 && Math.abs(p.z - l) < .05;
    }

    private void watch() {
        for (int i = 0; i < rigs.size(); i++) {
            var rig = rigs.get(i);
            for (int n = 0; n < carts.get(i).size(); n++) {
                if (n == 3) continue;
                var here = at(rig, n);
                var there = at(rigs.getFirst(), n);
                if (here == null || there == null || here.distance(there) > 1e-3) strays[i]++;
            }
            var shuttle = at(rig, 1);
            if (shuttle != null && Math.abs(shuttle.x) > 1 && Math.signum(shuttle.x) != Math.signum(lit[i][1])) {
                if (lit[i][1] != 0) passes[i]++;
                lit[i][1] = (long) Math.signum(shuttle.x);
            }
        }
    }

    // --- Detector -----------------------------------------------------------------------------------

    private void sense() {
        long[] on = new long[rigs.size()], off = new long[rigs.size()];
        test.step(26, () -> each(rig -> {
            expect(rig, live(rig, -10, 0, SENSE) && rig.level(-10, 0, SENSE) == 15, "a detector rail gives 15 under a cart, not "
                + rig.level(-10, 0, SENSE), -10, SENSE);
            expect(rig, rig.input(-10, 0, SENSE + 1) == 15 && rig.input(-10, -2, SENSE) == 15 && rig.level(-9, 0, SENSE) == 15,
                "it reaches the lamp beside it, through the block below and a comparator, " + rig.input(-10, 0, SENSE + 1) + ", "
                    + rig.input(-10, -2, SENSE) + " and " + rig.level(-9, 0, SENSE), -10, SENSE);
        }));
        test.step(70, () -> each(rig -> remove(rig, 3)));
        test.step(104, () -> each(rig -> expect(rig, !live(rig, -10, 0, SENSE) && rig.level(-10, 0, SENSE) == 0,
            "a detector rail goes dead when its cart has gone", -10, SENSE)));
        // One that a cart crosses in a moment stays on for a whole second.
        for (int t = 31; t < 150; t++) {
            test.step(t, () -> {
                long now = SignalNetwork.of(world).stepCount();
                for (int i = 0; i < rigs.size(); i++) {
                    boolean live = rigs.get(i).level(-3, 0, LAUNCH) > 0;
                    if (live && on[i] == 0) on[i] = now;
                    if (!live && on[i] != 0 && off[i] == 0) off[i] = now;
                }
            });
        }
        test.step(150, () -> {
            for (int i = 0; i < rigs.size(); i++) {
                long held = off[i] - on[i];
                expect(rigs.get(i), on[i] != 0 && held >= 19 && held <= 41 && (held + 1) % 20 <= 2,
                    "a passing cart sets it off for whole seconds, " + held + " steps", -3, LAUNCH);
            }
            test.expect(Arrays.stream(on).distinct().count() == 1, "it goes off in the same step in every direction, " + Arrays.toString(on));
        });
    }

    private void remove(Rig rig, int cart) {
        var ref = carts.get(rigs.indexOf(rig)).get(cart);
        if (ref.isValid()) ref.getStore().removeEntity(ref, RemoveReason.REMOVE);
    }

    // --- With someone in it -------------------------------------------------------------------------

    /** Their own game moves the cart, so here it only answers to what it is told. */
    void use(PretendPlayer visitor, Runnable then) {
        var rig = rigs.getFirst();
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        for (int a = -11; a <= 4; a++) lay(rig, a, 0, SENSE, a < 0 ? POWERED : ACTIVATOR, EAST);
        rig.put(-12, 0, SENSE, POWER);
        visitor.stand(rig.middle(-11, 0, SENSE).x, rig.oy + 1, rig.middle(-11, 0, SENSE).z);
        test.later(20, () -> {
            var cart = cart(rig, -10, 0, SENSE);
            store.putComponent(ref, MountedComponent.getComponentType(),
                MountedComponent.forEntity(cart, 0, "Mount-Attachment", new Vector3f(), MovementControllerType.Minecart));
            test.later(4, () -> {
                visitor.pushes().clear();
                visitor.moves().clear();
                ride(cart, rig, .1, 12, () -> {
                    test.expect(!visitor.pushes().isEmpty() && visitor.pushes().stream().allMatch(p -> p.x > 1.1 && p.x < 1.3 && Math.abs(p.z) < .01)
                        && visitor.moves().isEmpty(), "a live powered rail pushes the rider on, " + visitor.pushes() + " and " + visitor.moves());
                    rig.put(-12, 0, SENSE, AIR);
                    test.later(3, () -> {
                        visitor.pushes().clear();
                        visitor.moves().clear();
                        ride(cart, rig, .1, 12, () -> {
                            test.expect(visitor.pushes().isEmpty() && !visitor.moves().isEmpty()
                                && visitor.moves().getLast().x > .5 && visitor.moves().getLast().x < 2, "a dead one halves their speed, "
                                + visitor.pushes() + " and " + visitor.moves());
                            var body = store.getComponent(cart, TransformComponent.getComponentType());
                            body.getPosition().set(rig.middle(2, .1, SENSE));
                            test.expect(store.getComponent(ref, MountedComponent.getComponentType()) != null, "the rider is still in the cart");
                            rig.put(2, 0, SENSE + 1, AIR);
                            rig.put(2, -1, SENSE - 1, STONE);
                            rig.put(4, 0, SENSE + 1, POWER);
                            test.later(8, () -> {
                                var feet = store.getComponent(ref, TransformComponent.getComponentType()).getPosition();
                                test.expect(store.getComponent(ref, MountedComponent.getComponentType()) == null, "a live activator rail puts the rider out");
                                test.expect(Math.hypot(feet.x - rig.middle(2, 0, SENSE).x, feet.z - rig.middle(2, 0, SENSE).z) > .9,
                                    "beside the cart, not in it, at " + feet);
                                if (cart.isValid()) store.removeEntity(cart, RemoveReason.REMOVE);
                                visitor.stand(before.x, before.y, before.z);
                                then.run();
                            });
                        });
                    });
                });
            });
        });
    }

    /** Move the cart as the rider's game would. */
    private void ride(Ref<EntityStore> cart, Rig rig, double each, int ticks, Runnable then) {
        if (ticks == 0) {
            then.run();
            return;
        }
        var body = cart.getStore().getComponent(cart, TransformComponent.getComponentType());
        body.getPosition().add(each * rig.front.dx, 0, each * rig.front.dz);
        test.later(1, () -> ride(cart, rig, each, ticks - 1, then));
    }
}
