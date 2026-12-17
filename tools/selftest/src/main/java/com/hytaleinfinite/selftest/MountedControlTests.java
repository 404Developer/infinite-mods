package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.BellTravel;
import org.joml.Vector3d;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.instruments.Instruments.*;

record MountedControlTests(SelfTest test, World world, int x, int y, int z) {
    private static final String[] DEVICES = {
        "Kinetic_Analog_Lever", "Kinetic_Pulse_Repeater", "Kinetic_Pulse_Extender", "Kinetic_Timer",
        "Kinetic_Powered_Latch", "Kinetic_Toggle_Latch", "Kinetic_Threshold_Switch",
        WIRELESS, OBSERVER, LINK, BOARD, TUBE, LAMP, CLOCK, SURPRISE, SIGN, BELL
    };

    void schedule() {
        test.step(35, () -> {
            for (int i = 0; i < DEVICES.length; i++) test.place(x + i, y, z, DEVICES[i], UP);
            test.place(x + 10, y, z + 1, "Rock_Stone", UP);
        });
        test.step(38, () -> {
            Controls.configure(world, x, y, z, 9);
            Controls.configure(world, x + 1, y, z, 3199);
            Controls.mode(world, x + 1, y, z, true, true);
            Controls.flip(world, x + 5, y, z);
            ThresholdSwitch.at(world, x + 6, y, z).configure(17, 81, true, SignalReadings.Kind.AUTO);
            Instruments.configure(world, x + 9, y, z, 5, Instrument.Port.LEFT, Instrument.Mode.TEXT, 2, "HOIST", "");
            InstrumentUse.adjust(world, x + 13, y, z, false, null, false);
            long[] row = new long[DEVICES.length];
            for (int i = 0; i < DEVICES.length; i++) {
                row[i] = BlockPos.pack(x + i, y, z);
                test.expect(BlockMotion.carryable(world, row[i]) && !BlockMotion.movable(world, row[i]),
                    "carry settings and prohibit bare scenery cuts for " + DEVICES[i]);
            }
            test.expect(!BlockMotion.carry(world, row, SOUTH) && Controls.setting(world, x, y, z) == 9
                && "HOIST".equals(Instrument.at(world, x + 9, y, z).caption()), "a blocked control row keeps every setting");
            test.place(x + 10, y, z + 1, "air", UP);
            test.expect(BlockMotion.carry(world, row, SOUTH), "carry a complete control room across a section seam");
        });
        test.step(41, () -> {
            int j = z + 1;
            test.expect(Controls.setting(world, x, y, j) == 9 && Controls.setting(world, x + 1, y, j) == 3199
                && Controls.inverted(world, x + 1, y, j) && Controls.queue(world, x + 1, y, j)
                && Controls.output(world, x + 5, y, j) == 15, "carried lever, queued repeater and toggle latch retain state");
            var gauge = ThresholdSwitch.at(world, x + 6, y, j);
            test.expect(gauge != null && gauge.low() == 17 && gauge.high() == 81 && gauge.inverted(),
                "threshold settings reach the moving deck");
            var bell = Instrument.at(world, x + 16, y, j);
            if (test.expect(bell != null, "a bell rides a control deck")) {
                var p = new Vector3d(x + 16.5, y + .5, j + .5);
                long before = bell.count();
                test.expect(!BellTravel.sample(world, bell, p) && !BellTravel.sample(world, bell, p.add(.1, 0, 0))
                    && !BellTravel.sample(world, bell, p.add(.1, 0, 0)) && BellTravel.sample(world, bell, p.sub(.1, 0, 0))
                    && !BellTravel.sample(world, bell, p.sub(.1, 0, 0)) && before + 1 == bell.count(),
                    "a reversal rings once even between committed cells");
            }
            var display = Instrument.at(world, x + 9, y, j);
            test.expect(display != null && display.channel() == 5 && display.line() == 2 && "HOIST".equals(display.caption())
                && Instrument.at(world, x + 13, y, j).alarm() == 13, "a display programme and clock alarm survive a stroke");
            for (int i = 0; i < DEVICES.length; i++) {
                test.place(x + i, y, z, "air", UP);
                test.place(x + i, y, j, "air", UP);
            }
        });
    }
}
