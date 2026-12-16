package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.CollisionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.packets.camera.SetServerCamera;
import com.hypixel.hytale.protocol.packets.player.ClientTeleport;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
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
import com.hytaleinfinite.kinetic.rail.RailCouplers;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailPlatforms;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import com.hytaleinfinite.selftest.RailSeatTargetTests.Key;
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
    private static final int WIDE = 20, COACH = 5, COUPLED_LINE = 11, HILL = 15, CONTROLS = 22;
    private static final int PIVOTS = 18, BRIDGE = WIDE + 3, SPAN = 4;
    private static final int REACH = 5, PULL = 22, SLIDE_TICKS = 32;
    private static final String SHORT_BOGIE = CartWorks.bogie(Rail.WIDE);
    private static final String LONG_BOGIE = CartWorks.bogie(Rail.WIDE, true);
    static final double LONG_WIDE = 36d / 32, LONG_DEPTH = 46d / 32;
    private static final double EPSILON = 1e-5;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final long start, bend, end, stop, deck, bare;
    private final long[] route = new long[17];
    private List<Ref<EntityStore>> contacts = List.of();
    private List<Ref<EntityStore>> fixed = List.of(), rolling = List.of(), planks = List.of();
    private double previousX;
    private int movingSamples;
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
        int chairs = new SeatCollisionTests(test, world, x, y + 8, z).schedule();
        test.step(0, () -> clear(2, 26));
        test.step(6, this::build);
        test.step(14, this::assemble);
        test.step(15, this::wideFixtures);
        test.step(20, this::wideContacts);
        test.step(21, this::startTrip);
        test.step(PULL, this::pullWide);
        for (int i = 1; i <= SLIDE_TICKS + 2; i++) test.step(PULL + i, this::observePull);
        test.step(PULL + 50, this::coupledContacts);
        test.step(PULL + 74, this::splitContacts);
        test.step(52, this::unblock);
        for (int tick = 22; tick <= 462; tick++) test.step(tick, this::observe);
        // Check the displayed pose before changing the route. The next rail pass publishes the new body.
        test.step(250, this::reverse);
        test.step(258, () -> action(end, null, false, RELEASED));
        test.step(466, this::unload);
        test.step(475, this::recover);
        test.step(481, this::checkRemoved);
        test.step(485, () -> clear(2, PIVOTS));
        test.step(494, () -> sweep(2, PIVOTS));
        return Math.max(496, chairs);
    }

    private long pos(int i, int j) { return pack(x + i, y, z + j); }
    private Rail rail(long p) { return Rail.at(world, x(p), y, z(p)); }
    private List<Ref<EntityStore>> surfaces(long p) { return RailPlatforms.entities(world, x(p), y, z(p)); }
    private void put(long p, String id) { test.place(x(p), y(p), z(p), id, UP); }
    private boolean air(long p) { return Blocks.type(world, x(p), y(p), z(p)) == BlockType.EMPTY; }

    private void clear(int from, int to) {
        for (int i = 2; i <= 29; i++) {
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
        DroppedItems.collect(world, new Vector3d(x + 2, y - 1, z + from), new Vector3d(x + 30, y + 6, z + to + 1),
            ContainerPort.of(new SimpleItemContainer((short) 48)));
    }

    private void track(long p, Direction facing) {
        track(p, facing, false, p == bend ? Rail.CURVE : Rail.STRAIGHT);
    }

    private void track(long p, Direction facing, boolean wide, int kind) {
        put(offset(p, DOWN), STONE);
        var rotation = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == facing).findFirst().orElseThrow();
        String id = (wide ? Railways.WIDE_TRACK : Railways.TRACK).get(kind);
        test.expect(Blocks.place(world, x(p), y, z(p), id, rotation),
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
        for (int line : new int[]{COACH, COUPLED_LINE, PIVOTS, CONTROLS}) {
            for (int i = WIDE; i <= WIDE + 8; i++) track(pos(i, line), EAST, true, Rail.STRAIGHT);
        }
        track(pos(WIDE, HILL), EAST, true, Rail.RAMP);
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
            var frame = new ItemStack(CartWorks.bogie(Rail.COMPACT));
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

    /** The coupled pair uses short frames. The coach, ramp and walkable console need the long wheelbase. */
    private void wideFixtures() {
        for (int row : new int[]{COACH, COUPLED_LINE, HILL, CONTROLS}) {
            var frame = new ItemStack(row == COUPLED_LINE ? SHORT_BOGIE : LONG_BOGIE);
            test.expect(ItemStack.isEmpty(action(pos(WIDE, row), frame, true, PARKED)),
                "install one " + frame.getItemId() + " on the wide siding");
        }
        long car = pos(WIDE, COACH);
        for (int col = 0; col < 8; col++) {
            for (int side = -2; side <= 2; side++) put(offset(car, col, 1, side), PLANK);
        }
        long chair = offset(car, 3, 2, 0);
        var east = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
            && Direction.of(Blocks.rotate(r, 0, 0, 1)) == EAST).findFirst().orElseThrow();
        test.expect(Blocks.place(world, x(chair), y(chair), z(chair), "Kinetic_Seat", east),
            "the chair stands upright facing east on the coach floor");
        int planks = Bonds.join(world, offset(car, 0, 1, -2), offset(car, 7, 1, 2));
        int bench = Bonds.join(world, offset(chair, DOWN), chair);
        int lifted = WagonBody.attach(world, car, false);
        test.expect(planks > 0 && bench > 0 && lifted == 41,
            "attach a five by eight deck and passenger seat to a wide bogie · bonds " + planks + " + " + bench
                + ", lifted " + lifted);
        prepareWideFrames();
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack("Kinetic_Train_Controls"));
        test.expect(RailRiders.fitting(world, x + WIDE, y, z + CONTROLS, hand, (short) 0)
            && ItemStack.isEmpty(hand.getItemStack((short) 0)), "install the wide control stand once");
    }

    /** The far bogie carries a floor projecting sideways, clear of the fixed bogie at the joint. */
    private void prepareWideFrames() {
        long anchor = pos(WIDE, COUPLED_LINE), far = pos(WIDE + REACH + 1, COUPLED_LINE);
        action(far, new ItemStack(SHORT_BOGIE), true, PARKED);
        test.expect(CartWorks.couple(world, anchor) == NO_ROOM
            && RailOrders.wrench(world, x(anchor), y, z(anchor), true) == LINE
            && !rail(anchor).coupled() && rail(far).parked() && !rail(far).coupled(),
            "wide bogies six blocks apart remain independent");
        var paid = action(far, null, true, RECOVERED);
        long from = offset(far, WEST);
        test.expect(new ItemStack(SHORT_BOGIE).equals(paid)
            && ItemStack.isEmpty(action(from, paid, true, PARKED)), "move the same paid bogie one rail closer");
        long middle = offset(from, UP), wing = offset(middle, SOUTH);
        put(middle, PLANK);
        put(wing, PLANK);
        test.expect(Bonds.join(world, middle, wing) == 1 && WagonBody.attach(world, from, false) == 2,
            "lift the two walking tiles on the far bogie");

        // Keep shared pivots on their own siding so an outside socket cannot catch the other pair.
        long first = pos(BRIDGE, PIVOTS), last = pos(BRIDGE + SPAN, PIVOTS);
        action(first, new ItemStack(LONG_BOGIE), true, PARKED);
        action(last, new ItemStack(LONG_BOGIE), true, PARKED);
        for (int i = 0; i <= SPAN; i++) put(offset(first, i, 1, 0), PLANK);
        test.expect(Bonds.join(world, offset(first, UP), offset(last, UP)) == SPAN
            && WagonBody.attach(world, first, false) == SPAN + 1,
            "a continuous glued deck supports two spaced pivots");
        test.expect(RailOrders.wrench(world, x(first), y, z(first), true) == BODY
            && !RailOrders.bodyCoupled(rail(first)) && !RailOrders.bodyCoupled(rail(last)),
            "the shared deck cannot take a drawbar across empty rails");
    }

    /** Check the inventory item, rendered gear and physical size independently of spacing. */
    private boolean wideFrame(long p, boolean large, List<Ref<EntityStore>> floor) {
        var car = rail(p);
        var parts = WagonDisplays.shown(world, x(p), y, z(p));
        String chassis = large ? "Kinetic_Wide_Long_Bogie_Frame" : "Kinetic_Wide_Train_Bogie_Frame";
        String wheel = large ? "Kinetic_Wide_Long_Bogie_Wheel" : "Kinetic_Wide_Bogie_Wheel";
        return car != null && car.wide() && car.frame() != null
            && (large ? LONG_BOGIE : SHORT_BOGIE).equals(car.frame().getItemId())
            && parts.size() >= 3 && chassis.equals(parts.getFirst().getItemId())
            && wheel.equals(parts.get(1).getItemId()) && wheel.equals(parts.get(2).getItemId())
            && !floor.isEmpty() && floor.getFirst().isValid()
            && hard(floor.getFirst(), large ? LONG_WIDE : 40d / 32, .75, large ? LONG_DEPTH : .5) == null;
    }

    private void pullWide() {
        long anchor = pos(WIDE, COUPLED_LINE), from = pos(WIDE + REACH, COUPLED_LINE);
        fixed = surfaces(anchor);
        rolling = surfaces(from);
        planks = WagonDisplays.bodyEntities(world, x(from), y, z(from));
        previousX = x(from) + .5;
        test.expect(fixed.size() == 1 && rolling.size() == 2 && planks.size() == 2
            && wideFrame(anchor, false, fixed) && wideFrame(from, false, rolling)
            && transform(rolling.getFirst()).getPosition().equals(new Vector3d(previousX, y + .125, z(from) + .5), EPSILON),
            "the two short Wide bogies start apart with one merged floor on the moving frame");
        long arrival = offset(anchor, EAST);
        test.expect(RailOrders.wrench(world, x(anchor), y, z(anchor), true) == COUPLED
            && rail(anchor).length() == 2 && rail(arrival).body() != null && !rail(from).occupied(),
            "a five-rail pull commits the two neighbouring frames before animating the deck");
    }

    /** Read actual solid contacts every tick. The rail owns the final cell even while the floor slides. */
    private void observePull() {
        long anchor = pos(WIDE, COUPLED_LINE), arrival = offset(anchor, EAST);
        if (!test.expect(fixed.size() == 1 && rolling.size() == 2 && planks.size() == 2
            && surfaces(anchor).equals(fixed) && surfaces(arrival).equals(rolling)
            && wideFrame(anchor, false, fixed) && wideFrame(arrival, false, rolling)
            && WagonDisplays.bodyEntities(world, x(arrival), y, z(arrival)).equals(planks),
            "the pull preserves both short frames, their contacts and the original planks")) return;
        var at = transform(rolling.getFirst()).getPosition();
        double row = z(arrival) + .5;
        double step = previousX - at.x;
        if (step > EPSILON) movingSamples++;
        test.expect(step >= -EPSILON && step <= .25 && at.x >= x(arrival) + .5 - EPSILON
            && Math.abs(at.y - y - .125) < EPSILON && Math.abs(at.z - row) < EPSILON
            && transform(fixed.getFirst()).getPosition().equals(new Vector3d(x(anchor) + .5, y + .125, row), EPSILON),
            "only the travelling bogie moves smoothly toward the fixed socket · step " + step);
        previousX = at.x;
        var middle = new Vector3d(at.x, y + 1.5, row);
        var wing = new Vector3d(at.x, y + 1.5, row + 1);
        var floor = new Vector3d(at.x, y + 1, row + .5);
        var a = transform(planks.getFirst()).getPosition();
        var b = transform(planks.getLast()).getPosition();
        test.expect((a.equals(middle, EPSILON) && b.equals(wing, EPSILON)
                || a.equals(wing, EPSILON) && b.equals(middle, EPSILON))
            && contact(rolling.getLast(), floor, 0, .5, 1, 1) == null
            && Math.abs(highest(rolling, at.x, row) - y - 2) < EPSILON
            && Math.abs(highest(rolling, at.x, row + 1) - y - 2) < EPSILON
            && highest(rolling, at.x, row + 2) == Double.NEGATIVE_INFINITY,
            "both moving planks carry a walker with no surface outside the deck");
    }

    private void wideContacts() {
        var coach = surfaces(pos(WIDE, COACH));
        // Keep the original floor coverage and merging checks independent of the seat above it.
        var floor = coach.stream().filter(ref -> transform(ref).getPosition().y < y + 2 - EPSILON).toList();
        var base = new Vector3d(x + WIDE + .5, y + .125, z + COACH + .5);
        test.expect(wideFrame(pos(WIDE, COACH), true, floor) && !rail(start).wide()
            && contact(floor.getFirst(), base, -Math.PI / 2, LONG_WIDE, .75, LONG_DEPTH) == null,
            "the long Wide bogie supports the coach on its full wheelbase");
        boolean complete = floor.size() > 1 && floor.size() <= 6;
        for (int col = 0; col < 8; col++) {
            for (int side = -2; side <= 2; side++) {
                double top = highest(floor, base.x + col, base.z + side);
                double expected = y + (col == 3 && side == 0 ? 1.75 : 2);
                complete &= Math.abs(top - expected) < EPSILON;
            }
        }
        test.expect(complete && highest(floor, base.x + 7, base.z + 3) == Double.NEGATIVE_INFINITY,
            "all forty tiles carry passengers, with quarter-block clearance under the seat and no outside footing");
        var parts = WagonDisplays.bodyEntities(world, x + WIDE, y, z + COACH);
        var blocks = rail(pos(WIDE, COACH)).body();
        if (test.expect(blocks != null && parts.size() == 41 && coach.size() == floor.size() + 9,
            "the raised chair adds its nine solid parts above the merged floor")) {
            for (int i = 0; i < parts.size(); i++) {
                if ("Kinetic_Seat".equals(blocks.parts().get(i).id())) {
                    SeatCollisionTests.check(test, coach, "Kinetic_Seat", parts.get(i));
                }
            }
        }
        var hill = surfaces(pos(WIDE, HILL));
        double s = Math.sqrt(.5);
        var low = new Vector3d(x + WIDE + .5 + .375 * s,
            y + 1 + .375 * (Math.sqrt(2) - 1) - .375 * s, z + HILL + .5);
        test.expect(hill.size() == 1 && wideFrame(pos(WIDE, HILL), true, hill)
            && contact(hill.getFirst(), low, -Math.PI / 2, LONG_WIDE, .75, LONG_DEPTH) == null
            && Math.abs(transform(hill.getFirst()).getRotation().pitch() - Math.PI / 4) < EPSILON,
            "a wide bogie tilts its native hard floor around the axle on a one-in-one climb");
    }

    private void coupledContacts() {
        test.expect(movingSamples == SLIDE_TICKS && Math.abs(previousX - x - WIDE - 1.5) < EPSILON,
            "the deck rolls four blocks and stops exactly one rail from the fixed bogie · " + movingSamples + " steps");
        for (int i = 0; i < 2; i++) {
            long p = pos(WIDE + i, COUPLED_LINE);
            var car = rail(p);
            var floor = surfaces(p);
            var base = new Vector3d(x(p) + .5, y + .125, z(p) + .5);
            test.expect(car.wide() && car.coupled() && !car.spacer() && car.length() == 2 && car.index() == 1 - i
                && car.parked() && car.phase() == 0 && car.heading() == EAST && !car.reversed()
                && floor.size() == (i == 0 ? 1 : 2) && floor.equals(i == 0 ? fixed : rolling)
                && contact(floor.getFirst(), base, -Math.PI / 2, 40d / 32, .75, .5) == null,
                "adjacent wide frame " + i + " keeps its centred, full-height walking surface");
            test.expect(wideFrame(p, false, floor)
                && !RailCouplers.entities(world, x(p), y, z(p)).isEmpty(),
                "wide frame " + i + " has a visible chassis and a solid coupling at the joint");
        }
        for (int i = 2; i <= REACH; i++) {
            long gap = pos(WIDE + i, COUPLED_LINE);
            test.expect(!rail(gap).occupied() && surfaces(gap).isEmpty()
                && WagonDisplays.shown(world, x(gap), y, z(gap)).isEmpty()
                && RailCouplers.entities(world, x(gap), y, z(gap)).isEmpty()
                && highest(rolling, x(gap) + .5, z(gap) + .5) == Double.NEGATIVE_INFINITY,
                "the rolling deck leaves no frame, latch or walking surface on cleared rail " + i);
        }
        long front = pos(WIDE + 1, COUPLED_LINE);
        test.expect(RailOrders.wrench(world, x(front), y, z(front), true, true) == UNLINKED,
            "split the settled joint without setting down the floor");

        long first = pos(BRIDGE, PIVOTS), last = pos(BRIDGE + SPAN, PIVOTS);
        var deck = surfaces(first);
        test.expect(Math.abs(rail(first).buddy()) == SPAN && rail(last).buddy() == -rail(first).buddy()
            && new ItemStack(LONG_BOGIE).equals(rail(first).frame())
            && new ItemStack(LONG_BOGIE).equals(rail(last).frame())
            && deck.size() == 2 && surfaces(last).size() == 1
            && highest(deck.subList(1, deck.size()), x(first) - .5, z(first) + .5) == Double.NEGATIVE_INFINITY,
            "two wide pivots stay parked at their original spacing under one merged floor");
        for (int i = 1; i < SPAN; i++) {
            long p = pos(BRIDGE + i, PIVOTS);
            test.expect(rail(p).spacer() && surfaces(p).isEmpty()
                && WagonDisplays.shown(world, x(p), y, z(p)).isEmpty()
                && RailCouplers.entities(world, x(p), y, z(p)).isEmpty()
                && Math.abs(highest(deck, x(p) + .5, z(p) + .5) - y - 2) < EPSILON,
                "only the glued deck carries a walker above reserved rail " + i);
        }
    }

    private void splitContacts() {
        long anchor = pos(WIDE, COUPLED_LINE), arrival = offset(anchor, EAST);
        test.expect(rail(anchor).parked() && !rail(anchor).coupled() && rail(arrival).parked() && !rail(arrival).coupled()
            && surfaces(anchor).equals(fixed) && surfaces(arrival).equals(rolling)
            && wideFrame(anchor, false, fixed) && wideFrame(arrival, false, rolling)
            && RailCouplers.entities(world, x(anchor), y, z(anchor)).isEmpty()
            && RailCouplers.entities(world, x(arrival), y, z(arrival)).isEmpty()
            && Math.abs(highest(rolling, x(arrival) + .5, z(arrival) + 1.5) - y - 2) < EPSILON,
            "splitting removes the latch and keeps the parked floor under the same planks");
    }

    private static TransformComponent transform(Ref<EntityStore> ref) {
        return ref.getStore().getComponent(ref, TransformComponent.getComponentType());
    }

    /** Actual model tops at a world point on a level straight, including each entity's yaw. */
    static double highest(List<Ref<EntityStore>> contacts, double x, double z) {
        double top = Double.NEGATIVE_INFINITY;
        for (var ref : contacts) {
            if (!ref.isValid()) return Double.NaN;
            var at = transform(ref);
            var model = ref.getStore().getComponent(ref, ModelComponent.getComponentType());
            if (at == null || model == null) return Double.NaN;
            var box = model.getModel().getBoundingBox();
            double dx = x - at.getPosition().x, dz = z - at.getPosition().z;
            double angle = at.getRotation().yaw();
            double u = dx * Math.cos(angle) - dz * Math.sin(angle);
            double v = dz * Math.cos(angle) + dx * Math.sin(angle);
            if (u >= box.min.x && u <= box.max.x && v >= box.min.z && v <= box.max.z) {
                top = Math.max(top, at.getPosition().y + box.max.y);
            }
        }
        return top;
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

    /** A half-block radius needs two radians per cell at either straight joint. The cubic
     * Hermite interpolant joins those speeds while spanning exactly one quarter turn. */
    private static double bendAngle(int phase, boolean reversed) {
        double t = (reversed ? 12 - phase : phase) / 12.0;
        return 2 * t + (Math.PI / 2 - 2) * t * t * (3 - 2 * t);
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
            angle = bendAngle(phase, r.reversed());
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
                fault = "visible " + part.id() + " drifted away from the walking surface at phase " + r.phase()
                    + " expected " + expected + " got " + (at == null ? "no transform" : at.getPosition());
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
        return hard(ref, width, height, length);
    }

    static String hard(Ref<EntityStore> ref, double width, double height, double length) {
        var store = ref.getStore();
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
            || packet.minX != (float) -width || packet.minY != 0 || packet.minZ != (float) -length
            || packet.maxX != (float) width || packet.maxY != (float) height || packet.maxZ != (float) length) {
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
        test.expect(new ItemStack(CartWorks.bogie(Rail.COMPACT)).equals(frame), "return one paid Compact bogie after platform removal");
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
        var cameras = new AtomicInteger();
        var uuid = player.ref().getUuid();
        var watcher = PacketAdapters.registerOutbound((PlayerPacketWatcher) (who, packet) -> {
            if (!uuid.equals(who.getUuid())) return;
            if (packet instanceof ClientTeleport) teleports.incrementAndGet();
            if (packet instanceof SetServerCamera camera && camera.isLocked) cameras.incrementAndGet();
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
            test.expect(rolling(bare) && free(actor) && teleports.get() == 0,
                "bare bogie carries a standing player with no forced mount or teleport");
            player.stand(x + 2.5, y + 1, z + 18.5);
        });
        test.later(45, () -> driveWide(player, actor));
        test.later(110, () -> {
            PacketAdapters.deregisterOutbound(watcher);
            test.expect(free(actor) && !player.hasPage() && teleports.get() == 0 && cameras.get() == 0,
                "walking and operating the wide controls cause no mount, teleport, page or camera lock");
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

    /** Feed client footsteps across the back of a moving underframe. Press the actual keys from there. */
    private void driveWide(PretendPlayer player, Ref<EntityStore> actor) {
        long stand = pos(WIDE, CONTROLS);
        var before = surfaces(stand);
        var base = new Vector3d(x(stand) + .5, y + .125, z(stand) + .5);
        if (!test.expect(before.size() == 1 + SeatCollisionTests.PANEL_PARTS && wideFrame(stand, true, before)
            && contact(before.getFirst(), base, -Math.PI / 2, LONG_WIDE, .75, LONG_DEPTH) == null,
            "a direct console has ten solid pieces above a full-height walking surface")) return;
        SeatCollisionTests.eastPanel(test, before, base);
        player.keepUp(true);
        var origin = new Vector3d(base.x, y + 1.5, base.z);
        var controls = RailSeatTargetTests.panel(test, world, origin);
        if (controls == null) return;
        var desk = new SeatCollisionTests.Desk(controls, before);
        var movement = actor.getStore().getComponent(actor, MovementStatesComponent.getComponentType());
        var initialStance = new MovementStates(movement.getMovementStates());
        var head = actor.getStore().getComponent(actor, HeadRotation.getComponentType());
        var initialLook = new Rotation3f(head.getRotation());
        player.stand(base.x - 1, y + .875, base.z);
        test.later(4, () -> {
            test.expect(desk.stable(origin, surfaces(stand)) && RailSeatTargetTests.lit(controls, "Brake"),
                "idle control stand keeps its pivot, network identity and ten contact transforms");
            test.expect(RailSeatTargetTests.press(actor, controls, Key.AHEAD), "start the wide bogie from the green switch");
        });
        var samples = new AtomicInteger();
        for (int tick = 7; tick <= 42; tick++) {
            int sample = tick;
            double across = (tick - 7) / 35.0 - .5;
            test.later(tick, () -> {
                if (!before.getFirst().isValid()) return;
                var at = transform(before.getFirst()).getPosition();
                long cell = pack((int) Math.floor(at.x), y, (int) Math.floor(at.z));
                var active = surfaces(cell);
                // A walker's toes can enter the control cell without touching the actual console.
                player.stand(at.x - .75, y + .875, at.z + across);
                var stance = new MovementStates(initialStance);
                stance.crouching = sample >= 11 && sample < 19;
                stance.forcedCrouching = sample >= 19 && sample < 26;
                movement.setMovementStates(stance);
                if (sample == 16 || sample == 17 || sample == 21) {
                    test.expect(RailSeatTargetTests.press(actor, controls, Key.HORN),
                        "the moving horn accepts another crouched press at sample " + sample);
                }
                if (sample == 20 || sample == 24) {
                    test.expect(RailSeatTargetTests.lit(controls, "Horn"), "the horn lights without lifting the desk");
                }
                var feet = transform(actor).getPosition();
                if (free(actor) && !player.hasPage() && RailRiders.command(world, x(cell), y, z(cell)) == 1
                    && wideFrame(cell, true, active)
                    && Math.abs(highest(active, feet.x, feet.z) - feet.y) < EPSILON
                    && desk.stable(new Vector3d(at.x, y + 1.5, at.z), active)
                    && SeatCollisionTests.clear(actor, active)) samples.incrementAndGet();
            });
        }
        test.later(44, () -> {
            movement.setMovementStates(initialStance);
            if (!test.expect(before.getFirst().isValid(), "the original chassis remains under the console")) return;
            var at = transform(before.getFirst()).getPosition();
            test.expect(samples.get() == 36 && at.x > base.x + 2,
                "a free walker crosses the moving platform with all 36 contact samples · " + samples);
            var active = surfaces(pack((int) Math.floor(at.x), y, z(stand)));
            SeatCollisionTests.eastPanel(test, active, at);
            var panel = RailSeatTargetTests.panel(test, world, new Vector3d(at.x, y + 1.5, at.z));
            test.expect(controls.equals(panel) && RailSeatTargetTests.lit(panel, "Ahead"),
                "green returns on the same moving panel after the horn releases");
            test.expect(RailSeatTargetTests.press(actor, panel, Key.BRAKE), "press the moving gold brake while standing");
            player.stand(x + 2.5, y + 1, z + 18.5);
        });
        test.later(61, () -> {
            head.setRotation(initialLook);
            if (!test.expect(before.getFirst().isValid(), "the frame survives braking")) return;
            var at = transform(before.getFirst()).getPosition();
            long cell = pack((int) Math.floor(at.x), y, z(stand));
            var panel = RailSeatTargetTests.panel(test, world, new Vector3d(at.x, y + 1.5, at.z));
            var rail = rail(cell);
            test.expect(rail != null && rail.parked() && rail.phase() == 0 && controls.equals(panel)
                && wideFrame(cell, true, surfaces(cell)) && desk.stable(new Vector3d(at.x, y + 1.5, at.z), surfaces(cell))
                && RailSeatTargetTests.lit(panel, "Brake") && free(actor) && !player.hasPage(),
                "braking centres the solid console on the same chassis without claiming the operator");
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
