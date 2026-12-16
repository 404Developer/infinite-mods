package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** A two-car train turns, unloads its construction, rebuilds and backs out. A second car breaks under load. */
final class GlueTrainTests {
    private static final String STONE = "Rock_Stone", BRICK = "Rock_Stone_Brick";
    private static final double EPS = 1e-4;

    // Looking east, the wing is on the right. Glue three edges, deliberately leaving the bottom seam open.
    private record Piece(String id, int height, int side, Direction front) {
        long cell(long rail, Direction wing) {
            return offset(rail, wing.dx * side, height, wing.dz * side);
        }

        Direction facing(Direction wing) {
            return wing == SOUTH ? front : Direction.of(front.dz, 0, -front.dx);
        }
    }

    private static final List<Piece> BODY = List.of(
        new Piece(STONE, 1, 0, NORTH),
        new Piece(BRICK, 2, 0, EAST),
        new Piece("Wood_Hardwood_Planks", 2, 1, SOUTH),
        new Piece("Rock_Stone_Cobble", 1, 1, WEST));

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final long home, corner, far, siding, obstacle;
    private final Bend outbound = new Bend(true), inbound = new Bend(false);
    private List<Ref<EntityStore>> active = List.of(), replaced = List.of(), broken = List.of();

    GlueTrainTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 1;
        this.z = z;
        home = pos(5, 14);
        corner = pos(10, 14);
        far = pos(10, 9);
        siding = pos(19, 20);
        obstacle = offset(pos(8, 15), 0, 2, 0);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(6, this::build);
        test.step(15, this::assemble);
        test.step(23, this::rejectOversize);
        test.step(30, this::depart);
        test.step(36, this::breakCar);
        test.step(46, this::recover);
        test.step(80, this::unblock);
        test.step(117, this::clearBend);
        for (int i = 88; i <= 155; i++) test.step(i, outbound::observe);
        test.step(200, this::unload);
        test.step(208, this::rebuild);
        test.step(215, this::reverse);
        test.step(222, this::backOut);
        for (int i = 245; i <= 315; i++) test.step(i, inbound::observe);
        test.step(365, this::returned);
        test.step(375, this::finish);
        test.step(386, this::clear);
        test.step(396, this::sweep);
        return 397;
    }

    private long pos(int dx, int dz) { return pack(x + dx, y, z + dz); }
    private Rail rail(long p) { return Rail.at(world, x(p), y(p), z(p)); }
    private boolean air(long p) { return Blocks.type(world, x(p), y(p), z(p)) == BlockType.EMPTY; }
    private void put(long p, String id) { test.place(x(p), y(p), z(p), id, UP); }

    private void clear() {
        for (int i = 1; i <= 24; i++) {
            for (int k = 6; k <= 24; k++) {
                if (!(i <= 14 && k <= 17 || i >= 15 && k >= 16)) continue;
                for (int h = 5; h >= -1; h--) {
                    long p = pack(x + i, y + h, z + k);
                    if (!air(p)) Blocks.place(world, x(p), y(p), z(p), "air", RotationTuple.NONE);
                }
            }
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y - 1, z + 5), new Vector3d(x + 26, y + 6, z + 26),
            ContainerPort.of(new SimpleItemContainer((short) 32)));
    }

    private static boolean oriented(RotationTuple r, Direction facing) {
        return Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP && Direction.of(Blocks.rotate(r, 0, 0, -1)) == facing;
    }

    private void place(long p, String id, Direction facing) {
        var rotation = Arrays.stream(RotationTuple.VALUES).filter(r -> oriented(r, facing)).findFirst().orElseThrow();
        test.expect(Blocks.place(world, x(p), y(p), z(p), id, rotation), "place " + id + " facing " + facing);
    }

    private void track(long p, Direction heading) {
        put(offset(p, DOWN), STONE);
        place(p, Railways.TRACK.get(p == corner ? Rail.CURVE : Rail.STRAIGHT), heading);
    }

    private void build() {
        sweep();
        for (int i = 4; i < 10; i++) track(pos(i, 14), EAST);
        track(corner, WEST);
        for (int k = 9; k < 14; k++) track(pos(10, k), NORTH);
        put(obstacle, STONE);
        for (int i = 16; i <= 23; i++) {
            for (int k = 17; k <= 23; k++) {
                if (i != 19 || Math.abs(k - 20) > 1) put(offset(pos(i, k), DOWN), STONE);
            }
        }
        for (int k = 19; k <= 21; k++) track(pos(19, k), NORTH);
        place(offset(siding, EAST), Railways.TRACK.get(Rail.STRAIGHT), NORTH);
    }

    private static ItemStack frame(int number) {
        return new ItemStack(Railways.WAGON, 1).withMetadata("Chassis", Codec.INTEGER, number);
    }

    private static ItemStack load(int number) {
        return new ItemStack("Ingredient_Bar_Copper", 3 + number).withMetadata("Shipment", Codec.INTEGER, number);
    }

    private ItemStack use(long p, ItemStack held, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (held != null) hand.setItemStackForSlot((short) 0, held);
        var result = RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, crouch);
        test.expect(result == expected, "wagon at " + BlockPos.toString(p) + " expected " + expected + ", got " + result);
        return hand.getItemStack((short) 0);
    }

    private void give(long p, ItemStack stack, RailOrders.Result result) {
        test.expect(ItemStack.isEmpty(use(p, stack, result == PARKED, result)), "transfer the entire marked " + stack.getItemId());
    }

    private boolean seams(long p, Direction wing) {
        long[] cells = BODY.stream().mapToLong(piece -> piece.cell(p, wing)).toArray();
        return Bonds.group(world, cells[0]).length == cells.length && Bonds.linked(world, cells[0], cells[1])
            && Bonds.linked(world, cells[1], cells[2]) && Bonds.linked(world, cells[2], cells[3])
            && !Bonds.linked(world, cells[0], cells[3]) && !Bonds.linked(world, p, cells[0]);
    }

    private boolean standing(long p, Direction wing) {
        for (Piece piece : BODY) {
            long cell = piece.cell(p, wing);
            var type = Blocks.type(world, x(cell), y(cell), z(cell));
            if (type == null || !piece.id.equals(type.getId())
                || !oriented(Blocks.rotation(world, x(cell), y(cell), z(cell)), piece.facing(wing))) return false;
        }
        return true;
    }

    private boolean lifted(long p, Direction wing) {
        for (Piece piece : BODY) {
            long cell = piece.cell(p, wing);
            if (!air(cell) || Bonds.group(world, cell).length != 1) return false;
        }
        return true;
    }

    private void assemble() {
        give(home, frame(1), PARKED);
        give(home, frame(2), COUPLED);
        give(home, load(1), LOADED);
        give(offset(home, WEST), load(2), LOADED);
        for (Piece piece : BODY) place(piece.cell(home, SOUTH), piece.id, piece.front);
        test.expect(WagonBody.attach(world, home, false) < 0 && standing(home, SOUTH) && rail(home).body() == null,
            "unglued blocks stay above the parked wagon");
        for (int i = 1; i < BODY.size(); i++) {
            test.expect(Bonds.join(world, BODY.get(i - 1).cell(home, SOUTH), BODY.get(i).cell(home, SOUTH)) == 1,
                "join wagon seam " + i);
        }
        test.expect(seams(home, SOUTH), "the standing wagon body has three glue seams and one open seam");
        if (attach(home, SOUTH, false)) {
            test.expect(lifted(home, SOUTH), "assembly removes all four source blocks and their original bonds");
            test.expect(WagonBody.attach(world, home, false) == -5 && manifest(home, SOUTH, EAST),
                "a second assembly click cannot duplicate the paid body");
        }

        give(siding, frame(3), PARKED);
        for (int i = 0; i <= 3; i++) put(offset(siding, i, 1, 0), i == 0 ? STONE : BRICK);
    }

    private boolean attach(long p, Direction wing, boolean restore) {
        int count = WagonBody.attach(world, p, restore);
        return test.expect(count == BODY.size(), "wagon " + (restore ? "release" : "assembly") + " at "
            + BlockPos.toString(p) + " expected " + BODY.size() + " blocks, got " + count + " " + rail(p).bodyStatus());
    }

    private boolean manifest(long p, Direction wing, Direction forward) {
        Rail r = rail(p);
        if (r == null || r.buddy() != 0 || RailOrders.bodyCoupled(r) || r.body() == null
            || r.body().forward() != forward || r.body().parts().size() != BODY.size()) return false;
        var items = new ArrayList<>(r.contents());
        if (!items.remove(frame(1)) || !items.remove(load(1))) return false;
        for (Piece piece : BODY) {
            var part = r.body().parts().stream().filter(b -> piece.id.equals(b.id())).findFirst().orElse(null);
            if (part == null || part.dx() != wing.dx * piece.side || part.dz() != wing.dz * piece.side
                || part.dy() != piece.height || !oriented(RotationTuple.get(part.rotation()), piece.facing(wing))
                || part.item().getQuantity() != 1 || !piece.id.equals(part.item().getItem().getBlockId())
                || !items.remove(part.item())) return false;
        }
        return items.isEmpty();
    }

    private void rejectOversize() {
        long first = offset(siding, UP), last = offset(first, 3, 0, 0);
        long low = offset(last, DOWN);
        put(low, STONE);
        test.expect(Bonds.join(world, first, last) == 3 && Bonds.join(world, last, low) == 1
            && WagonBody.attach(world, siding, false) < 0 && rail(siding).body() == null
            && Bonds.group(world, first).length == 5 && !air(low) && !air(last) && !air(first),
            "refuse the entire build when a bonded block hangs below the wagon build area");
        test.expect(Bonds.release(world, first) == 4, "the refused build keeps every original bond");
        put(low, "air");
        test.expect(Bonds.join(world, first, last) == 3 && WagonBody.attach(world, siding, false) == 4
            && air(last) && WagonBody.attach(world, siding, true) == 4 && Bonds.group(world, first).length == 4
            && Bonds.release(world, first) == 3, "a legal four-block wing lifts and returns beyond the old footprint");
        put(last, "air");
        put(offset(last, WEST), "air");
        test.expect(Bonds.join(world, first, offset(first, EAST)) == 1
            && WagonBody.attach(world, siding, false) == 2, "rebuild the rejected wagon within its footprint");
        adjacentCar();
        give(siding, load(3), LOADED);
        test.expect(load(3).equals(use(siding, null, true, COLLECTED))
            && ItemStack.isEmpty(use(siding, null, true, RailOrders.Result.BODY))
            && rail(siding).contents().size() == 3 && rail(siding).parked(),
            "cargo comes out once and a second crouched click cannot take the chassis under the body");
        give(siding, load(3), LOADED);
    }

    /** The first body's overhang looks solid but its blocks are no longer in the world. */
    private void adjacentCar() {
        long next = offset(siding, EAST), bottom = offset(next, UP), top = offset(bottom, UP);
        give(next, frame(4), PARKED);
        put(bottom, STONE);
        put(top, BRICK);
        test.expect(Bonds.join(world, bottom, top) == 1 && WagonBody.attach(world, next, false) == -4
            && rail(next).body() == null && rail(siding).body() != null && rail(siding).body().parts().size() == 2
            && Bonds.linked(world, bottom, top) && !air(bottom) && !air(top),
            "an adjacent car cannot assemble into space already occupied by a mounted wagon body");
        test.expect(Bonds.release(world, bottom) == 1 && frame(4).equals(use(next, null, true, RECOVERED)),
            "the blocked car and its two building blocks remain independently recoverable");
        put(top, "air");
        put(bottom, "air");
    }

    private List<Ref<EntityStore>> props(long p) {
        return List.copyOf(WagonDisplays.bodyEntities(world, x(p), y(p), z(p)));
    }

    private boolean chassis(long p) {
        boolean mounted = rail(p).body() != null;
        String chassis = mounted ? "Kinetic_Cargo_Wagon_Empty" : "Kinetic_Cargo_Wagon_Loaded";
        var models = new ArrayList<>(List.of(chassis, "Kinetic_Rail_Wheel", "Kinetic_Rail_Wheel"));
        if (mounted) models.add("Kinetic_Sliding_Piston_Head_Up");
        return models.equals(WagonDisplays.shown(world, x(p), y(p), z(p)).stream().map(ItemStack::getItemId).toList());
    }

    /** Only the first chassis carries the wall. Its neighbour keeps a separate paid connection. */
    private boolean independent(long first, long second, int index) {
        Rail a = rail(first), b = rail(second);
        return a != null && b != null && a.coupled() && b.coupled() && a.length() == 2 && b.length() == 2
            && a.index() == index && b.index() == 1 - index && a.phase() == b.phase()
            && a.buddy() == 0 && b.buddy() == 0 && !RailOrders.bodyCoupled(a) && !RailOrders.bodyCoupled(b)
            && frame(1).equals(a.frame()) && load(1).equals(a.cargo()) && b.body() == null
            && b.contents().equals(List.of(frame(2), load(2)));
    }

    private void depart() {
        long trailer = offset(home, WEST);
        active = props(home);
        test.expect(independent(home, trailer, 0)
            && chassis(home) && chassis(trailer) && props(trailer).isEmpty(), "custom mount replaces the crate only on its own chassis, both keep their wheels");
        parkedPose(home, 0);
        use(home, null, false, RELEASED);
        test.expect(WagonBody.attach(world, home, true) < 0 && manifest(home, SOUTH, EAST),
            "a centered wagon with its brake released cannot disassemble");
    }

    private void breakCar() {
        broken = props(siding);
        test.expect(broken.size() == 2 && broken.stream().allMatch(Ref::isValid),
            "two building blocks are visible before the loaded rail breaks");
        put(siding, "air");
    }

    private void recover() {
        var drops = ContainerPort.of(new SimpleItemContainer((short) 10));
        int count = DroppedItems.collect(world, new Vector3d(x + 15, y - 1, z + 16), new Vector3d(x + 25, y + 5, z + 25), drops);
        boolean complete = true;
        for (var expected : List.of(frame(3), load(3), new ItemStack(STONE), new ItemStack(BRICK))) {
            complete &= expected.equals(drops.extract(99, expected::equals, false));
        }
        test.expect(complete && count == 3 + load(3).getQuantity() && drops.extract(99, stack -> true, false) == null,
            "a broken rail returns exactly one frame, its marked load and each paid block once, got " + count);
        test.expect(broken.stream().noneMatch(Ref::isValid) && air(offset(siding, UP)) && air(offset(siding, 1, 1, 0)),
            "breaking a wagon leaves no floating body, rebuilt wall or live prop");
    }

    private void unblock() {
        long stopped = pos(7, 14);
        var lead = rail(stopped);
        test.expect(lead != null && lead.coupled() && lead.phase() == 0 && manifest(stopped, SOUTH, EAST)
            && load(2).equals(rail(offset(stopped, WEST)).cargo()) && !air(obstacle) && !rail(pos(8, 14)).occupied(),
            "a block only in the elevated wing's path stops both cars before either crosses the joint");
        parkedPose(stopped, 0);
        put(obstacle, "air");
        // Neither straight run touches this cell. Only the outside edge of the swept bend does.
        put(offset(corner, 1, 2, 1), BRICK);
    }

    private void clearBend() {
        long approach = offset(corner, WEST);
        test.expect(rail(approach).phase() == 0 && rail(approach).coupled() && manifest(approach, SOUTH, EAST)
            && !rail(corner).occupied() && load(2).equals(rail(offset(approach, WEST)).cargo()),
            "a corner obstruction beyond both straight footprints stops the train before entering the bend");
        put(offset(corner, 1, 2, 1), "air");
    }

    /** Compare the live native blocks against the original construction, independent of the display's pose code. */
    private String pose(long p, double cx, double cz, double angle) {
        var body = rail(p).body();
        var refs = props(p);
        if (body == null || body.parts().size() != BODY.size() || refs.size() != BODY.size()
            || refs.stream().distinct().count() != BODY.size()) return "missing or repeated building blocks";
        if (!active.equals(refs)) return "a display changed identity during travel";
        double sin = Math.sin(angle), cos = Math.cos(angle);
        var store = world.getEntityStore().getStore();
        for (int i = 0; i < refs.size(); i++) {
            var ref = refs.get(i);
            if (!ref.isValid() || ref.getStore() != store
                || store.getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) == null
                || store.getComponent(ref, PropComponent.getComponentType()) == null
                || store.getComponent(ref, Intangible.getComponentType()) == null
                || store.getComponent(ref, ItemComponent.getComponentType()) != null) return "physical, saved or collectible prop";
            var block = store.getComponent(ref, BlockEntity.getComponentType());
            var transform = store.getComponent(ref, TransformComponent.getComponentType());
            var id = body.parts().get(i).id();
            Piece piece = BODY.stream().filter(b -> b.id.equals(id)).findFirst().orElse(null);
            if (piece == null || block == null || transform == null || !id.equals(block.getBlockTypeKey())) return "wrong block for " + id;
            var center = new Vector3d(cx + piece.side * sin, y + piece.height + .5, cz + piece.side * cos);
            if (!transform.getPosition().equals(center, EPS)) return id + " at " + transform.getPosition() + ", expected " + center;
            var front = new Vector3d(piece.front.dx, 0, piece.front.dz).rotateY(angle);
            var rotation = transform.getRotation();
            if (!rotation.transform(new Vector3d(0, 0, -1)).equals(front, EPS)
                || !rotation.transform(new Vector3d(0, 1, 0)).equals(new Vector3d(0, 1, 0), EPS)) return id + " rotated incorrectly";
        }
        return null;
    }

    private void parkedPose(long p, double turn) {
        String problem = pose(p, x(p) + .5, z(p) + .5, turn);
        test.expect(problem == null, "custom body at " + BlockPos.toString(p) + (problem == null ? " has the expected pose" : " " + problem));
    }

    /** Reload just the moving train. Other live tests share this chunk. */
    static <T extends Component<ChunkStore>> void reload(SelfTest test, World world, long p, ComponentType<ChunkStore, T> type) {
        var entity = BlockModule.getBlockEntity(world, x(p), y(p), z(p));
        if (!test.expect(type != null && entity != null && entity.isValid(), "registered rail entity for in-flight save")) return;
        var before = Rail.at(world, x(p), y(p), z(p));
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var data = codec.encode(entity.getStore().getComponent(entity, type), new ExtraInfo());
        var copy = codec.decode(data, new ExtraInfo());
        test.expect(data.equals(codec.encode(copy, new ExtraInfo()))
                && data.equals(Rail.CODEC.encode(before.clone(), new ExtraInfo())),
            "save and clone retain the exact rail, paid manifest, coupling, progress and rotation");
        entity.getStore().replaceComponent(entity, type, copy);
        Rail reloaded = Rail.at(world, x(p), y(p), z(p));
        test.expect(reloaded != before && reloaded == copy && reloaded.coupled() && reloaded.phase() == before.phase()
            && reloaded.index() == before.index() && reloaded.length() == before.length()
            && reloaded.buddy() == before.buddy() && RailOrders.bodyCoupled(reloaded) == RailOrders.bodyCoupled(before)
            && reloaded.contents().equals(before.contents()), "reload the occupied rail in place without an extra wagon or lost freight");
    }

    private final class Bend {
        private final boolean outward;
        private int frames;
        private boolean reloaded;
        private String failure;

        Bend(boolean outward) { this.outward = outward; }

        void observe() {
            var car = rail(corner);
            if (car == null || car.body() == null || failure != null) return;
            int phase = car.phase();
            int frame = phase + 6;
            frames |= 1 << frame;
            // A straight covers one block in twelve ticks. Blend in the shorter quarter-circle
            // distance with zero correction to either end speed, retracing it on the return.
            double t = (outward ? frame : 12 - frame) / 12.0;
            double distance = t + (Math.PI / 4 - 1) * t * t * (3 - 2 * t);
            double angle = distance / .5;
            if (active.isEmpty() && reloaded) active = props(corner);
            if (car.heading() != (outward ? NORTH : WEST) || !car.coupled() || !load(1).equals(car.cargo())) {
                failure = "wrong heading, coupling or marked cargo on the curve";
                return;
            }
            failure = pose(corner, x(corner) + .5 * Math.sin(angle), z(corner) + .5 * Math.cos(angle), angle);
            if (failure != null) {
                failure = "phase " + phase + " " + failure;
                return;
            }
            if (outward && !reloaded && phase >= -3 && phase < 0) {
                test.expect(ItemStack.isEmpty(use(corner, null, true, BUSY)) && WagonBody.attach(world, corner, true) < 0,
                    "cargo and building blocks cannot be taken while crossing the bend");
                replaced = active;
                active = List.of();
                reloaded = true;
                var type = ChunkStore.REGISTRY.getData().getComponentType("KineticRail");
                reload(test, world, corner, type);
                reload(test, world, offset(corner, WEST), type);
                test.expect(independent(corner, offset(corner, WEST), 0),
                    "reloading the train on a bend preserves its independent cargo wagon and link");
            }
        }

        void check() {
            test.expect(failure == null && (!outward || reloaded) && Integer.bitCount(frames) >= 9
                && (frames & 0x00f) != 0 && (frames & 0xf00) != 0,
                (outward ? "outbound" : "return") + " wagon follows the bend, phases " + Integer.toBinaryString(frames)
                    + (failure == null ? "" : ", " + failure));
        }
    }

    private void unload() {
        outbound.check();
        test.expect(replaced.size() == BODY.size() && replaced.stream().noneMatch(Ref::isValid),
            "reloading both cars retires all pre-save body displays");
        test.expect(manifest(far, SOUTH, EAST) && rail(far).heading() == NORTH && rail(far).phase() == 0
            && rail(far).coupled() && load(2).equals(rail(offset(far, SOUTH)).cargo()),
            "both cars arrive with separate original loads and captured construction axes");
        parkedPose(far, Math.PI / 2);
        use(far, null, false, PARKED);

        long blocked = BODY.get(2).cell(far, EAST);
        put(blocked, STONE);
        test.expect(WagonBody.attach(world, far, true) == -4 && manifest(far, SOUTH, EAST)
            && STONE.equals(Blocks.type(world, x(blocked), y(blocked), z(blocked)).getId())
            && BODY.stream().filter(b -> b != BODY.get(2)).allMatch(b -> air(b.cell(far, EAST))),
            "one occupied destination prevents the entire restore and keeps both the obstruction and the paid body");
        put(blocked, "air");
        restore(far, EAST);
    }

    private void restore(long p, Direction wing) {
        if (!attach(p, wing, true)) return;
        test.expect(independent(p, p == far ? offset(far, SOUTH) : offset(home, WEST), p == far ? 0 : 1),
            "setting down a single-pivot wall keeps the adjoining cargo wagon coupled in travel order");
        test.expect(standing(p, wing) && seams(p, wing),
            "disassembly restores the exact four materials, turned faces and three original seams with wing " + wing);
        test.expect(WagonBody.attach(world, p, true) < 0 && rail(p).body() == null
            && rail(p).contents().equals(List.of(frame(1), load(1))) && standing(p, wing),
            "another release leaves one marked chassis, one cargo stack and one standing structure");
    }

    private void retired() {
        test.expect(active.size() == BODY.size() && active.stream().noneMatch(Ref::isValid),
            "no body entities survive after the parked blocks return");
        active = List.of();
    }

    private void rebuild() {
        retired();
        test.expect(props(far).isEmpty() && chassis(far) && seams(far, EAST), "the parked car has no stale body or missing bonds");
        test.expect(attach(far, EAST, false) && manifest(far, EAST, NORTH) && lifted(far, EAST),
            "reassemble the turned construction with its restored bonds and no new materials");
    }

    private void reverse() {
        active = props(far);
        parkedPose(far, Math.PI / 2);
        test.expect(RailOrders.wrench(world, x(far), y, z(far), false) == REVERSED && rail(far).heading() == SOUTH
            && manifest(far, EAST, SOUTH), "reversing exchanges the lead and trailer without turning the body around");
    }

    private void backOut() {
        parkedPose(far, Math.PI / 2);
        use(far, null, false, RELEASED);
    }

    private void returned() {
        inbound.check();
        long other = offset(home, WEST);
        test.expect(rail(home).heading() == WEST && rail(home).phase() == 0 && manifest(home, EAST, SOUTH)
            && rail(other).coupled() && load(2).equals(rail(other).cargo()) && lifted(far, EAST),
            "the rebuilt wagon returns as the trailer without leaving a second wall behind");
        parkedPose(home, 0);
        use(home, null, false, PARKED);
        restore(home, SOUTH);
        for (int n = 1; n <= 2; n++) {
            long p = n == 1 ? home : other;
            test.expect(load(n).equals(use(p, null, true, COLLECTED)) && frame(n).equals(use(p, null, true, RECOVERED))
                && !rail(p).occupied(), "recover the exact marked shipment and original chassis " + n);
        }
    }

    private void finish() {
        retired();
        test.expect(standing(home, SOUTH) && seams(home, SOUTH) && props(home).isEmpty()
            && DroppedItems.within(world, new Vector3d(x, y - 1, z + 5), new Vector3d(x + 26, y + 6, z + 26)).isEmpty(),
            "one construction remains at its original site with no loose items or stray display drops");
        test.expect(Bonds.release(world, offset(home, UP)) == BODY.size() - 1, "release only the three original wagon bonds");
    }
}
