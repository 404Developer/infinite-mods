package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.Arrays;
import java.util.List;

import static com.hytaleinfinite.api.world.BlockPos.pack;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** A folded main line. A single chain post must guard the far side of both bends. */
record LongRouteTests(SelfTest test, World world, int x, int y, int z) {
    private static final int START = 4, POST = 12, TURN = 269, ROW = 5;
    private static final ItemStack FRAME = new ItemStack(Railways.WAGON);

    int schedule() {
        for (int i = 0; i <= TURN / 32; i++) {
            int start = i * 32;
            test.step(15 + i * 3, () -> build(start));
        }
        test.step(58, this::start);
        test.step(190, this::clear);
        test.step(278, this::moving);
        test.step(1220, this::arrived);
        return 1224;
    }

    private void build(int start) {
        boolean placed = true;
        for (int i = Math.max(1, start); i <= Math.min(TURN, start + 31); i++) {
            placed &= lay(i, 0, i < TURN ? EAST : SOUTH, i == POST ? SIGNAL : i == TURN ? CURVE : STRAIGHT);
            placed &= lay(i, ROW, WEST, i == START ? STOP : i == TURN ? CURVE : STRAIGHT);
            if (i == TURN) for (int k = 1; k < ROW; k++) placed &= lay(i, k, SOUTH, STRAIGHT);
        }
        test.expect(placed, "lay long-distance route on both sides of chunk " + start / 32);
    }

    private boolean lay(int i, int row, Direction front, int kind) {
        test.place(x + i, y - 1, z + row, "Rock_Stone", UP);
        var rotation = Arrays.stream(RotationTuple.VALUES)
            .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
                && Direction.of(Blocks.rotate(r, 0, 0, -1)) == front).findFirst().orElseThrow();
        return Blocks.place(world, x + i, y, z + row, Railways.TRACK.get(kind), rotation);
    }

    private Rail at(int i, int row) { return Rail.at(world, x + i, y, z + row); }

    private void use(int i, int row, ItemStack item, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (item != null) hand.setItemStackForSlot((short) 0, item);
        var result = RailOrders.use(world, x + i, y, z + row, hand, (short) 0, crouch);
        test.expect(result == expected, "long route at " + i + "/" + row + " expected " + expected + ", got " + result);
    }

    private void start() {
        use(POST, 0, null, true, CHAIN_POST);
        use(95, ROW, FRAME, true, PARKED);
        use(START, 0, FRAME, true, PARKED);
        var order = new RailSchedule(List.of(new RailSchedule.Visit("Depot", RailSchedule.Action.SIGNAL, 0)), false);
        test.expect(RailDispatch.name(world, pack(x + START, y, z + ROW), "Depot")
            && RailDispatch.program(world, pack(x + START, y, z), order), "program the far platform");
        use(START, 0, null, false, RELEASED);
    }

    private void clear() {
        var lead = at(POST, 0);
        test.expect(lead.occupied() && lead.speed() == 0 && lead.phase() == 0 && !at(POST + 1, 0).occupied(),
            "a parked train over 400 rails away holds this service at the signal");
        use(95, ROW, null, true, RECOVERED);
    }

    private void moving() {
        for (int i = POST + 1; i < 48; i++) {
            var rail = at(i, 0);
            if (!rail.occupied()) continue;
            var saved = Rail.CODEC.encode(rail, new ExtraInfo());
            var copy = Rail.CODEC.decode(saved, new ExtraInfo());
            test.expect(rail.speed() > 0 && saved.equals(Rail.CODEC.encode(copy, new ExtraInfo())),
                "a long chain reservation survives a round trip while the train accelerates");
            use(95, ROW, FRAME, true, BUSY);
            return;
        }
        test.expect(false, "chain post releases a 535-rail service after the far track clears");
    }

    private void arrived() {
        var rail = at(START, ROW);
        test.expect(rail.occupied() && rail.speed() == 0 && rail.phase() == 0 && rail.heading() == WEST,
            "a 535-rail timetable route reaches its platform beyond two bends");
    }
}
