package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.Arrays;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** A paired carriage on assembly rails, a reversible freight train and a twenty-bogie train on a bridge. */
final class TrainAssemblyTests {
    private static final String STONE = "Rock_Stone", BRICK = "Rock_Stone_Brick", WOOD = "Wood_Hardwood_Planks";
    private static final String CARGO = "Ingredient_Bar_Iron";
    private static final int WORKS = 5, BEND = 24, CROSSING = 17;
    private static final int CELLS = 8, FRAMES = 20;
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final long start, destination, obstacle;
    // Ordered path, including the full train at the start and at the far stop.
    private final long[] path = new long[29];
    private final int[][] phases = new int[2][3];
    private boolean crossed;
    private String fault;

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
        test.step(91, () -> use(works(15), null, false, RELEASED));
        test.step(165, () -> use(bridge(22), null, false, RELEASED));
        test.step(213, this::delivered);
        test.step(218, this::checkDrops);
        test.step(231, this::matchGauge);
        test.step(263, this::recoverBridge);
        test.step(268, this::checkDrops);
        test.step(300, this::reverse);
        test.step(306, () -> use(path[21], null, false, RELEASED));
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
            CartWorks.BOGIE.equals(stack.getItemId()) || CARGO.equals(stack.getItemId())),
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
        return new ItemStack(CartWorks.BOGIE, 1).withMetadata("TestBogie", Codec.INTEGER, lot);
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
        park(works(7), 2);
        park(works(9), 3);
        for (int i = 0; i < 48; i++) put(cell(start, i), material(i));
        use(start, null, false, BLOCKED_WORKS);
        test.expect(Bonds.join(world, cell(start, 0), cell(start, 47)) == 98 && intact(start),
            "join all 98 shared faces on a three by eight, two-layer carriage");
        use(start, null, false, BLOCKED_WORKS);
        test.expect(intact(start) && !rail(start).coupled() && !rail(works(7)).coupled()
            && !rail(works(9)).coupled() && !rail(works(8)).occupied() && !rail(works(10)).occupied(),
            "three pivots under one body refuse without lifting, linking or reserving part of the build");
        recover(works(9), 3, false);
        load(start, 1);
    }

    private static boolean spacer(Rail r) {
        return r != null && r.occupied() && r.spacer() && r.frame() == null && r.body() == null
            && r.cargo() == null && r.contents().isEmpty();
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
            && copy.reversed() == actual.reversed() && copy.heading() == actual.heading() && copy.phase() == actual.phase()
            && copy.contents().equals(actual.contents())
            && (actual.body() == null ? copy.body() == null : copy.body() != null
                && copy.body().forward() == actual.body().forward() && copy.body().parts().equals(actual.body().parts())),
            "train position, spacing, body and exact payment persist through save and clone at " + where(p));
    }

    private void dispatch() {
        use(start, null, false, FITTED);
        var front = rail(start);
        var rear = rail(works(7));
        test.expect(lifted(start) && front.body() != null && front.body().parts().size() == 48 && rear.body() == null
            && front.contents().size() == 50 && rear.contents().size() == 1 && front.buddy() == 4 && rear.buddy() == -4
            && front.length() == 5 && rear.index() == 4 && spacer(rail(works(8))) && spacer(rail(works(9)))
            && spacer(rail(works(10))), "one clamp lifts 48 blocks on two paid bogies with one owner and three empty gaps");
        saved(start);
        saved(works(8));
        saved(works(7));
        // Stop before the first turn of the wheels. Obstruct a top corner beyond the old 32-block mask.
        use(start, null, false, PARKED);
        long corner = cell(start, 47);
        put(corner, BRICK);
        use(start, null, false, BLOCKED_WORKS);
        test.expect(front.parked() && rear.parked() && front.body() != null && front.body().parts().size() == 48
            && front.buddy() == 4 && rear.buddy() == -4 && empty(cell(start, 0))
            && BRICK.equals(Blocks.type(world, x(corner), y(corner), z(corner)).getId()),
            "failed set-down keeps the complete paired carriage and leaves the obstructing block alone");
        put(corner, "air");
        use(start, null, false, UNFITTED);
        test.expect(intact(start) && front.body() == null && front.buddy() == 0 && rear.buddy() == 0,
            "clearing the corner allows one exact set-down and releases both body locks");
        use(start, null, false, FITTED);
        use(path[7], null, false, RELEASED);
    }

    private void moving() {
        var models = WagonDisplays.shown(world, x(start), y, z(start));
        test.expect(models.stream().anyMatch(s -> "Kinetic_Wide_Long_Bogie_Frame".equals(s.getItemId()))
            && models.stream().filter(s -> "Kinetic_Wide_Long_Bogie_Wheel".equals(s.getItemId())).count() == 2
            && WagonDisplays.bodyEntities(world, x(start), y, z(start)).size() == 48,
            "a paid bogie on wide track shows its full-gauge frame, both axles and the complete lifted body");
        var extra = cargo(99);
        test.expect(rail(start).phase() > 0 && extra.equals(use(start, extra, false, BUSY)) && manifest(start, 1, true),
            "in-motion loading leaves both the held stack and the rolling manifest intact");
        wrench(path[4], true, BUSY);
    }

    private void stopped() {
        var head = works(15);
        var tail = works(11);
        test.expect(manifest(head, 1, true) && manifest(tail, 2, false) && !rail(head).parked() && rail(head).phase() == 0
            && !empty(obstacle) && rail(head).body() != null && rail(head).body().parts().size() == 48,
            "far upper corner of the overhang stops before a solid block without damaging the carriage");
        use(head, null, false, PARKED);
        wrench(works(13), true, BODY);
        use(tail, null, true, BODY);
        test.expect(rail(head).buddy() == 4 && rail(tail).buddy() == -4 && spacer(rail(works(13))),
            "a shared body prevents both splitting its pivots and retrieving the secondary bogie");
        park(works(8), 4);
        load(works(8), 4);
        wrench(tail, true, COUPLED);
        test.expect(rail(head).length() == 8 && rail(works(8)).index() == 7 && rail(head).buddy() == 4
            && spacer(rail(works(9))) && spacer(rail(works(10))), "couple a third bogie behind the stopped carriage");
        put(obstacle, "air");
    }

    private void delivered() {
        test.expect(rail(destination).parked() && rail(works(19)).parked() && rail(works(16)).parked()
            && manifest(destination, 1, true) && manifest(works(19), 2, false) && manifest(works(16), 4, true)
            && rail(destination).body() == null && rail(destination).buddy() == 0 && rail(works(19)).buddy() == 0,
            "receiving clamp stops all three bogies and unlocks the restored pair");
        test.expect(intact(destination) && lifted(start),
            "restore all 48 blocks in order with all 98 bonds and leave no duplicate at the source");
        wrench(works(21), true, UNLINKED);
        wrench(works(17), true, UNLINKED);
        recover(destination, 1, true);
        recover(works(19), 2, false);
        recover(works(16), 4, true);
    }

    private void freight() {
        // Travel distances from the tail are 0, 4 and 7. The five intervening rails must never own an item.
        park(path[7], 11);
        park(path[4], 12);
        park(path[0], 13);
        wrench(path[7], true, COUPLED);
        wrench(path[4], true, COUPLED);
        long pivot = path[7];
        for (int i = 0; i < 48; i++) put(cell(pivot, i), material(i));
        test.expect(Bonds.join(world, cell(pivot, 0), cell(pivot, 47)) == 98
            && WagonBody.attach(world, pivot, false) == 48 && lifted(pivot)
            && rail(pivot).buddy() == 3 && rail(path[4]).buddy() == -3,
            "lift a second full carriage onto two pivots of the already coupled freight train");
        load(path[7], 11);
        load(path[4], 12);
        load(path[0], 13);
        var rejected = cargo(91);
        test.expect(rejected.equals(use(path[4], rejected, false, FULL)) && manifest(path[4], 12, true),
            "a second load cannot replace another parcel on the middle bogie");
        test.expect(spacer(rail(path[6])) && rejected.equals(use(path[6], rejected, false, NO_WAGON))
            && ItemStack.isEmpty(use(path[6], null, true, NO_WAGON)) && spacer(rail(path[6])),
            "a reserved gap neither accepts freight nor dispenses a free frame");
        saved(path[4]);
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
            if (part.dy() != 1 || part.dz() != 0 || part.dx() != -5 && part.dx() != 2) continue;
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
                case 4 -> 12;
                case 0 -> 13;
                default -> 0;
            };
            if (lot == 0) {
                if (!spacer(r) || !WagonDisplays.shown(world, x(p), y(p), z(p)).isEmpty()) {
                    fault = "gap gained cargo or a display at " + where(p);
                    return;
                }
            } else {
                if (!manifest(p, lot, true) || r.reversed() != reverse) {
                    fault = "wrong frame, load or physical end at " + where(p) + " for bogie " + lot;
                    return;
                }
                if (p == path[14]) {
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
        test.expect(manifest(path[28], 11, true) && manifest(path[25], 12, true) && manifest(path[21], 13, true)
            && rail(path[28]).heading() == NORTH && rail(path[28]).phase() == 0,
            "three marked freight bogies clear the wide bend and stop with original spacing");
        use(path[25], null, false, PARKED);
        wrench(path[25], false, REVERSED);
        var lead = rail(path[21]);
        test.expect(lead.index() == 0 && lead.heading() == SOUTH && lead.parked() && lead.reversed()
            && rail(path[28]).index() == 7 && rail(path[28]).parked()
            && rail(path[28]).buddy() == -3 && rail(path[25]).buddy() == 3,
            "wrenching the middle reverses the whole train around the same three physical frames");
        saved(path[21]);
        saved(path[23]);
        saved(path[25]);
        saved(path[28]);
    }

    private void home() {
        test.expect(fault == null, "spacing, hidden gaps and every marked load stay intact throughout both journeys"
            + (fault == null ? "" : " · " + fault));
        test.expect(Arrays.stream(phases).flatMapToInt(Arrays::stream).allMatch(bits -> bits == 4095),
            "each of three full-size bogies crosses all twelve turn phases in both directions " + Arrays.deepToString(phases));
        test.expect(manifest(path[0], 13, true) && manifest(path[4], 12, true) && manifest(path[7], 11, true)
            && rail(path[0]).heading() == WEST && rail(path[0]).phase() == 0, "the original rear bogie leads the return");
        use(path[0], null, false, PARKED);
        test.expect(WagonBody.attach(world, path[4], true) == 48 && intact(path[7])
            && rail(path[4]).buddy() == 0 && rail(path[7]).buddy() == 0,
            "operating the secondary bogie returns the reversed carriage once on its original footprint");
        wrench(path[4], true, UNLINKED);
        test.expect(rail(path[0]).length() == 5 && !rail(path[7]).coupled() && !rail(path[5]).occupied()
            && !rail(path[6]).occupied(), "a cut behind the middle frees only the selected joint");
        wrench(path[2], true, UNLINKED);
        test.expect(!rail(path[1]).occupied() && !rail(path[2]).occupied() && !rail(path[3]).occupied()
            && !rail(path[0]).coupled() && !rail(path[4]).coupled(), "a cut in a gap releases all of its reserved cells");
        recover(path[0], 13, true);
        recover(path[4], 12, true);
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

    private void checkEmpty() {
        checkDrops();
        boolean clear = true;
        for (long p : path) clear &= vacant(p);
        for (int i = 3; i <= 26; i++) clear &= vacant(works(i));
        for (int i = 2; i <= 27; i++) clear &= vacant(bridge(i));
        test.expect(clear && intact(destination) && intact(path[7]),
            "all three routes are clear and both complete carriages remain in place");
    }

    private boolean vacant(long p) {
        var r = rail(p);
        return !r.occupied() && r.contents().isEmpty() && r.buddy() == 0
            && WagonDisplays.shown(world, x(p), y(p), z(p)).isEmpty();
    }
}
