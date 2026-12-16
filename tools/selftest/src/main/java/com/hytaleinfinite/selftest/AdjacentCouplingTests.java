package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailCouplers;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Only neighbouring paid frames can latch. A failed join cannot move a car or reserve track. */
record AdjacentCouplingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone", IRON = "Ingredient_Bar_Iron";

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::sweep);
        for (int gauge = Rail.COMPACT; gauge <= Rail.WIDE; gauge++) {
            var forward = new Lane(gauge, 1);
            test.step(6 + gauge, forward::build);
            test.step(12 + gauge, forward::beyondReach);
            forward.schedule(20);
            new Lane(gauge, -1).schedule(56);
        }
        test.step(90, () -> test.expect(Containers.stacks(sweep()).stream()
            .noneMatch(s -> CartWorks.BOGIE.equals(s.getItemId()) || IRON.equals(s.getItemId()) || STONE.equals(s.getItemId())),
            "joins, refusals and splits leave no extra frames, cargo or deck blocks"));
        test.step(92, this::clear);
        test.step(97, this::sweep);
        return 99;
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
        private final int gauge, side, column;
        private final String label;

        Lane(int gauge, int side) {
            this.gauge = gauge;
            this.side = side;
            column = x + 5 + 10 * gauge;
            label = "gauge " + gauge + (side == 1 ? " south joint · " : " north joint · ");
        }

        void schedule(int start) {
            test.step(start, this::gap);
            test.step(start + 4, this::unchanged);
            test.step(start + 8, this::rollback);
            test.step(start + 16, this::connect);
            test.step(start + 32, this::split);
        }

        // Distances are measured from the selected fixed frame, in either direction along the siding.
        private int row(int distance) { return z + 15 + side * distance; }
        private long pos(int distance) { return pack(column, y + 2, row(distance)); }
        private Rail rail(int distance) { return Rail.at(world, column, y + 2, row(distance)); }

        private void build() {
            for (int d = -10; d <= 10; d++) {
                String track = Railways.track(gauge).get(Rail.STRAIGHT);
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
            return new ItemStack(id, IRON.equals(id) ? origin + 1 : 1)
                .withMetadata("CouplingLot", Codec.INTEGER, 100 * gauge + row(origin));
        }

        private boolean paid(int d) {
            Rail car = rail(d);
            return car.parked() && car.phase() == 0 && car.gauge() == gauge
                && marked(CartWorks.BOGIE, d).equals(car.frame()) && marked(IRON, d).equals(car.cargo());
        }

        private void park(int d) {
            test.expect(ItemStack.isEmpty(use(d, marked(CartWorks.BOGIE, d), true, PARKED))
                && ItemStack.isEmpty(use(d, marked(IRON, d), false, LOADED)) && paid(d),
                label + "park and load a marked bogie at " + d);
        }

        private void recover(int d) {
            test.expect(marked(IRON, d).equals(use(d, null, true, COLLECTED))
                && marked(CartWorks.BOGIE, d).equals(use(d, null, true, RECOVERED)) && !rail(d).occupied(),
                label + "recover exact freight and bogie at " + d);
        }

        private void beyondReach() {
            test.expect(CartWorks.couplingRange(gauge) == 1, label + "drawbars reach only the next rail");
            park(0);
            for (int far : new int[]{3, 4, 5, 9}) {
                park(far);
                refuse(0, far);
                for (int i = 1; i < far; i++) test.expect(!rail(i).occupied(), label + "free intervening rail " + i);
                recover(far);
            }
            overhang();
            recover(0);
        }

        private void overhang() {
            long deck = offset(pos(0), UP);
            for (int i = 0; i <= 1; i++) test.place(column, y + 3, row(i), STONE, UP);
            test.expect(Bonds.join(world, deck, offset(pos(1), UP)) == 1 && WagonBody.attach(world, pos(0), false) == 2,
                label + "lift a body projecting over the adjacent empty rail");
            var extra = marked(CartWorks.BOGIE, 1);
            test.expect(extra.equals(use(0, extra, false, NO_ROOM)) && !rail(1).occupied(),
                label + "a held extension cannot consume a frame under the overhang");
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

        private void gap() {
            park(0);
            park(2);
            wrench(2, false, REVERSED);
            refuse(0, 2);
            unchanged();
        }

        private void unchanged() {
            test.expect(paid(0) && paid(2) && !rail(0).coupled() && !rail(2).coupled()
                && rail(0).heading() == NORTH && rail(2).heading() == SOUTH && rail(2).reversed()
                && rail(0).body() == null && rail(2).body() == null && rail(0).buddy() == 0 && rail(2).buddy() == 0
                && !rail(1).occupied() && rail(1).contents().isEmpty(),
                label + "one empty rail keeps both facing cars independent and stationary");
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

        private void connect() {
            unchanged();
            // One additional paid frame fills the gap. The selected pair initially faces south.
            park(1);
            wrench(2, true, COUPLED);
            use(2, null, false, RELEASED);
            wrench(0, true, BUSY);
            test.expect(paid(0) && !rail(0).coupled() && !rail(1).parked() && !rail(2).parked()
                && rail(1).heading() == SOUTH && rail(2).heading() == SOUTH && rail(1).length() == 2,
                label + "a released pair cannot be coupled, braked or reversed by its neighbour");
            use(1, null, false, PARKED);
            test.expect(CartWorks.couple(world, pos(0)) == COUPLED, label + "adjacent pairs can align and latch");
            joined();
        }

        private void joined() {
            for (int d = 0; d <= 2; d++) {
                Rail car = rail(d);
                var copy = Rail.CODEC.decode(Rail.CODEC.encode(car, new ExtraInfo()), new ExtraInfo());
                test.expect(paid(d) && car.heading() == NORTH && !car.spacer() && car.coupled()
                    && car.length() == 3 && car.index() == (side > 0 ? d : 2 - d) && car.buddy() == 0
                    && copy.parked() && copy.coupled() && copy.phase() == 0 && copy.heading() == NORTH
                    && copy.index() == car.index() && copy.length() == 3 && copy.contents().equals(car.contents()),
                    label + "the three saved frames stay in their paid cells at " + d);
            }
        }

        private void split() {
            joined();
            for (int d = 0; d <= 2; d++) {
                test.expect(!RailCouplers.entities(world, column, y + 2, row(d)).isEmpty(),
                    label + "adjacent latch has live contacts at " + d);
            }
            int first = side > 0 ? 0 : 1;
            test.expect(RailOrders.wrench(world, column, y + 2, row(first), true, true) == UNLINKED
                && !rail(0).coupled() && rail(1).length() == 2 && rail(2).length() == 2,
                label + "a direct cut leaves only the original pair");
            test.expect(RailOrders.wrench(world, column, y + 2, row(first + 1), true, true) == UNLINKED,
                label + "the original joint splits independently");
            for (int d = 0; d <= 2; d++) {
                test.expect(paid(d) && !rail(d).coupled() && rail(d).length() == 1,
                    label + "no movement or unpaid wagon at " + d);
                recover(d);
            }
        }
    }
}
