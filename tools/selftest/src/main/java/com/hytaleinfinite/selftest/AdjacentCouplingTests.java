package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.CouplerTakeup;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailCouplers;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.List;
import java.util.Set;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** A loaded carriage closes the gap while the selected frame stays fixed. */
record AdjacentCouplingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone", IRON = "Ingredient_Bar_Iron";

    static final Set<String> BOGIES = Set.of(CartWorks.bogie(Rail.COMPACT), CartWorks.bogie(Rail.STANDARD),
        CartWorks.bogie(Rail.WIDE), CartWorks.bogie(Rail.STANDARD, true), CartWorks.bogie(Rail.WIDE, true));

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::sweep);
        for (int gauge = Rail.COMPACT; gauge <= Rail.WIDE; gauge++) {
            var yard = new Lane(gauge, 1, 1);
            test.step(6 + gauge, yard::build);
            test.step(12 + gauge, yard::beyondReach);
            yard.departAndReturn(662);
            for (int distance = 1; distance <= 5; distance++) {
                new Lane(gauge, 1, distance).schedule(20 + 64 * (distance - 1));
                new Lane(gauge, -1, distance).schedule(340 + 64 * (distance - 1));
            }
        }
        test.step(806, () -> test.expect(Containers.stacks(sweep()).stream()
            .noneMatch(s -> BOGIES.contains(s.getItemId()) || IRON.equals(s.getItemId()) || STONE.equals(s.getItemId())),
            "joins, refusals and splits leave no extra frames, cargo or deck blocks"));
        test.step(808, this::clear);
        test.step(813, this::sweep);
        return 815;
    }

    private void clear() {
        for (int column = x + 5; column <= x + 25; column += 10) {
            for (int a = column - 2; a <= column + 2; a++) for (int b = z + 5; b <= z + 25; b++) {
                for (int h = y + 6; h >= y + 1; h--) {
                    if (Blocks.type(world, a, h, b) != BlockType.EMPTY) Blocks.place(world, a, h, b, "air", UP);
                    if (Fluids.fluid(world, a, h, b) != null) Fluids.set(world, a, h, b, null, 0);
                }
            }
        }
    }

    private SimpleItemContainer sweep() {
        var bin = new SimpleItemContainer((short) 96);
        DroppedItems.collect(world, new Vector3d(x + 1, y, z + 3), new Vector3d(x + 29, y + 7, z + 27),
            ContainerPort.of(bin));
        return bin;
    }

    private final class Lane {
        private final int gauge, side, column, distance, span, outer, duration, bystander;
        private final String label, bogie;
        private List<Ref<EntityStore>> props = List.of();
        private List<Vector3d> origin = List.of();
        private List<Ref<EntityStore>> fixed = List.of();
        private List<Vector3d> fixedOrigin = List.of();

        Lane(int gauge, int side, int distance) {
            this.gauge = gauge;
            bogie = CartWorks.bogie(gauge);
            this.side = side;
            this.distance = distance;
            column = x + 5 + 10 * gauge;
            // The longest pull also has a structural spacer between its two moving bogies.
            span = distance == 5 ? 2 : 1;
            outer = distance + span;
            duration = distance == 1 ? 0 : 14 + 6 * (distance - 2);
            // A nearer frame wins even on the front socket. At equal distance the rear wins.
            bystander = distance == 2 ? side * 5 : distance == 3 && side > 0 ? -3 : 0;
            label = "gauge " + gauge + (side == 1 ? " south" : " north") + " at " + distance + " · ";
        }

        void schedule(int start) {
            test.step(start, this::prepare);
            test.step(start + 3, this::blocked);
            int click = start + 7;
            test.step(click, this::connect);
            if (duration > 0) {
                for (int elapsed : new int[]{duration / 4, duration / 2, 3 * duration / 4, duration - 1}) {
                    test.step(click + elapsed, () -> moving(elapsed));
                }
                test.step(click + duration, () -> checkProgress(duration));
            }
            test.step(click + 50, this::split);
        }

        // Distances are measured from the selected fixed frame, in either direction along the siding.
        private int row(int distance) { return z + 15 + side * distance; }
        private long pos(int distance) { return pack(column, y + 2, row(distance)); }
        private Rail rail(int distance) { return Rail.at(world, column, y + 2, row(distance)); }

        private void build() {
            for (int d = -10; d <= 10; d++) {
                String track = Railways.track(gauge).get(d == 4 ? Rail.POWERED : Rail.STRAIGHT);
                test.place(column, y + 1, row(d), STONE, UP);
                test.expect(Blocks.place(world, column, y + 2, row(d), track, RotationTuple.NONE),
                    label + "lay rail " + d);
            }
        }

        private ItemStack use(int d, ItemStack held, boolean crouch, RailOrders.Result expected) {
            var hand = new SimpleItemContainer((short) 1);
            if (held != null) hand.setItemStackForSlot((short) 0, held);
            var result = RailOrders.use(world, column, y + 2, row(d), hand, (short) 0, crouch);
            test.expect(result == expected, label + "use " + d + " expected " + expected + " got " + result);
            return hand.getItemStack((short) 0);
        }

        private void wrench(int d, boolean crouch, RailOrders.Result expected) {
            var result = RailOrders.wrench(world, column, y + 2, row(d), crouch);
            test.expect(result == expected, label + "wrench " + d + " expected " + expected + " got " + result);
        }

        private ItemStack marked(String id, int origin) {
            return new ItemStack(id, IRON.equals(id) ? Math.abs(origin) + 1 : 1)
                .withMetadata("CouplingLot", Codec.INTEGER, 100 * gauge + row(origin));
        }

        private boolean paid(int d, int source) {
            Rail car = rail(d);
            return car.parked() && car.phase() == 0 && car.gauge() == gauge
                && marked(bogie, source).equals(car.frame()) && marked(IRON, source).equals(car.cargo());
        }

        private boolean paid(int d) { return paid(d, d); }

        private void park(int d) {
            test.expect(ItemStack.isEmpty(use(d, marked(bogie, d), true, PARKED))
                && ItemStack.isEmpty(use(d, marked(IRON, d), false, LOADED)) && paid(d),
                label + "park and load a marked bogie at " + d);
        }

        private void recover(int d) { recover(d, d); }

        private void recover(int d, int source) {
            test.expect(marked(IRON, source).equals(use(d, null, true, COLLECTED))
                && marked(bogie, source).equals(use(d, null, true, RECOVERED)) && !rail(d).occupied(),
                label + "recover exact freight and bogie at " + d);
        }

        // Both chassis must stay short even after one has enough room for a long bogie.
        private void departAndReturn(int start) {
            test.step(start, () -> {
                park(0);
                park(-1);
                if (rail(-1).heading() != NORTH) wrench(-1, false, REVERSED);
            });
            test.step(start + 5, () -> {
                use(-1, null, false, RELEASED);
                // The outward run can accelerate on the open track. Brake as the target rail takes ownership.
                test.when(() -> rail(-6).occupied(), 59, () -> use(-6, null, false, PARKED));
            });
            test.step(start + 70, () -> {
                test.expect(paid(0) && paid(-6, -1), label + "roll free of the second chassis");
                shortFrame(0);
                shortFrame(-6);
                wrench(-6, false, REVERSED);
                use(-6, null, false, RELEASED);
                test.when(() -> rail(-1).occupied(), 59, () -> use(-1, null, false, PARKED));
            });
            test.step(start + 136, () -> {
                test.expect(paid(0) && paid(-1), label + "return alongside the parked chassis");
                shortFrame(0);
                shortFrame(-1);
                recover(-1);
                recover(0);
            });
        }

        private void shortFrame(int d) {
            var models = WagonDisplays.shown(world, column, y + 2, row(d));
            test.expect(models.stream().filter(s -> (bogie + "_Frame").equals(s.getItemId())).count() == 1
                && models.stream().noneMatch(s -> s.getItemId().contains("_Long_Bogie_")),
                label + "one short chassis at " + d);
        }

        private void beyondReach() {
            test.expect(CartWorks.couplingRange(gauge) == 5, label + "the hook reaches five rail centres");
            park(0);
            for (int far : new int[]{6, 7, 9}) {
                park(far);
                refuse(0, far);
                for (int i = 1; i < far; i++) test.expect(!rail(i).occupied(), label + "free intervening rail " + i);
                recover(far);
            }
            park(5);
            wrench(0, true, BLOCKED_WORKS);
            test.expect(paid(0) && paid(5) && !rail(0).coupled() && !rail(5).coupled() && !rail(4).occupied(),
                label + "an unpowered brake rail anywhere along the approach prevents the pull");
            recover(5);
            use(4, null, false, POWER);
            park(2);
            wrench(2, false, REVERSED);
            rollback();
            recover(2);
            overhang();
            recover(0);
        }

        private void overhang() {
            long deck = offset(pos(0), UP);
            for (int i = 0; i <= 1; i++) test.place(column, y + 3, row(i), STONE, UP);
            test.expect(Bonds.join(world, deck, offset(pos(1), UP)) == 1 && WagonBody.attach(world, pos(0), false) == 2,
                label + "lift a body projecting over the adjacent empty rail");
            var extra = marked(bogie, 1);
            test.expect(extra.equals(use(0, extra, false, NO_ROOM)) && !rail(1).occupied(),
                label + "a held extension cannot consume a frame under the overhang");
            park(5);
            wrench(0, true, BLOCKED_WORKS);
            test.expect(paid(0) && paid(5) && !rail(1).occupied() && !rail(5).coupled(),
                label + "the destination must clear the fixed deck before either car can move");
            recover(5);
            park(1);
            wrench(1, false, REVERSED);
            wrench(0, true, BLOCKED_WORKS);
            test.expect(paid(0) && paid(1) && !rail(0).coupled() && !rail(1).coupled()
                && rail(0).body() != null && rail(0).body().parts().size() == 2 && rail(1).heading() == SOUTH,
                label + "overlapping mounts refuse without reversing a frame or losing its cargo");
            recover(1);
            test.expect(WagonBody.attach(world, pos(0), true) == 2 && Bonds.release(world, deck) == 1,
                label + "return the intact overhang once");
            for (int i = 0; i <= 1; i++) test.place(column, y + 3, row(i), "air", UP);
        }

        private void refuse(int a, int b) {
            for (int d : new int[]{a, b}) {
                test.expect(CartWorks.couple(world, pos(d)) == NO_ROOM, label + "no connection from " + d);
                int line = rail(d).wagonLine();
                wrench(d, true, LINE);
                test.expect(rail(d).wagonLine() == line % Rail.LINES + 1 && !rail(d).coupled() && paid(d),
                    label + "a distant frame keeps its line control and load at " + d);
            }
        }

        private void unchanged() {
            test.expect(paid(0) && paid(2) && !rail(0).coupled() && !rail(2).coupled()
                && rail(0).heading() == NORTH && rail(2).heading() == SOUTH && rail(2).reversed()
                && rail(0).body() == null && rail(2).body() == null && rail(0).buddy() == 0 && rail(2).buddy() == 0
                && !rail(1).occupied() && rail(1).contents().isEmpty(),
                label + "the failed lift leaves both facing cars independent and stationary");
            for (int d = 0; d <= 2; d++) {
                test.expect(RailCouplers.entities(world, column, y + 2, row(d)).isEmpty(),
                    label + "no latch or lingering contact across the gap at " + d);
            }
        }

        /** A glued part at rail height fails after aligning the second frame and reserving the gap. */
        private void rollback() {
            unchanged();
            long start = offset(pos(0), UP), end = offset(pos(2), UP);
            long sideBlock = offset(start, EAST), low = offset(sideBlock, DOWN);
            for (int i = 0; i <= 2; i++) test.place(column, y + 3, row(i), STONE, UP);
            test.place(column + 1, y + 3, row(0), STONE, UP);
            test.place(column + 1, y + 2, row(0), STONE, UP);
            test.expect(Bonds.join(world, start, end) == 2 && Bonds.join(world, start, sideBlock) == 1
                && Bonds.join(world, sideBlock, low) == 1 && WagonBody.attach(world, pos(0), false) == -3,
                label + "reject the low block after a provisional structural join");
            unchanged();
            test.expect(Bonds.release(world, start) == 4, label + "the refused deck retains all four bonds");
            for (int i = 0; i <= 2; i++) test.place(column, y + 3, row(i), "air", UP);
            test.place(column + 1, y + 3, row(0), "air", UP);
            test.place(column + 1, y + 2, row(0), "air", UP);
        }

        private void prepare() {
            park(distance);
            park(outer);
            if (span == 1) wrench(distance, true, COUPLED);
            for (int d = distance; d <= outer; d++) {
                for (int a = column; a <= column + 1; a++) test.place(a, y + 3, row(d), STONE, UP);
            }
            test.expect(Bonds.join(world, offset(pos(distance), UP), offset(pos(outer), 1, 1, 0)) == 3 * span + 1
                && WagonBody.attach(world, pos(distance), false) == 2 * (span + 1),
                label + "lift a two-wide deck across both loaded frames");
            if (side < 0) wrench(distance, false, REVERSED);
            park(0);
            if (bystander != 0) park(bystander);
            if (distance == 5) {
                long start = offset(pos(0), UP);
                for (int a = column - 1; a <= column; a++) test.place(a, y + 3, row(0), STONE, UP);
                test.expect(Bonds.join(world, start, offset(start, WEST)) == 1 && WagonBody.attach(world, pos(0), false) == 2,
                    label + "place a separate deck on the selected frame");
            }
        }

        private void stationary() {
            test.expect(paid(0) && !rail(0).coupled() && rail(0).heading() == NORTH
                && paid(distance) && paid(outer) && rail(distance).heading() == (side > 0 ? NORTH : SOUTH)
                && rail(distance).index() == 0 && rail(outer).index() == span
                && rail(distance).buddy() == span && rail(outer).buddy() == -span
                && rail(distance).body() != null && rail(distance).body().parts().size() == 2 * (span + 1)
                && !drawing(), label + "refusal keeps the stationary frame and original facing, pivots and freight");
            for (int i = 1; i < distance; i++) test.expect(!rail(i).occupied(), label + "no reservation at " + i);
        }

        private void blocked() {
            use(outer, null, false, RELEASED);
            wrench(0, true, BUSY);
            test.expect(paid(0) && !rail(0).coupled() && !rail(distance).parked() && !rail(outer).parked(),
                label + "a released pair cannot be braked or pulled by another frame");
            use(outer, null, false, PARKED);
            stationary();
            if (distance == 1) return;

            // At four and five cells this obstruction touches only the swept side of the deck.
            int obstacle = row(distance - 1);
            test.place(column + 1, y + 3, obstacle, STONE, UP);
            wrench(0, true, BLOCKED_WORKS);
            stationary();
            test.expect(STONE.equals(Blocks.type(world, column + 1, y + 3, obstacle).getId()),
                label + "the failed pull leaves the obstruction untouched");
            test.place(column + 1, y + 3, obstacle, "air", UP);
        }

        private void connect() {
            stationary();
            props = WagonDisplays.bodyEntities(world, column, y + 2, row(distance));
            origin = props.stream().map(p -> new Vector3d(position(p))).toList();
            test.expect(props.size() == 2 * (span + 1), label + "one display for every original deck block");
            if (distance == 5) {
                fixed = WagonDisplays.bodyEntities(world, column, y + 2, row(0));
                fixedOrigin = fixed.stream().map(p -> new Vector3d(position(p))).toList();
                test.expect(fixed.size() == 2, label + "both selected deck displays exist before the pull");
            }
            if (side > 0) wrench(0, true, COUPLED);
            else test.expect(CartWorks.couple(world, pos(0)) == COUPLED, label + "pull from the opposite end");
            checkProgress(0);
            joined();
        }

        private boolean drawing() {
            long[] pairs = CouplerTakeup.pairs(world);
            for (int i = 0; i < pairs.length; i += 2) {
                if (pairs[i] == pos(0) && pairs[i + 1] == pos(1)) return true;
            }
            return false;
        }

        private double fraction(int elapsed) {
            if (duration == 0) return 1;
            double t = Math.clamp(elapsed, 0, duration) / (double) duration;
            return t * t * (3 - 2 * t);
        }

        private void checkProgress(int elapsed) {
            double expected = fraction(elapsed);
            test.expect(drawing() == (elapsed < duration)
                && Math.abs(CouplerTakeup.progress(world, pos(0)) - expected) < 1e-6
                && Math.abs(CouplerTakeup.progress(world, pos(1)) - expected) < 1e-6,
                label + "both hooks share the " + duration + " tick approach at tick " + elapsed);
        }

        private void joined() {
            test.expect(paid(0) && paid(1, distance) && paid(1 + span, outer)
                && rail(1).body() != null && rail(1).body().parts().size() == 2 * (span + 1)
                && (bystander == 0 || paid(bystander) && !rail(bystander).coupled()),
                label + "only the nearer pair moves and the selected frame stays fixed");
            for (int d = 0; d <= outer; d++) {
                Rail car = rail(d);
                var copy = Rail.CODEC.decode(Rail.CODEC.encode(car, new ExtraInfo()), new ExtraInfo());
                if (d > 1 + span) {
                    test.expect(!car.occupied() && !copy.occupied(), label + "release the old cell " + d);
                    continue;
                }
                int buddy = d == 1 ? side * span : d == 1 + span ? -side * span : 0;
                boolean spacer = d > 1 && d < 1 + span;
                test.expect(car.parked() && car.phase() == 0 && car.heading() == NORTH && car.coupled()
                    && car.length() == span + 2 && car.index() == (side > 0 ? d : span + 1 - d)
                    && car.buddy() == buddy && car.spacer() == spacer && (!spacer || car.contents().isEmpty())
                    && RailOrders.bodyCoupled(car) == (buddy != 0 && span == 1)
                    && copy.parked() && copy.coupled() && copy.phase() == 0 && copy.heading() == NORTH
                    && copy.index() == car.index() && copy.length() == car.length() && copy.buddy() == buddy
                    && copy.contents().equals(car.contents()), label + "save the final adjacent formation at " + d);
            }
        }

        private Vector3d position(Ref<EntityStore> part) {
            return part.getStore().getComponent(part, TransformComponent.getComponentType()).getPosition();
        }

        private void displays(int elapsed) {
            if (distance == 5) {
                test.expect(fixed.equals(WagonDisplays.bodyEntities(world, column, y + 2, row(0)))
                    && fixedOrigin.equals(fixed.stream().map(this::position).toList()),
                    label + "the selected deck does not move at tick " + elapsed);
            }
            // The world display pass can precede the test by one tick.
            double travel = distance - 1;
            double low = travel * fraction(elapsed - 1), high = travel * fraction(elapsed);
            if (!test.expect(!props.isEmpty() && props.equals(WagonDisplays.bodyEntities(world, column, y + 2, row(1))),
                    label + "the carriage keeps the original displays")) return;
            double shift = side * (origin.getFirst().z - position(props.getFirst()).z);
            test.expect(shift >= low - 1e-5 && shift <= high + 1e-5,
                label + "deck travel at tick " + elapsed + " is " + shift + " cells");
            for (int i = 0; i < props.size(); i++) {
                var expected = new Vector3d(origin.get(i)).add(0, 0, -side * shift);
                test.expect(position(props.get(i)).equals(expected, 1e-5),
                    label + "deck part " + i + " translates rigidly at tick " + elapsed);
            }
        }

        private void moving(int elapsed) {
            checkProgress(elapsed);
            displays(elapsed);
            if (elapsed == duration / 2) {
                joined();
                test.expect(!RailCouplers.entities(world, column, y + 2, row(0)).isEmpty(),
                    label + "the approaching hook has live contacts before the frames meet");
            }
            wrench(0, false, BUSY);
            use(1, null, false, BUSY);
            var extra = marked(bogie, outer + 1);
            for (int d = span + 2; d <= outer; d++) {
                test.expect(extra.equals(use(d, extra, true, BUSY)), label + "reserve swept rail " + d);
            }
            test.expect(ItemStack.isEmpty(use(1 + span, null, true, BUSY))
                && WagonBody.attach(world, pos(1), true) < 0, label + "lock swept cells, loads and deck while moving");
        }

        private void split() {
            checkProgress(50);
            displays(50);
            joined();
            for (int d = 0; d <= 1; d++) {
                test.expect(!RailCouplers.entities(world, column, y + 2, row(d)).isEmpty(),
                    label + "the closed adjacent latch has live contacts at " + d);
            }
            int first = side > 0 ? 0 : 1;
            test.expect(RailOrders.wrench(world, column, y + 2, row(first), true, true) == UNLINKED
                && !rail(0).coupled() && rail(1).length() == span + 1 && rail(1 + span).length() == span + 1,
                label + "a direct cut leaves the moved carriage intact");
            if (span > 1) wrench(2, true, BODY);
            test.expect(WagonBody.attach(world, pos(1), true) == 2 * (span + 1)
                && Bonds.release(world, offset(pos(1), UP)) == 3 * span + 1,
                label + "set down the moved deck with all its original bonds");
            for (int d = 1; d <= 1 + span; d++) for (int a = column; a <= column + 1; a++) {
                test.expect(STONE.equals(Blocks.type(world, a, y + 3, row(d)).getId()), label + "restore shifted deck");
                test.place(a, y + 3, row(d), "air", UP);
            }
            if (span == 1) {
                test.expect(RailOrders.wrench(world, column, y + 2, row(first + 1), true, true) == UNLINKED,
                    label + "the original adjacent drawbar still splits independently");
            } else {
                test.expect(!rail(1).coupled() && !rail(2).occupied() && !rail(3).coupled(),
                    label + "removing a long deck releases both pivots and its spacer");
            }
            if (distance == 5) {
                test.expect(WagonBody.attach(world, pos(0), true) == 2 && Bonds.release(world, offset(pos(0), UP)) == 1,
                    label + "the stationary deck returns at its own pivot");
                for (int a = column - 1; a <= column; a++) test.place(a, y + 3, row(0), "air", UP);
            }
            recover(0);
            recover(1, distance);
            recover(1 + span, outer);
            if (bystander != 0) recover(bystander);
            // Every swept rail, including one skipped by a short carriage, is usable once the hook closes.
            for (int d = span + 2; d <= outer; d++) {
                park(d);
                recover(d);
            }
        }
    }
}
