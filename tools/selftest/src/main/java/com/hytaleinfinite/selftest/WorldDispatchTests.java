package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.instruments.Frequency;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.RailWait;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailSchedule.Action.VISIT;
import static com.hytaleinfinite.kinetic.rail.RailWait.Comparison.AT_LEAST;
import static com.hytaleinfinite.kinetic.rail.RailWait.Kind.WIRELESS;

/** Two loaded worlds share dispatch frequencies without linking ordinary receivers. */
record WorldDispatchTests(SelfTest test, World world, World peer, int x, int y, int z) {
    private static final Frequency PAIR = new Frequency(0, "Kinetic_Shaft", "Kinetic_Cogwheel");
    private static final Frequency OTHER = new Frequency(0, PAIR.second(), PAIR.first());
    private static final Frequency NUMBER = Frequency.numbered(16);

    void run(Runnable finish) {
        for (int i = 0; i <= 6; i++) {
            int kind = i == 0 || i == 6 ? Rail.STOP : Rail.STRAIGHT;
            test.expect(Blocks.place(world, x, y, z - i, Railways.TRACK.get(kind), RotationTuple.NONE),
                "lay interworld dispatch track " + i);
        }
        test.place(x + 3, y, z, Instruments.WIRELESS, EAST);
        remote(() -> Blocks.place(peer, x + 3, y, z, Instruments.WIRELESS, EAST)
            && Blocks.place(peer, x + 3, y, z - 4, Instruments.WIRELESS, EAST),
            "install dispatch links in the other world", () -> test.later(8, () -> prepare(finish)));
    }

    private void remote(BooleanSupplier action, String label, Runnable then) {
        var result = CompletableFuture.supplyAsync(action::getAsBoolean, peer);
        test.when(result::isDone, 90, () -> {
            test.expect(result.getNow(false), label);
            then.run();
        });
    }

    private void prepare(Runnable finish) {
        var from = BlockPos.pack(x, y, z);
        var rule = new RailWait(WIRELESS, AT_LEAST, 15, PAIR.code(), false);
        var timetable = new RailSchedule(List.of(new RailSchedule.Visit("Quay", VISIT, 0, 100, List.of(rule)),
            new RailSchedule.Visit("Hill", VISIT, 0)), false);
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack(CartWorks.CHEST));
        test.expect(Instruments.tune(world, x + 3, y, z, PAIR)
            && InstrumentUse.adjust(world, x + 3, y, z, false, null, false) != null
            && Instrument.at(world, x + 3, y, z).receiving(), "set an ordinary local receiver to the train's exact pair");
        test.expect(RailDispatch.name(world, from, "Quay") && RailDispatch.name(world, BlockPos.pack(x, y, z - 6), "Hill")
            && RailOrders.use(world, x, y, z, hand, (short) 0, true) == RailOrders.Result.PARKED
            && RailDispatch.program(world, from, timetable)
            && RailOrders.use(world, x, y, z, hand, (short) 0, false) == RailOrders.Result.RELEASED,
            "send the train once its dispatch pair is powered");
        remote(() -> Instruments.tune(peer, x + 3, y, z, OTHER) && Instruments.tune(peer, x + 3, y, z - 4, NUMBER)
            && Blocks.place(peer, x + 2, y, z, "Signals_Constant", UP)
            && Blocks.place(peer, x + 2, y, z - 4, "Signals_Constant", UP),
            "power the reversed frequency and a preset in another world", () -> test.later(42, () -> {
                test.expect(level(NUMBER) == 15 && level(OTHER) == 15, "dispatch hears powered presets and pairs across worlds");
                test.expect(Instruments.wireless(world, from, 16) == 0, "ordinary presets stay local to one world");
                test.expect(level(PAIR) == 0 && Rail.at(world, x, y, z).occupied(),
                    "a reversed pair in another world cannot release the train");
                remote(() -> Instruments.tune(peer, x + 3, y, z, PAIR),
                    "retune the powered dispatch link", () -> arrive(finish));
            }));
    }

    private int level(Frequency frequency) { return Instruments.dispatchLevel(world, frequency); }

    private void arrive(Runnable finish) {
        var stop = Rail.at(world, x, y, z - 6);
        test.when(stop::parked, 240, () -> {
            test.expect(stop.parked() && !Rail.at(world, x, y, z).occupied() && level(PAIR) == 15 && level(OTHER) == 0,
                "the matching loaded signal releases the train across worlds");
            test.expect(Instrument.at(world, x + 3, y, z).output() == 0,
                "an ordinary receiver ignores even a matching transmitter at the same coordinates in another world");
            remote(() -> Blocks.place(peer, x + 3, y, z, "air", UP)
                && Blocks.place(peer, x + 3, y, z - 4, "air", UP), "remove both remote transmitters", () ->
                test.when(() -> level(PAIR) == 0 && level(NUMBER) == 0, 60, () -> {
                    test.expect(level(PAIR) == 0 && level(NUMBER) == 0, "a world without transmitters publishes no residual power");
                    finish.run();
                }));
        });
    }
}
