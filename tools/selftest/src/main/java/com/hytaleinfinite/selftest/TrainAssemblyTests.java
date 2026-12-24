package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailGrade;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.Arrays;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.bodyCoupled;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** A paired carriage on assembly rails, a reversible freight train and a twenty-bogie train on a bridge. */
final class TrainAssemblyTests {
    private static final String STONE = "Rock_Stone", BRICK = "Rock_Stone_Brick", WOOD = "Wood_Hardwood_Planks";
    private static final String CARGO = "Ingredient_Bar_Iron";
    private static final int WORKS = 5, BEND = 24, CROSSING = 17;
    private static final int CELLS = 8, FRAMES = 20;
    private static final int SPAN = 23, PLANKS = 3 * (SPAN + 1);
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final long start, destination, obstacle;
    // Ordered path, including the full train at the start and at the far stop.
    private final long[] path = new long[29];
    private final int[][] phases = new int[2][3];
    private boolean crossed;
    private String fault;
    private Runnable restoreGap;
    private int frozenPhase;
    private List<Ref<EntityStore>> deckViews = List.of();

    TrainAssemblyTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 2;
        this.z = z;
        start = works(11);
        destination = works(23);
        obstacle = offset(works(18), 0, 2, 1);
        for (int i = 0; i <= 14; i++) path[i] = pack(x + 4 + i, this.y, z + BEND);
        for (int i = 15; i < path.length; i++) path[i] = pack(x + 18, this.y, z + BEND - (i - 14));
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(7, this::build);
        test.step(15, this::assemble);
        test.step(18, this::freight);
        test.step(21, this::bridgeTrain);
        test.step(25, this::dispatch);
        test.step(28, this::moving);
        test.step(85, this::stopped);
        test.step(135, () -> {
            test.expect(wideFrame(works(15), true) && manifest(works(15), 1, true)
                && manifest(works(10), 2, false) && manifest(works(9), 4, true)
                && rail(works(15)).buddy() == 5 && rail(works(10)).buddy() == -5 && !rail(works(5)).occupied(),
                "the 48-block carriage stays put while the loaded bogie rolls up to its rear pivot");
            use(works(15), null, false, RELEASED);
        });
        test.step(165, () -> use(bridge(22), null, false, RELEASED));
        test.step(231, this::matchGauge);
        test.step(253, this::delivered);
        test.step(258, this::checkDrops);
        test.step(263, this::recoverBridge);
        test.step(268, this::checkDrops);
        test.step(278, this::longDeck);
        test.step(285, this::departBridge);
        test.step(288, this::suspendBridge);
        test.step(294, this::resumeBridge);
        test.step(300, this::reverse);
        test.step(306, () -> use(path[21], null, false, RELEASED));
        test.step(320, this::turnBridge);
        test.step(325, () -> use(bridge(4), null, false, RELEASED));
        test.step(361, this::unloadBridge);
        test.step(370, this::retiredDeck);
        for (int tick = 27; tick <= 578; tick++) test.step(tick, this::observe);
        test.step(582, this::home);
        test.step(589, this::checkEmpty);
        test.step(594, this::clear);
        test.step(602, this::sweep);
        return 604;
    }

    private long works(int i) { return pack(x + i, y, z + WORKS); }
    private long bridge(int i) { return pack(x + i, y + 6, z + CROSSING); }
    private Rail rail(long p) { return Rail.at(world, x(p), y(p), z(p)); }
    private void put(long p, String id) { test.place(x(p), y(p), z(p), id, UP); }
    private boolean empty(long p) { return Blocks.type(world, x(p), y(p), z(p)) == BlockType.EMPTY; }

    private void clear() {
        for (int i = 1; i <= 28; i++) for (int j = 2; j <= 27; j++) {
            for (int h = 10; h >= -1; h--) {
                long p = pack(x + i, y + h, z + j);
                if (!empty(p)) Blocks.place(world, x(p), y(p), z(p), "air", UP);
                if (Fluids.fluid(world, x(p), y(p), z(p)) != null) Fluids.set(world, x(p), y(p), z(p), null, 0);
            }
        }
    }

    private SimpleItemContainer sweep() {
        var bin = new SimpleItemContainer((short) 80);
        DroppedItems.collect(world, new Vector3d(x + 1, y - 1, z + 2), new Vector3d(x + 29, y + 11, z + 28),
            ContainerPort.of(bin));
        return bin;
    }

    private void checkDrops() {
        test.expect(Containers.stacks(sweep()).stream().noneMatch(stack ->
            AdjacentCouplingTests.BOGIES.contains(stack.getItemId()) || CARGO.equals(stack.getItemId())),
            "recovering a train leaves no loose duplicate bogies or consignments");
    }

    private void track(long p, int kind, Direction face) {
        if (empty(offset(p, DOWN))) put(offset(p, DOWN), STONE);
        lay(p, Railways.WIDE_TRACK.get(kind), face);
    }

    private void lay(long p, String id, Direction face) {
        var rotation = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == face).findFirst().orElseThrow();
        test.expect(Blocks.place(world, x(p), y(p), z(p), id, rotation),
            "lay assembly test rail " + id + " facing " + face + " at " + where(p));
    }

    private void build() {
        sweep();
        for (int i = 3; i <= 26; i++) {
            long p = works(i);
            track(p, p == start || p == destination ? Rail.ASSEMBLER : Rail.STRAIGHT, EAST);
        }
        put(obstacle, STONE);
        for (int i = 0; i < path.length; i++) {
            track(path[i], i == 14 ? Rail.CURVE : Rail.STRAIGHT, i == 14 ? WEST : i < 14 ? EAST : NORTH);
        }
        for (int i = 2; i <= 26; i++) track(bridge(i), Rail.STRAIGHT, EAST);
        put(offset(bridge(27), DOWN), STONE);
        lay(bridge(27), Railways.TRACK.get(Rail.STRAIGHT), EAST);
    }

    private String where(long p) {
        return (x(p) - x) + ", " + (y(p) - y) + ", " + (z(p) - z);
    }

    private ItemStack use(long p, ItemStack held, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (held != null) hand.setItemStackForSlot((short) 0, held);
        var result = RailOrders.use(world, x(p), y(p), z(p), hand, (short) 0, crouch);
        test.expect(result == expected, "train action at " + where(p) + " expected " + expected + " got " + result);
        return hand.getItemStack((short) 0);
    }

    private void wrench(long p, boolean crouch, RailOrders.Result expected) {
        var actual = RailOrders.wrench(world, x(p), y(p), z(p), crouch);
        test.expect(actual == expected, "train wrench at " + where(p) + " expected " + expected + " got " + actual);
    }

    private static ItemStack frame(int lot) {
        // The two lead pivots and both ends of the 24-block deck have room for full-length frames.
        String id = switch (lot) {
            case 1, 11, 51, 52 -> CartWorks.bogie(Rail.WIDE, true);
            default -> CartWorks.bogie(Rail.WIDE);
        };
        return new ItemStack(id, 1).withMetadata("TestBogie", Codec.INTEGER, lot);
    }

    private static ItemStack cargo(int lot) {
        return new ItemStack(CARGO, 1 + lot % 5).withMetadata("TestConsignment", Codec.INTEGER, lot);
    }

    private void park(long p, int lot) {
        test.expect(ItemStack.isEmpty(use(p, frame(lot), true, PARKED)) && frame(lot).equals(rail(p).frame()),
            "park one marked bogie " + lot);
    }

    private void load(long p, int lot) {
        test.expect(ItemStack.isEmpty(use(p, cargo(lot), false, LOADED)) && cargo(lot).equals(rail(p).cargo()),
            "load the exact marked consignment " + lot);
    }

    private void recover(long p, int lot, boolean loaded) {
        if (loaded) {
            test.expect(cargo(lot).equals(use(p, null, true, COLLECTED)) && rail(p).cargo() == null,
                "recover consignment " + lot + " once with its quantity and metadata");
        }
        test.expect(frame(lot).equals(use(p, null, true, RECOVERED)) && !rail(p).occupied(),
            "recover paid bogie " + lot + " once");
    }

    /** The eight longitudinal cells run from five behind the primary pivot to two ahead. */
    private static long cell(long pivot, int i) {
        return offset(pivot, i % 8 - 5, 1 + i / 24, i / 8 % 3 - 1);
    }

    private static String material(int i) {
        if (i == 7 || i == 31) return BRICK;
        return i < 24 ? WOOD : STONE;
    }

    private boolean intact(long pivot) {
        var positions = new long[48];
        for (int i = 0; i < positions.length; i++) {
            long p = cell(pivot, i);
            positions[i] = p;
            var block = Blocks.type(world, x(p), y(p), z(p));
            if (block == null || !material(i).equals(block.getId())) return false;
        }
        return Bonds.group(world, positions[0]).length == 48 && Bonds.capture(world, positions).length == 2 * 98;
    }

    private boolean lifted(long pivot) {
        for (int i = 0; i < 48; i++) {
            if (!empty(cell(pivot, i))) return false;
        }
        return true;
    }

    private void assemble() {
        test.expect(rail(start).wide() && rail(destination).wide(), "assemble and receive on full-gauge clamps");
        use(start, null, false, THROUGH_WORKS);
        wrench(start, false, CLAMPED);
        park(start, 1);
        park(works(6), 2);
        park(works(9), 3);
        for (int i = 0; i < 48; i++) put(cell(start, i), material(i));
        use(start, null, false, BLOCKED_WORKS);
        test.expect(Bonds.join(world, cell(start, 0), cell(start, 47)) == 98 && intact(start),
            "join all 98 shared faces on a three by eight, two-layer carriage");
        use(start, null, false, BLOCKED_WORKS);
        test.expect(intact(start) && !rail(start).coupled() && !rail(works(6)).coupled()
            && !rail(works(9)).coupled() && !rail(works(7)).occupied() && !rail(works(8)).occupied()
            && !rail(works(10)).occupied(),
            "three pivots under one body refuse without lifting, linking or reserving part of the build");
        recover(works(9), 3, false);
        load(start, 1);
    }

    private static boolean spacer(Rail r) {
        return r != null && r.occupied() && r.spacer() && r.frame() == null && r.body() == null
            && r.buddy() == 0 && !bodyCoupled(r) && r.cargo() == null && r.contents().isEmpty();
    }

    private boolean manifest(long p, int lot, boolean loaded) {
        var car = rail(p);
        return car != null && car.wide() && car.occupied() && !car.spacer() && frame(lot).equals(car.frame())
            && (loaded ? cargo(lot).equals(car.cargo()) : car.cargo() == null);
    }

    private void saved(long p) {
        var actual = rail(p);
        var copy = Rail.CODEC.decode(Rail.CODEC.encode(actual, new ExtraInfo()), new ExtraInfo()).clone();
        test.expect(copy.wide() && copy.occupied() && copy.coupled() && copy.spacer() == actual.spacer()
            && copy.index() == actual.index() && copy.length() == actual.length() && copy.buddy() == actual.buddy()
            && bodyCoupled(copy) == bodyCoupled(actual)
            && copy.reversed() == actual.reversed() && copy.heading() == actual.heading() && copy.phase() == actual.phase()
            && copy.contents().equals(actual.contents())
            && (actual.body() == null ? copy.body() == null : copy.body() != null
                && copy.body().forward() == actual.body().forward() && copy.body().parts().equals(actual.body().parts())),
            "train position, spacing, body and exact payment persist through save and clone at " + where(p));
    }

    private void dispatch() {
        use(start, null, false, FITTED);
        var front = rail(start);
        var rear = rail(works(6));
        test.expect(lifted(start) && front.body() != null && front.body().parts().size() == 48 && rear.body() == null
            && !bodyCoupled(front) && !bodyCoupled(rear)
            && front.contents().size() == 50 && rear.contents().size() == 1 && front.buddy() == 5 && rear.buddy() == -5
            && front.length() == 6 && rear.index() == 5 && spacer(rail(works(7))) && spacer(rail(works(8)))
            && spacer(rail(works(9))) && spacer(rail(works(10))),
            "one clamp lifts 48 blocks on two paid bogies with one owner and four reserved cells");
        saved(start);
        saved(works(8));
        saved(works(6));
        // Stop before the first turn of the wheels. Obstruct a top corner beyond the old 32-block mask.
        use(start, null, false, PARKED);
        long corner = cell(start, 47);
        put(corner, BRICK);
        use(start, null, false, BLOCKED_WORKS);
        test.expect(front.parked() && rear.parked() && front.body() != null && front.body().parts().size() == 48
            && !bodyCoupled(front) && !bodyCoupled(rear)
            && front.buddy() == 5 && rear.buddy() == -5 && empty(cell(start, 0))
            && BRICK.equals(Blocks.type(world, x(corner), y(corner), z(corner)).getId()),
            "failed set-down keeps the complete paired carriage and leaves the obstructing block alone");
        put(corner, "air");
        use(start, null, false, UNFITTED);
        test.expect(intact(start) && front.body() == null && front.buddy() == 0 && rear.buddy() == 0
            && !front.coupled() && !rear.coupled() && !rail(works(7)).occupied() && !rail(works(8)).occupied()
            && !rail(works(9)).occupied() && !rail(works(10)).occupied()
            && manifest(start, 1, true) && manifest(works(6), 2, false),
            "clearing the corner sets down the whole build and releases both pivots and every temporary gap");
        use(start, null, false, FITTED);
        use(path[7], null, false, RELEASED);
    }

    private boolean wideFrame(long p, boolean large) {
        var models = WagonDisplays.shown(world, x(p), y(p), z(p));
        String frame = large ? "Kinetic_Wide_Long_Bogie_Frame" : "Kinetic_Wide_Train_Bogie_Frame";
        String wheel = large ? "Kinetic_Wide_Long_Bogie_Wheel" : "Kinetic_Wide_Bogie_Wheel";
        return models.stream().filter(s -> frame.equals(s.getItemId())).count() == 1
            && models.stream().filter(s -> wheel.equals(s.getItemId())).count() == 2;
    }

    private void moving() {
        test.expect(wideFrame(start, true) && WagonDisplays.bodyEntities(world, x(start), y, z(start)).size() == 48,
            "a paid bogie on wide track shows its full-gauge frame, both axles and the complete lifted body");
        var extra = cargo(99);
        test.expect(rail(start).phase() > 0 && extra.equals(use(start, extra, false, BUSY)) && manifest(start, 1, true),
            "in-motion loading leaves both the held stack and the rolling manifest intact");
        wrench(path[1], true, BUSY);
    }

    private void stopped() {
        var head = works(15);
        var tail = works(10);
        test.expect(manifest(head, 1, true) && manifest(tail, 2, false) && !rail(head).parked() && rail(head).phase() == 0
            && !empty(obstacle) && rail(head).body() != null && rail(head).body().parts().size() == 48,
            "far upper corner of the overhang stops before a solid block without damaging the carriage");
        use(head, null, false, PARKED);
        wrench(works(13), true, BODY);
        wrench(tail, true, BODY);
        test.expect(ItemStack.isEmpty(use(tail, null, true, BODY)) && !bodyCoupled(rail(head)) && !bodyCoupled(rail(tail))
            && rail(head).buddy() == 5 && rail(tail).buddy() == -5 && spacer(rail(works(13))),
            "neither the reserved span nor its pivot can acquire a remote drawbar or release a paid frame");
        saved(head);
        saved(tail);
        park(works(5), 4);
        load(works(5), 4);
        wrench(tail, true, COUPLED);
        test.expect(rail(head).length() == 7 && rail(works(9)).index() == 6 && rail(head).buddy() == 5
            && !bodyCoupled(rail(head)) && !bodyCoupled(rail(tail)) && rail(tail).index() == 5,
            "a hook on the last pivot closes the four empty cells without shortening the carriage");
        for (int i = 5; i < 9; i++) test.expect(vacant(works(i)), "clear the approach without a spacer at " + i);
        use(head, null, false, BUSY);
        saved(works(9));
        put(obstacle, "air");
    }

    private void delivered() {
        test.expect(rail(destination).parked() && rail(works(18)).parked() && rail(works(17)).parked()
            && manifest(destination, 1, true) && manifest(works(18), 2, false) && manifest(works(17), 4, true)
            && rail(destination).body() == null && rail(destination).buddy() == 0 && rail(works(18)).buddy() == 0,
            "receiving clamp stops all three bogies and unlocks the restored pair");
        test.expect(intact(destination) && lifted(start),
            "restore all 48 blocks in order with all 98 bonds and leave no duplicate at the source");
        test.expect(!rail(destination).coupled() && rail(destination).length() == 1
            && !rail(works(19)).occupied() && !rail(works(20)).occupied()
            && !rail(works(21)).occupied() && !rail(works(22)).occupied()
            && rail(works(18)).length() == 2 && rail(works(18)).index() == 0 && rail(works(17)).index() == 1,
            "set-down releases only the structural joint, keeping the rear bogie coupled to its neighbour");
        wrench(works(17), true, UNLINKED);
        recover(destination, 1, true);
        recover(works(18), 2, false);
        recover(works(17), 4, true);
    }

    private void freight() {
        // The adjacent pair at 0 and 1 carries the rear of a deck that spans cells 1 through 8.
        park(path[8], 11);
        park(path[1], 12);
        park(path[0], 13);
        test.expect(CartWorks.couple(world, path[8]) == NO_ROOM,
            "five empty rails exceed the reach of a long and a short frame");
        wrench(path[8], true, LINE);
        recover(path[8], 11, false);
        park(path[7], 11);
        wrench(path[1], true, COUPLED);
        long deck = path[6];
        for (int i = 0; i < 48; i++) put(cell(deck, i), material(i));
        test.expect(Bonds.join(world, cell(deck, 0), cell(deck, 47)) == 98
            && WagonBody.attach(world, path[7], false) == 48 && lifted(deck)
            && rail(path[7]).buddy() == 6 && rail(path[1]).buddy() == -6
            && !bodyCoupled(rail(path[7])) && !bodyCoupled(rail(path[1])) && !bodyCoupled(rail(path[0])),
            "only the glued carriage joins the distant pivot to the adjacent freight pair");
        load(path[7], 11);
        load(path[1], 12);
        load(path[0], 13);
        var rejected = cargo(91);
        test.expect(rejected.equals(use(path[1], rejected, false, FULL)) && manifest(path[1], 12, true),
            "a second load cannot replace another parcel on the middle bogie");
        test.expect(spacer(rail(path[6])) && rejected.equals(use(path[6], rejected, false, NO_WAGON))
            && ItemStack.isEmpty(use(path[6], null, true, NO_WAGON)) && spacer(rail(path[6])),
            "a reserved gap neither accepts freight nor dispenses a free frame");
        saved(path[1]);
    }

    /** Both nose and tail must turn on the same rigid axis even when only one pivot is on the bend. */
    private boolean turningBody(long p) {
        var car = rail(p);
        var views = WagonDisplays.bodyEntities(world, x(p), y, z(p));
        if (car.body() == null || views.size() != 48 || car.body().parts().size() != views.size()) return false;
        Vector3d rear = null;
        Vector3d front = null;
        for (int i = 0; i < views.size(); i++) {
            var part = car.body().parts().get(i);
            if (part.dy() != 1 || part.dz() != 0 || part.dx() != -6 && part.dx() != 1) continue;
            var ref = views.get(i);
            var pose = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (pose == null) return false;
            if (part.dx() < 0) rear = pose.getPosition();
            else front = pose.getPosition();
        }
        return rear != null && front != null && Math.abs(front.distanceSquared(rear) - 49) < 1e-5
            && front.x > rear.x && front.z < rear.z;
    }

    /** Check all eight reserved cells through the trip, including the spacers between the bogies. */
    private void observe() {
        if (fault != null) return;
        int first = -1, occupied = 0;
        for (int i = 0; i < path.length; i++) {
            if (!rail(path[i]).occupied()) continue;
            if (first < 0) first = i;
            occupied++;
        }
        if (occupied != CELLS || first < 0 || first + CELLS > path.length) {
            fault = "occupied " + occupied + " cells from " + first;
            return;
        }

        boolean reverse = rail(path[first]).reversed();
        int phase = rail(path[first]).phase();
        for (int i = 0; i < CELLS; i++) {
            long p = path[first + i];
            var r = rail(p);
            int index = reverse ? i : CELLS - 1 - i;
            if (!r.occupied() || !r.wide() || !r.coupled() || r.index() != index
                || r.length() != CELLS || r.phase() != phase) {
                fault = "incorrect spacing at " + where(p) + " index " + r.index() + " expected " + index
                    + " length " + r.length() + " phase " + r.phase() + " expected " + phase;
                return;
            }
            int lot = switch (i) {
                case 7 -> 11;
                case 1 -> 12;
                case 0 -> 13;
                default -> 0;
            };
            if (lot == 0) {
                if (!spacer(r) || !WagonDisplays.shown(world, x(p), y(p), z(p)).isEmpty()) {
                    fault = "gap gained cargo or a display at " + where(p);
                    return;
                }
            } else {
                if (!manifest(p, lot, true) || r.reversed() != reverse || bodyCoupled(r)) {
                    fault = "wrong frame, load, drawbar or physical end at " + where(p) + " for bogie " + lot;
                    return;
                }
                if (p == path[14]) {
                    if (!wideFrame(p, lot == 11)) {
                        fault = "wrong chassis or axles on the bend for bogie " + lot + " at phase " + phase;
                        return;
                    }
                    if (lot == 11 && !turningBody(p)) {
                        fault = "carriage stretched, flipped or disappeared on the bend at phase " + phase;
                        return;
                    }
                    if (r.heading() != (reverse ? WEST : NORTH)) {
                        fault = "wrong turn exit " + r.heading();
                        return;
                    }
                    phases[reverse ? 1 : 0][lot - 11] |= 1 << (phase + 6);
                }
            }
        }
        var upper = rail(bridge(18));
        crossed |= rail(path[21]).occupied() && phase != 0 && upper.occupied() && upper.phase() != 0;
    }

    private void reverse() {
        test.expect(manifest(path[28], 11, true) && manifest(path[22], 12, true) && manifest(path[21], 13, true)
            && rail(path[28]).heading() == NORTH && rail(path[28]).phase() == 0,
            "three marked freight bogies clear the wide bend and stop with original spacing");
        use(path[22], null, false, PARKED);
        wrench(path[22], false, REVERSED);
        var lead = rail(path[21]);
        test.expect(lead.index() == 0 && lead.heading() == SOUTH && lead.parked() && lead.reversed()
            && rail(path[28]).index() == 7 && rail(path[28]).parked()
            && rail(path[28]).buddy() == -6 && rail(path[22]).buddy() == 6
            && !bodyCoupled(rail(path[28])) && !bodyCoupled(rail(path[22])) && !bodyCoupled(lead),
            "wrenching the middle reverses the whole train around the same three physical frames");
        saved(path[21]);
        saved(path[22]);
        saved(path[23]);
        saved(path[28]);
    }

    private void home() {
        test.expect(fault == null, "spacing, hidden gaps and every marked load stay intact throughout both journeys"
            + (fault == null ? "" : " · " + fault));
        test.expect(Arrays.stream(phases).flatMapToInt(Arrays::stream).allMatch(bits -> bits == 4095),
            "the long and two short bogies keep their size through all twelve turn phases both ways "
                + Arrays.deepToString(phases));
        test.expect(manifest(path[0], 13, true) && manifest(path[1], 12, true) && manifest(path[7], 11, true)
            && rail(path[0]).heading() == WEST && rail(path[0]).phase() == 0, "the original rear bogie leads the return");
        use(path[0], null, false, PARKED);
        test.expect(WagonBody.attach(world, path[1], true) == 48 && intact(path[6])
            && rail(path[1]).buddy() == 0 && rail(path[7]).buddy() == 0
            && !bodyCoupled(rail(path[1])) && !bodyCoupled(rail(path[7]))
            && rail(path[7]).length() == 1 && rail(path[1]).length() == 2 && rail(path[1]).index() == 1,
            "set-down releases the spaced pivots and preserves the original adjacent pair");
        for (int i = 2; i <= 6; i++) test.expect(!rail(path[i]).occupied(), "release freight deck cell " + i);
        // Use the west end to split. The east end now has a valid mate within pulling range.
        test.expect(!rail(path[7]).coupled() && rail(path[7]).buddy() == 0,
            "the loose front end stays parked until deliberately pulled");
        wrench(path[0], true, UNLINKED);
        test.expect(!rail(path[0]).coupled() && !rail(path[1]).coupled() && !rail(path[7]).coupled(),
            "cut the remaining adjacent joint without reconnecting a distant frame");
        recover(path[0], 13, true);
        recover(path[1], 12, true);
        recover(path[7], 11, true);
    }

    private static boolean carries(int i) {
        return i == 0 || i == 9 || i == FRAMES - 1;
    }

    private boolean wholeBridgeTrain(int head) {
        for (int i = 0; i < FRAMES; i++) {
            long p = bridge(head - i);
            var r = rail(p);
            if (!manifest(p, 30 + i, carries(i)) || r.index() != i || r.length() != FRAMES || r.phase() != 0) {
                return false;
            }
        }
        return true;
    }

    private void bridgeTrain() {
        park(bridge(22), 30);
        for (int i = 1; i < FRAMES; i++) {
            test.expect(ItemStack.isEmpty(use(bridge(23 - i), frame(30 + i), false, COUPLED)),
                "extend the train with paid bogie " + (i + 1));
        }
        for (int i = 0; i < FRAMES; i++) if (carries(i)) load(bridge(22 - i), 30 + i);
        var spare = frame(50);
        test.expect(spare.equals(use(bridge(3), spare, false, FULL)) && !rail(bridge(2)).occupied()
            && wholeBridgeTrain(22), "twenty paid frames fit and the twenty-first stays in hand");
        saved(bridge(13));
        saved(bridge(3));
    }

    private void matchGauge() {
        long compact = bridge(27);
        test.expect(crossed, "two occupied trains pass at different heights in the same column");
        test.expect(!rail(compact).wide() && !rail(compact).occupied() && wholeBridgeTrain(26)
            && !rail(bridge(26)).parked(), "the twenty-bogie train holds before the first compact rail");
        put(compact, "air");
        track(compact, Rail.STRAIGHT, EAST);
    }

    private void recoverBridge() {
        test.expect(wholeBridgeTrain(27), "the complete train resumes after the last rail matches its gauge");
        use(bridge(18), null, false, PARKED);
        for (int i = FRAMES - 1; i >= 0; i--) recover(bridge(27 - i), 30 + i, carries(i));
    }

    private long plank(int left, int i) {
        return offset(bridge(left + i / 3), 0, 1, i % 3 - 1);
    }

    private static String timber(int i) {
        return i == 0 || i == PLANKS - 2 ? BRICK : WOOD;
    }

    /** Reuse the cleared bridge for a carriage longer than the maximum number of real frames. */
    private void longDeck() {
        park(bridge(26), 51);
        park(bridge(3), 52);
        load(bridge(26), 51);
        load(bridge(3), 52);
        for (int i = 0; i < PLANKS; i++) put(plank(3, i), timber(i));
        test.expect(Bonds.join(world, plank(3, 0), plank(3, PLANKS - 1)) == 117
            && WagonBody.attach(world, bridge(26), false) == PLANKS && wholeDeck(3, false, 0),
            "lift one 24 by 3 deck across 22 reserved gaps without an explicit drawbar");
        wrench(bridge(14), true, BODY);
        test.expect(wholeDeck(3, false, 0), "the 72-block deck alone holds both pivots after a refused drawbar");
        saved(bridge(26));
        saved(bridge(14));
        saved(bridge(3));
    }

    private boolean wholeDeck(int left, boolean reversed, int phase) {
        var owner = rail(bridge(left + SPAN));
        var other = rail(bridge(left));
        if (!manifest(bridge(left + SPAN), 51, true) || !manifest(bridge(left), 52, true)
            || owner.body() == null || owner.body().parts().size() != PLANKS || owner.contents().size() != PLANKS + 2
            || other.body() != null || other.contents().size() != 2 || owner.buddy() != (reversed ? -SPAN : SPAN)
            || other.buddy() != -owner.buddy() || bodyCoupled(owner) || bodyCoupled(other)) return false;
        for (int i = 0; i <= SPAN; i++) {
            var r = rail(bridge(left + i));
            if (r == null || !r.coupled() || !r.wide() || r.length() != SPAN + 1 || r.phase() != phase
                || r.index() != (reversed ? i : SPAN - i) || r.heading() != (reversed ? WEST : EAST)
                || i > 0 && i < SPAN && !spacer(r)) return false;
        }
        for (int i = 0; i < PLANKS; i++) if (!empty(plank(left, i))) return false;
        return true;
    }

    private void departBridge() {
        deckViews = WagonDisplays.bodyEntities(world, x + 26, y + 6, z + CROSSING);
        test.expect(deckViews.size() == PLANKS && deckViews.stream().distinct().count() == PLANKS
            && WagonDisplays.bodyEntities(world, x + 3, y + 6, z + CROSSING).isEmpty(),
            "the long deck has 72 separate displays on its primary bogie only");
        use(bridge(26), null, false, RELEASED);
    }

    /** Reproduce a saved track block whose component has yet to load. The rest of the chunk
     * contains unrelated tests, so withhold only an empty spacer and restore its saved state. */
    private <T extends Component<ChunkStore>> Runnable withhold(long p, ComponentType<ChunkStore, T> type) {
        var ref = BlockModule.getBlockEntity(world, x(p), y(p), z(p));
        if (!test.expect(type != null && ref != null && ref.isValid() && spacer(rail(p)),
                "the temporary gap contains no carried blocks, chassis or inventory to drop")) return null;
        var store = ref.getStore();
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        var data = codec.encode(store.getComponent(ref, type), new ExtraInfo());
        var copy = codec.decode(data, new ExtraInfo());
        store.removeComponent(ref, type);
        return () -> store.addComponent(ref, type, copy);
    }

    private void suspendBridge() {
        frozenPhase = rail(bridge(26)).phase();
        test.expect(frozenPhase > 0 && wholeDeck(3, false, frozenPhase),
            "both loaded bogies and every gap are moving together before the interruption");
        var type = ChunkStore.REGISTRY.getData().getComponentType("KineticRail");
        GlueTrainTests.reload(test, world, bridge(26), type);
        GlueTrainTests.reload(test, world, bridge(3), type);
        restoreGap = withhold(bridge(14), type);
    }

    private void resumeBridge() {
        if (restoreGap == null) return;
        try {
            test.expect(rail(bridge(14)) == null && RailGrade.pending(world, bridge(13), EAST)
                && RailGrade.pending(world, bridge(15), WEST)
                && rail(bridge(26)).phase() == frozenPhase && rail(bridge(3)).phase() == frozenPhase
                && !bodyCoupled(rail(bridge(26))) && !bodyCoupled(rail(bridge(3))),
                "both pivots keep their structural link without advancing or adding a drawbar");
            wrench(bridge(26), true, BUSY);
            test.expect(ItemStack.isEmpty(use(bridge(3), null, true, BUSY))
                && WagonBody.attach(world, bridge(26), true) < 0,
                "a partially loaded train cannot pay out a stack or set down the deck");
        } finally {
            restoreGap.run();
            restoreGap = null;
        }
        test.expect(wholeDeck(3, false, frozenPhase), "the restored gap rejoins the original in-flight train");
    }

    private void turnBridge() {
        test.expect(wholeDeck(4, false, 0) && !rail(bridge(3)).occupied()
            && wideFrame(bridge(4), true) && wideFrame(bridge(27), true),
            "resumed train reaches the far end with the original cargo and spacing");
        var resumed = WagonDisplays.bodyEntities(world, x + 27, y + 6, z + CROSSING);
        test.expect(deckViews.size() == PLANKS && deckViews.stream().noneMatch(Ref::isValid)
            && resumed.size() == PLANKS && resumed.stream().distinct().count() == PLANKS,
            "resuming after reload retires every old display and creates exactly one deck");
        deckViews = resumed;
        use(bridge(4), null, false, PARKED);
        wrench(bridge(4), false, REVERSED);
        test.expect(wholeDeck(4, true, 0), "the long deck reverses around the original paid pivots");
        saved(bridge(4));
        saved(bridge(27));
    }

    private void unloadBridge() {
        test.expect(wholeDeck(2, true, 0) && wideFrame(bridge(2), true) && wideFrame(bridge(25), true)
            && deckViews.equals(WagonDisplays.bodyEntities(world, x + 25, y + 6, z + CROSSING)),
            "the reversed deck reaches the other end on the same pivots with all the original displays");
        use(bridge(2), null, false, PARKED);
        wrench(bridge(14), true, BODY);
        test.expect(wholeDeck(2, true, 0), "the mounted deck keeps its reserved cells until set-down");
        test.expect(WagonBody.attach(world, bridge(2), true) == PLANKS && bridgeRestored()
            && WagonBody.attach(world, bridge(25), true) < 0,
            "the secondary bogie restores exactly one deck, all 117 bonds and both free frames");
        wrench(bridge(2), true, LINE);
        wrench(bridge(25), true, LINE);
        test.expect(bridgeRestored() && manifest(bridge(2), 52, true) && manifest(bridge(25), 51, true),
            "the former pivots cannot reach each other across 23 cells after returning the glued deck");
        recover(bridge(2), 52, true);
        recover(bridge(25), 51, true);
    }

    private boolean bridgeRestored() {
        for (int i = 3; i < 25; i++) if (rail(bridge(i)).occupied()) return false;
        for (int i : new int[]{2, 25}) {
            var r = rail(bridge(i));
            if (r.coupled() || r.buddy() != 0 || r.body() != null || r.contents().size() != 2) return false;
        }
        return intactBridge();
    }

    private boolean intactBridge() {
        var cells = new long[PLANKS];
        for (int i = 0; i < PLANKS; i++) {
            long p = cells[i] = plank(2, i);
            var type = Blocks.type(world, x(p), y(p), z(p));
            if (type == null || !timber(i).equals(type.getId())) return false;
        }
        for (int i = 0; i < 6; i++) if (!empty(plank(26, i))) return false;
        return Bonds.group(world, cells[0]).length == PLANKS && Bonds.capture(world, cells).length == 2 * 117;
    }

    private void retiredDeck() {
        test.expect(deckViews.size() == PLANKS && deckViews.stream().noneMatch(Ref::isValid)
            && intactBridge() && Containers.stacks(sweep()).isEmpty(),
            "the restored bridge deck leaves no duplicate building blocks, loose items or live displays");
        deckViews = List.of();
    }

    private void checkEmpty() {
        checkDrops();
        boolean clear = true;
        for (long p : path) clear &= vacant(p);
        for (int i = 3; i <= 26; i++) clear &= vacant(works(i));
        for (int i = 2; i <= 27; i++) clear &= vacant(bridge(i));
        test.expect(clear && intact(destination) && intact(path[6]) && intactBridge(),
            "all three routes are clear and all three complete carriages remain in place");
    }

    private boolean vacant(long p) {
        var r = rail(p);
        return !r.occupied() && r.contents().isEmpty() && r.buddy() == 0
            && WagonDisplays.shown(world, x(p), y(p), z(p)).isEmpty();
    }
}
