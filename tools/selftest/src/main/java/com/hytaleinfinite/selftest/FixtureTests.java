package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;

/** One row of independently switched actuators. The pitch must survive both input edges. */
record FixtureTests(SelfTest test, World world, int x, int y, int z) {
    private static final String[] ROW = {"Signals_Note_Block", "Signals_Bell", "Signals_Gate",
        "Signals_Trapdoor", "Circuitry_Industrial_Door"};

    int schedule() {
        test.step(56, this::build);
        test.step(65, this::tune);
        test.step(72, () -> {
            check(0, "Pitch3");
            check(2, "Manual");
            check(3, "Manual");
            switchRow();
        });
        test.step(82, () -> {
            check(0, "Lit3");
            check(1, "Ring");
            tap(2);
            tap(3);
            for (int i = 2; i < ROW.length; i++) {
                check(i, "Open");
                test.expect(Blocks.type(world, x + 5 * i, y, z).getHitboxType().endsWith("_Open"),
                    "open passage through " + ROW[i]);
            }
            test.expect(Blocks.base(world, x + 20, y + 1, z) == Blocks.base(world, x + 20, y, z),
                "both blocks belong to the industrial door");
            switchRow();
        });
        test.step(92, () -> {
            check(0, "Pitch3");
            check(1, Blocks.DEFAULT_STATE);
            for (int i = 2; i < ROW.length; i++) {
                check(i, "Closed");
                test.expect(ROW[i].equals(Blocks.type(world, x + 5 * i, y, z).getHitboxType()),
                    "closed passage through " + ROW[i]);
            }
            test.place(x, y + 1, z, "Kinetic_Steel_Casing", Direction.UP);
            test.expect(Inspector.inspect(world, x, y, z).stream().anyMatch(line -> line.contains("Muted")),
                "a covered note block tells the player why it is silent");
        });
        return 93;
    }

    private void build() {
        for (int i = 0; i < ROW.length; i++) {
            int at = x + i * 5;
            for (int dy = 0; dy < 3; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    Blocks.place(world, at, y + dy, z + dz, "air", Direction.UP);
                }
            }
            test.place(at, y, z, ROW[i], Direction.UP);
            test.place(at, y, z + 1, "Signals_Lever", Direction.UP);
        }
        for (String voice : new String[]{"Wood", "Glass", "Bass", "Keys"}) {
            for (int n = 0; n < 25; n++) {
                test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Signals_" + voice + "_" + n, -1) >= 0,
                    voice + " note " + (n + 1) + " available");
            }
        }
        int row = z + 6;
        for (String metal : new String[]{"Kinetic_Riveted", "Kinetic_Verdigris", "Kinetic_Steel",
                "Circuitry_Graphite", "Circuitry_Hazard", "Circuitry_Enamel"}) {
            String[] shapes = {"Casing", "Slab", "Stairs", "Pillar", "Girder", "Railing", "Window", "Pane", "Vent", "Walkway"};
            for (int i = 0; i < shapes.length; i++) {
                Blocks.place(world, x + i * 2, y, row, "air", Direction.UP);
                test.place(x + i * 2, y, row, metal + "_" + shapes[i], Direction.UP);
            }
            row += 2;
        }
    }

    private void tune() {
        for (int n = 1; n <= 28; n++) {
            tap(0);
            check(0, n == 25 ? Blocks.DEFAULT_STATE : "Pitch" + n % 25);
        }
        tap(1);
        tap(2);
        tap(3);
    }

    private void switchRow() {
        for (int i = 0; i < ROW.length; i++) {
            test.expect(LeverInteraction.use(world, x + 5 * i, y, z + 1), "switch " + ROW[i]);
        }
    }

    private void tap(int i) {
        test.expect(LeverInteraction.use(world, x + 5 * i, y, z), "use " + ROW[i]);
    }

    private void check(int i, String expected) {
        String state = Blocks.state(world, x + i * 5, y, z);
        test.expect(expected.equals(state), ROW[i] + " " + expected + " (got " + state + ")");
    }
}
