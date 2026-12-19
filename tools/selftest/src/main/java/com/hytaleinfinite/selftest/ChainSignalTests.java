package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.Arrays;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.Rail.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** A chained exit, a red lamp with external hold and a wrong-way train in a separate lane. */
record ChainSignalTests(SelfTest test, World world, int x, int y, int z) {
    private static final ItemStack WHEEL = new ItemStack(Railways.WAGON, 1);
    private static final ItemStack LOAD = new ItemStack("Ingredient_Bar_Iron", 7);

    int schedule() {
        test.step(52, this::build);
        test.step(67, this::set);
        test.step(78, this::checkLamp);
        test.step(86, this::send);
        test.step(104, this::hold);
        test.step(122, this::blockExit);
        test.step(138, this::oneWay);
        test.step(150, this::open);
        test.step(390, this::arrived);
        return 407;
    }

    private void build() {
        for (int i = 0; i <= 19; i++) lay(i, 0, EAST, switch (i) {
            case 2, 6, 10 -> SIGNAL;
            case 18 -> POWERED;
            default -> STRAIGHT;
        });
        for (int i = 0; i <= 11; i++) lay(i, 6, i == 6 ? EAST : WEST, i == 6 ? SIGNAL : i == 0 ? POWERED : STRAIGHT);
        test.place(x + 2, y - 1, z + 1, "Rock_Stone", UP);
        test.place(x + 2, y, z + 1, "Signals_Lamp", UP);
        test.place(x + 2, y - 1, z - 1, "Rock_Stone", UP);
        test.place(x + 10, y - 1, z - 1, "Rock_Stone", UP);
        test.place(x + 10, y - 1, z - 2, "Rock_Stone", UP);
        test.expect(Blocks.place(world, x + 10, y, z - 1, "Signals_Comparator", SignalPlacement.along(0, -1)),
            "read the left of a signal with no wired output selected");
        test.place(x + 10, y, z - 2, "Signals_Display", UP);
    }

    private void lay(int i, int k, Direction face, int kind) {
        test.place(x + i, y - 1, z + k, "Rock_Stone", UP);
        var rotation = Arrays.stream(RotationTuple.VALUES).filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP
            && Direction.of(Blocks.rotate(r, 0, 0, -1)) == face).findFirst().orElseThrow();
        test.expect(Blocks.place(world, x + i, y, z + k, Railways.TRACK.get(kind), rotation),
            "lay signal test lane at " + i + "/" + k);
    }

    private Rail at(int i, int k) { return Rail.at(world, x + i, y, z + k); }
    private boolean lamp() { return "On".equals(Blocks.state(world, x + 2, y, z + 1)); }

    private void use(int i, int k, ItemStack item, boolean crouch, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        if (item != null) hand.setItemStackForSlot((short) 0, item);
        var result = RailOrders.use(world, x + i, y, z + k, hand, (short) 0, crouch);
        test.expect(result == expected, "signal lane " + i + "/" + k + " expected " + expected + ", got " + result);
    }

    private void set() {
        use(2, 0, null, true, CHAIN_POST);
        use(6, 0, null, true, CHAIN_POST);
        use(10, 0, null, false, HOLD);
        test.expect(RailOrders.wrench(world, x + 2, y, z, true) == RED_OUTPUT, "enable red output on the right");
        use(6, 6, null, true, CHAIN_POST);
        use(6, 6, null, true, ONE_WAY);
        var saved = Rail.CODEC.decode(Rail.CODEC.encode(at(2, 0), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.chain() && saved.reportsRed() && !saved.oneWay() && at(6, 6).clone().oneWay(),
            "both post types and their side settings persist");
    }

    private void checkLamp() {
        test.expect(!at(10, 0).reportsRed() && SignalInputs.level(world, x + 10, y, z - 2) == 15,
            "a placed comparator reads red independently of the signal output switch");
        var meter = SignalReadings.read(world, x + 2, y, z, SignalReadings.Kind.AUTO);
        test.expect(meter != null && meter.kind() == SignalReadings.Kind.ACTIVITY && meter.level() == 15,
            "a red signal has a full comparator reading even on empty track");
        test.expect(lamp() && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 2, y, z)),
            "a held exit propagates red through two chain posts to the output lamp");
        use(14, 0, WHEEL, true, PARKED);
        use(2, 0, WHEEL, true, PARKED);
        use(2, 0, LOAD, false, LOADED);
        use(10, 6, WHEEL, true, PARKED);
    }

    private void send() {
        use(2, 0, null, false, RELEASED);
        use(10, 6, null, false, RELEASED);
    }

    private void hold() {
        test.expect(lamp() && at(2, 0).occupied() && at(2, 0).phase() == 0,
            "wait at the first chain rather than entering a junction with a held exit");
        use(10, 0, null, false, SIGNAL_OCCUPIED);
    }

    private void blockExit() {
        test.expect(lamp() && at(2, 0).occupied() && at(2, 0).phase() == 0,
            "a wagon in the exit section keeps the entire chain red");
        test.place(x + 2, y, z - 1, "Signals_Constant", UP);
        // Allow the asynchronous signal sampler to register the new left-side hold before removing the wagon.
        test.later(7, () -> use(14, 0, null, true, RECOVERED));
    }

    private void oneWay() {
        test.expect(at(7, 6).occupied() && at(7, 6).phase() == 0 && !at(6, 6).occupied(),
            "wrong-way traffic stops before the one-way signal");
        use(6, 6, null, true, ONE_WAY_CHAIN);
        use(6, 6, null, true, BLOCK_POST);
        test.expect(at(2, 0).occupied() && lamp(), "an input on the left holds a red output on the right");
    }

    private void open() {
        test.place(x + 2, y, z - 1, "air", UP);
        test.when(() -> at(4, 0).occupied(), 65, () -> {
            var lead = at(4, 0);
            if (!test.expect(lead.occupied(), "release the chain when its selected exit clears")) return;
            var state = Rail.CODEC.encode(lead, new ExtraInfo());
            test.expect(state.asDocument().getDocument("Wagon").containsKey("ReservedTrack")
                && state.equals(Rail.CODEC.encode(Rail.CODEC.decode(state, new ExtraInfo()), new ExtraInfo())),
                "the lead saves its remaining reservation inside the junction");
            use(10, 0, WHEEL, true, BUSY);
        });
    }

    private void arrived() {
        test.expect(LOAD.equals(at(18, 0).cargo()) && at(18, 0).phase() == 0 && !at(4, 0).occupied(),
            "the chained service and its paid load reach the far brake");
        test.expect(at(0, 6).occupied() && at(0, 6).phase() == 0, "a two-way signal admits the return lane");
        use(10, 0, WHEEL, true, PARKED);
        use(10, 0, null, true, RECOVERED);
        use(18, 0, null, false, POWER);
        test.expect(RailOrders.wrench(world, x + 2, y, z, true) == RED_OFF, "return the side output to an input");
        var source = SignalOutputs.source(Blocks.type(world, x + 2, y, z));
        test.expect(source != null && source.sample(world, x + 2, y, z).level() == 0,
            "a disabled red output immediately stops supplying power");
        test.later(16, () -> test.expect(!lamp(), "a disabled red output releases the lamp after its afterglow"));
    }
}
