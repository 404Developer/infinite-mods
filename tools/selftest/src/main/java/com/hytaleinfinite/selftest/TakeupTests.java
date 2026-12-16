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
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** A parked bogie pulls a loaded pair forward or backward. Only the far pair can move. */
record TakeupTests(SelfTest test, World world, int x, int y, int z) {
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
            "pulls, refusals and splits leave no extra frames, cargo or deck blocks"));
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
        private final int gauge, side, column, reach, mate, outer;
        private final String label;
        private List<Ref<EntityStore>> props = List.of();
        private double lastTravel;

        Lane(int gauge, int side) {
            this.gauge = gauge;
            this.side = side;
            column = x + 5 + 10 * gauge;
            reach = gauge == Rail.COMPACT ? 2 : 4;
            mate = reach + 1;
            outer = mate + 2;
            label = "gauge " + gauge + (side == 1 ? " forward pull · " : " backward pull · ");
        }

        void schedule(int start) {
            test.step(start, this::prepare);
            test.step(start + 4, this::refuse);
            test.step(start + 8, this::pull);
            for (int elapsed : new int[]{4, 7, 11}) test.step(start + 8 + elapsed, () -> moving(elapsed));
            test.step(start + 25, this::finish);
        }

        // Distances are measured from the selected fixed frame, in either direction along the siding.
        private int row(int distance) { return z + 15 + side * distance; }
        private long pos(int distance) { return pack(column, y + 2, row(distance)); }
        private Rail rail(int distance) { return Rail.at(world, column, y + 2, row(distance)); }

        private void build() {
            for (int d = -10; d <= 10; d++) {
                String track = Railways.track(gauge).get(Math.abs(d) == mate ? Rail.POWERED : Rail.STRAIGHT);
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
                .withMetadata("HookLot", Codec.INTEGER, 100 * gauge + row(origin));
        }

        private boolean paid(int d, int origin) {
            Rail car = rail(d);
            return car.parked() && car.phase() == 0 && car.gauge() == gauge
                && marked(CartWorks.BOGIE, origin).equals(car.frame()) && marked(IRON, origin).equals(car.cargo());
        }

        private void park(int d) {
            test.expect(ItemStack.isEmpty(use(d, marked(CartWorks.BOGIE, d), true, PARKED))
                && ItemStack.isEmpty(use(d, marked(IRON, d), false, LOADED)) && paid(d, d),
                label + "park and load a marked bogie at " + d);
        }

        private void recover(int d, int origin) {
            test.expect(marked(IRON, origin).equals(use(d, null, true, COLLECTED))
                && marked(CartWorks.BOGIE, origin).equals(use(d, null, true, RECOVERED)) && !rail(d).occupied(),
                label + "recover exact freight and bogie from " + origin + " at " + d);
        }

        private void beyondReach() {
            int far = reach + 2;
            park(0);
            park(far);
            wrench(0, true, LINE);
            wrench(far, true, LINE);
            test.expect(paid(0, 0) && paid(far, far) && !rail(0).coupled() && !rail(far).coupled(),
                label + "a second extra cell is out of reach from either end");
            for (int i = 1; i < far; i++) test.expect(!rail(i).occupied(), label + "no distant reservation " + i);
            recover(far, far);
            recover(0, 0);
        }

        private void prepare() {
            park(mate);
            park(outer);
            wrench(mate, true, COUPLED);
            park(0);
            test.place(column, y + 3, row(mate), STONE, UP);
            test.place(column + 1, y + 3, row(mate), STONE, UP);
            long deck = offset(pos(mate), UP);
            test.expect(Bonds.join(world, deck, offset(deck, EAST)) == 1 && WagonBody.attach(world, pos(mate), false) == 2,
                label + "lift a side extension on the approaching bogie");
            if (side < 0) wrench(mate, false, REVERSED);
        }

        private void refuse() {
            wrench(0, true, BLOCKED_WORKS);
            test.expect(rail(mate).kind() == Rail.POWERED && !rail(mate).mode() && !rail(0).coupled()
                && !rail(reach).occupied() && paid(0, 0) && paid(mate, mate) && paid(outer, outer),
                label + "the hook cannot pull a parked train off an unpowered brake rail");
            use(outer, null, false, RELEASED);
            wrench(0, true, BUSY);
            test.expect(!rail(mate).parked() && !rail(outer).parked() && rail(0).parked(),
                label + "an unbraked pair cannot be pulled or silently braked");
            use(mate, null, false, POWER);
            use(mate, null, false, PARKED);
            // Block just the projecting part, leaving the rails and all three chassis clear.
            test.place(column + 1, y + 3, row(reach), STONE, UP);
            wrench(0, true, BLOCKED_WORKS);
            test.expect(!rail(0).coupled() && paid(0, 0) && paid(mate, mate) && paid(outer, outer)
                && rail(mate).heading() == (side > 0 ? NORTH : SOUTH) && rail(mate).index() == 0
                && rail(outer).index() == 2 && rail(mate + 1).spacer() && rail(mate).body() != null
                && STONE.equals(Blocks.type(world, column + 1, y + 3, row(reach)).getId()),
                label + "blocked sweep restores orientation, body, original joint and loads");
            for (int i = 1; i <= reach; i++) test.expect(!rail(i).occupied(), label + "no failed pull spacer " + i);
            test.place(column + 1, y + 3, row(reach), "air", UP);
        }

        private void pull() {
            props = WagonDisplays.bodyEntities(world, column, y + 2, row(mate));
            test.expect(props.size() == 2 && props.stream().allMatch(p -> Math.abs(travel(p)) < 1e-5),
                label + "the deck waits for an explicit retry at its original position");
            wrench(0, true, COUPLED);
            joined();
            wrench(0, false, BUSY);
            use(reach, null, false, BUSY);
        }

        private void joined() {
            test.expect(paid(0, 0) && paid(reach, mate) && paid(outer - 1, outer) && !rail(outer).occupied()
                && rail(reach).body() != null && rail(reach).body().parts().size() == 2,
                label + "one cell of slack closed with the near frame fixed and the whole pair shifted");
            for (int i = 0; i < outer; i++) {
                Rail r = rail(i);
                boolean gap = i != 0 && i != reach && i != outer - 1;
                test.expect(r.parked() && r.coupled() && r.phase() == 0 && r.heading() == NORTH
                    && r.length() == outer && r.index() == (side > 0 ? i : outer - 1 - i)
                    && r.spacer() == gap && (!gap || r.contents().isEmpty()),
                    label + "joined order and empty spacers at " + i);
            }
        }

        private double travel(Ref<EntityStore> part) {
            if (!part.isValid()) return Double.NaN;
            var transform = part.getStore().getComponent(part, TransformComponent.getComponentType());
            return transform == null ? Double.NaN : side * (row(mate) + .5 - transform.getPosition().z);
        }

        private void moving(int elapsed) {
            joined();
            if (elapsed == 7) saved();
            double distance = props.isEmpty() ? Double.NaN : travel(props.getFirst());
            // The display pass may precede the test step by one tick. Half of the 14-tick pull
            // must still put both blocks near the middle, independent of the stored rail cells.
            test.expect(props.equals(WagonDisplays.bodyEntities(world, column, y + 2, row(reach)))
                && props.size() == 2 && distance > lastTravel && distance < 1
                && (elapsed != 7 || Math.abs(distance - .5) < .12)
                && Math.abs(distance - travel(props.getLast())) < 1e-5,
                label + "both deck displays advance together at tick " + elapsed + " · " + distance);
            lastTravel = distance;
            wrench(1, true, BUSY);
            test.expect(ItemStack.isEmpty(use(outer - 1, null, true, BUSY))
                && WagonBody.attach(world, pos(reach), true) < 0,
                label + "no unloading or disassembly during the slide");
            var extra = marked(CartWorks.BOGIE, outer + 1);
            test.expect(extra.equals(use(outer, extra, true, BUSY)), label + "vacated end remains reserved during travel");
        }

        /** Saving while the hook moves must already describe one parked train at its final position. */
        private void saved() {
            for (int i = 0; i <= outer; i++) {
                var r = rail(i);
                var copy = Rail.CODEC.decode(Rail.CODEC.encode(r, new ExtraInfo()), new ExtraInfo());
                test.expect(copy.gauge() == gauge && copy.contents().equals(r.contents())
                    && (i == outer ? !copy.occupied() : copy.parked() && copy.coupled() && copy.phase() == 0
                        && copy.length() == outer && copy.index() == r.index() && copy.spacer() == r.spacer()),
                    label + "save the final rail and its exact contents mid-pull at " + i);
            }
        }

        private void finish() {
            joined();
            test.expect(props.size() == 2 && props.stream().allMatch(p -> Math.abs(travel(p) - 1) < 1e-5),
                label + "the deck comes to rest exactly one cell closer");
            wrench(1, true, UNLINKED);
            test.expect(!rail(0).coupled() && rail(reach).length() == 3 && rail(reach + 1).spacer()
                && rail(outer - 1).length() == 3, label + "cut only the new link");
            for (int i = 1; i < reach; i++) test.expect(!rail(i).occupied(), label + "release new gap " + i);
            wrench(reach + 1, true, UNLINKED);
            test.expect(!rail(reach).coupled() && !rail(outer - 1).coupled() && !rail(reach + 1).occupied(),
                label + "the translated joint still splits independently");
            test.expect(WagonBody.attach(world, pos(reach), true) == 2 && Bonds.release(world, offset(pos(reach), UP)) == 1,
                label + "restore one bonded deck over the shifted pivot");
            for (int a = column; a <= column + 1; a++) {
                test.expect(STONE.equals(Blocks.type(world, a, y + 3, row(reach)).getId())
                    && Blocks.type(world, a, y + 3, row(mate)) == BlockType.EMPTY,
                    label + "the original deck cell stays empty");
                test.place(a, y + 3, row(reach), "air", UP);
            }
            recover(0, 0);
            recover(reach, mate);
            recover(outer - 1, outer);
            park(outer);
            recover(outer, outer);
        }
    }
}
