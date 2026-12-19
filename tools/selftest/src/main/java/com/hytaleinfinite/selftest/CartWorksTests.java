package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailCouplers;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailRiders;
import com.hytaleinfinite.kinetic.rail.RailWrench;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.bson.BsonInt32;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Turn a glued load at a bend, set it down, edit, and send it back. A second line tests two paid frames. */
final class CartWorksTests {
    private static final String STONE = "Rock_Stone", WOOD = "Wood_Hardwood_Planks", BRICK = "Rock_Stone_Brick";
    private static final String FRAME = "Kinetic_Workshop_Cart_Frame", CAB = "Kinetic_Train_Controls";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final long start, bend, end, lever, lead, rear, destination, exit;
    private List<Ref<EntityStore>> travelling = List.of();
    private Ref<EntityStore> cart, coach, controls, frontAxle;
    private List<Ref<EntityStore>> passengerBody = List.of();
    private float axlePitch;
    private int phases, returnPhases;
    private String issue;

    CartWorksTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 1;
        this.z = z;
        start = pos(4, 16);
        bend = pos(11, 16);
        end = pos(11, 9);
        lever = pos(3, 16);
        lead = pos(6, 22);
        rear = pos(5, 22);
        destination = pos(14, 22);
        exit = pos(13, 22);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(6, this::build);
        test.step(14, this::prepare);
        test.step(17, this::changeEnds);
        test.step(20, this::restoreEnds);
        test.step(21, this::launch);
        test.step(30, this::observe);
        test.step(44, this::repair);
        for (int tick = 92; tick <= 120; tick++) test.step(tick, this::curve);
        test.step(146, this::pairDelivered);
        test.step(210, this::edit);
        test.step(213, () -> wrench(end, false, REVERSED));
        test.step(219, this::sendBack);
        for (int tick = 290; tick <= 318; tick++) test.step(tick, this::backing);
        test.step(408, this::home);
        test.step(420, this::clear);
        test.step(426, () -> {
            sweep();
            for (int i = 4; i <= 10; i++) track(pos(i, 16), EAST);
        });
        test.step(434, this::longDeck);
        test.step(440, this::clear);
        test.step(446, this::sweep);
        sharedDeck(19, 6, 10);
        sharedDeck(11, 5, 12);
        coupledCartDeck();
        test.step(516, this::clear);
        test.step(522, this::sweep);
        test.step(528, this::build);
        test.step(540, this::lockBuild);
        for (int tick = 608; tick <= 642; tick++) test.step(tick, this::lockedBend);
        test.step(735, this::lockedArrival);
        test.step(748, this::clear);
        test.step(753, this::sweep);
        return 754;
    }

    private int lockedFrames;
    private boolean stayedLevel = true;

    private void lockBuild() {
        install(start, CartWorks.CART, 18);
        var paper = stock("Kinetic_Paper", 1);
        test.expect(paper.equals(use(start, paper, true, CART_PAUSE)) && rail(start).cartRotation() == 1,
            "Paper selects pause without being consumed");
        use(start, paper, true, CART_LOCK);
        var frame = use(start, null, true, RECOVERED);
        use(start, frame, true, PARKED);
        var saved = Rail.CODEC.decode(Rail.CODEC.encode(rail(start), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.cartRotation() == 2 && frame.equals(saved.frame()), "a locked frame keeps its mode through recovery and reload");
        put(top(start), WOOD);
        put(offset(top(start), SOUTH), BRICK);
        test.expect(Bonds.join(world, top(start), offset(top(start), SOUTH)) == 1, "glue the direction test load");
        use(start, null, false, FITTED);
        use(start, paper, true, BUSY);
    }

    private void lockedBend() {
        var here = rail(bend);
        if (here == null || here.body() == null) return;
        lockedFrames |= 1 << (here.phase() + 6);
        var props = WagonDisplays.bodyEntities(world, x(bend), y, z(bend));
        if (props.size() != 2 || pose(props.getFirst()) == null || pose(props.getLast()) == null) {
            stayedLevel = false;
            return;
        }
        var relative = new Vector3d(pose(props.getLast()).getPosition()).sub(pose(props.getFirst()).getPosition());
        stayedLevel &= relative.equals(new Vector3d(0, 0, 1), 1e-5);
    }

    private void lockedArrival() {
        test.expect(lockedFrames == 4095 && stayedLevel, "a locked cart keeps its wing due south through twelve poses · " + lockedFrames);
        test.expect(rail(end).parked() && rail(end).body() == null && rail(end).heading() == NORTH
            && Bonds.linked(world, top(end), offset(top(end), SOUTH)) && air(offset(top(end), EAST)),
            "a northbound cart restores its load at the original world heading");
        use(end, stock("Kinetic_Paper", 1), true, CART_ROTATE);
        test.expect(rail(end).cartRotation() == 0, "set a bare frame back to normal rotation");
    }

    /** The beam alone holds the pivots together, leaving the rail gap clear of hardware. */
    private void coupledCartDeck() {
        long a = pos(6, 15), b = pos(11, 15), gap = pos(8, 15);
        test.step(446, () -> {
            for (int i = 4; i <= 14; i++) track(pos(i, 15), EAST);
        });
        test.step(454, () -> {
            install(a, CartWorks.CART, 21);
            install(b, CartWorks.CART, 22);
            for (int i = 6; i <= 11; i++) put(top(pos(i, 15)), WOOD);
            test.expect(Bonds.join(world, top(a), top(b)) == 5 && WagonBody.attach(world, b, false) < 0
                && !rail(a).coupled() && !air(top(a)), "join the two carts before lifting a shared beam");
            wrench(b, true, COUPLED);
            int n = WagonBody.attach(world, b, false);
            var copy = Rail.CODEC.decode(Rail.CODEC.encode(rail(b), new ExtraInfo()), new ExtraInfo());
            test.expect(n == 6 && rail(a).body() == null && copy.body() != null && copy.body().parts().size() == 6
                && RailOrders.bodyCoupled(copy) && rail(a).buddy() == -copy.buddy() && rail(gap).spacer()
                && air(top(a)) && air(top(b)), "two coupled carts carry a single saved beam · " + n + " " + rail(b).bodyStatus());
        });
        test.step(473, () -> {
            wrench(a, true, BODY);
            test.expect(WagonBody.attach(world, a, true) == 6 && rail(gap).spacer() && rail(a).coupled()
                && rail(b).body() == null && rail(b).buddy() == 0 && Bonds.release(world, top(a)) == 5,
                "either cart can set down the shared deck without losing the original long drawbar");
            wrench(gap, true, UNLINKED);
            test.expect(!rail(gap).occupied() && stock(CartWorks.CART, 21).equals(use(a, null, true, RECOVERED))
                && stock(CartWorks.CART, 22).equals(use(b, null, true, RECOVERED)), "both cart frames return once");
        });
    }

    private void sharedDeck(int row, int span, int tag) {
        int last = 6 + span;
        long west = pos(6, row), middle = pos(9, row), east = pos(last, row);
        var eye = new Vector3d(x(middle) + .5, y + 11.5 / 32, z(middle) - 2.5);
        var look = new Vector3d(0, 0, 1);
        test.step(446, () -> {
            for (int i = 4; i <= 14; i++) track(pos(i, row), EAST);
        });
        test.step(454, () -> {
            install(west, CartWorks.BOGIE, tag);
            install(east, CartWorks.BOGIE, tag + 1);
            if (span == 6) {
                test.expect(CartWorks.couple(world, east) == NO_ROOM, "no pull beyond five cells");
                wrench(east, true, LINE);
                test.expect(!rail(east).coupled() && !rail(west).coupled() && !rail(middle).occupied(),
                    "separate compact bogies six cells apart are out of reach");
            }
            for (int i = 6; i <= last; i++) put(top(pos(i, row)), WOOD);
            test.expect(Bonds.join(world, top(west), top(east)) == span && WagonBody.attach(world, east, false) == span + 1,
                "one glued beam spans pivots separated by " + span + " cells");
        });
        test.step(459, () -> {
            test.expect(rail(middle).spacer() && !RailOrders.bodyCoupled(rail(east))
                    && RailCouplers.entities(world, x(middle), y, z(middle)).isEmpty()
                    && RailWrench.target(world, eye, look) == null,
                "a structural reservation alone creates no collision or wrench target below the beam");
            wrench(east, true, BODY);
        });
        test.step(485, () -> {
            test.expect(rail(east).coupled() && rail(west).coupled() && rail(middle).spacer()
                    && !RailOrders.bodyCoupled(rail(west)) && !RailOrders.bodyCoupled(rail(east))
                    && RailCouplers.entities(world, x(middle), y, z(middle)).isEmpty()
                    && RailWrench.target(world, eye, look) == null,
                "wrenching a spaced pivot cannot add a long drawbar or separate the beam");
            wrench(west, true, BODY);
            wrench(middle, true, BODY);
        });
        test.step(510, () -> {
            boolean clear = true;
            for (int i = 6; i <= last; i++) {
                var r = rail(pos(i, row));
                clear &= r.coupled() && r.length() == span + 1 && r.spacer() == (i > 6 && i < last)
                    && !RailOrders.bodyCoupled(r) && RailCouplers.entities(world, x + i, y, z(middle)).isEmpty();
            }
            test.expect(clear && RailWrench.target(world, eye, look) == null
                    && WagonDisplays.bodyEntities(world, x(east), y, z(east)).size()
                        + WagonDisplays.bodyEntities(world, x(west), y, z(west)).size() == span + 1,
                "both pivots and all reservations stay together without a clickable or solid latch");
            test.expect(WagonBody.attach(world, east, true) == span + 1 && !rail(middle).occupied()
                    && Bonds.release(world, top(west)) == span, "set-down releases the structural gap");
            test.expect(stock(CartWorks.BOGIE, tag).equals(use(west, null, true, RECOVERED))
                    && stock(CartWorks.BOGIE, tag + 1).equals(use(east, null, true, RECOVERED)),
                "long deck returns each marked pivot to its original end");
        });
    }

    private long pos(int i, int j) { return pack(x + i, y, z + j); }
    private Rail rail(long p) { return Rail.at(world, x(p), y(p), z(p)); }
    private boolean air(long p) { return Blocks.type(world, x(p), y(p), z(p)) == BlockType.EMPTY; }
    private void put(long p, String block) { test.place(x(p), y(p), z(p), block, UP); }
    private static long top(long p) { return offset(p, UP); }

    /** Clearing blocks alone leaves liquid in the cells used for assembly and travel. */
    private void clear() {
        for (int i = 2; i <= 16; i++) for (int j = 7; j <= 24; j++) {
            for (int h = 5; h >= -1; h--) {
                long p = offset(pos(i, j), 0, h, 0);
                if (!air(p)) Blocks.place(world, x(p), y(p), z(p), "air", RotationTuple.NONE);
                if (Fluids.fluid(world, x(p), y(p), z(p)) != null) Fluids.set(world, x(p), y(p), z(p), null, 0);
            }
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y - 1, z + 6), new Vector3d(x + 19, y + 6, z + 26),
            ContainerPort.of(new SimpleItemContainer((short) 40)));
    }

    private void track(long p, Direction face) {
        put(offset(p, DOWN), STONE);
        int kind = p == bend ? Rail.CURVE
            : p == start || p == end || p == destination || p == pos(15, 16) ? Rail.ASSEMBLER : Rail.STRAIGHT;
        var rot = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == face).findFirst().orElseThrow();
        test.expect(Blocks.place(world, x(p), y(p), z(p), Railways.TRACK.get(kind), rot),
            "cart track " + kind + " facing " + face);
    }

    private void build() {
        sweep();
        for (int i = 4; i < 11; i++) track(pos(i, 16), EAST);
        track(bend, WEST);
        for (int j = 9; j < 16; j++) track(pos(11, j), NORTH);
        for (int i = 4; i <= 15; i++) track(pos(i, 22), pos(i, 22) == rear ? WEST : EAST);
        for (int i = 14; i <= 16; i++) track(pos(i, 16), EAST);
        put(offset(lever, DOWN), STONE);
        put(lever, "Signals_Lever");
    }

    private ItemStack use(long p, ItemStack held, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (held != null) hand.setItemStackForSlot((short) 0, held);
        var result = RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, crouch);
        test.expect(result == expected, "cart action " + expected + " got " + result);
        return hand.getItemStack((short) 0);
    }

    private void wrench(long p, boolean crouch, RailOrders.Result expected) {
        var result = RailOrders.wrench(world, x(p), y(p), z(p), crouch);
        test.expect(result == expected, "cart wrench " + expected + " got " + result);
    }

    private static ItemStack stock(String id, int i) {
        return new ItemStack(id, 1).withMetadata("WorkshopLot", Codec.INTEGER, i);
    }

    private void install(long p, String id, int tag) {
        var frame = stock(id, tag);
        test.expect(ItemStack.isEmpty(use(p, frame, true, PARKED)) && frame.equals(rail(p).frame()),
            "exact paid frame parked " + tag);
    }

    private void prepare() {
        test.expect(rail(start).kind() == Rail.ASSEMBLER && rail(end).kind() == Rail.ASSEMBLER,
            "two independent assembly rails");
        use(start, null, false, THROUGH_WORKS);
        wrench(start, false, CLAMPED);
        install(start, CartWorks.CART, 1);
        put(top(start), WOOD);
        put(offset(top(start), SOUTH), BRICK);
        int single = WagonBody.attach(world, start, false);
        var solo = Rail.CODEC.decode(Rail.CODEC.encode(rail(start), new ExtraInfo()), new ExtraInfo());
        test.expect(single == 1 && solo.body() != null && solo.body().parts().size() == 1
            && air(top(start)) && !air(offset(top(start), SOUTH)), "a lone cart block rides without taking its neighbour");
        test.expect(WagonBody.attach(world, start, true) == 1 && rail(start).parked()
            && rail(start).body() == null && !air(top(start)) && !Bonds.linked(world, top(start), offset(top(start), SOUTH)),
            "a single cart block sets down without adding glue");
        test.expect(Bonds.join(world, top(start), offset(top(start), SOUTH)) == 1, "glue offset workshop cart load");

        install(lead, CartWorks.BOGIE, 2);
        install(rear, CartWorks.CART, 3);
        use(lead, stock("Ingredient_Bar_Copper", 4), false, LOADED);
        use(rear, stock("Ingredient_Bar_Iron", 5), false, LOADED);
        wrench(lead, true, COUPLED);
        test.expect(rail(lead).coupled() && rail(rear).coupled(), "paid frames coupled without a third item");
        test.expect(!rail(lead).reversed() && rail(rear).reversed() && rail(rear).heading() == EAST,
            "the rear cart joins travelling east with its headlamps still pointing west");
        wrench(lead, true, UNLINKED);
        test.expect(!rail(lead).coupled() && !rail(rear).coupled() && rail(lead).parked() && rail(rear).parked(),
            "both brakes set after separating");
        wrench(lead, true, COUPLED);
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, stock(CAB, 8));
        test.expect(RailRiders.fitting(world, x(rear), y, z(rear), hand, (short) 0)
                && ItemStack.isEmpty(hand.getItemStack((short) 0)), "fit the controls to the opposite-facing rear cart");
        put(top(lead), STONE);
        put(top(top(lead)), "Kinetic_Seat");
        load(lead, "native passenger seat fitted inside a glued bogie body");
        var saved = Rail.CODEC.decode(Rail.CODEC.encode(rail(lead), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.body() != null && saved.coupled() && saved.contents().equals(rail(lead).contents())
            && saved.clone().contents().equals(rail(lead).contents()), "coupled cart body and marked manifest survive save and clone");

        long bench = pos(15, 16);
        install(bench, CartWorks.BOGIE, 6);
        test.expect(ItemStack.isEmpty(use(bench, stock(CartWorks.CART, 7), false, COUPLED))
            && stock(CartWorks.CART, 7).equals(rail(pos(14, 16)).frame()), "couple a second chassis from the hand");
        put(top(bench), WOOD);
        put(top(top(bench)), BRICK);
        load(bench, "load an independent repair siding");
    }

    /** Inspect the actual native props so a correct route with a flipped model still fails. */
    private Ref<EntityStore> display(long p, String id, double height, double dz) {
        var at = new Vector3d(x(p) + .5, y + height, z(p) + .5 + dz);
        var refs = new ArrayList<Ref<EntityStore>>();
        boolean console = CAB.equals(id);
        var brake = console ? BlockType.getAssetMap().getAsset(CAB).getBlockForState("Brake") : null;
        Query<EntityStore> props = Query.and(TransformComponent.getComponentType(),
            console ? BlockEntity.getComponentType() : ItemComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(props, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var transform = chunk.getComponent(i, TransformComponent.getComponentType());
                if (!transform.getPosition().equals(at, 1e-5)) continue;
                var key = console ? chunk.getComponent(i, BlockEntity.getComponentType()).getBlockTypeKey()
                    : chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack().getItemId();
                if (console ? brake != null && brake.getId().equals(key) : id.equals(key)) refs.add(chunk.getReferenceTo(i));
            }
        });
        test.expect(refs.size() == 1, "one live display for " + id + " at " + at + " got " + refs.size());
        return refs.size() == 1 ? refs.getFirst() : null;
    }

    private static TransformComponent pose(Ref<EntityStore> ref) {
        return ref != null && ref.isValid() ? ref.getStore().getComponent(ref, TransformComponent.getComponentType()) : null;
    }

    private static boolean facing(Ref<EntityStore> ref, double expected) {
        var transform = pose(ref);
        return transform != null && Math.abs(Math.IEEEremainder(transform.getRotation().yaw() - expected, Math.TAU)) < 1e-5;
    }

    private void changeEnds() {
        cart = display(start, FRAME, .25, 0);
        coach = display(rear, FRAME, .25, 0);
        controls = display(rear, CAB, 1.5, 0);
        passengerBody = WagonDisplays.bodyEntities(world, x(lead), y, z(lead));
        test.expect(facing(cart, -Math.PI / 2) && facing(coach, Math.PI / 2) && facing(controls, Math.PI / 2),
            "the rear controls face the cart headlamps opposite the route");
        wrench(lead, false, REVERSED);
        var saved = Rail.CODEC.decode(Rail.CODEC.encode(rail(lead), new ExtraInfo()), new ExtraInfo()).clone();
        test.expect(saved.parked() && saved.reversed() && saved.heading() == WEST
                && saved.body() != null && saved.body().forward() == WEST
                && !rail(rear).reversed() && rail(rear).heading() == WEST,
            "each parked car remembers its own nose and the glued seat on save and clone");
    }

    private void restoreEnds() {
        test.expect(facing(coach, Math.PI / 2) && facing(controls, Math.PI / 2)
                && passengerBody.size() == 2 && passengerBody.equals(WagonDisplays.bodyEntities(world, x(lead), y, z(lead))),
            "changing ends keeps the fitted controls, chassis and glued passenger body in place");
        wrench(rear, false, REVERSED);
    }

    private void load(long p, String label) {
        int bonds = Bonds.join(world, top(p), top(top(p)));
        int parts = WagonBody.attach(world, p, false);
        test.expect(bonds == 1 && parts == 2, label + " · bonds " + bonds + ", lifted " + parts
            + (parts == 2 ? "" : " · " + diagnostic(p)));
    }

    private String diagnostic(long p) {
        return rail(p).bodyStatus() + " · movable base " + BlockMotion.movable(world, top(p))
            + ", cap " + BlockMotion.movable(world, top(top(p)))
            + ", wet " + (Fluids.fluid(world, x(p), y + 1, z(p)) != null);
    }

    private void launch() {
        test.expect(LeverInteraction.use(world, x(lever), y(lever), z(lever)), "power the workshop clamp");
        use(lead, null, false, RELEASED);
    }

    private boolean shown(long p, String frame) {
        var items = WagonDisplays.shown(world, x(p), y(p), z(p));
        return items.stream().map(ItemStack::getItemId).toList().equals(
            List.of(frame, "Kinetic_Bogie_Wheel", "Kinetic_Bogie_Wheel", "Kinetic_Bogie_Riser"));
    }

    private void observe() {
        long here = pos(5, 16);
        test.expect(SignalInputs.level(world, x(start), y, z(start)) > 0
                && rail(here).body() != null && air(top(start)) && shown(here, "Kinetic_Workshop_Cart_Frame"),
            "signal attached the glued load and sent the moving frame with its riser · start occupied "
                + rail(start).occupied() + ", power " + SignalInputs.level(world, x(start), y, z(start))
                + (rail(start).occupied() ? " · " + diagnostic(start) : ""));
        travelling = WagonDisplays.bodyEntities(world, x(here), y, z(here));
        test.expect(travelling.size() == 2 && shown(pos(7, 22), "Kinetic_Train_Bogie_Frame"),
            "cart load and leading bogie have distinct visible assemblies");
        test.expect(LeverInteraction.use(world, x(lever), y(lever), z(lever)), "rearm receiving clamp");
    }

    private void repair() {
        long bench = pos(15, 16);
        put(top(bench), STONE);
        use(bench, null, false, BLOCKED_WORKS);
        test.expect(rail(bench).parked() && rail(bench).contents().size() == 3 && air(top(top(bench)))
            && STONE.equals(Blocks.type(world, x(bench), y + 1, z(bench)).getId()),
            "a blocked clamp retains the exact build without replacing the obstruction");
        put(top(bench), "air");
        use(bench, null, false, UNFITTED);
        test.expect(rail(bench).parked() && rail(bench).body() == null && rail(bench).contents().size() == 1
            && WOOD.equals(Blocks.type(world, x(bench), y + 1, z(bench)).getId())
            && Bonds.linked(world, top(bench), top(top(bench))), "recovery returns the original blocks and bond once");
        wrench(bench, true, UNLINKED);
        test.expect(stock(CartWorks.BOGIE, 6).equals(use(bench, null, true, RECOVERED))
            && stock(CartWorks.CART, 7).equals(use(pos(14, 16), null, true, RECOVERED)),
            "a failed restoration cannot duplicate or consume a frame");
    }

    /** A half-block radius needs two radians per cell at both ends to match straight track.
     * Hermite interpolation between the two headings gives the expected turn at each tick. */
    private static double bendAngle(int frame) {
        double t = frame / 12.0;
        return Math.PI / 2 * t * t * (3 - 2 * t) + 2 * t * (1 - t) * (1 - 2 * t);
    }

    private void curve() {
        Rail current = rail(bend);
        if (issue != null || current == null || !current.occupied()) return;
        int frame = current.phase() + 6;
        phases |= 1 << frame;
        if (current.body() == null || !travelling.equals(WagonDisplays.bodyEntities(world, x(bend), y, z(bend)))) {
            issue = "carried entities changed";
            return;
        }
        int wing = -1;
        for (int i = 0; i < current.body().parts().size(); i++) {
            if (current.body().parts().get(i).dz() == 1) wing = i;
        }
        if (wing < 0 || wing >= travelling.size() || !travelling.get(wing).isValid()) {
            issue = "missing wing";
            return;
        }
        var ref = travelling.get(wing);
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        double angle = bendAngle(frame);
        if (!facing(cart, angle - Math.PI / 2)) issue = "chassis yaw at " + frame;
        // The outer tip follows a concentric curve, one block beyond the half-block axle radius.
        var expected = new Vector3d(x(bend) + 1.5 * Math.sin(angle), y + 1.5, z(bend) + 1.5 * Math.cos(angle));
        if (transform == null || !transform.getPosition().equals(expected, 1e-5)) issue = "tip off the arc at " + frame;
    }

    private void pairDelivered() {
        var a = rail(destination);
        var b = rail(exit);
        test.expect(a.coupled() && b.coupled() && a.parked() && b.parked() && a.body() == null
                && Bonds.linked(world, top(destination), top(top(destination)))
                && Blocks.type(world, x(destination), y + 2, z(destination)).getId().equals("Kinetic_Seat"),
            "two-car train stops and returns the glued seat above the leading bogie");
        wrench(destination, true, UNLINKED);
        var hand = new SimpleItemContainer((short) 1);
        // The console changes block state while running. Resolve its parked prop at the new position.
        var parked = display(exit, CAB, 1.5, 0);
        test.expect(b.reversed() && facing(coach, Math.PI / 2) && facing(parked, Math.PI / 2),
            "separating the backward coach preserves the orientation of its braked controls");
        test.expect(RailRiders.fitting(world, x(exit), y, z(exit), hand, (short) 0)
                && stock(CAB, 8).equals(hand.getItemStack((short) 0)),
            "the separated coach returns the marked controls once");
        test.expect(stock("Ingredient_Bar_Copper", 4).equals(use(destination, null, true, COLLECTED))
                && stock("Ingredient_Bar_Iron", 5).equals(use(exit, null, true, COLLECTED)),
            "each frame still owns its original marked freight");
        test.expect(stock(CartWorks.BOGIE, 2).equals(use(destination, null, true, RECOVERED))
                && stock(CartWorks.CART, 3).equals(use(exit, null, true, RECOVERED))
                && !a.occupied() && !b.occupied(), "separation returns exactly two paid frames");
    }

    private void edit() {
        test.expect(issue == null && phases == 4095, "workshop cart travels all twelve bend poses · " + phases + " " + issue);
        test.expect(rail(end).parked() && rail(end).body() == null && rail(end).heading() == NORTH
                && Bonds.linked(world, top(end), offset(top(end), EAST)) && travelling.stream().noneMatch(Ref::isValid),
            "receiving clamp restores the rotated build and removes its displays");
        put(top(top(end)), STONE);
        test.expect(Bonds.join(world, top(end), top(top(end))) == 1, "add a block to the returned structure");
        frontAxle = display(end, "Kinetic_Bogie_Wheel", .25, -6 / 32.0);
        if (pose(frontAxle) != null) axlePitch = pose(frontAxle).getRotation().pitch();
    }

    private void sendBack() {
        var axle = pose(frontAxle);
        test.expect(rail(end).reversed() && rail(end).heading() == SOUTH && facing(cart, 0)
                && axle != null && axle.getRotation().pitch() == axlePitch
                && axle.getPosition().equals(new Vector3d(x(end) + .5, y + .25, z(end) + .5 - 6 / 32.0), 1e-5),
            "braked reversal keeps the headlamps, front axle and wheel angle still");
        use(end, null, false, FITTED);
        test.expect(rail(end).body() != null && rail(end).body().parts().size() == 3 && air(top(end)),
            "one empty-hand action reassembles the edited load");
    }

    private void backing() {
        var current = rail(bend);
        if (current == null || !current.occupied()) return;
        int frame = current.phase() + 6;
        if (current.reversed() && facing(cart, -bendAngle(frame))) returnPhases |= 1 << frame;
        if (frame == 6) {
            var saved = Rail.CODEC.decode(Rail.CODEC.encode(current, new ExtraInfo()), new ExtraInfo());
            test.expect(saved.reversed() && saved.heading() == WEST && saved.body() != null
                    && saved.body().forward() == SOUTH && saved.contents().equals(current.contents()),
                "reloading a backward cart on the bend retains the edited body and heading");
        }
    }

    private void home() {
        test.expect(returnPhases == 4095 && facing(cart, -Math.PI / 2),
            "the chassis backs through all twelve bend poses with the same front end · " + returnPhases);
        test.expect(rail(start).parked() && rail(start).body() == null && rail(start).heading() == WEST
                && Bonds.linked(world, top(start), offset(top(start), SOUTH))
                && Bonds.linked(world, top(start), top(top(start))) && air(top(end)),
            "return trip leaves the edited build on its original side");
        test.expect(stock(CartWorks.CART, 1).equals(use(start, null, true, RECOVERED))
                && !rail(start).occupied(), "original workshop cart recovered once");
        use(start, null, true, NO_WAGON);
    }

    /** Three wide, eight long and a mast above the old height limit. The last slot owns a rotation. */
    private void longDeck() {
        install(start, CartWorks.BOGIE, 9);
        for (int dx = 0; dx < 8; dx++) for (int dz = -1; dz <= 1; dz++) {
            put(offset(start, dx, 1, dz), WOOD);
            put(offset(start, dx, 2, dz), BRICK);
        }
        for (int dy = 3; dy < 5; dy++) put(offset(start, 7, dy, 1), STONE);
        long tip = offset(start, 7, 5, 1);
        test.place(x(tip), y(tip), z(tip), BRICK, EAST);
        int faces = Bonds.join(world, offset(start, 0, 1, -1), tip);
        int lifted = WagonBody.attach(world, start, false);
        var rail = rail(start);
        test.expect(faces == 101 && lifted == 51 && rail.body() != null && rail.contents().size() == 52,
            "all 51 blocks and 101 glued faces lifted together · " + faces + " / " + lifted + " " + rail.bodyStatus());
        if (rail.body() == null) return;
        var parts = rail.body().parts();
        test.expect(parts.getFirst().dx() == 0 && parts.getFirst().dy() == 1 && parts.getFirst().dz() == 0
                && parts.getLast().rotation() == Blocks.rotationFacing(EAST)
                && parts.stream().allMatch(p -> air(offset(start, p.dx(), p.dy(), p.dz()))),
            "stable anchor, oriented tip and no loose blocks after lifting a long deck");
        var loaded = Rail.CODEC.decode(Rail.CODEC.encode(rail, new ExtraInfo()), new ExtraInfo()).clone();
        test.expect(loaded.body() != null && loaded.body().parts().equals(parts) && loaded.contents().equals(rail.contents()),
            "all deck materials, rotations and offsets survive saving and cloning");
        recoverySave(rail, 32);
        recoverySave(rail, 2048);

        put(tip, STONE);
        test.expect(WagonBody.attach(world, start, true) == -4 && air(top(start)) && rail.contents().size() == 52
                && STONE.equals(Blocks.type(world, x(tip), y(tip), z(tip)).getId()),
            "one obstruction at the last slot leaves all 51 parts on the bogie");
        put(tip, "air");
        test.expect(WagonBody.attach(world, start, true) == 51 && rail.body() == null && rail.contents().size() == 1
                && Bonds.group(world, top(start)).length == 51 && Bonds.linked(world, tip, offset(tip, DOWN))
                && parts.stream().allMatch(p -> {
                    int a = x(start) + p.dx(), b = y(start) + p.dy(), c = z(start) + p.dz();
                    return p.id().equals(Blocks.type(world, a, b, c).getId()) && p.rotation() == Blocks.rotation(world, a, b, c).index();
                }), "retry restores every block and orientation including the high mast");
        test.expect(WagonBody.attach(world, start, false) == 51 && parts.equals(rail.body().parts())
                && WagonBody.attach(world, start, true) == 51 && Bonds.release(world, top(start)) == 101,
            "repeated assembly has identical part order and restores all faces exactly once");
        test.expect(stock(CartWorks.BOGIE, 9).equals(use(start, null, true, RECOVERED)) && !rail.occupied(),
            "long deck returns one marked bogie");
    }

    /** Model an interrupted restore in a detached save. No synthetic inventory enters the world. */
    private void recoverySave(Rail source, int count) {
        // The old partial load also fits the original five by five by four envelope.
        int width = count == 32 ? 3 : 128, depth = count == 32 ? 3 : 16;
        int layer = width * depth;
        int[] cells = new int[count * 4], edges = new int[(count - 1) * 2];
        String[] names = new String[count * 2];
        Arrays.fill(names, STONE);
        for (int i = 0; i < count; i++) {
            cells[4 * i] = i % width;
            cells[4 * i + 1] = i / layer + 1;
            cells[4 * i + 2] = i / width % depth;
            cells[4 * i + 3] = RotationTuple.NONE_INDEX;
            if (i == 0) continue;
            edges[2 * i - 2] = i - (i % layer == 0 ? layer : i % width == 0 ? width : 1);
            edges[2 * i - 1] = i;
        }
        var saved = Rail.CODEC.encode(source, new ExtraInfo()).asDocument();
        var body = saved.getDocument("Wagon").getDocument("Body");
        body.put("Cells", Codec.INT_ARRAY.encode(cells, new ExtraInfo()));
        body.put("Blocks", Codec.STRING_ARRAY.encode(names, new ExtraInfo()));
        body.put("Edges", Codec.INT_ARRAY.encode(edges, new ExtraInfo()));
        body.put("Standing", new BsonInt32(Integer.MIN_VALUE));
        if (count == 32) body.remove("StandingSlots");
        else body.put("StandingSlots", Codec.INT_ARRAY.encode(new int[] {32, 1024, 2047}, new ExtraInfo()));
        Rail decoded = Rail.CODEC.decode(saved, new ExtraInfo());
        Rail copy = Rail.CODEC.decode(Rail.CODEC.encode(decoded, new ExtraInfo()), new ExtraInfo()).clone();
        test.expect(copy.body() != null && copy.contents().size() == 1 + count - (count == 32 ? 1 : 4)
                && copy.body().parts().stream().noneMatch(p -> switch ((p.dy() - 1) * layer + p.dz() * width + p.dx()) {
                    case 31, 32, 1024, 2047 -> true;
                    default -> false;
                }), "save recovery pays each carried slot once across the mask boundary · " + count);
    }
}
