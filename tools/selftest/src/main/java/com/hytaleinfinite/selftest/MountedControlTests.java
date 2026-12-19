package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.kinetic.instruments.ItemPlacard;
import org.joml.Vector3i;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalTimer;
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
        WIRELESS, OBSERVER, LINK, BOARD, TUBE, LAMP, CLOCK, SURPRISE, SIGN, BELL, PLACARD, STAND
    };

    private boolean press(int x, int y, int z) {
        var action = MachineControls.at(Blocks.type(world, x, y, z));
        return action != null && action.press(world, x, y, z);
    }

    private void fittings() {
        int row = z + 5;
        String[] parts = {"Signals_Button", "Signals_Lever", "Wood_Softwood_Fence_Gate",
            "Furniture_Crude_Trapdoor", "Rail", "Kinetic_Riveted_Floor_Hatch",
            "Kinetic_Riveted_Service_Shutter", "Kinetic_Riveted_Strip_Light"};
        test.step(35, () -> {
            for (int i = 0; i < parts.length; i++) {
                test.place(x + i * 2, y, row, "Rock_Stone", UP);
                test.place(x + i * 2, y + 1, row, parts[i], UP);
            }
            test.place(x + 16, y, row, "Kinetic_Creative_Motor", EAST);
            KineticSource.set(world, x + 16, y, row, 0);
            for (int dx = 17; dx <= 20; dx++) test.place(x + dx, y, row, LinearMotion.GANTRY, EAST);
            test.place(x + 17, y + 1, row, MobileWorkshop.CAR, UP);
            test.place(x + 17, y + 2, row, parts[1], UP);
        });
        test.step(38, () -> {
            test.expect(LeverInteraction.use(world, x, y + 1, row) && LeverInteraction.use(world, x + 2, y + 1, row),
                "start a button pulse and throw the neighbouring lever");
            for (int i = 2; i <= 3; i++)
                test.expect(Blocks.setState(world, x + i * 2, y + 1, row, "OpenDoorOut"), "open " + parts[i]);
            for (int i = 5; i < parts.length; i++)
                test.expect(press(x + i * 2, y + 1, row), "a machine hand can operate " + parts[i]);
            test.expect(LeverInteraction.use(world, x + 17, y + 2, row) && KineticSource.set(world, x + 16, y, row, 128),
                "drive a gantry with an unglued lever on the carriage");
        });
        test.step(44, () -> {
            var old = SignalTimer.at(world, x, y + 1, row);
            int remaining = old == null ? 0 : old.remaining();
            for (int i = 0; i < parts.length; i++) {
                long floor = BlockPos.pack(x + 2 * i, y, row), part = BlockPos.offset(floor, UP);
                if (i == 2) {
                    test.expect(!BlockMotion.carry(world, new long[]{floor, part}, SOUTH)
                        && "OpenDoorOut".equals(Blocks.state(world, x + 2 * i, y + 1, row)),
                        "an open gate projecting outside its cell holds the step");
                    test.expect(Blocks.setState(world, x + 2 * i, y + 1, row, "CloseDoorOut"), "close the projecting gate");
                }
                String state = Blocks.state(world, x + 2 * i, y + 1, row);
                test.expect((i > 4 || BlockMotion.attachedTo(world, part, floor))
                    && BlockMotion.carry(world, new long[]{floor, part}, SOUTH)
                    && state.equals(Blocks.state(world, x + 2 * i, y + 1, row + 1)),
                    "carry the live state of " + parts[i] + " · " + state);
            }
            var moved = SignalTimer.at(world, x, y + 1, row + 1);
            test.expect(remaining > 0 && remaining < 21 && moved != null && moved.remaining() == remaining,
                "the button continues from its remaining signal steps · " + remaining);
        });
        test.step(88, () -> {
            var moved = SignalTimer.at(world, x, y + 1, row + 1);
            test.expect(moved != null && moved.remaining() == 0 && SignalFittings.control(parts[0]).read(world,
                BlockPos.pack(x, y + 1, row + 1)) == 0, "the button turns off at its new position");
            test.expect(SignalFittings.control(parts[1]).read(world, BlockPos.pack(x + 2, y + 1, row + 1)) == 1,
                "the carried lever holds its output");
            test.expect(SignalFittings.control(parts[1]).read(world, BlockPos.pack(x + 20, y + 2, row)) == 1,
                "a switch automatically follows the powered carriage without glue");
            KineticSource.set(world, x + 16, y, row, 0);
            for (int i = 0; i <= 20; i++) for (int h = 2; h >= 0; h--)
                for (int j = row; j <= row + 1; j++) if (!Blocks.isClear(Blocks.type(world, x + i, y + h, j)))
                    test.place(x + i, y + h, j, "air", UP);
        });
    }

    void schedule() {
        fittings();
        var sample = new ItemStack("Ingredient_Bar_Iron").withMetadata("Lot", com.hypixel.hytale.codec.Codec.INTEGER, 17);
        var bar = new SimpleItemContainer((short) 1);
        bar.setItemStackForSlot((short) 0, sample);
        test.step(35, () -> {
            for (int i = 0; i < DEVICES.length; i++) test.place(x + i, y, z, DEVICES[i], UP);
            test.place(x + 10, y, z + 1, "Rock_Stone", UP);
        });
        test.step(38, () -> {
            Controls.configure(world, x, y, z, 9);
            Controls.configure(world, x + 1, y, z, 3199);
            Controls.mode(world, x + 1, y, z, true, true);
            test.expect(press(x + 5, y, z), "a machine hand can flip the mounted toggle latch");
            ThresholdSwitch.at(world, x + 6, y, z).configure(17, 81, true, SignalReadings.Kind.AUTO);
            Instruments.configure(world, x + 9, y, z, 5, Instrument.Port.LEFT, Instrument.Mode.TEXT, 2, "HOIST", "");
            InstrumentUse.adjust(world, x + 13, y, z, false, null, false);
            test.expect(ItemPlacard.use(world, new Vector3i(x + 17, y, z), false, bar, (short) 0) == ItemPlacard.Action.MOUNTED
                && bar.isEmpty(), "pay a marked sample before moving a placard");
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
            test.expect(ItemPlacard.use(world, new Vector3i(x + 17, y, j), true, bar, (short) 0) == ItemPlacard.Action.TAKEN
                && sample.equals(bar.getItemStack((short) 0)), "a carried placard returns its one paid sample and metadata");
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
