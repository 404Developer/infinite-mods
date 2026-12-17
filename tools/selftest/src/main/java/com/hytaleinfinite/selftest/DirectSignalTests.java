package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.Instruments;

import static com.hytaleinfinite.api.world.Direction.*;

/** Run with only API and Kinetic in the dedicated server's player mod directory. */
record DirectSignalTests(SelfTest test, World world, int x, int y, int z) {
    private static final String LEVER = "Kinetic_Analog_Lever";

    private int input(int i, int j) { return SignalInputs.level(world, x + i, y, z + j); }

    void run(Runnable then) {
        test.expect(SignalInputs.hasDriver(), "API starts a clock without the wiring extension");
        for (int i = -1; i <= 12; i++) for (int j = -1; j <= 10; j++) test.place(x + i, y, z + j, "air", UP);
        test.place(x, y, z, LEVER, UP);
        test.place(x + 1, y, z, "Kinetic_Clutch", EAST);
        test.place(x + 2, y, z, LEVER, UP);
        test.place(x, y, z + 2, LEVER, UP);
        test.place(x, y, z + 4, "Kinetic_Clutch", EAST);
        test.expect(Blocks.place(world, x, y, z + 3, "Kinetic_Toggle_Latch", RotationTuple.NONE), "mount a directional latch");
        test.place(x + 1, y, z + 3, LEVER, UP);
        test.place(x + 5, y, z + 2, "Kinetic_Drill", EAST);
        test.place(x + 6, y, z + 2, "Rock_Stone", UP);
        test.expect(Blocks.place(world, x + 7, y, z + 2, LEVER, Controls.mountLever(EAST)), "mount on a solid support");
        test.place(x + 8, y, z + 2, Instruments.WIRELESS, UP);
        test.place(x + 10, y, z + 2, Instruments.WIRELESS, UP);
        test.place(x + 11, y, z + 2, "Kinetic_Clutch", EAST);
        InstrumentUse.adjust(world, x + 10, y, z + 2, false, null, false);
        Controls.configure(world, x, y, z, 8);
        Controls.configure(world, x + 2, y, z, 14);
        Controls.configure(world, x + 1, y, z + 3, 15);
        Controls.configure(world, x + 7, y, z + 2, 9);
        test.later(10, () -> {
            test.expect(input(1, 0) == 14 && SignalInputs.level(world, x + 1, y, z, WEST) == 8
                && SignalInputs.level(world, x + 1, y, z, EAST) == 14, "aggregate and individual face readings agree");
            test.expect(input(0, 3) == 0 && input(0, 4) == 0, "side power cannot trigger a rear-only latch");
            test.expect(input(5, 2) == 9, "a drill sees a lever through its solid mounting block");
            test.expect(input(8, 2) == 9 && input(11, 2) == 9, "wireless link carries an analog value to a clutch");
            Controls.configure(world, x, y, z + 2, 5);
            test.place(x + 6, y, z + 2, "air", UP);
            test.place(x + 2, y, z, "air", UP);
        });
        test.later(18, () -> {
            test.expect(input(1, 0) == 8, "removing a source reveals the weaker signal");
            test.expect(input(0, 3) == 5 && input(0, 4) == 15, "a rising rear input reaches the next machine");
            test.expect(input(5, 2) == 0, "a missing support breaks hidden power");
            Controls.configure(world, x, y, z + 2, 0);
            Controls.configure(world, x + 7, y, z + 2, 0);
        });
        test.later(28, () -> {
            test.expect(input(0, 4) == 15 && input(11, 2) == 0, "latch holds and the wireless receiver releases");
            Controls.configure(world, x, y, z + 2, 15);
        });
        test.later(36, () -> {
            test.expect(input(0, 4) == 0, "next pulse resets the latch");
            then.run();
        });
    }
}
