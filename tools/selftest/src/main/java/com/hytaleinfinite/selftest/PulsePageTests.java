package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.ui.PulsePage;
import com.hytaleinfinite.signals.SignalPlacement;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Open the real settings drawers and check their actions against the next settled circuit. */
record PulsePageTests(SelfTest test, World world, int x, int y, int z) {
    private static final String[] IDS = {"Kinetic_Analog_Lever", "Kinetic_Pulse_Repeater",
        "Kinetic_Pulse_Extender", "Kinetic_Timer"};

    private PulsePage page(PretendPlayer player, int index) {
        return PulsePage.open(player.ref(), BlockModule.getBlockEntity(world, x + 3 * index, y, z));
    }

    void use(ScreenTests screens, PretendPlayer player, Runnable then) {
        for (int i = 0; i < IDS.length; i++) {
            for (int j = -1; j <= 1; j++) {
                Blocks.place(world, x + 3 * i, y, z + j, "air", UP);
            }
            test.expect(Blocks.place(world, x + 3 * i, y, z, IDS[i], SignalPlacement.along(0, 1)),
                "place " + IDS[i] + " for its screen");
        }
        test.place(x, y, z + 1, "Signals_Display", UP);
        test.later(5, () -> {
            for (int i = 0; i < IDS.length; i++) {
                screens.checkFeed(IDS[i], page(player, i), i == 3);
            }
            player.open(page(player, 0));
        });
        test.later(8, () -> {
            player.click("Medium");
            player.click("Plus");
        });
        test.later(14, () -> {
            test.expect("9 / 15".equals(player.text("Setting")) && Controls.setting(world, x, y, z) == 9
                && player.seen().contains("#Level9") && !player.seen().contains("#Level10")
                && SignalInputs.level(world, x, y, z + 1) == 9,
                "the preset and fine button put nine on the lever, live meter and neighbour");
            screens.checkFeed("a powered lever", page(player, 0), true);
            player.click("Long");
            player.click("More");
        });
        test.later(18, () -> {
            test.expect(Controls.setting(world, x, y, z) == 15, "the lever stops at maximum strength");
            player.click("Reset");
            player.click(BlockScreen.CLOSE);
        });
        test.later(22, () -> {
            test.expect(SignalInputs.level(world, x, y, z + 1) == 0, "reset turns the lever off");
            player.open(page(player, 1));
        });
        test.later(25, () -> {
            player.click("Short");
            player.click("Minus");
            player.click("Invert");
            player.click("Queue");
        });
        test.later(29, () -> {
            test.expect("0.20 s".equals(player.text("Setting")) && Controls.setting(world, x + 3, y, z) == 4,
                "pulse delay adjusts in twentieths of a second");
            test.expect(Controls.inverted(world, x + 3, y, z) && Controls.queue(world, x + 3, y, z)
                && Controls.output(world, x + 3, y, z) == 15, "an inverted queued repeater idles high");
            player.click(BlockScreen.CLOSE);
        });
        test.later(32, () -> player.open(page(player, 2)));
        test.later(35, () -> {
            player.click("Long");
            player.click("Less");
        });
        test.later(39, () -> {
            test.expect("29.00 s".equals(player.text("Setting")) && Controls.setting(world, x + 6, y, z) == 580,
                "the extender keeps its own delay and coarse adjustment");
            player.click(BlockScreen.CLOSE);
        });
        test.later(42, () -> player.open(page(player, 3)));
        test.later(45, () -> {
            player.click("Short");
            player.click("Less");
        });
        test.later(50, () -> {
            test.expect(Controls.setting(world, x + 9, y, z) == 2, "the timer respects its minimum period");
            test.place(x + 9, y, z - 1, "Signals_Constant", UP);
            player.click("Hour");
            player.click("Minute");
            player.click("Invert");
        });
        test.later(54, () -> {
            test.expect("60:00.00".equals(player.text("Setting")) && Controls.setting(world, x + 9, y, z) == 72_000
                && Controls.output(world, x + 9, y, z) == 15, "an inhibited inverted timer rests high at the one hour limit");
            player.click("BackMinute");
        });
        test.later(58, () -> {
            test.expect(Controls.setting(world, x + 9, y, z) == 70_800, "subtract a minute from the timer");
            player.click("Invert");
            player.click("Reset");
        });
        test.later(64, () -> {
            screens.checkFeed("a stopped timer", page(player, 3), false);
            test.expect("1.00 s".equals(player.text("Setting")) && Controls.setting(world, x + 9, y, z) == 20,
                "the timer resets to one second");
            player.click(BlockScreen.CLOSE);
        });
        test.later(67, then);
    }
}
