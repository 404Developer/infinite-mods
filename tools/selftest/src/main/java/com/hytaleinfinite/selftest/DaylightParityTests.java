package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.weather.resources.WeatherResource;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.asset.type.weather.config.Weather;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.EnvironmentSection;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.signals.DaylightSensor;
import com.hytaleinfinite.signals.DaylightSensor.Sky;
import java.util.ArrayList;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** A Daylight Sensor follows the light that reaches it, through a partial roof and through bad weather. */
final class DaylightParityTests {
    private static final String SENSOR = "Signals_Daylight_Sensor", STONE = "Rock_Stone", LEAVES = "Plant_Leaves_Oak",
        GLASS = "Glass_Test_White";

    /** Every row is built four times. The light is what a sensor below it should be able to collect. */
    private enum Roof {
        NONE(15), PLATE(14), GLAZED(15), LEAFY(11), SEALED(0), WIDE(12), TUNNEL(9);

        final int light;

        Roof(int light) { this.light = light; }
    }

    /** One cell's own surroundings, so that the weather there changes nothing for the other tests. */
    private record Spot(int x, int z, String weather, Sky sky) {}

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Spot> spots = new ArrayList<>();
    private int[] areas;
    private int usual;

    DaylightParityTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(2, this::table);
        int n = 0;
        for (var roof : Roof.values()) {
            for (var front : List.of(EAST, SOUTH, WEST, NORTH)) {
                int turn = n % 4;
                var rig = switch (roof) {
                    case WIDE -> new Rig(test, world, x + 3 + turn * 7, y, z + 19, front);
                    case TUNNEL -> new Rig(test, world, x + 4 + turn * 8 - 2 * front.dx, y, z + 27 - 2 * front.dz, front);
                    default -> new Rig(test, world, x + 2 + n % 6 * 4, y, z + 2 + n / 6 * 4, front);
                };
                test.step(3, () -> build(roof, rig));
                test.step(50, () -> expect(roof, rig, roof.light));
                if (roof == Roof.SEALED) {
                    test.step(51, () -> rig.put(1, 0, 0, "air"));
                    // The sky is above the cell that opened.
                    test.step(98, () -> expect(roof, rig, 14));
                }
                n++;
            }
        }
        weather();
        return 160;
    }

    private void table() {
        int noon = WorldTimeResource.SUNRISE_SECONDS + WorldTimeResource.DAYTIME_SECONDS / 2;
        int midnight = noon + WorldTimeResource.SECONDS_PER_DAY / 2;
        int[][] rows = {{15, 15, 0}, {14, 14, 1}, {7, 7, 8}, {0, 0, 15}};
        for (int[] row : rows) {
            test.expect(DaylightSensor.strength(noon, row[0], Sky.CLEAR, false) == row[1]
                && DaylightSensor.strength(noon, row[0], Sky.CLEAR, true) == row[2], "light " + row[0] + " at noon gives " + row[1]);
        }
        test.expect(DaylightSensor.strength(noon, 15, Sky.RAIN, false) == 12 && DaylightSensor.strength(noon, 15, Sky.RAIN, true) == 3,
            "rain at noon leaves 12, or 3 inverted");
        test.expect(DaylightSensor.strength(noon, 15, Sky.STORM, false) == 10 && DaylightSensor.strength(noon, 15, Sky.STORM, true) == 5,
            "a storm at noon leaves 10, or 5 inverted");
        for (var sky : Sky.values()) {
            test.expect(DaylightSensor.strength(midnight, 15, sky, false) == 0 && DaylightSensor.strength(midnight, 15, sky, true) == 11,
                "night is the same in " + sky);
        }
        for (int second = 0; second < WorldTimeResource.SECONDS_PER_DAY; second += 600) {
            for (int light = 0; light < 15; light++) {
                for (var sky : Sky.values()) {
                    if (DaylightSensor.strength(second, light, sky, false) > DaylightSensor.strength(second, light + 1, sky, false)
                            || DaylightSensor.strength(second, light, sky, true) < DaylightSensor.strength(second, light + 1, sky, true)) {
                        test.fail("more light never lowers a sensor · " + second + " " + light + " " + sky);
                    }
                }
            }
        }
        test.expect(List.of("Zone1_Sunny", "Zone1_Cloudy_Medium", "Zone1_Foggy_Light").stream().allMatch(w -> sky(w) == Sky.CLEAR)
            && List.of("Zone1_Rain", "Zone1_Rain_Light", "Zone1_Swamp_Rain", "Zone3_Rain", "Zone3_Snow", "Zone4_GhostForest_Rain")
                .stream().allMatch(w -> sky(w) == Sky.RAIN)
            && List.of("Zone1_Storm", "Zone2_Thunder_Storm", "Zone2_Sand_Storm", "Zone3_Snow_Storm", "Skylands_Rapid_Marsh_Stormy")
                .stream().allMatch(w -> sky(w) == Sky.STORM), "tell clear, wet and stormy weather apart");
    }

    private static Sky sky(String weather) { return Sky.of(Weather.getAssetMap().getAsset(weather)); }

    private void build(Roof roof, Rig rig) {
        rig.floor(0, 0, 0, SENSOR);
        switch (roof) {
            case NONE -> { }
            case PLATE -> rig.put(0, 1, 0, STONE);
            case WIDE -> { for (int a = -2; a <= 2; a++) for (int l = -2; l <= 2; l++) rig.put(a, 1, l, STONE); }
            case GLAZED, LEAFY, SEALED -> {
                walls(rig);
                rig.put(0, 1, 0, roof == Roof.GLAZED ? GLASS : roof == Roof.LEAFY ? LEAVES : STONE);
            }
            // Three cells ahead, two to the left, and out: six steps from the first open cell.
            case TUNNEL -> {
                for (int a = -1; a <= 4; a++) for (int l = -1; l <= 2; l++) {
                    rig.put(a, 1, l, STONE);
                    if (a != 0 || l != 0) rig.put(a, -1, l, STONE); // The sensor stands on the other one.
                    boolean hollow = l == 0 && a >= 0 && a <= 3 || a == 3 && l > 0;
                    if (!hollow) rig.put(a, 0, l, STONE);
                }
            }
        }
    }

    private void walls(Rig rig) {
        rig.put(1, 0, 0, STONE);
        rig.put(-1, 0, 0, STONE);
        rig.put(0, 0, 1, STONE);
        rig.put(0, 0, -1, STONE);
    }

    private void expect(Roof roof, Rig rig, int light) {
        String shown = light == 15 ? "open sky" : light == 0 ? "covered" : "shaded, light " + light + " / 15";
        var lines = Inspector.inspect(world, rig.x(0, 0), y, rig.z(0, 0));
        int level = rig.level(0, 0, 0), wanted = DaylightSensor.strength(now(), light, skyAt(world, rig.x(0, 0), y, rig.z(0, 0)), false);
        // The one-second sample can be just across a level boundary.
        test.expect(lines.stream().anyMatch(line -> line.contains(shown)) && Math.abs(level - wanted) <= 1,
            "a sensor in the " + roof + " rig gets light " + light + " and gives " + wanted + ", gave " + level + " · " + lines
                + " · " + rig.where(0, 0, 0));
    }

    private int now() {
        return world.getEntityStore().getStore().getResource(WorldTimeResource.getResourceType()).getGameDateTime()
            .toLocalTime().toSecondOfDay();
    }

    static Sky skyAt(World world, int x, int y, int z) {
        var skies = world.getEntityStore().getStore().getResource(WeatherResource.getResourceType());
        var area = world.getChunkStore().getStore().getComponent(Blocks.sectionRef(world, x, y, z), EnvironmentSection.getComponentType());
        int weather = skies.getEffectiveWeatherIndex(area.get(x & 31, y & 31, z & 31));
        return Sky.of(Weather.getAssetMap().getAsset(weather));
    }

    private WeatherResource skies() { return world.getEntityStore().getStore().getResource(WeatherResource.getResourceType()); }

    private EnvironmentSection zones(int x, int z) {
        return world.getChunkStore().getStore().getComponent(Blocks.sectionRef(world, x, y, z), EnvironmentSection.getComponentType());
    }

    private void weather() {
        spots.add(new Spot(x + 27, z + 3, "Zone1_Sunny", Sky.CLEAR));
        spots.add(new Spot(x + 27, z + 6, "Zone1_Rain", Sky.RAIN));
        spots.add(new Spot(x + 27, z + 9, "Zone3_Snow", Sky.RAIN));
        spots.add(new Spot(x + 27, z + 12, "Zone1_Storm", Sky.STORM));
        test.step(100, () -> {
            var names = Environment.getAssetMap().getAssetMap().keySet().stream().sorted().toList();
            areas = new int[spots.size()];
            for (int i = 0; i < areas.length; i++) {
                var spot = spots.get(i);
                areas[i] = Environment.getAssetMap().getIndex(names.get(names.size() - 1 - i));
                usual = zones(spot.x, spot.z).get(spot.x & 31, y & 31, spot.z & 31);
                zones(spot.x, spot.z).set(spot.x & 31, y & 31, spot.z & 31, areas[i]);
                test.place(spot.x, y - 1, spot.z, STONE, UP);
                test.place(spot.x, y, spot.z, SENSOR, UP);
            }
        });
        // The game draws new weather every hour. Hold ours until it has been read.
        for (int tick = 101; tick < 158; tick++) {
            test.step(tick, () -> {
                for (int i = 0; i < areas.length; i++) {
                    skies().getEnvironmentWeather().put(areas[i], Weather.getAssetMap().getIndex(spots.get(i).weather));
                }
            });
        }
        test.step(158, () -> {
            for (int i = 0; i < areas.length; i++) {
                var spot = spots.get(i);
                int level = com.hytaleinfinite.signals.SignalNetwork.of(world).strength(spot.x, y, spot.z);
                int wanted = DaylightSensor.strength(now(), 15, spot.sky, false);
                var lines = Inspector.inspect(world, spot.x, y, spot.z);
                String shown = spot.sky == Sky.CLEAR ? "open sky" : spot.sky == Sky.RAIN ? "open sky, rain" : "open sky, storm";
                test.expect(lines.stream().anyMatch(line -> line.endsWith(shown)) && Math.abs(level - wanted) <= 1,
                    "a sensor in " + spot.weather + " gives " + wanted + ", gave " + level + " · " + lines);
                zones(spot.x, spot.z).set(spot.x & 31, y & 31, spot.z & 31, usual);
                skies().getEnvironmentWeather().remove(areas[i]);
                test.place(spot.x, y, spot.z, "air", UP);
            }
            for (int i = 0; i < 31; i++) for (int j = 0; j < 31; j++) {
                if (Blocks.type(world, x + i, y, z + j) != null && SENSOR.equals(Blocks.type(world, x + i, y, z + j).getId())) {
                    test.place(x + i, y, z + j, "air", UP); // Other tests count idle network solves.
                }
            }
        });
    }
}
