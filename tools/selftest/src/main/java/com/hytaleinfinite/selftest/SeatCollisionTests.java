package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Compare the solid shape of each placed block to its live contacts, including the client hitboxes. */
final class SeatCollisionTests {
    static final String PANEL = "Kinetic_Train_Controls", SEAT = "Kinetic_Seat";
    private static final String BUTTON = "Signals_Button";
    // Model coordinates in 32nds, measured from the centre of the floor. There is no chair here.
    private static final int[][] PANEL_BOXES = {
        {-12, 0, -5, 12, 3, 11}, {-9, 3, -3, 9, 18, 9}, {-16, 18, -10, 16, 25, 14},
        {-14, 25, 3, 14, 26, 14}, {6, 25, -8, 14, 29, 2}, {-4, 25, -8, 4, 29, 2},
        {-14, 25, -8, -6, 29, 2}, {-6, 26, 4, 6, 32, 14}, {7, 26, 4, 14, 30, 13},
        {-14, 26, 4, -7, 32, 13}
    };
    static final int PANEL_PARTS = PANEL_BOXES.length, CHAIR_PARTS = 9;
    // Block hitbox JSON rounds 32nds to four decimal places before native float conversion.
    private static final double ASSET_PRECISION = .000051;
    private static final Rotation3f AHEAD = new Rotation3f(0, (float) (-Math.PI / 2), 0);
    private static final Rotation3f SIDE = new Rotation3f(0, (float) Math.PI, 0);
    private static final double EPS = 1e-5;
    private static final short SLOT = 0;
    private static final int FIRST = 3, CONTROLS = 12, PAIR = 21, RUN = 5;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Line> lines = new ArrayList<>();

    SeatCollisionTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        for (int gauge : new int[]{Rail.COMPACT, Rail.STANDARD, Rail.WIDE}) {
            for (int start : new int[]{FIRST, CONTROLS, PAIR}) lines.add(new Line(gauge, start));
        }
    }

    private static Box[] shape(BlockType block) {
        if (block == null || block.getMaterial() != BlockMaterial.Solid) return new Box[0];
        var asset = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
        var variant = asset == null ? null : asset.get(RotationTuple.NONE_INDEX);
        return variant == null || !variant.hasDetailBoxes() ? new Box[0] : variant.getDetailBoxes();
    }

    private static boolean covers(Box[] boxes, double x, double y, double z) {
        for (var box : boxes) if (box.containsPosition(x, y, z)) return true;
        return false;
    }

    private static boolean consoleShape(BlockType block) {
        var actual = shape(block);
        if (actual.length != PANEL_PARTS || block.getHitboxTypeIndex() != block.getInteractionHitboxTypeIndex()) return false;
        for (var b : PANEL_BOXES) {
            var min = new Vector3d(b[0] + 16, b[1], b[2] + 16).div(32);
            var max = new Vector3d(b[3] + 16, b[4], b[5] + 16).div(32);
            if (Arrays.stream(actual).noneMatch(box -> box.min.equals(min, ASSET_PRECISION)
                && box.max.equals(max, ASSET_PRECISION))) return false;
        }
        return !covers(actual, .5, .5, .2) && !covers(actual, .5, .9, .1)
            && !covers(actual, 21d / 32, 28d / 32, 13d / 32)
            && !covers(actual, 11d / 32, 28d / 32, 13d / 32);
    }

    private void standalone() {
        var block = BlockType.getAssetMap().getAsset(PANEL);
        test.expect(consoleShape(block), "solid desk, separated switch bevels, raised horn, gauge and throttle");
        for (String state : List.of("Ahead", "Reverse", "Brake", "Horn", "Occupied")) {
            var lit = block == null ? null : block.getBlockForState(state);
            test.expect(lit != null && !lit.getId().equals(PANEL) && consoleShape(lit),
                "the " + state + " variant preserves all ten solid console surfaces");
        }
        var boxes = shape(BlockType.getAssetMap().getAsset(SEAT));
        test.expect(boxes.length == CHAIR_PARTS
            && covers(boxes, .5, .31, .5) && covers(boxes, .5, .9, .16)
            && covers(boxes, .14, .56, .5) && covers(boxes, .86, .56, .5)
            && !covers(boxes, .5, .6, .5) && !covers(boxes, .01, .5, .01)
            && !covers(boxes, .5, .6, .93) && !covers(boxes, .75, .86, .92) && !covers(boxes, .25, .79, .92),
            "the separate chair has a solid cushion, back and arms with open sitting space");
    }

    static void check(SelfTest test, List<Ref<EntityStore>> contacts, String id, Ref<EntityStore> visible) {
        var pose = visible.getStore().getComponent(visible, TransformComponent.getComponentType());
        check(test, contacts, id, pose.getPosition(), pose.getRotation());
    }

    static void eastPanel(SelfTest test, List<Ref<EntityStore>> contacts, Vector3d chassis) {
        check(test, contacts, PANEL, new Vector3d(chassis).add(0, 1.375, 0), AHEAD);
    }

    static void sideSeat(SelfTest test, List<Ref<EntityStore>> contacts, Vector3d center) {
        check(test, contacts, SEAT, center, SIDE);
    }

    /** On a straight, a light or a moving key must not shift any prop, solid or selection bounds.
     * Copy the values here because native components can be updated in place. */
    private record Part(Ref<EntityStore> ref, int network, Vector3d offset, Rotation3f turn, Box bounds) {
        @Nullable
        static Part capture(Ref<EntityStore> ref, Vector3d center) {
            if (!ref.isValid()) return null;
            var store = ref.getStore();
            var pose = store.getComponent(ref, TransformComponent.getComponentType());
            var id = store.getComponent(ref, NetworkId.getComponentType());
            var bounds = store.getComponent(ref, BoundingBox.getComponentType());
            if (pose == null || id == null || bounds == null || bounds.getBoundingBox() == null) return null;
            return new Part(ref, id.getId(), new Vector3d(pose.getPosition()).sub(center),
                new Rotation3f(pose.getRotation()), new Box(bounds.getBoundingBox()));
        }

        boolean follows(Vector3d center) {
            if (!ref.isValid()) return false;
            var store = ref.getStore();
            var pose = store.getComponent(ref, TransformComponent.getComponentType());
            var id = store.getComponent(ref, NetworkId.getComponentType());
            var box = store.getComponent(ref, BoundingBox.getComponentType());
            return id != null && id.getId() == network && pose != null && turn.equals(pose.getRotation())
                && pose.getPosition().equals(center.add(offset, new Vector3d()), EPS)
                && box != null && box.getBoundingBox() != null && bounds.min.equals(box.getBoundingBox().min, EPS)
                && bounds.max.equals(box.getBoundingBox().max, EPS);
        }
    }

    static final class Desk {
        @Nullable private final Part prop;
        private final List<Part> contacts;

        Desk(Ref<EntityStore> visible, List<Ref<EntityStore>> solids) {
            var center = visible.getStore().getComponent(visible, TransformComponent.getComponentType()).getPosition();
            prop = Part.capture(visible, center);
            contacts = solids.stream().map(ref -> Part.capture(ref, center)).toList();
        }

        boolean stable(Vector3d center, List<Ref<EntityStore>> active) {
            if (prop == null || !prop.follows(center) || active.size() != contacts.size()) return false;
            for (int i = 0; i < contacts.size(); i++) {
                var part = contacts.get(i);
                if (part == null || !part.ref.equals(active.get(i)) || !part.follows(center)) return false;
            }
            return true;
        }
    }

    /** The occupied test sidings are level and cardinal, so yaw only swaps horizontal axes. */
    static boolean clear(Ref<EntityStore> actor, List<Ref<EntityStore>> contacts) {
        var store = actor.getStore();
        var bounds = store.getComponent(actor, BoundingBox.getComponentType());
        if (bounds == null || bounds.getBoundingBox() == null || contacts.isEmpty()) return false;
        var feet = store.getComponent(actor, TransformComponent.getComponentType()).getPosition();
        var person = bounds.getBoundingBox();
        for (var ref : contacts) {
            if (!ref.isValid()) return false;
            var model = store.getComponent(ref, ModelComponent.getComponentType());
            var pose = store.getComponent(ref, TransformComponent.getComponentType());
            if (model == null || pose == null) return false;
            var box = model.getModel().getBoundingBox();
            var delta = pose.getPosition().sub(feet, new Vector3d());
            boolean swap = Math.abs(Math.sin(pose.getRotation().yaw())) > .5;
            double dx = swap ? box.max.z : box.max.x, dz = swap ? box.max.x : box.max.z;
            if (delta.x + dx > person.min.x + EPS && delta.x - dx < person.max.x - EPS
                && delta.z + dz > person.min.z + EPS && delta.z - dz < person.max.z - EPS
                && delta.y + box.max.y > person.min.y + EPS && delta.y + box.min.y < person.max.y - EPS) return false;
        }
        return true;
    }

    private static void check(SelfTest test, List<Ref<EntityStore>> contacts, String id,
                              Vector3d center, Rotation3f turn) {
        var pieces = shape(BlockType.getAssetMap().getAsset(id));
        var available = new ArrayList<>(contacts);
        for (int i = 0; i < pieces.length; i++) {
            var box = pieces[i];
            if (!available.removeIf(ref -> matches(ref, box, center, turn))) {
                test.expect(false, id + " missing or misaligned solid detail " + i + " at " + center);
                return;
            }
        }
        test.expect(pieces.length == (PANEL.equals(id) ? PANEL_PARTS : CHAIR_PARTS), "complete native contact shape for " + id);
    }

    /** Map the placed block's +Z nose to entity -Z. The contact can use a different local frame
     * on an authored sideways seat or on a ramp, so compare corners in the actual contact basis. */
    private static boolean matches(Ref<EntityStore> ref, Box box, Vector3d center, Rotation3f turn) {
        if (!ref.isValid()) return false;
        var store = ref.getStore();
        var at = store.getComponent(ref, TransformComponent.getComponentType());
        var model = store.getComponent(ref, ModelComponent.getComponentType());
        if (at == null || model == null || model.getModel() == null) return false;
        var hit = model.getModel().getBoundingBox();
        return hit != null && aligned(box, center, turn, hit, at.getPosition(), at.getRotation())
            && RailPlatformTests.hard(ref, hit.max.x, hit.max.y, hit.max.z) == null;
    }

    static boolean aligned(Box box, Vector3d center, Rotation3f turn, Box hit, Vector3d origin, Rotation3f axes) {
        var middle = box.min.add(box.max, new Vector3d()).mul(.5).sub(.5, .5, .5).mul(-1, 1, -1);
        var actual = axes.transform(new Vector3d(0, hit.max.y / 2, 0)).add(origin);
        if (!turn.transform(middle).add(center).equals(actual, EPS)) return false;
        var right = axes.transform(new Vector3d(1, 0, 0));
        var up = axes.transform(new Vector3d(0, 1, 0));
        var front = axes.transform(new Vector3d(0, 0, 1));
        int corners = 0;
        for (int bits = 0; bits < 8; bits++) {
            var corner = new Vector3d(.5 - ((bits & 1) == 0 ? box.min.x : box.max.x),
                ((bits & 2) == 0 ? box.min.y : box.max.y) - .5, .5 - ((bits & 4) == 0 ? box.min.z : box.max.z));
            var delta = turn.transform(corner).add(center).sub(actual);
            double u = delta.dot(right), v = delta.dot(up), w = delta.dot(front);
            if (Math.abs(Math.abs(u) - hit.max.x) > EPS || Math.abs(Math.abs(v) - hit.max.y / 2) > EPS
                || Math.abs(Math.abs(w) - hit.max.z) > EPS) return false;
            corners |= 1 << ((u > 0 ? 1 : 0) | (v > 0 ? 2 : 0) | (w > 0 ? 4 : 0));
        }
        return corners == 255;
    }

    int schedule() {
        test.step(0, () -> lines.forEach(Line::clear));
        test.step(5, () -> {
            standalone();
            lines.forEach(Line::lay);
        });
        test.step(11, () -> lines.forEach(Line::fit));
        test.step(18, () -> {
            for (var line : lines) {
                line.inspect(0);
                line.order(new SimpleItemContainer((short) 1), false, RailOrders.Result.RELEASED);
            }
        });
        test.step(22, () -> lines.forEach(line -> line.inspect(-1)));
        test.step(46, () -> {
            for (var line : lines) {
                if (!line.button()) continue;
                line.inspect(1);
                var block = Blocks.type(world, line.start + 2, y + 1, line.row + 1);
                test.expect(block != null && BUTTON.equals(block.getId()),
                    "the projecting passenger seat stops short of a fixed signal button beside the rail");
                test.place(line.start + 2, y + 1, line.row + 1, "air", UP);
            }
        });
        test.step(50, () -> lines.forEach(line -> line.inspect(-1)));
        test.step(130, () -> lines.forEach(line -> line.inspect(RUN)));
        test.step(134, () -> lines.forEach(Line::clear));
        test.step(146, () -> {
            test.expect(lines.stream().flatMap(line -> line.initial.stream()).noneMatch(Ref::isValid),
                "removing the rails retires every chassis, console and chair contact on all gauges");
            DroppedItems.collect(world, new Vector3d(x + 1, y - 1, z + 1), new Vector3d(x + 29, y + 4, z + 23),
                ContainerPort.of(new SimpleItemContainer((short) 48)));
        });
        return 147;
    }

    /** A fitted chair, fitted controls and a glued pair facing sideways on each gauge. */
    private final class Line {
        private final int gauge, start, row;
        private final boolean pair;
        private final String id, bogie;
        private List<Ref<EntityStore>> initial = List.of();

        Line(int gauge, int first) {
            this.gauge = gauge;
            start = x + first;
            row = z + 4 + gauge * 8;
            pair = first == PAIR;
            id = first == FIRST ? SEAT : PANEL;
            bogie = CartWorks.bogie(gauge, gauge != Rail.COMPACT);
        }

        boolean button() { return pair && gauge == Rail.COMPACT; }

        void clear() {
            for (int i = start - 1; i <= start + RUN + 1; i++) {
                for (int j = row - 1; j <= row + 1; j++) {
                    for (int h = y + 3; h >= y - 1; h--) {
                        if (Blocks.type(world, i, h, j) != BlockType.EMPTY) test.place(i, h, j, "air", UP);
                        if (Fluids.fluid(world, i, h, j) != null) Fluids.set(world, i, h, j, null, 0);
                    }
                }
            }
        }

        void lay() {
            var turn = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == EAST).findFirst().orElseThrow();
            for (int i = start; i <= start + RUN; i++) {
                test.place(i, y - 1, row, "Rock_Stone", UP);
                test.expect(Blocks.place(world, i, y, row, Railways.track(gauge).get(Rail.STRAIGHT), turn),
                    "lay seat test rail at " + i + ", " + row);
            }
            if (pair) {
                test.expect(Blocks.place(world, start, y + 1, row, PANEL, RotationTuple.NONE)
                    && Blocks.place(world, start, y + 1, row + 1, SEAT, RotationTuple.NONE),
                    "place sideways controls and a passenger chair on gauge " + gauge);
            }
            if (button()) {
                test.place(start + 2, y, row + 1, "Rock_Stone", UP);
                test.place(start + 2, y + 1, row + 1, BUTTON, UP);
            }
        }

        void order(SimpleItemContainer hand, boolean park, RailOrders.Result expected) {
            var result = RailOrders.use(world, start, y, row, hand, SLOT, park);
            test.expect(result == expected, "seat test bogie at " + start + ", " + row + " " + expected + " got " + result);
        }

        void fit() {
            var hand = new SimpleItemContainer((short) 1);
            hand.setItemStackForSlot(SLOT, new ItemStack(bogie));
            order(hand, true, RailOrders.Result.PARKED);
            test.expect(ItemStack.isEmpty(hand.getItemStack(SLOT)), "install one " + bogie + " on gauge " + gauge);
            if (pair) {
                long pos = BlockPos.pack(start, y, row), panel = BlockPos.offset(pos, UP);
                test.expect(Bonds.join(world, panel, BlockPos.offset(panel, SOUTH)) == 1
                    && WagonBody.attach(world, pos, false) == 2, "glue controls and seat on gauge " + gauge);
            } else {
                hand.setItemStackForSlot(SLOT, new ItemStack(id));
                test.expect(RailRiders.fitting(world, start, y, row, hand, SLOT)
                    && ItemStack.isEmpty(hand.getItemStack(SLOT)), "fit " + id + " on gauge " + gauge);
            }
        }

        /** A negative offset requests a sample between rail centres. */
        void inspect(int offset) {
            for (int i = start; i <= start + RUN; i++) {
                var rail = Rail.at(world, i, y, row);
                if (rail == null || !rail.occupied()) continue;
                String where = " at " + i + ", " + row + " phase " + rail.phase() + " gauge " + gauge;
                test.expect(rail.gauge() == gauge && new ItemStack(bogie).equals(rail.frame())
                    && rail.heading() == EAST && rail.parked() == (offset == 0)
                    && (offset < 0 ? rail.phase() != 0 : i == start + offset && rail.phase() == 0),
                    "chair assembly " + (offset < 0 ? "rolling" : "centred at " + (start + offset)) + where);
                var active = RailPlatforms.entities(world, i, y, row);
                int count = 1 + (PANEL.equals(id) ? PANEL_PARTS : CHAIR_PARTS) + (pair ? CHAIR_PARTS : 0);
                if (!test.expect(active.size() == count,
                    "one chassis and complete fitting details" + where + " found " + active.size())) return;
                if (offset == 0) initial = active;
                else test.expect(active.equals(initial), "stable native contact identities" + where);
                double cx = i + .5 + rail.phase() / 12d;
                var chassis = active.getFirst();
                var pose = chassis.getStore().getComponent(chassis, TransformComponent.getComponentType());
                double width = gauge == Rail.COMPACT ? .25 : gauge == Rail.STANDARD ? 28d / 32 : RailPlatformTests.LONG_WIDE;
                double depth = gauge == Rail.COMPACT ? 9d / 32 : RailPlatformTests.LONG_DEPTH;
                double height = gauge != Rail.COMPACT && !pair && PANEL.equals(id) ? .75 : .625;
                test.expect(pose != null && pose.getPosition().equals(new Vector3d(cx, y + .125, row + .5), EPS)
                    && Math.abs(pose.getRotation().yaw() + Math.PI / 2) < EPS
                    && RailPlatformTests.hard(chassis, width, height, depth) == null,
                    "chassis matches its gauge and only chairs require a recess" + where);
                var center = new Vector3d(cx, y + 1.5, row + .5);
                check(test, active, id, center, pair ? SIDE : AHEAD);
                if (pair) check(test, active, SEAT, center.add(0, 0, 1), SIDE);
                return;
            }
            test.expect(false, "missing chair assembly from " + start + ", " + row);
        }
    }
}
