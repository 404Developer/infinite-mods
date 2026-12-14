package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.SolarPanel;
import com.hytaleinfinite.circuitry.energy.SolarPanels;

/** Test the daylight boundaries without changing the world clock. Two shaded panels start with a known charge. */
record SolarTests(SelfTest test, World world, int x, int y, int z) {
    private static final String PANEL = "Circuitry_Solar_Panel";
    private static final String BATTERY = "Circuitry_Battery";

    int schedule() {
        test.step(215, this::build);
        test.step(230, this::shade);
        test.step(253, this::export);
        test.step(270, this::exposed);
        test.step(284, this::coverAgain);
        test.step(298, () -> test.expect(roof(8) && !panel(8).generating(),
            "an upper solar panel shades the one beneath it"));
        test.step(300, this::clear);
        return 301;
    }

    private void clear() {
        for (int dx : new int[]{3, 4, 8, 9, 10}) {
            for (int dy = 0; dy <= 5; dy++) {
                Blocks.place(world, x + dx, y + dy, z + 22, "air", Direction.UP);
            }
        }
    }

    private void put(int dx, int dy, String id) {
        test.place(x + dx, y + dy, z + 22, id, Direction.UP);
    }

    private void build() {
        int rise = WorldTimeResource.SUNRISE_SECONDS;
        int set = rise + WorldTimeResource.DAYTIME_SECONDS;
        test.expect(!SolarPanel.daylight(rise - 1) && SolarPanel.daylight(rise)
            && SolarPanel.daylight(set - 1) && !SolarPanel.daylight(set), "solar follows sunrise and sunset");
        test.expect(SolarPanel.production(true, false, 100) == 8 && SolarPanel.production(true, false, 3) == 3
            && SolarPanel.production(true, false, 0) == 0 && SolarPanel.production(false, false, 100) == 0
            && SolarPanel.production(true, true, 100) == 0, "solar checks room, daytime and the roof");
        clear();
        put(3, 1, "Rock_Stone");
        put(8, 5, "Rock_Stone");
        put(3, 0, PANEL);
        put(8, 0, PANEL);
        put(4, 0, BATTERY);
        put(9, 0, "Circuitry_Cable");
        put(10, 0, BATTERY);
    }

    private SolarPanel panel(int dx) {
        return SolarPanels.at(world, x + dx, y, z + 22);
    }

    private boolean roof(int dx) {
        return Inspector.inspect(world, x + dx, y, z + 22).contains("Sunlight blocked above the panel");
    }

    private long stored(int dx) {
        return EnergyLookup.find(world, x + dx, y, z + 22, null).getAmount();
    }

    @SuppressWarnings("deprecation")
    private void shade() {
        test.expect(roof(3) && roof(8) && stored(4) == 0 && stored(10) == 0,
            "both a close and a high roof block the panel");
        for (int dx : new int[]{3, 8}) {
            SolarPanel panel = panel(dx);
            test.expect(!panel.generating() && !panel.canInsert() && panel.insert(200, false) == 0
                && panel.getAmount() == 0, "a covered panel accepts no power and makes none");
            panel.setEnergy(512);
            SolarPanel copy = SolarPanel.CODEC.decode(SolarPanel.CODEC.encode(panel));
            test.expect(copy.extract(512, true) == 64 && copy.getAmount() == 512
                && copy.extract(512, false) == 64 && copy.getAmount() == 448 && panel.getAmount() == 512,
                "a saved solar reserve obeys the transfer limit and simulation");
        }
    }

    private void export() {
        test.expect(stored(3) == 0 && stored(4) == 512, "a shaded panel can empty into an adjacent battery");
        test.expect(stored(8) == 0 && stored(10) == 512, "a shaded panel can empty through a cable");
        put(3, 1, "air");
        put(8, 5, "air");
    }

    private void exposed() {
        boolean day = SolarPanels.daylight(world);
        for (int dx : new int[]{3, 8}) {
            test.expect(!roof(dx) && panel(dx).generating() == day,
                "after uncovering a panel its output follows the actual world clock");
            var reading = SignalReadings.read(world, x + dx, y, z + 22, SignalReadings.Kind.ACTIVITY);
            String expected = day ? "On" : Blocks.DEFAULT_STATE;
            test.expect(reading != null && reading.level() == (day ? 15 : 0)
                && expected.equals(Blocks.state(world, x + dx, y, z + 22)), "solar activity matches its visible state");
        }
        put(3, 3, "Rock_Stone");
    }

    private void coverAgain() {
        test.expect(roof(3) && !panel(3).generating() && !roof(8)
            && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 3, y, z + 22)),
            "a new roof switches off only the shaded panel");
        put(8, 4, PANEL);
    }
}
