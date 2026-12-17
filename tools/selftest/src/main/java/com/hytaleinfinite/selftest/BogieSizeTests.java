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
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.CouplerTakeup;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailCouplers;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.WagonDisplays;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.NORTH;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** Each siding follows the same two paid frames from placement through a pull, travel and separation. */
record BogieSizeTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<String> PREFIX = List.of("Kinetic_", "Kinetic_Standard_", "Kinetic_Wide_");

    int schedule() {
        test.step(0, this::clear);
        test.step(4, this::sweep);
        for (int gauge = Rail.COMPACT; gauge <= Rail.WIDE; gauge++) {
            var lane = new Lane(gauge);
            test.step(6 + gauge, lane::build);
            test.step(11 + gauge, lane::wrongGauge);
            if (gauge == Rail.COMPACT) {
                lane.run(16, false, false, false);
            } else {
                lane.run(16, true, false, false);
                lane.run(110, false, true, false);
                lane.run(204, true, true, false);
                lane.run(298, false, false, false);
                lane.run(392, true, true, true);
            }
        }
        test.step(484, () -> test.expect(Containers.stacks(sweep()).stream()
            .noneMatch(stack -> stack.getItemId().contains("Bogie")), "no spare bogies or display parts dropped"));
        test.step(486, this::clear);
        test.step(491, this::sweep);
        return 493;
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
        private final int gauge, column;
        private final String prefix;
        private String label;

        Lane(int gauge) {
            this.gauge = gauge;
            column = x + 5 + 10 * gauge;
            prefix = PREFIX.get(gauge);
            label = "bogie gauge " + gauge + " · ";
        }

        private int row(int d) { return z + 15 + d; }
        private long pos(int d) { return pack(column, y + 2, row(d)); }
        private Rail rail(int d) { return Rail.at(world, column, y + 2, row(d)); }

        private void build() {
            for (int d = -10; d <= 10; d++) {
                test.place(column, y + 1, row(d), "Rock_Stone", UP);
                test.expect(Blocks.place(world, column, y + 2, row(d), Railways.track(gauge).get(Rail.STRAIGHT),
                    RotationTuple.NONE), label + "lay track " + d);
            }
        }

        private ItemStack marked(boolean large, int lot) {
            return new ItemStack(CartWorks.bogie(gauge, large), 1).withMetadata("BogieLot", Codec.INTEGER, lot);
        }

        private ItemStack use(int d, ItemStack held, boolean crouch, RailOrders.Result expected) {
            var hand = new SimpleItemContainer((short) 1);
            if (held != null) hand.setItemStackForSlot((short) 0, held);
            var result = RailOrders.use(world, column, y + 2, row(d), hand, (short) 0, crouch);
            test.expect(result == expected, label + "use " + d + " expected " + expected + " got " + result);
            return hand.getItemStack((short) 0);
        }

        private void wrongGauge() {
            test.expect(CartWorks.bogie(gauge).equals(prefix + "Train_Bogie")
                && CartWorks.bogie(gauge, false).equals(CartWorks.bogie(gauge))
                && CartWorks.bogie(gauge, true).equals(prefix + (gauge == Rail.COMPACT ? "Train" : "Long") + "_Bogie"),
                label + "correct short and long item ids");
            for (int other = Rail.COMPACT; other <= Rail.WIDE; other++) {
                if (other == gauge) continue;
                for (boolean large : new boolean[]{false, true}) {
                    if (large && other == Rail.COMPACT) continue;
                    var foreign = new ItemStack(CartWorks.bogie(other, large), 1)
                        .withMetadata("BogieLot", Codec.INTEGER, 91 + other);
                    test.expect(foreign.equals(use(0, foreign, large, NO_ROOM)) && !rail(0).occupied(),
                        label + "reject " + foreign.getItemId() + " without taking payment");
                }
            }
        }

        private void visible(int d, ItemStack frame) {
            String wheel = prefix + (frame.getItemId().endsWith("_Long_Bogie") ? "Long_" : "") + "Bogie_Wheel";
            var expected = List.of(frame.getItemId() + "_Frame", wheel, wheel);
            var shown = WagonDisplays.shown(world, column, y + 2, row(d)).stream().map(ItemStack::getItemId).toList();
            test.expect(expected.equals(shown), label + "display " + d + " expected " + expected + " got " + shown);
        }

        // Old saves used one item id and stored the wheel size separately on the wagon.
        private void legacy(int d, ItemStack frame, int lot) {
            var data = Rail.CODEC.encode(rail(d), new ExtraInfo()).asDocument();
            if (!test.expect(data.containsKey("Wagon"), label + "saved a wagon at " + d)) return;
            var original = new ItemStack(CartWorks.BOGIE, 1).withMetadata("BogieLot", Codec.INTEGER, lot);
            var wagon = data.getDocument("Wagon");
            wagon.put("Frame", ItemStack.CODEC.encode(original, new ExtraInfo()));
            if (frame.getItemId().endsWith("_Long_Bogie")) {
                wagon.put("LongWheels", Codec.BOOLEAN.encode(true, new ExtraInfo()));
            } else {
                wagon.remove("LongWheels");
            }
            Rail restored = Rail.CODEC.decode(data, new ExtraInfo());
            test.expect(restored.gauge() == gauge && restored.contents().equals(List.of(frame)),
                label + "restore gauge, size and original metadata from a legacy save at " + d);
        }

        private void saved(int d, ItemStack frame, int index, int length) {
            var live = rail(d);
            var copy = Rail.CODEC.decode(Rail.CODEC.encode(live, new ExtraInfo()), new ExtraInfo());
            for (Rail car : List.of(live, copy)) {
                boolean manifest = frame == null ? car.spacer() && car.frame() == null && car.contents().isEmpty()
                    : !car.spacer() && frame.equals(car.frame()) && car.contents().equals(List.of(frame));
                test.expect(manifest && car.gauge() == gauge && car.heading() == NORTH && car.parked()
                    && car.phase() == 0 && car.index() == index && car.length() == length
                    && car.coupled() == (length > 1) && car.buddy() == 0,
                    label + (car == live ? "live" : "saved") + " frame or reservation at " + d);
            }
            if (frame != null) visible(d, frame);
        }

        private void coupled(int head, int gap, ItemStack front, ItemStack rear) {
            for (int d = head; d <= head + gap; d++) {
                saved(d, d == head ? front : d == head + gap ? rear : null, d - head, gap + 1);
                test.expect(!RailCouplers.entities(world, column, y + 2, row(d)).isEmpty(),
                    label + "drawbar reachable from cell " + d);
            }
            for (int d = head + gap + 1; d <= 5; d++) {
                test.expect(!rail(d).occupied(), label + "release vacated cell " + d);
            }
        }

        private void approach(int gap, double fraction) {
            long[] pairs = CouplerTakeup.pairs(world);
            boolean pulling = false;
            for (int i = 0; i < pairs.length; i += 2) {
                if (pairs[i] == pos(0) && pairs[i + 1] == pos(gap)) pulling = true;
            }
            test.expect(pulling == (fraction < 1) && Math.abs(CouplerTakeup.progress(world, pos(0)) - fraction) < 1e-6
                && Math.abs(CouplerTakeup.progress(world, pos(gap)) - fraction) < 1e-6,
                label + "both hooks at " + fraction + " of travel to " + gap);
        }

        private void run(int start, boolean longFront, boolean longRear, boolean append) {
            int gap = 1 + (longFront ? 1 : 0) + (longRear ? 1 : 0);
            int duration = 8 + 6 * (5 - gap);
            ItemStack front = marked(longFront, start), rear = marked(longRear, start + 1);
            test.step(start, () -> {
                label = front.getItemId() + " + " + rear.getItemId() + (append ? " append" : " pull") + " · ";
                test.expect(ItemStack.isEmpty(use(0, front, true, PARKED)), label + "pay for front");
                if (!append) test.expect(ItemStack.isEmpty(use(5, rear, true, PARKED)), label + "pay for rear");
            });
            test.step(start + 3, () -> {
                saved(0, front, 0, 1);
                if (!append) saved(5, rear, 0, 1);
                if (longFront && !longRear) {
                    legacy(0, front, start);
                    legacy(5, rear, start + 1);
                }
            });
            test.step(start + 4, () -> {
                var foreign = new ItemStack(CartWorks.bogie((gauge + 1) % 3), 1);
                test.expect(foreign.equals(use(0, foreign, false, NO_ROOM)) && !rail(0).coupled(),
                    label + "reject wrong gauge on a parked frame");
                if (gap > 1) {
                    test.expect(rear.equals(use(gap - 1, rear, true, NO_ROOM)) && !rail(gap - 1).occupied(),
                        label + "refuse an overlapping frame on empty track without payment");
                }
                if (append) {
                    // The destination is clear, but an intervening short frame owns the second rail.
                    var guard = marked(false, start + 2);
                    test.expect(ItemStack.isEmpty(use(2, guard, true, PARKED)), label + "park at the mixed limit");
                    test.expect(rear.equals(use(0, rear, false, NO_ROOM)) && !rail(0).coupled()
                        && !rail(1).occupied() && !rail(3).occupied(), label + "blocked append leaves no reservations");
                    test.expect(guard.equals(use(2, null, true, RECOVERED)), label + "recover the intervening frame");
                    test.expect(ItemStack.isEmpty(use(0, rear, false, COUPLED)), label + "pay to attach at the rear");
                } else {
                    var result = RailOrders.wrench(world, column, y + 2, row(0), true);
                    test.expect(result == COUPLED, label + "pull from five centres got " + result);
                    approach(gap, 0);
                }
            });
            if (!append) {
                test.step(start + 4 + duration / 2, () -> {
                    approach(gap, .5);
                    visible(0, front);
                    visible(gap, rear);
                });
            }
            test.step(start + 54, () -> {
                approach(gap, 1);
                coupled(0, gap, front, rear);
                for (int d = 1; d < gap; d++) {
                    test.expect(rear.equals(use(d, rear, true, NO_WAGON)) && rail(d).spacer(),
                        label + "a reserved cell cannot take another car at " + d);
                }
                use(0, null, false, RELEASED);
                // The run-up depends on the length of clear straight ahead of the locomotive.
                test.when(() -> rail(-2).occupied(), 24, () -> {
                    visible(-2, front);
                    visible(-2 + gap, rear);
                    use(-2, null, false, PARKED);
                });
            });
            test.step(start + 82, () -> {
                coupled(-2, gap, front, rear);
                var result = RailOrders.wrench(world, column, y + 2, row(-2), true, true);
                test.expect(result == UNLINKED, label + "direct latch split got " + result);
            });
            test.step(start + 87, () -> {
                saved(-2, front, 0, 1);
                saved(-2 + gap, rear, 0, 1);
                for (int d = 1; d < gap; d++) {
                    test.expect(!rail(-2 + d).occupied(), label + "split removes reservation " + d);
                }
                test.expect(front.equals(use(-2, null, true, RECOVERED)), label + "recover exact front");
                test.expect(rear.equals(use(-2 + gap, null, true, RECOVERED)), label + "recover exact rear");
                for (int d = -2; d <= 5; d++) {
                    test.expect(!rail(d).occupied(), label + "clear of frames and spacers at " + d);
                }
            });
        }
    }
}
