package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentPlacement;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Read real comparator outputs and individual belt sections, including their empty states. */
record WorkshopReadingTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<String> PARTS = List.of("Speed_Gauge", "Stress_Gauge", "Depot", "Basin",
        "Toolbox_Red", "Mechanical_Crafter");

    int schedule() {
        test.step(0, this::clear);
        new PlacardTests(test, world, new Vector3i(x + 18, y, z + 5)).schedule();
        new ThresholdUnitTests(test, world, x, y, z + 13).schedule();
        int displays = new DisplaySourceTests(test, world, x, y, z + 18).schedule();
        test.step(245, this::build);
        test.step(253, this::charge);
        test.step(264, this::sides);
        test.step(281, this::check);
        test.step(295, () -> {
            var dial = SignalReadings.read(world, x, y, z, Kind.AUTO);
            test.expect(dial != null && dial.percent() == 100 && dial.level() == 15
                && SignalInputs.level(world, x, y, z + 2) == 15,
                "the full speed dial reaches fifteen on a real comparator · " + dial);
            KineticSource.set(world, x - 1, y, z, -1);
        });
        test.step(310, () -> checkSpeed(1, 30));
        test.step(325, () -> checkSpeed(7, 100));
        test.step(340, () -> checkSpeed(11, 128));
        test.step(355, () -> checkSpeed(12, 0));
        test.step(370, this::stopped);
        test.step(375, this::clear);
        // Eighteen isolated motor rows sweep both sides of every comparator transition.
        test.step(380, this::gaugeBank);
        for (int batch = 0; batch < 15; batch++) {
            int first = batch * 18;
            test.step(390 + 15 * batch, () -> sweep(first, false));
            test.step(403 + 15 * batch, () -> sweep(first, true));
        }
        test.step(615, this::clear);
        return Math.max(displays, 616);
    }

    private void gaugeBank() {
        for (int lane = 0; lane < 18; lane++) {
            int gx = x + 4 * (lane % 6), gz = z + 4 * (lane / 6);
            for (int j = 0; j <= 2; j++) test.place(gx, y - 1, gz + j, "Rock_Stone", UP);
            test.place(gx, y, gz, "Kinetic_Speed_Gauge", EAST);
            test.expect(Blocks.place(world, gx, y, gz + 1, "Signals_Comparator", SignalPlacement.along(0, 1)),
                "place speed comparator " + lane);
            test.place(gx, y, gz + 2, "Signals_Display", UP);
            test.place(gx - 1, y, gz, "Kinetic_Creative_Motor", EAST);
        }
    }

    private void sweep(int first, boolean read) {
        int[] starts = {0, 1, 5, 10, 15, 20, 24, 29, 42, 59, 76, 92, 115, 145, 175, 205};
        for (int lane = 0; lane < 18 && first + lane <= 256; lane++) {
            int dx = 4 * (lane % 6), dz = 4 * (lane / 6);
            int rpm = first + lane;
            if (!read) {
                KineticSource.set(world, x + dx - 1, y, z + dz, (rpm & 1) == 0 ? rpm : -rpm);
                continue;
            }
            int expected = 0;
            while (expected < 15 && rpm >= starts[expected + 1]) expected++;
            int actual = SignalInputs.level(world, x + dx, y, z + dz + 2);
            test.expect(level(dx, dz) == expected && actual == expected,
                "comparator at " + rpm + " RPM expected " + expected + ", measured " + actual);
        }
    }

    private void checkSpeed(int expected, int next) {
        int actual = SignalInputs.level(world, x, y, z + 2);
        test.expect(level(0, 0) == expected && actual == expected,
            "speed signal through the comparator expected " + expected + ", measured " + actual);
        KineticSource.set(world, x - 1, y, z, next);
    }

    private void clear() {
        for (int i = -1; i <= 25; i++) for (int j = 0; j <= 10; j++) {
            for (int h = -1; h <= 1; h++) Blocks.place(world, x + i, y + h, z + j, "air", UP);
        }
    }

    private void build() {
        for (int i = 0; i < PARTS.size(); i++) {
            int bx = x + i * 4;
            for (int j = 0; j <= 2; j++) test.place(bx, y - 1, z + j, "Rock_Stone", UP);
            test.place(bx, y, z, "Kinetic_" + PARTS.get(i), i < 2 ? EAST : UP);
            test.expect(Blocks.place(world, bx, y, z + 1, "Signals_Comparator", SignalPlacement.along(0, 1)),
                "place a comparator behind " + PARTS.get(i));
            test.place(bx, y, z + 2, "Signals_Display", UP);
        }
        for (var face : Direction.ALL) {
            var lever = Controls.mountLever(face);
            test.expect(Direction.of(Blocks.rotate(lever, 0, 1, 0)) == face, "mount an analog lever on " + face);
            var cell = new Vector3i(x + 12, y, z + 9);
            for (String id : List.of(Instruments.BELL, Instruments.WIRELESS, Instruments.OBSERVER)) {
                var turn = InstrumentPlacement.align(world, cell, id, face, null);
                var outward = turn == null ? null : Direction.of(Instruments.OBSERVER.equals(id)
                    ? Blocks.rotate(turn, 0, 0, 1) : Blocks.rotate(turn, 0, 1, 0));
                test.expect(outward == face, id + " mounts on the " + face + " face");
            }
        }
        test.place(x + 3, y, z + 5, "Kinetic_Analog_Lever", EAST);
        for (int i : new int[]{1, 6}) {
            test.place(x + i, y, z + 5, "Signals_Display", UP);
            test.place(x + i + 1, y, z + 5, "Rock_Stone", UP);
        }
        for (int i : new int[]{4, 8}) {
            test.place(x + i, y, z + 5, Instruments.WIRELESS, EAST);
            for (int n = 1; n < 14; n++) InstrumentUse.adjust(world, x + i, y, z + 5, true, null, false);
        }
        InstrumentUse.adjust(world, x + 8, y, z + 5, false, null, false);
        Controls.configure(world, x + 3, y, z + 5, 9);
        test.place(x, y - 1, z + 8, "Kinetic_Depot", UP);
        Vector3i at = new Vector3i(x, y, z + 8);
        var aim = InstrumentPlacement.align(world, at, Instruments.OBSERVER, WEST, null);
        test.expect(aim != null && Direction.of(Blocks.rotate(aim, 0, 0, 1)) == UP
            && Blocks.place(world, at.x, at.y, at.z, Instruments.OBSERVER, aim),
            "an observer finds the only meter below it even when aimed at a wall");
        test.place(x + 1, y, z + 8, "Signals_Display", UP);
        test.place(x + 4, y - 1, z + 8, "Kinetic_Depot", UP);
        test.place(x + 4, y, z + 8, "Kinetic_Threshold_Switch", DOWN);
        test.place(x + 5, y, z + 8, "Signals_Display", UP);
        test.place(x + 8, y, z + 8, Instruments.BELL, EAST);
        test.place(x + 7, y, z + 8, "Rock_Stone", UP);
        test.place(x + 6, y, z + 8, "Signals_Display", UP);
        test.place(x + 9, y, z + 8, "Signals_Display", UP);
        for (int i = 11; i <= 25; i++) {
            test.place(x + i, y, z + 8, Instruments.LAMP, UP);
            for (int n = 1; n < 16; n++) InstrumentUse.adjust(world, x + i, y, z + 8, true, null, false);
        }
        test.place(x + 11, y, z + 7, "Signals_Constant", UP);
        test.place(x + 11, y - 1, z + 9, "Rock_Stone", UP);
        test.expect(Blocks.place(world, x + 11, y, z + 9, "Signals_Comparator", SignalPlacement.along(0, 1)),
            "place a comparator behind the first lamp");
        test.place(x + 11, y, z + 10, "Signals_Display", UP);
        test.place(x + 25, y, z + 9, "Signals_Display", UP);
        test.place(x - 1, y, z, "Kinetic_Creative_Motor", EAST);
        test.place(x + 3, y, z, "SelfTest_Weak_Motor", EAST);
        test.place(x + 5, y, z, "Kinetic_Dynamo", WEST);
        test.place(x + 24, y, z, "Kinetic_Shaft", EAST);
        test.place(x + 24, y, z + 4, "Kinetic_Shaft", EAST);
        var plan = BeltBuilder.plan(world, new Vector3i(x + 24, y, z), new Vector3i(x + 24, y, z + 4));
        if (test.expect(plan.path() != null, "a stationary belt for the meter test")) BeltBuilder.build(world, plan);
    }

    private int level(int i, int j) {
        var reading = SignalReadings.read(world, x + i, y, z + j, Kind.AUTO);
        return reading == null ? -1 : reading.level();
    }

    private void charge() {
        Blocks.place(world, x + 11, y, z + 7, "air", UP);
        KineticSource.set(world, x - 1, y, z, -32);
        KineticSource.set(world, x + 3, y, z, 32);
        var copper = new ItemStack("Ingredient_Bar_Copper");
        int max = copper.getItem().getMaxStack();
        var stack = copper.withQuantity(max);
        Depots.at(world, x, y - 1, z + 8).port(UP).insert(stack, false);
        Depots.at(world, x + 4, y - 1, z + 8).port(UP).insert(stack, false);
        InstrumentUse.adjust(world, x + 8, y, z + 8, false, null, false);
        for (int i = 8; i <= 20; i += 4) test.expect(level(i, 0) == 0, "empty " + PARTS.get(i / 4) + " measures zero");
        var basin = Basins.at(world, x + 12, y, z);
        test.expect(Depots.at(world, x + 8, y, z).port(UP).insert(stack, false) == max
            && basin.insert(stack, false) == max && Toolbox.at(world, x + 16, y, z).insert(stack, false) == max
            && MechanicalCrafter.at(world, x + 20, y, z).insert(copper, false) == 1,
            "charge four comparator targets");
        basin.fluidPort(NORTH).insert("Water", 500, false);
        var value = SignalReadings.read(world, x + 12, y, z, Kind.FLUID);
        test.expect(value != null && value.amount() == 500 && value.capacity() == 4000,
            "a specific basin liquid measurement includes all four reservoirs");
        test.expect(Belts.use(world, x + 24, y, z + 2, stack, new java.util.ArrayList<>()) == max,
            "place a stack by hand on the middle section of a stopped belt");
    }

    private void sides() {
        test.expect(SignalInputs.level(world, x + 1, y, z + 5) == 9 && SignalInputs.level(world, x + 6, y, z + 5) == 9,
            "the wall lever and the wireless receiver carry nine through their separate supports");
        Controls.configure(world, x + 3, y, z + 5, 0);
        test.expect(level(11, 8) == 15 && level(12, 8) == 14 && level(25, 8) == 1
            && SignalInputs.level(world, x + 11, y, z + 10) == 15,
            "a pulse selects and holds an Auto lamp and gives the whole row a distance reading");
        var lamp = SignalOutputs.source(Blocks.type(world, x + 11, y, z + 8));
        var first = lamp == null ? null : lamp.sample(world, x + 11, y, z + 8);
        test.expect(first != null && first.level() == 15 && first.emits(WEST) && first.emits(UP)
            && first.emits(SOUTH) && !first.emits(EAST), "a lit lamp powers non-lamp faces only");
        InstrumentUse.adjust(world, x + 25, y, z + 8, false, null, true);
        for (int i : new int[]{0, 4}) {
            var source = SignalOutputs.source(Blocks.type(world, x + i, y, z + 8));
            var output = source == null ? null : source.sample(world, x + i, y, z + 8);
            for (Direction side : Direction.ALL) {
                test.expect(output != null && output.level() == 15 && output.emits(side) == (side != DOWN),
                    "sensor " + i + " powers every face except the storage below it · " + side);
            }
            test.expect(SignalInputs.level(world, x + i + 1, y, z + 8) == 15,
                "sensor " + i + " powers a real display on the side");
        }
        test.expect(SignalInputs.level(world, x + 6, y, z + 8) == 15
            && SignalInputs.level(world, x + 9, y, z + 8) == 15,
            "a wall bell sends a pulse both directly and through its stone support");
    }

    private void check() {
        test.expect(SignalInputs.level(world, x + 1, y, z + 5) == 0 && SignalInputs.level(world, x + 6, y, z + 5) == 0,
            "turning off the lever releases both supports");
        test.expect(SignalInputs.level(world, x + 11, y, z + 10) == 1 && level(11, 8) == 1
            && Instrument.at(world, x + 11, y, z + 8).output() == 0
            && SignalInputs.level(world, x + 25, y, z + 9) == 15,
            "a hand selection releases the old lamp and a real comparator sees the distant selection");
        InstrumentUse.adjust(world, x + 25, y, z + 8, false, null, true);
        int[] expected = {7, 15, 15, 2, 1, 15};
        for (int i = 0; i < expected.length; i++) {
            int actual = SignalInputs.level(world, x + i * 4, y, z + 2);
            test.expect(actual == expected[i] && actual == level(i * 4, 0),
                PARTS.get(i) + " drives the comparator at " + expected[i] + " · got " + actual + " · meter " + level(i * 4, 0));
        }
        test.expect(level(24, 2) == 15 && level(24, 1) == 0, "a belt load belongs only to its own belt section");
        var speed = SignalReadings.read(world, x, y, z, Kind.ACTIVITY);
        test.expect(speed != null && speed.percent() == 50, "half a dial still measures fifty percent");
        KineticSource.set(world, x - 1, y, z, 256);
        Depots.at(world, x + 8, y, z).port(DOWN).extract(999, stack -> true, false);
    }

    private void stopped() {
        test.expect(SignalInputs.level(world, x + 11, y, z + 10) == 0 && level(25, 8) == 0,
            "a second wrench click clears the lamp and comparator");
        test.expect(SignalInputs.level(world, x + 6, y, z + 8) == 0
            && SignalInputs.level(world, x + 9, y, z + 8) == 0
            && Instrument.at(world, x + 8, y, z + 8).count() == 1, "a bell pulse expires without retriggering");
        test.expect(SignalInputs.level(world, x, y, z + 2) == 0 && SignalInputs.level(world, x + 8, y, z + 2) == 0,
            "a stopped gauge and empty depot release the comparator outputs");
    }
}
