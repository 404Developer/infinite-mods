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
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Each gauge has one matching siding and two joints to the other gauges, tested in both directions. */
final class GaugeCouplingTests {
    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    GaugeCouplingTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 2;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::sweep);
        for (int i = Rail.COMPACT; i <= Rail.WIDE; i++) {
            int gauge = i;
            test.step(5 + i, () -> build(gauge));
            test.step(12 + i, () -> couple(gauge));
            test.step(16 + i, () -> separate(gauge));
            test.step(28 + i, () -> sharedDeck(gauge));
            test.step(33 + i, () -> keepDrawbar(gauge));
            for (int j = 1; j <= 2; j++) {
                int row = j == 1 ? 14 : 23;
                int other = (gauge + j) % 3;
                test.step(20 + 2 * i + j, () -> reject(gauge, row, other));
                test.step(38 + 2 * i + j, () -> repair(gauge, row, other));
                test.step(85 + 2 * i + j, () -> arrived(gauge, row));
            }
        }
        test.step(94, () -> test.expect(Containers.stacks(sweep()).stream()
            .noneMatch(s -> CartWorks.BOGIE.equals(s.getItemId())), "gauge tests leave no loose duplicate bogies"));
        test.step(96, this::clear);
        test.step(101, this::sweep);
        return 103;
    }

    private int column(int gauge) { return x + 5 + 10 * gauge; }
    private Rail rail(int gauge, int row) { return Rail.at(world, column(gauge), y, z + row); }

    private void clear() {
        for (int gauge = Rail.COMPACT; gauge <= Rail.WIDE; gauge++) {
            for (int a = column(gauge) - 2; a <= column(gauge) + 2; a++) {
                for (int b = z + 1; b <= z + 28; b++) for (int h = y + 4; h >= y - 1; h--) {
                    if (Blocks.type(world, a, h, b) != BlockType.EMPTY) Blocks.place(world, a, h, b, "air", UP);
                    if (Fluids.fluid(world, a, h, b) != null) Fluids.set(world, a, h, b, null, 0);
                }
            }
        }
    }

    private SimpleItemContainer sweep() {
        var bin = new SimpleItemContainer((short) 96);
        DroppedItems.collect(world, new Vector3d(x + 1, y - 1, z), new Vector3d(x + 29, y + 5, z + 30),
            ContainerPort.of(bin));
        return bin;
    }

    private void build(int gauge) {
        // Leave one rail ahead of the outer frame at row 2 so it starts facing north.
        for (int row = 1; row <= 9; row++) track(gauge, row, gauge);
        for (int i = -2; i <= 3; i++) {
            track(gauge, 14 + i, i == 1 ? (gauge + 1) % 3 : gauge);
            track(gauge, 23 + i, i == 1 ? (gauge + 2) % 3 : gauge);
        }
    }

    private void track(int gauge, int row, int trackGauge) {
        if (Blocks.type(world, column(gauge), y - 1, z + row) == BlockType.EMPTY) {
            test.place(column(gauge), y - 1, z + row, "Rock_Stone", UP);
        }
        String id = Railways.track(trackGauge).get(Rail.STRAIGHT);
        test.expect(Blocks.place(world, column(gauge), y, z + row, id, RotationTuple.NONE),
            "lay gauge " + trackGauge + " in lane " + gauge + " at " + row);
    }

    private ItemStack use(int gauge, int row, ItemStack held, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (held != null) hand.setItemStackForSlot((short) 0, held);
        var actual = RailOrders.use(world, column(gauge), y, z + row, hand, (short) 0, crouch);
        test.expect(actual == expected, "gauge " + gauge + " action at " + row + " expected " + expected + " got " + actual);
        return hand.getItemStack((short) 0);
    }

    private void wrench(int gauge, int row, boolean crouch, RailOrders.Result expected) {
        var actual = RailOrders.wrench(world, column(gauge), y, z + row, crouch);
        test.expect(actual == expected, "gauge " + gauge + " wrench at " + row + " expected " + expected + " got " + actual);
    }

    private static ItemStack frame(int gauge, int row) {
        return new ItemStack(CartWorks.BOGIE, 1).withMetadata("GaugeFrame", Codec.INTEGER, gauge * 100 + row);
    }

    private void park(int gauge, int row) {
        test.expect(ItemStack.isEmpty(use(gauge, row, frame(gauge, row), true, PARKED))
            && frame(gauge, row).equals(rail(gauge, row).frame()), "pay one marked frame at " + gauge + "/" + row);
    }

    private void recover(int gauge, int row, int origin) {
        test.expect(frame(gauge, origin).equals(use(gauge, row, null, true, RECOVERED))
            && !rail(gauge, row).occupied(), "recover the original frame once at " + gauge + "/" + row);
    }

    // The tail stays at 7 so the next held bogie always extends to 8.
    private static int front(int gauge) { return gauge == Rail.COMPACT ? 5 : 3; }

    private void couple(int gauge) {
        int first = front(gauge);
        park(gauge, first);
        park(gauge, 7);
        wrench(gauge, first, true, COUPLED);
        test.expect(ItemStack.isEmpty(use(gauge, 7, frame(gauge, 8), false, COUPLED)),
            "attach a third bogie behind the reserved gap on gauge " + gauge);
        for (int row = first; row <= 8; row++) {
            Rail rail = rail(gauge, row);
            boolean gap = row > first && row < 7;
            var copy = Rail.CODEC.decode(Rail.CODEC.encode(rail, new ExtraInfo()), new ExtraInfo());
            test.expect(copy.gauge() == gauge && copy.coupled() && copy.parked() && copy.heading() == NORTH
                && copy.length() == 9 - first && copy.index() == row - first && copy.spacer() == gap
                && (gap ? copy.frame() == null : frame(gauge, row).equals(copy.frame())),
                "saved coupling preserves gauge, order, paid frames and gap at " + gauge + "/" + row);
        }
        wrench(gauge, first, false, REVERSED);
    }

    private void separate(int gauge) {
        int first = front(gauge);
        for (int row = first; row <= 8; row++) {
            Rail rail = rail(gauge, row);
            test.expect(rail.heading() == SOUTH && rail.index() == 8 - row && rail.length() == 9 - first,
                "reversed formation remains linked at " + gauge + "/" + row);
        }
        wrench(gauge, 6, true, UNLINKED);
        for (int row = first + 1; row < 7; row++) {
            test.expect(!rail(gauge, row).occupied(), "cut frees the gap at " + gauge + "/" + row);
        }
        test.expect(!rail(gauge, first).coupled() && rail(gauge, 7).length() == 2 && rail(gauge, 8).index() == 0,
            "cut keeps the other joint on gauge " + gauge);
        for (int row : new int[] {first, 7, 8}) recover(gauge, row, row);
    }

    private long pivot(int gauge, int row) {
        return pack(column(gauge), y, z + row);
    }

    /** The deck joins two separate trains. Each has an outside car that must remain attached. */
    private void sharedDeck(int gauge) {
        for (int row : new int[]{2, 3, 7, 9}) park(gauge, row);
        wrench(gauge, 2, true, COUPLED);
        wrench(gauge, 7, true, COUPLED);
        for (int row = 3; row <= 7; row++) test.place(column(gauge), y + 1, z + row, "Rock_Stone", UP);
        long a = pivot(gauge, 3), b = pivot(gauge, 7);
        test.expect(Bonds.join(world, offset(a, UP), offset(b, UP)) == 4
            && WagonBody.attach(world, a, false) == 5 && formation(gauge, false, false),
            "lift a deck between two parked pairs with only their outer joints explicit on gauge " + gauge);
        wrench(gauge, 3, false, REVERSED);
        test.expect(formation(gauge, true, false), "reversal keeps both external cars and no middle drawbar on gauge " + gauge);
        test.expect(WagonBody.attach(world, b, true) == 5 && divided(gauge),
            "reversed structural release separates just the deck and keeps both original pairs on gauge " + gauge);
    }

    private boolean formation(int gauge, boolean reversed, boolean drawbar) {
        for (int row = 2; row <= 9; row++) {
            Rail r = rail(gauge, row);
            boolean gap = row >= 4 && row <= 6 || row == 8;
            boolean pivot = row == 3 || row == 7;
            int buddy = row == 3 ? 4 : row == 7 ? -4 : 0;
            if (r.gauge() != gauge || !r.parked() || !r.coupled() || r.length() != 8 || r.spacer() != gap
                || r.index() != (reversed ? 9 - row : row - 2) || r.buddy() != (reversed ? -buddy : buddy)
                || r.heading() != (reversed ? SOUTH : NORTH) || RailOrders.bodyCoupled(r) != (drawbar && pivot)
                || !gap && !frame(gauge, row).equals(r.frame())
                || r.contents().size() != (gap ? 0 : row == 3 ? 6 : 1)) return false;
        }
        return true;
    }

    private boolean divided(int gauge) {
        for (int row = 2; row <= 9; row++) {
            Rail r = rail(gauge, row);
            if (row >= 4 && row <= 6) {
                if (r.occupied() || !r.contents().isEmpty()) return false;
            } else if (!r.coupled() || !r.parked() || r.buddy() != 0 || r.body() != null
                || r.heading() != SOUTH || r.index() != (row <= 3 ? 3 - row : 9 - row)
                || r.length() != (row <= 3 ? 2 : 3) || r.spacer() != (row == 8)
                || row != 8 && !frame(gauge, row).equals(r.frame())) return false;
        }
        return Bonds.group(world, offset(pivot(gauge, 3), UP)).length == 5;
    }

    private void keepDrawbar(int gauge) {
        long a = pivot(gauge, 3);
        test.expect(divided(gauge) && WagonBody.attach(world, a, false) == 5 && formation(gauge, true, false),
            "the reversed split trains reassemble without implicitly coupling on gauge " + gauge);
        wrench(gauge, 7, true, COUPLED);
        test.expect(formation(gauge, true, true) && WagonBody.attach(world, a, true) == 5
            && rail(gauge, 3).length() == 8 && rail(gauge, 7).length() == 8 && rail(gauge, 5).spacer()
            && rail(gauge, 3).buddy() == 0 && rail(gauge, 7).buddy() == 0,
            "an explicit middle drawbar keeps all four frames linked after set-down on gauge " + gauge);
        test.expect(RailOrders.wrench(world, column(gauge), y, z + 7, true, true) == UNLINKED && divided(gauge),
            "a direct drawbar cut leaves just the two outside pairs on gauge " + gauge);
        test.expect(Bonds.release(world, offset(a, UP)) == 4, "the five-block deck retains its four bonds on gauge " + gauge);
        for (int row = 3; row <= 7; row++) test.place(column(gauge), y + 1, z + row, "air", UP);
        for (int row : new int[]{2, 3, 7, 9}) recover(gauge, row, row);
    }

    private void reject(int gauge, int row, int other) {
        park(gauge, row);
        park(gauge, row + 3);
        var extra = frame(gauge, row - 1);
        var returned = use(gauge, row, extra, false, NO_ROOM);
        test.expect(extra.equals(returned), "held frame stays in hand from gauge " + gauge + " to " + other);
        // With no compatible neighbour the crouch wrench retains the single wagon line control.
        wrench(gauge, row, true, LINE);
        test.expect(rail(gauge, row + 1).gauge() == other && !rail(gauge, row + 1).occupied()
            && !rail(gauge, row + 2).occupied() && !rail(gauge, row).coupled() && !rail(gauge, row + 3).coupled(),
            "no drawbar spans a foreign rail from gauge " + gauge + " to " + other);
        refuseDeck(gauge, row, 3);
        park(gauge, row + 1);
        wrench(gauge, row, true, LINE);
        test.expect(!rail(gauge, row).coupled() && !rail(gauge, row + 1).coupled(),
            "adjacent bogies stay separate from gauge " + gauge + " to " + other);
        refuseDeck(gauge, row, 1);
        recover(gauge, row + 1, row + 1);
        recover(gauge, row + 3, row + 3);
        test.expect(ItemStack.isEmpty(use(gauge, row, returned, true, COUPLED)),
            "the rejected frame attaches at the matching end on gauge " + gauge);
        wrench(gauge, row, false, REVERSED);
        use(gauge, row, null, false, RELEASED);
    }

    private void refuseDeck(int gauge, int row, int span) {
        long pivot = pack(column(gauge), y, z + row);
        long start = offset(pivot, UP), end = offset(start, 0, 0, span);
        for (int i = 0; i <= span; i++) test.place(column(gauge), y + 1, z + row + i, "Rock_Stone", UP);
        test.expect(Bonds.join(world, start, end) == span && WagonBody.attach(world, pivot, false) == -4
            && rail(gauge, row).body() == null && !rail(gauge, row).coupled() && !rail(gauge, row + span).coupled(),
            "refuse a shared carriage across a gauge change at " + gauge + "/" + row + " span " + span);
        test.expect(Bonds.release(world, start) == span, "refused carriage keeps all " + span + " glued joints");
        for (int i = 0; i <= span; i++) test.place(column(gauge), y + 1, z + row + i, "air", UP);
    }

    private void repair(int gauge, int row, int other) {
        Rail head = rail(gauge, row), rear = rail(gauge, row - 1), boundary = rail(gauge, row + 1);
        test.expect(head.heading() == SOUTH && !head.parked() && head.length() == 2 && head.index() == 0
            && rear.index() == 1 && head.phase() == 0 && rear.phase() == 0 && !boundary.occupied()
            && frame(gauge, row).equals(head.frame()) && frame(gauge, row - 1).equals(rear.frame()),
            "moving pair holds at the joint from gauge " + gauge + " to " + other);
        test.place(column(gauge), y, z + row + 1, "air", UP);
        track(gauge, row + 1, gauge);
    }

    private void arrived(int gauge, int row) {
        Rail head = rail(gauge, row + 3), rear = rail(gauge, row + 2);
        test.expect(head.index() == 0 && rear.index() == 1 && head.length() == 2 && rear.length() == 2
            && head.phase() == 0 && rear.phase() == 0 && !rail(gauge, row + 1).occupied(),
            "the coupled train resumes after replacing only the foreign rail at " + gauge + "/" + row);
        use(gauge, row + 3, null, false, PARKED);
        recover(gauge, row + 3, row);
        recover(gauge, row + 2, row - 1);
    }
}
