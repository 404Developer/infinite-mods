package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailGates;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** The only route between two isolated lines in this world runs through two gates in the other. */
record GateRouteTests(SelfTest test, World home, World away, int x, int y, int z, UUID owner) {
    private static final String OUT = "Copper Strait", BACK = "Slate Cut", PORT = "Salt Landing";
    private static final int RETURN = 6;
    private static final ItemStack GOODS = new ItemStack("Ingredient_Bar_Iron", 13);

    void run(Runnable finish) {
        test.expect(line(home, 0) && line(home, RETURN), "build separated departure and return lines");
        remote(() -> line(away, 0), "build the intermediate line", () -> test.later(9, () -> {
            test.expect(link(home, 0, 0, OUT) && link(home, 0, RETURN, BACK)
                && RailDispatch.name(home, pos(8, RETURN), PORT), "name both through gates and the return port");
            remote(() -> link(away, 0, 0, OUT) && link(away, 8, 0, BACK),
                "pair through gates with a curved track behind the first arrival", () -> dispatch(finish));
        }));
    }

    private long pos(int i, int lane) { return BlockPos.pack(x + i, y, z + lane); }

    private Rail at(World world, int i, int lane) { return Rail.at(world, x + i, y, z + lane); }

    private void remote(BooleanSupplier check, String label, Runnable next) {
        var result = CompletableFuture.supplyAsync(check::getAsBoolean, away);
        test.when(result::isDone, 90, () -> {
            test.expect(result.getNow(false), label);
            next.run();
        });
    }

    private boolean line(World world, int lane) {
        var rotation = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == Direction.UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == Direction.EAST).findFirst().orElseThrow();
        for (int i = -7; i <= 10; i++) {
            for (int h = 4; h >= -1; h--) {
                if (Blocks.type(world, x + i, y + h, z + lane) != BlockType.EMPTY)
                    Blocks.place(world, x + i, y + h, z + lane, "air", Direction.UP);
            }
            Blocks.place(world, x + i, y - 1, z + lane, "Rock_Stone", Direction.UP);
            boolean depot = i == 4 && (world == away || lane == RETURN);
            if (depot) {
                Blocks.place(world, x + i, y - 1, z + lane + 1, "Rock_Stone", Direction.UP);
                if (!Blocks.place(world, x + i, y, z + lane + 1, "Kinetic_Postbox", Direction.UP)) return false;
            }
            int kind = i == 0 || i == 8 || depot ? Rail.STOP
                : world == away && i == -1 ? Rail.CURVE : Rail.STRAIGHT;
            if (!Blocks.place(world, x + i, y, z + lane, Railways.TRACK.get(kind), rotation)) return false;
        }
        if (world == away) {
            var south = TrackBuilderTests.facing(Direction.SOUTH);
            for (int j = 1; j <= 5; j++) {
                for (int h = 4; h >= 0; h--) {
                    if (Blocks.type(world, x - 1, y + h, z + j) != BlockType.EMPTY)
                        Blocks.place(world, x - 1, y + h, z + j, "air", Direction.UP);
                }
                Blocks.place(world, x - 1, y - 1, z + j, "Rock_Stone", Direction.UP);
                int kind = j == 4 ? Rail.STOP : Rail.STRAIGHT;
                if (!Blocks.place(world, x - 1, y, z + j, Railways.TRACK.get(kind), south)) return false;
            }
        }
        return true;
    }

    private boolean link(World world, int i, int lane, String name) {
        long pos = pos(i, lane);
        return RailDispatch.name(world, pos, name) && RailGates.configure(world, pos, owner, true)
            && at(world, i, lane).gate() && !at(world, i, lane).portal();
    }

    private RailOrders.Result use(ItemStack item, boolean crouch) {
        var hand = new SimpleItemContainer((short) 1);
        if (item != null) hand.setItemStackForSlot((short) 0, item);
        return RailOrders.use(home, x - 5, y, z, hand, (short) 0, crouch);
    }

    private void dispatch(Runnable finish) {
        var wagon = new ItemStack(Railways.WAGON);
        var order = new RailSchedule(List.of(new RailSchedule.Visit("Salt *", RailSchedule.Action.VISIT, 0)), false);
        test.expect(use(wagon, true) == PARKED && use(wagon, false) == COUPLED && use(GOODS, false) == LOADED
            && RailDispatch.program(home, pos(-5, 0), order) && use(null, false) == RELEASED,
            "ask for the final station by pattern without naming either gate");
        test.when(() -> at(home, -3, 0).occupied(), 240, () -> {
            test.expect(at(home, -3, 0).occupied() && RailGates.configure(home, pos(0, RETURN), owner, false),
                "close the second link while the train approaches the first");
            test.when(() -> at(home, 0, 0).occupied(), 130, () -> test.later(50, () -> {
                test.expect(GOODS.equals(at(home, 0, 0).cargo()) && at(home, -1, 0).index() == 1,
                    "recheck the whole route and hold both cars before the first crossing");
                SavedTrain.reload(home, pos(0, 0));
                test.later(55, () -> {
                    test.expect(GOODS.equals(at(home, 0, 0).cargo()) && at(home, -1, 0).index() == 1,
                        "reloading a waiting train cannot turn a closed indirect journey into a direct crossing");
                    test.expect(RailGates.configure(home, pos(0, RETURN), owner, true), "reopen the last link");
                    test.when(() -> at(home, 8, RETURN).parked(), 540, () -> verify(finish));
                });
            }));
        });
    }

    private void verify(Runnable finish) {
        test.expect(at(home, 8, RETURN).parked() && GOODS.equals(at(home, 8, RETURN).cargo())
            && at(home, 7, RETURN).index() == 1 && !at(home, 0, 0).occupied() && !at(home, -1, 0).occupied(),
            "bring the trailing car round the bend and reach the isolated port with the same train and freight");
        remote(() -> {
            for (int i = -7; i <= 10; i++) if (at(away, i, 0).occupied()) return false;
            return true;
        }, "the intermediate line retains no wagons or freight", () -> mail(finish));
    }

    private Freight box(World world, int lane) { return Freight.at(world, x + 4, y, z + lane + 1); }

    private void mail(Runnable finish) {
        test.expect(RailDispatch.name(home, pos(4, RETURN), "Market"), "name a mail delivery platform on the return line");
        box(home, RETURN).address("Jasper *");
        remote(() -> {
            if (!RailDispatch.name(away, pos(4, 0), "Mill")) return false;
            box(away, 0).address("Mill");
            var top = ItemLookup.find(away, x + 4, y, z + 1, Direction.UP);
            return top.insert(Parcel.seal(List.of(new ItemStack("Ingredient_Charcoal")), "Elsewhere"), false) == 1
                && top.insert(Parcel.seal(List.of(GOODS), "Jasper 9"), false) == 1;
        }, "post two different addresses at a station beyond a gate", () -> {
            var order = new RailSchedule(List.of(
                new RailSchedule.Visit("Mill", RailSchedule.Action.FETCH, 0).address("Jasper *"),
                new RailSchedule.Visit("Mar*", RailSchedule.Action.DELIVER, 0)), false);
            test.expect(use(new ItemStack(Railways.WAGON), true) == PARKED
                    && RailDispatch.program(home, pos(-5, 0), order) && use(null, false) == RELEASED,
                "issue a two-world mail route without any explicit gate calls");
            test.when(() -> at(home, 4, RETURN).parked(), 640, () -> {
                var received = box(home, RETURN).contents();
                test.expect(at(home, 4, RETURN).parked() && at(home, 4, RETURN).mail().isEmpty()
                        && received.size() == 1 && "Jasper 9".equals(Parcel.destination(received.getFirst()))
                        && Parcel.contents(received.getFirst()).equals(List.of(GOODS)),
                    "wait for both route probes and deliver the matching sealed parcel once");
                remote(() -> {
                    var remaining = box(away, 0).outgoing();
                    return remaining.size() == 1 && "Elsewhere".equals(Parcel.destination(remaining.getFirst()));
                }, "leave mail for unrelated services at the remote station", () -> returnSiding(finish));
            });
        });
    }

    private void returnSiding(Runnable finish) {
        remote(() -> RailDispatch.name(away, pos(-1, 4), "Sand Quay"),
            "name a destination behind the curved receiving siding", () -> {
                var order = new RailSchedule(List.of(new RailSchedule.Visit("Sand Quay", RailSchedule.Action.VISIT, 0)), false);
                var wagon = new ItemStack(Railways.WAGON);
                test.expect(use(wagon, true) == PARKED && use(wagon, false) == COUPLED && use(GOODS, false) == LOADED
                        && RailDispatch.program(home, pos(-5, 0), order) && use(null, false) == RELEASED,
                    "send a second pair to the other side of the through gate");
                test.when(() -> at(home, 0, 0).occupied(), 250, () -> {
                    test.expect(at(home, 0, 0).occupied(), "find a station beyond the tail before leaving home");
                    test.later(240, () -> remote(() -> {
                        var front = at(away, -1, 4);
                        var rear = at(away, -1, 3);
                        return front.parked() && front.index() == 0 && front.heading() == Direction.SOUTH
                            && rear.index() == 1 && GOODS.equals(rear.cargo()) && !at(away, 0, 0).occupied();
                    }, "reverse from the receiving gate and stop with the load in the trailing car", finish));
                });
            });
    }
}
