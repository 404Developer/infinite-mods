package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.DaylightSensor;
import com.hytaleinfinite.signals.DaylightSensor.Sky;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalLogic;
import com.hytaleinfinite.signals.SignalNetwork;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** Six independent sight lines. Check them at signal boundaries even when world ticks fall between. */
final class InputSensorTests {
    private static final String OBSERVER = "Signals_Observer";
    private static final String SENSOR = "Signals_Daylight_Sensor";
    private static final String STONE = "Rock_Stone";
    private static final String WIRE = "Signals_Wire";
    private static final String LEVER = "Signals_Lever";
    private static final String DISPLAY = "Signals_Display";

    private record Row(int i, int j, Direction view) {
        Direction side() { return view.dx == 0 ? EAST : SOUTH; }
    }

    private static final List<Row> ROWS = List.of(
        new Row(18, 4, DOWN), new Row(23, 4, UP), new Row(28, 4, NORTH),
        new Row(18, 9, SOUTH), new Row(23, 9, WEST), new Row(28, 9, EAST));

    private final SelfTest test;
    private final World world;
    private final SignalNetwork signals;
    private final int x, y, z;
    private long start;
    private int checked;

    InputSensorTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.signals = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(219, this::timeOfDay);
        test.step(220, this::build);
        for (int tick = 223; tick <= 234; tick++) {
            test.step(tick, this::quiet);
        }
        test.step(225, () -> {
            sunlight(false, true);
            use(18, 13);
        });
        test.step(230, () -> {
            sunlight(true, true);
            put(18, 2, 13, "air");
        });
        test.step(235, this::change);
        for (int tick = 236; tick <= 265; tick++) {
            test.step(tick, this::trace);
        }
        test.step(266, () -> {
            test.expect(checked == 12, "checked the entire observer pulse and the following quiet steps");
            // Rebuild facing an empty cell. Its previous sight line contained a lever.
            put(28, 0, 4, "air");
            test.place(x + 28, y, z + 4, OBSERVER, WEST);
        });
        for (int tick = 269; tick <= 280; tick++) {
            test.step(tick, this::quiet);
        }
        test.step(285, () -> {
            sunlight(true, false);
            use(18, 13);
        });
        test.step(290, () -> {
            sunlight(false, false);
            put(18, 2, 13, STONE);
        });
        test.step(346, () -> sunlight(false, true));
        // Other tests count idle network solves. Leave no sky-dependent source running.
        test.step(350, this::clear);
        return 351;
    }

    private void clear() {
        for (int i = 16; i <= 30; i++) {
            for (int j = 2; j <= 14; j++) {
                for (int h = -2; h <= 2; h++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private void put(int i, int h, int j, String id) {
        test.place(x + i, y + h, z + j, id, UP);
    }

    private void use(int i, int j) {
        test.expect(LeverInteraction.use(world, x + i, y, z + j), "use the sensor or lever at " + i + ", " + j);
    }

    private void build() {
        for (Row row : ROWS) {
            Direction d = row.view;
            int i = row.i, j = row.j;
            test.place(x + i, y, z + j, OBSERVER, d);
            if (d != UP) {
                String seen = switch (d) {
                    case NORTH, WEST -> LEVER;
                    case EAST -> DISPLAY;
                    default -> STONE;
                };
                put(i + d.dx, d.dy, j + d.dz, seen);
            }
            if (d == DOWN) {
                put(i, 1, j, STONE); // Strong power also travels through the block at the rear.
                put(i, 2, j, WIRE);
            } else {
                put(i - d.dx, -d.dy, j - d.dz, WIRE);
            }
            put(i + row.side().dx, 0, j + row.side().dz, DISPLAY);
        }
        put(30, 0, 9, LEVER);
        put(18, 0, 13, SENSOR);
        put(19, 0, 13, WIRE);
        put(18, -1, 13, STONE);
        put(18, -2, 13, WIRE);
        put(18, 2, 13, STONE);
    }

    private void quiet() {
        boolean idle = true;
        for (Row row : ROWS) {
            var sensor = SignalLogic.at(world, x + row.i, y, z + row.j);
            idle &= sensor != null && sensor.output() == 0 && sensor.remaining() == 0;
        }
        test.expect(idle, "a new or turned observer takes a baseline without pulsing");
    }

    private void change() {
        test.expect(!LeverInteraction.use(world, x + 18, y, z + 4), "an observer needs no manual setting");
        test.expect(Inspector.inspect(world, x + 18, y, z + 4).contains("Watching down · output up"),
            "the probe explains which side is being watched and which sends the pulse");
        put(18, -1, 4, "air");                     // DOWN sees a broken block.
        put(23, 1, 4, STONE);                      // UP sees a new block.
        put(28, 0, 3, "air");
        test.place(x + 28, y, z + 3, LEVER, EAST); // NORTH sees only a change of rotation.
        put(18, 0, 10, "air");                     // SOUTH will see a burst of changes.
        use(22, 9);                                // WEST sees a new interaction state.
        use(30, 9);                                // EAST sees a display updated by this step's solve.
        start = signals.stepCount();
    }

    private void trace() {
        int step = (int) (signals.stepCount() - start);
        if (step == checked || step > 12) {
            return;
        }
        test.expect(step == checked + 1, "sample observer step " + step);
        checked = step;
        // The edit is first observed on step 1. Two whole steps later, the pulse begins.
        int power = step == 3 || step == 4 ? 15 : 0;
        int remaining = step <= 4 ? (step % 2 == 0 ? 1 : 2) : 0;
        for (Row row : ROWS) {
            int cx = x + row.i, cz = z + row.j;
            Direction d = row.view;
            Direction side = row.side();
            var sensor = SignalLogic.at(world, cx, y, cz);
            int rear = signals.strength(cx - d.dx, d == DOWN ? y + 2 : y - d.dy, cz - d.dz);
            String picture = power == 0 ? Blocks.DEFAULT_STATE : "On";
            test.expect(sensor.output() == power && sensor.remaining() == remaining
                && signals.strength(cx, y, cz) == power && rear == power
                && SignalInputs.level(world, cx + side.dx, y, cz + side.dz, side.opposite()) == 0
                && picture.equals(Blocks.state(world, cx, y, cz)),
                d + " observer step " + step + " expects " + power + " only behind it, got " + rear);
            if (d == UP && (step == 1 || step == 3)) {
                saved(sensor, 11, power, remaining);
            }
        }
        if (step == 1) {
            put(18, 0, 10, STONE);
        } else if (step == 3) {
            put(18, 0, 10, "air");
        }
    }

    private void saved(SignalLogic part, int kind, int power, int remaining) {
        var saved = SignalLogic.CODEC.encode(part, new ExtraInfo()).asDocument();
        var copy = SignalLogic.CODEC.decode(saved, new ExtraInfo());
        test.expect(saved.getInt32("Kind").getValue() == kind && copy.remaining() == remaining
            && copy.output() == power && copy.inverted() == part.inverted()
            && saved.equals(SignalLogic.CODEC.encode(copy, new ExtraInfo())),
            "a sensor keeps its kind, mode, strength and countdown across a save");
    }

    private void sunlight(boolean inverted, boolean covered) {
        int cx = x + 18, cz = z + 13;
        var sensor = SignalLogic.at(world, cx, y, cz);
        int power = signals.strength(cx, y, cz);
        String picture = inverted ? "Inverted" + power : power == 0 ? Blocks.DEFAULT_STATE : "Level" + power;
        // This fixture runs in a generated world. An uncovered sensor can still be in rain or a storm.
        var sky = DaylightParityTests.skyAt(world,cx,y,cz);
        String weather = switch (sky) { case CLEAR -> ""; case RAIN -> ", rain"; case STORM -> ", storm"; };
        // A single block overhead leaves the light from all around it.
        String mode = (inverted ? "Inverted" : "Daylight") + (covered ? " · shaded, light 14 / 15" : " · open sky") + weather;
        test.expect(sensor.inverted() == inverted && sensor.output() == power && Inspector.inspect(world, cx, y, cz).contains(mode)
            && picture.equals(Blocks.state(world, cx, y, cz))
            && signals.strength(cx + 1, y, cz) == power && signals.strength(cx, y - 2, cz) == 0,
            "daylight " + mode + " sends weak power to adjacent wire and shows " + picture);
        var time = world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType());
        int now = time.getGameDateTime().toLocalTime().toSecondOfDay();
        // The one-second sample can be just across a level boundary.
        test.expect(Math.abs(power - DaylightSensor.strength(now, covered ? 14 : 15, sky, inverted)) <= 1,
            "the sensor follows the game clock and local weather " + sky + " at " + now + " / " + power);
        saved(sensor, 10, power, 0);
    }

    private void timeOfDay() {
        int rise = WorldTimeResource.SUNRISE_SECONDS;
        int day = WorldTimeResource.DAYTIME_SECONDS;
        int noon = rise + day / 2;
        int midnight = noon + WorldTimeResource.SECONDS_PER_DAY / 2;
        test.expect(DaylightSensor.strength(noon, 15, Sky.CLEAR, false) == 15 && DaylightSensor.strength(noon, 15, Sky.CLEAR, true) == 0
            && DaylightSensor.strength(midnight, 15, Sky.CLEAR, false) == 0 && DaylightSensor.strength(midnight, 15, Sky.CLEAR, true) == 11,
            "clear noon and midnight distinguish sunlight and inverted skylight");
        test.expect(DaylightSensor.strength(noon, 0, Sky.CLEAR, false) == 0 && DaylightSensor.strength(noon, 0, Sky.CLEAR, true) == 15
            && DaylightSensor.strength(midnight, 0, Sky.CLEAR, false) == 0 && DaylightSensor.strength(midnight, 0, Sky.CLEAR, true) == 15,
            "covering the sensor works at any hour");
        int levels = 0;
        for (int second = 0; second < WorldTimeResource.SECONDS_PER_DAY; second += 30) {
            int value = DaylightSensor.strength(second, 15, Sky.CLEAR, false);
            levels |= 1 << value;
        }
        test.expect(levels == 0xffff, "the day passes through every signal strength");
    }
}
