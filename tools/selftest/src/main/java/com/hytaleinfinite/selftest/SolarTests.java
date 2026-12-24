package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.SolarPanel;
import com.hytaleinfinite.circuitry.energy.SolarPanels;
import java.util.List;

/** One array follows the sun. Two shaded arrays check delivery with different controller facings. */
record SolarTests(SelfTest test, World world, int x, int y, int z) {
    private static final String PANEL = "Circuitry_Solar_Panel";
    private static final String CELL = "Circuitry_Solar_Cell";
    private static final String FRAME = "Circuitry_Machine_Frame";
    private static final String PISTON = "Circuitry_Piston";
    private static final String BATTERY = "Circuitry_Battery";
    private static final String STONE = "Rock_Stone";

    int schedule() {
        Array sun = new Array(x + 4, z + 21);
        Array shade = new Array(x + 10, z + 24);
        Array turned = new Array(x + 28, z + 22, true);
        test.step(0, this::clear);
        test.step(1, () -> turned.put(0, 4, 0, STONE));
        test.step(3, () -> {
            turned.put(0, 0, 1, "Circuitry_Cable");
            turned.put(0, 0, 2, BATTERY);
        });
        test.step(215, () -> {
            turned.outlets();
            test.expect(turned.panel().ratedPower() == 448 && sun.panel().ratedPower() == 64,
                "four prism cores raise a rotated panel's rating sevenfold, even when shaded");
            turned.panel().setEnergy(2_048);
        });
        test.step(240, () -> test.expect(turned.stored(0, 0, 2) == 2_048 && turned.panel().getAmount() == 0,
            "a rotated controller sends power through a cable placed before assembly"));
        test.step(1, this::limits);
        test.step(1, () -> shade.put(0, 4, 0, STONE));
        for (Array array : List.of(sun, shade, turned)) {
            test.step(2, array::base);
            test.step(5, array::parts);
            test.step(9, array::lastCell);
            test.step(13, array::fitting);
            test.step(75, array::unfolding);
            test.step(215, array::complete);
        }

        Trace trace = new Trace();
        test.step(242, () -> turned.put(0, 4, 0, "air"));
        int steady = 242 + 3 * world.getTps();
        test.step(steady, () -> {
            long before = turned.stored(0, 0, 2);
            test.later(world.getTps(), () -> {
                if (!trace.alwaysDay) return;
                long received = turned.stored(0, 0, 2) - before;
                test.expect(turned.panel().getAmount() == 0 && turned.panel().generating() && received == 8960,
                    "an uncovered rotated grade-seven panel exports all 8960 E/s into a real cable (" + received + " E)");
            });
        });
        for (int tick = 10; tick <= 535; tick++) {
            test.step(tick, () -> trace.watch(sun, shade));
        }

        test.step(215, () -> {
            sun.checkSky(trace);
            shade.outlets();
            sun.put(0, 2, 0, STONE);
            shade.parked();
            shade.put(0, 0, 2, BATTERY); // Next to a piston, outside the three outputs.
            shade.put(1, 0, 0, BATTERY);
            shade.panel().setEnergy(1_536);
        });
        test.step(235, () -> {
            test.expect(shade.stored(1, 0, 0) == 1_536 && shade.panel().getAmount() == 0,
                "a parked array sends its reserve through the right outlet");
            shade.put(1, 0, 0, "air");
            shade.put(-1, 0, 0, "Circuitry_Cable");
            shade.put(-2, 0, 0, BATTERY);
            shade.panel().setEnergy(2_048);
        });
        test.step(260, () -> {
            test.expect(shade.stored(-2, 0, 0) == 2_048 && shade.panel().getAmount() == 0,
                "the opposite outlet sends the entire reserve along a cable");
            shade.put(-1, 0, 0, "air");
            shade.put(-2, 0, 0, "air");
            shade.put(0, -1, 0, BATTERY);
            shade.panel().setEnergy(768);
        });
        test.step(280, () -> {
            test.expect(shade.stored(0, -1, 0) == 768 && shade.panel().getAmount() == 0,
                "the outlet underneath the controller also works while parked");
            test.expect(shade.stored(0, 0, 2) == 0, "a battery touching the piston receives no power");
            shade.put(0, -1, 0, "air");
            shade.put(0, 0, 2, "air");
            shade.panel().setEnergy(4_096);
        });
        test.step(291, () -> shade.put(1, 1, 1, "air"));
        test.step(301, shade::broken);
        test.step(316, shade::restore);
        test.step(320, shade::fitting);
        test.step(382, shade::unfolding);
        // At sunrise a stroke already in progress must finish before the wings can fold.
        test.step(366, () -> {
            sun.parked();
            sun.put(0, 2, 0, "air");
        });
        test.step(468, () -> sun.checkSky(trace));
        test.step(536, () -> {
            sun.checkSky(trace);
            shade.complete();
            shade.parked();
            test.expect(shade.panel().getAmount() == 4_096, "reassembly preserves the solar reserve exactly");
            test.expect(!trace.earlyPower, "neither array produces before its wings are fully open");
            if (trace.alwaysDay) {
                test.expect(trace.closed && trace.reopened, "shade closes the wings and clearing it starts a new opening");
                test.expect(trace.folding && trace.rising && sun.panel().produced() >= 64 * 20 / world.getTps()
                    && sun.panel().produced() <= Math.ceil(64 * 20.0 / world.getTps()),
                    "the screen follows both strokes before full daylight generation returns");
            }
        });
        // Leave both assembled for the screen checks. The next run clears both sites.
        return 600;
    }

    private void clear() {
        for (int dx = 1; dx <= 30; dx++) {
            if (dx > 12 && dx < 26) continue;
            for (int dz = 18; dz <= 27; dz++) {
                for (int dy = -1; dy <= 5; dy++) {
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                }
            }
        }
    }

    @SuppressWarnings("deprecation")
    private void limits() {
        int rise = WorldTimeResource.SUNRISE_SECONDS;
        int set = rise + WorldTimeResource.DAYTIME_SECONDS;
        test.expect(!SolarPanel.daylight(rise - 1) && SolarPanel.daylight(rise)
            && SolarPanel.daylight(set - 1) && !SolarPanel.daylight(set), "solar follows sunrise and sunset");
        test.expect(SolarPanel.production(true, false, 100) == 64 && SolarPanel.production(true, false, 3) == 3
            && SolarPanel.production(true, false, 0) == 0 && SolarPanel.production(false, false, 100) == 0
            && SolarPanel.production(true, true, 100) == 0, "solar checks room, daylight and shade");
        SolarPanel panel = new SolarPanel();
        panel.setEnergy(300_000);
        SolarPanel copy = SolarPanel.CODEC.decode(SolarPanel.CODEC.encode(panel));
        test.expect(panel.getCapacity() == 250_000 && panel.getAmount() == 250_000 && !panel.canInsert()
            && copy.extract(1_000, true) == 512 && copy.getAmount() == 250_000
            && copy.extract(1_000, false) == 512 && copy.getAmount() == 249_488 && panel.getAmount() == 250_000,
            "the saved solar reserve respects capacity, simulation and the transfer limit");
    }

    /** Watch actual states without changing the world's time or assuming the test starts at noon. */
    private final class Trace {
        boolean earlyPower, closed, reopened, folding, rising;
        boolean alwaysDay = true;
        boolean day;
        long lastChange;

        void watch(Array sun, Array shade) {
            boolean now = SolarPanels.daylight(world);
            if (day != now) {
                lastChange = world.getTick();
                day = now;
            }
            alwaysDay &= now;
            String state = sun.state();
            closed |= "Closing".equals(state);
            reopened |= closed && "Opening".equals(state);
            if ("Closing".equals(state) || "Opening".equals(state)) {
                double position = sun.panel().extension(world, state);
                if (position > 0.35 && position < 0.65) {
                    folding |= "Closing".equals(state);
                    rising |= reopened && "Opening".equals(state);
                }
            }
            earlyPower |= sun.early() || shade.early();
        }
    }

    private final class Array {
        final int cx, cz;
        final boolean turned;

        Array(int cx, int cz) { this(cx, cz, false); }

        Array(int cx, int cz, boolean turned) {
            this.turned = turned;
            this.cx = cx;
            this.cz = cz;
        }

        void put(int dx, int dy, int dz, String block) {
            test.place(cx + dx, y + dy, cz + dz, block, Direction.UP);
        }

        SolarPanel panel() { return SolarPanels.at(world, cx, y, cz); }
        String state() { return Blocks.state(world, cx, y, cz); }
        boolean ready() { return Assemblies.isReady(world, cx, y, cz); }
        List<Assemblies.Missing> missing() { return Assemblies.of(world).missing(cx, y, cz); }
        boolean covered() { return Inspector.inspect(world, cx, y, cz).contains("Sunlight blocked above the panel"); }

        long stored(int dx, int dy, int dz) {
            return EnergyLookup.find(world, cx + dx, y + dy, cz + dz, null).getAmount();
        }

        boolean early() {
            SolarPanel p = panel();
            return p != null && p.generating() && (!ready() || !"On".equals(state()));
        }

        void base() {
            RotationTuple facing = RotationTuple.NONE;
            if (!turned) {
                for (RotationTuple rotation : RotationTuple.VALUES) {
                    if (Blocks.rotate(rotation, 0, 1, 0).y == 1 && Blocks.rotate(rotation, 1, 0, 0).z == 1) {
                        facing = rotation;
                        break;
                    }
                }
            }
            test.expect(Blocks.place(world, cx, y, cz, PANEL, facing), "place a solar controller");
        }

        void parts() {
            List<Assemblies.Missing> list = missing();
            test.expect(list.size() == 15 && list.stream().allMatch(Assemblies.Missing::clear)
                && list.stream().filter(m -> m.part().equals(FRAME)).count() == 4
                && list.stream().filter(m -> m.part().equals(PISTON)).count() == 2
                && list.stream().filter(m -> m.part().equals(CELL)).count() == 9,
                "the bare controller calls for four frames, two pistons and nine solar cells");
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if ((turned ? dx : dz) != 0) {
                        put(dx, 0, dz, (turned ? dz : dx) == 0 ? PISTON : turned ? "Circuitry_Core_Prism" : FRAME);
                    }
                    if (dx != 0 || dz != 0) {
                        put(dx, 1, dz, CELL);
                    }
                }
            }
        }

        void lastCell() {
            test.expect(missing().equals(List.of(new Assemblies.Missing(BlockPos.pack(cx, y + 1, cz), CELL, true)))
                && !ready() && panel().getAmount() == 0 && !panel().generating()
                && EnergyLookup.find(world, cx, y, cz, null) == null, "the missing center cell prevents generation and export");
            put(0, 1, 0, CELL);
        }

        void fitting() {
            test.expect(Assembly.FIT.equals(state()) && !ready() && !panel().generating()
                && EnergyLookup.find(world, cx, y, cz, null) == null, "the last solar cell starts the collapse with the outlets closed");
        }

        void unfolding() {
            test.expect(Assembly.UNFOLD.equals(state()) && !ready() && !panel().generating()
                && EnergyLookup.find(world, cx, y, cz, null) == null, "the solar lift follows the collapse before power is available");
        }

        void complete() {
            long pos = BlockPos.pack(cx, y, cz);
            long[] parts = Assemblies.parts(world, pos);
            boolean joined = ready() && missing().isEmpty() && parts.length == 15;
            for (long part : parts) {
                joined &= Assemblies.base(world, part) == pos
                    && Blocks.state(world, BlockPos.x(part), BlockPos.y(part), BlockPos.z(part))
                        .startsWith("BuiltSolar_Panel_");
            }
            test.expect(joined, "all fifteen parts belong to the finished solar controller");
        }

        void outlets() {
            boolean correct = true;
            for (Direction face : Direction.ALL) {
                boolean output = face == Direction.DOWN || (turned ? face.dz : face.dx) != 0;
                correct &= EnergyLookup.connects(world, cx, y, cz, face) == output
                    && !EnergyLookup.connects(world, cx, y + 1, cz, face);
                var port = EnergyLookup.find(world, cx, y, cz, face);
                correct &= output ? port != null && port.canExtract() && !port.canInsert() : port == null;
                correct &= EnergyLookup.find(world, cx, y + 1, cz, face) == null;
            }
            test.expect(correct, "only the two gaps and underside of the solar controller expose power");
        }

        void checkSky(Trace trace) {
            test.expect(!covered(), "the array's own cells leave the sky clear");
            if (world.getTick() - trace.lastChange < 5L * world.getTps()) {
                return; // The wings may be moving if the sun has just risen or set.
            }
            boolean day = SolarPanels.daylight(world);
            var activity = SignalReadings.read(world, cx, y, cz, SignalReadings.Kind.ACTIVITY);
            test.expect((day ? "On" : Assembly.BUILT).equals(state()) && panel().generating() == day
                && (!day || panel().getAmount() > 0), "the uncovered array follows the world clock");
            test.expect(activity != null && activity.level() == (day ? 15 : 0), "a reader sees actual solar generation");
        }

        void parked() {
            test.expect(ready() && covered() && Assembly.BUILT.equals(state()) && !panel().generating(),
                "a roof parks the complete array and stops generation");
        }

        void broken() {
            test.expect(!ready() && Blocks.DEFAULT_STATE.equals(state()) && !panel().generating()
                && missing().equals(List.of(new Assemblies.Missing(BlockPos.pack(cx + 1, y + 1, cz + 1), CELL, true)))
                && Blocks.DEFAULT_STATE.equals(Blocks.state(world, cx, y + 1, cz))
                && EnergyLookup.find(world, cx, y, cz, null) == null, "losing a corner cell releases the parts and closes the outlets");
            put(1, 0, 0, BATTERY);
        }

        void restore() {
            test.expect(panel().getAmount() == 4_096 && stored(1, 0, 0) == 0,
                "a broken array keeps its reserve while a battery waits at its port");
            put(1, 0, 0, "air");
            put(1, 1, 1, CELL);
        }
    }
}
