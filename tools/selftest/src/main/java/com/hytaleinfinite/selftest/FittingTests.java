package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;

/** Exercise each finish through placement, signal, manual latch, power cycle and release. */
record FittingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String[] THEMES = {"Kinetic_Riveted", "Kinetic_Verdigris", "Kinetic_Steel", "Kinetic_Lacquer",
        "Kinetic_Gilt", "Kinetic_Porcelain", "Circuitry_Enamel", "Circuitry_Graphite", "Circuitry_Hazard",
        "Circuitry_Marine", "Circuitry_Violet", "Circuitry_Jade"};
    private static final String[] PARTS = {"Strip_Light", "Floor_Hatch", "Service_Shutter"};

    int schedule() {
        for (int i = 0; i < THEMES.length; i++) {
            for (int j = 0; j < PARTS.length; j++) {
                exercise(THEMES[i] + "_" + PARTS[j], x + 2 + 4 * (i % 6), z + 2 + 4 * (i / 6 * 3 + j), j == 0);
            }
        }
        return 94;
    }

    private void exercise(String id, int a, int b, boolean lamp) {
        String on = lamp ? "On" : "Open";
        String off = lamp ? Blocks.DEFAULT_STATE : "Closed";
        String openBox = id.substring(0, id.indexOf('_')) + (id.endsWith("Hatch") ? "_Floor_Hatch_Open" : "_Service_Shutter_Open");
        Runnable low = () -> Blocks.place(world, a, y, b + 1, "air", Direction.UP);
        Runnable high = () -> test.place(a, y, b + 1, "Signals_Constant", Direction.UP);
        Runnable use = () -> test.expect(SignalFittings.toggle(world, a, y, b), id + " accepts the wrench");
        test.step(1, () -> {
            low.run();
            Blocks.place(world, a, y, b, "air", Direction.UP);
        });
        test.step(5, () -> test.place(a, y, b, id, Direction.SOUTH));
        test.step(14, high);
        test.step(25, () -> {
            var type = Blocks.type(world, a, y, b);
            test.expect(on.equals(Blocks.state(world, a, y, b)) && SignalInputs.level(world, a, y, b) > 0
                && type != null && (lamp || openBox.equals(type.getHitboxType()) && type.getCustomModelAnimation() != null),
                id + " responds with a lit lens or a clear opening");
            use.run();
        });
        test.step(29, low);
        test.step(40, () -> {
            test.expect(off.equals(Blocks.state(world, a, y, b)) && id.equals(Blocks.type(world, a, y, b).getHitboxType()),
                id + " turns off and restores full collision");
            use.run();
        });
        test.step(51, high);
        test.step(63, low);
        test.step(75, () -> {
            test.expect("Manual".equals(Blocks.state(world, a, y, b)), id + " keeps its manual latch after a pulse");
            use.run();
        });
        test.step(90, () -> test.expect(off.equals(Blocks.state(world, a, y, b)), id + " releases on a second use"));
    }
}
