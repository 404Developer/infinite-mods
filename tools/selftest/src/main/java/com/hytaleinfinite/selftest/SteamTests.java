package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.fluid.KineticTanks;
import com.hytaleinfinite.kinetic.fluid.MechanicalPump;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.steam.SteamPart;
import com.hytaleinfinite.kinetic.steam.SteamPlacement;
import com.hytaleinfinite.kinetic.steam.SteamPower;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.SOUTH;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.kinetic.steam.SteamPower.ENGINE;
import static com.hytaleinfinite.kinetic.steam.SteamPower.GAUGE;
import static com.hytaleinfinite.kinetic.steam.SteamPower.WHISTLE;

/** A working column, a two-engine boiler and separate control rigs for heat, size and fluid. */
record SteamTests(SelfTest test, World world, int x, int y, int z) {
    private static final String TANK = "Kinetic_Fluid_Tank";
    private static final String BURNER = "Kinetic_Burner";
    private static final String CONSTANT = "Signals_Constant";

    int schedule() {
        test.step(0, this::clear);
        test.step(225, this::build);
        test.step(228, this::storedFixtures);
        test.step(232, this::prime);
        test.step(370, this::running);
        test.step(388, this::throttled);
        test.step(405, this::closed);
        test.step(438, this::blowing);
        test.step(456, this::retuned);
        test.step(490, this::expanded);
        test.step(520, this::cut);
        test.step(650, this::finish);
        return 651;
    }

    private void clear() {
        clearRow(21, 1, 6);
        clearRow(21, 9, 12);
        clearRow(21, 15, 21);
    }

    private void clearRow(int lastX, int firstZ, int lastZ) {
        for (int i = 0; i <= lastX; i++) {
            for (int j = firstZ; j <= lastZ; j++) {
                for (int h = 0; h <= 5; h++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                    if (Fluids.fluid(world, x + i, y + h, z + j) != null)
                        Fluids.set(world, x + i, y + h, z + j, null, 0);
                }
            }
        }
    }

    private void put(int i, int h, int j, String block) {
        test.expect(Blocks.place(world, x + i, y + h, z + j, block, RotationTuple.NONE), "steam rig places " + block);
    }

    private void column(int i, int j, int height, String tank) {
        put(i, 0, j, BURNER);
        for (int h = 1; h <= height; h++) {
            put(i, h, j, tank);
        }
        put(i, 2, j + 1, ENGINE);
    }

    private void build() {
        column(2, 3, 4, TANK);
        put(2, 3, 4, GAUGE);
        put(2, 4, 4, WHISTLE);
        put(2, 3, 5, "Signals_Display");
        put(3, 1, 4, "Rock_Stone");
        put(3, 2, 4, "Kinetic_Analog_Lever");
        test.place(x + 2, y + 2, z + 5, "Kinetic_Shaft", SOUTH);

        // A square footprint. The first fire is under the far corner from the second engine.
        for (int i = 8; i <= 9; i++) {
            for (int j = 2; j <= 3; j++) {
                put(i, 1, j, TANK);
                put(i, 2, j, TANK);
            }
            put(i, 2, 4, ENGINE);
        }
        put(8, 0, 2, BURNER);
        put(9, 0, 3, BURNER);
        put(10, 1, 2, Instruments.LINK);
        column(14, 3, 4, TANK);
        column(20, 3, 3, TANK);
        column(2, 10, 4, TANK);
        put(5, 0, 10, BURNER);
        for (int h = 1; h <= 4; h++) put(5, h, 10, TANK);
        column(8, 10, 4, "Kinetic_Creative_Fluid_Tank");
        column(14, 10, 4, TANK);
        put(14, 3, 11, GAUGE);
        column(20, 10, 4, TANK);
        put(20, 3, 11, GAUGE);

        // The shaft turns backwards. Aim the pump at the boiler through an elbow.
        column(2, 17, 4, TANK);
        test.place(x + 2, y + 2, z + 19, "Kinetic_Cogwheel", SOUTH);
        test.place(x + 3, y + 2, z + 19, MechanicalPump.BLOCK, SOUTH);
        put(3, 2, 17, FluidPipe.BLOCK);
        put(3, 2, 18, FluidPipe.BLOCK);
        put(3, 1, 20, TANK);
        put(3, 2, 20, TANK);

        column(8, 17, 4, TANK);
        put(8, 1, 18, ENGINE);
        put(8, 3, 18, ENGINE);
        for (int i = 14; i <= 15; i++) {
            for (int j = 16; j <= 17; j++) {
                put(i, 1, j, TANK);
                put(i, 2, j, TANK);
            }
            put(i, 0, 17, BURNER);
            put(i, 2, 18, ENGINE);
        }
        put(14, 1, 18, ENGINE);
        put(20, 0, 17, BURNER);
        put(20, 1, 17, TANK);
        put(20, 1, 18, WHISTLE);
        put(20, 1, 19, CONSTANT);
    }

    private FluidPort port(int i, int j) {
        return FluidLookup.find(world, x + i, y + 1, z + j, UP);
    }

    private void fill(int i, int j, String fluid, int amount) {
        test.expect(port(i, j).insert(fluid, amount, false) == amount, "supply the boiler with " + fluid);
    }

    private void fuel(int i, int j, boolean fierce) {
        var fuel = new ItemStack(fierce ? "Ingredient_Fire_Essence" : "Ingredient_Charcoal", 1);
        test.expect(Burners.use(world, x + i, y, z + j, fuel) == 1, "a real Burner accepts fuel under a tank");
    }

    private void stored(int i, int h, int j) {
        var changed = SteamPower.adjust(world, x + i, y + h, z + j, true);
        test.expect(changed != null && changed.contains("Allow stored water"), "opt in to stored water at " + i + ", " + h + ", " + j);
    }

    private void storedFixtures() {
        // These existing pressure and gearing checks use banked water. Leave the new isolated boiler on fresh feed.
        for (int i : new int[]{2, 8, 9, 14, 20}) stored(i, 2, 4);
        for (int i : new int[]{2, 8, 14, 20}) stored(i, 2, 11);
        for (int i : new int[]{2, 8, 14, 15}) stored(i, 2, 18);
        stored(8, 1, 18);
        stored(8, 3, 18);
        stored(14, 1, 18);
    }

    private void prime() {
        // Pre-fill before installing the engine. A fresh boiler accepts only its current water bill.
        fill(5, 10, "Water", 4_000);
        put(5, 2, 11, ENGINE);
        fuel(5, 10, false);
        test.expect(Instruments.configure(world, x + 10, y + 1, z + 2, 15, Instrument.Port.LEFT,
            Instrument.Mode.BOILER, 0, "", ""), "a boiler report faces the far window");
        test.expect(MechanicalPumps.reverse(world, x + 3, y + 2, z + 19), "point the feed pump north into the boiler");
        test.expect(port(2, 3).capacity() == 32_000 && port(9, 3).capacity() == 64_000, "joined tank volumes");
        var turn = SteamPlacement.align(world, new Vector3i(x + 1, y + 2, z + 3));
        test.expect(turn != null && Direction.of(Blocks.rotate(turn, 0, 0, 1)) == Direction.WEST,
            "placement turns the steam outlet away from the tank wall");
        for (int i : new int[]{2, 8, 20}) {
            fill(i, 3, "Water", 16_000);
        }
        fill(14, 3, "Lava", 4_000);
        fill(2, 10, "Water", 4_000);
        fill(14, 10, "Water", 90);
        fill(20, 10, "Water", 8_000);
        fill(2, 17, "Water", 300);
        fill(3, 20, "Water", 8_000);
        fuel(2, 17, false);
        for (int i : new int[]{8, 14}) fill(i, 17, "Water", 16_000);
        for (int i : new int[]{8, 14, 15}) fuel(i, 17, false);
        for (int i : new int[]{2, 14, 20}) {
            fuel(i, 3, false);
        }
        for (int i : new int[]{8, 14, 20}) {
            fuel(i, 10, false);
        }
        fuel(8, 2, false);
        test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Steam", -1) >= 0, "steam exhaust sound");
        for (var prefix : List.of("Low_", "", "High_")) {
            for (int note = 1; note <= 13; note++) {
                test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Whistle_" + prefix + note, -1) >= 0,
                    "whistle sound for note " + prefix + note);
            }
        }
    }

    private void speed(int i, int j, int rpm, String what) {
        test.expectSpeed(x + i, y + 2, z + j, rpm, what);
    }

    private void state(int height, String expected) {
        String state = Blocks.state(world, x + 2, y + height, z + 4);
        test.expect(state.equals(expected), "steam fitting shows " + expected + " (got " + state + ")");
    }

    private void adjust(int height, boolean backwards) {
        test.expect(SteamPower.adjust(world, x + 2, y + height, z + 4, backwards) != null, "wrench adjusts the fitting");
    }

    private void gauge(int signal, String state) {
        state(3, state);
        var source = SignalOutputs.source(Blocks.type(world, x + 2, y + 3, z + 4));
        var out = source == null ? null : source.sample(world, x + 2, y + 3, z + 4);
        test.expect(out != null && out.face() == SOUTH && out.level() == signal
            && SignalInputs.level(world, x + 2, y + 3, z + 5) == signal, "front display receives gauge level " + signal);
    }

    private float output(int i, int h, int j) {
        var node = KineticNetworks.of(world).node(x + i, y + h, z + j);
        return node == null ? 0 : node.capacity();
    }

    private void running() {
        speed(2, 4, 64, "the integrated crank turns");
        speed(2, 5, 64, "a shaft on the exposed face carries steam power");
        var node = KineticNetworks.of(world).node(x + 2, y + 2, z + 5);
        test.expect(node != null && node.network().capacity() == 16_384, "the boiler provides 256 SU per RPM at 64 RPM");
        test.expect(test.animationRate(x + 2, y + 2, z + 4) > 0, "the crank animation runs");
        gauge(15, "Level16");
        var reading = SignalReadings.read(world, x + 2, y + 2, z + 4, SignalReadings.Kind.ACTIVITY);
        test.expect(reading != null && reading.percent() == 100, "an activity reader sees full pressure");
        test.expect(port(2, 3).amount() < 16_000 && port(2, 3).amount() == port(9, 3).amount(),
            "a second engine on one heat shares the same water bill");
        speed(8, 4, 32, "half the rating reaches the first engine");
        speed(9, 4, 32, "the far engine gets an equal share");
        var display = Instrument.at(world, x + 10, y + 1, z + 2);
        test.expect(display != null && display.text().startsWith("LEVEL 1|SIZE ")
            && display.text().contains("|WATER ") && display.text().contains("|HEAT "),
            "the boiler link publishes size, water and heat bars under its status · " + (display == null ? "" : display.text()));
        var sample = KineticTank.at(world, x + 9, y + 1, z + 2).boiler();
        test.expect(sample != null && sample.engines() == 2 && sample.supply() == output(8, 2, 4) + output(9, 2, 4)
            && sample.pressure() == 4 && sample.consumption() == 200 && sample.sizeLimit() == 2 && sample.level() == 1,
            "a far corner reports the exact combined shaft rating, pressure and water rate");
        test.expect(Blocks.state(world, x + 9, y + 1, z + 2).startsWith("Boiler4Water")
            && Blocks.state(world, x + 8, y + 2, z + 3).startsWith("Boiler4Water")
            && Inspector.inspect(world, x + 9, y + 1, z + 3).stream().anyMatch(s -> s.contains("16,384 SU")),
            "open windows show pressure and the Probe reports total power");
        test.expect(KineticTanks.wrench(world, x + 9, y + 1, z + 2), "close the boiler shutters");
        var idle = KineticTank.at(world, x + 20, y + 1, z + 17).boiler();
        test.expect(idle != null && idle.engines() == 0 && idle.consumption() == 0 && idle.supply() == 0
            && "Boiler0Water0".equals(Blocks.state(world, x + 20, y + 1, z + 17)),
            "a whistle alone shows the pressure dial without consuming water or supplying power");
        test.expect(Blocks.state(world, x + 14, y + 1, z + 3).startsWith("Lava")
            && KineticTank.at(world, x + 14, y + 1, z + 3).boiler().wrongFluid(),
            "an incompatible fill keeps the live lava gauge");
        speed(14, 4, 0, "lava cannot boil");
        speed(20, 4, 0, "three sections are too small");
        speed(5, 11, 0, "a new heated boiler cannot run on a pre-filled tank alone");
        test.expect(KineticTank.at(world, x + 5, y + 1, z + 10).boiler().freshFeed() && port(5, 10).amount() > 3_800,
            "the default fresh setting preserves stored water without a pump");
        speed(2, 11, 16, "an unlit burner supplies passive heat");
        test.expect(output(2, 2, 11) == 2_048 && Inspector.inspect(world, x + 2, y + 2, z + 11)
            .stream().anyMatch(s -> s.contains("Passive heat")), "a passive boiler delivers exactly 2,048 SU");
        speed(8, 18, 16, "three engines on one level use the low gear");
        speed(14, 18, 48, "three engines on two levels share the next lower gear");
        test.expect(Math.abs(output(8, 1, 18) + output(8, 2, 18) + output(8, 3, 18) - 16_384) < .05
            && Math.abs(output(14, 1, 18) + output(14, 2, 18) + output(15, 2, 18) - 32_768) < .05
            && port(8, 17).amount() == port(2, 3).amount(),
            "speed steps preserve total power and water use across three independently driven shafts");
        test.expect("Blowing1".equals(Blocks.state(world, x + 20, y + 1, z + 18)) && port(20, 17).amount() == 0,
            "an empty, passively heated tank sounds the whistle on signal");
        speed(8, 11, 0, "creative tanks supply no free power");
        speed(14, 11, 0, "the last paid steam runs out");
        speed(3, 19, -64, "the boiler drives its own feed pump");
        test.expect(port(2, 17).amount() > 300 && port(3, 20).amount() < 8_000
            && 8_300 - port(2, 17).amount() - port(3, 20).amount() == 16_000 - port(2, 3).amount(),
            "the pump replenishes the boiler and the water bill matches the isolated engine");
        test.expect(port(14, 3).amount() == 4_000 && port(20, 3).amount() == 16_000
            && 4_000 - port(2, 10).amount() == 16_000 - port(2, 3).amount() && port(14, 10).amount() == 0,
            "only operating boilers draw water, including a full passive level");
        test.expect(Inspector.inspect(world, x + 14, y + 2, z + 4).stream().anyMatch(s -> s.contains("Drain this tank")),
            "the Probe explains an incompatible fill");
        adjust(2, false);
        adjust(3, false);
        adjust(4, true);
        Controls.configure(world, x + 3, y + 2, z + 4, 8);
        put(7, 2, 4, CONSTANT);
        vertical(8, 5, 17, ENGINE, Direction.UP);
        vertical(14, 0, 16, ENGINE, Direction.DOWN);
        test.later(1, () -> {
            stored(8, 5, 17);
            stored(14, 0, 16);
        });
        vertical(20, 2, 17, WHISTLE, Direction.UP);
        put(20, 2, 16, CONSTANT);
        test.expect(SteamPlacement.align(world, new Vector3i(x + 15, y, z + 16), WHISTLE) == null,
            "a whistle cannot be fitted to the underside of a tank");
    }

    private void vertical(int i, int h, int j, String id, Direction face) {
        var at = new Vector3i(x + i, y + h, z + j);
        var rotation = SteamPlacement.align(world, at, id);
        test.expect(rotation != null && Direction.of(Blocks.rotate(rotation, 0, 0, 1)) == face
            && Blocks.place(world, at.x, at.y, at.z, id, rotation), "fit " + id + " facing " + face);
    }

    private void throttled() {
        test.expect("Boiler4Covered".equals(Blocks.state(world, x + 9, y + 1, z + 2))
            && "Boiler4Covered".equals(Blocks.state(world, x + 8, y + 2, z + 3))
            && KineticTanks.wrench(world, x + 9, y + 1, z + 2), "all closed boiler shutters retain the working dial");
        test.expect(Math.abs(output(8, 5, 17) - 4096) < .05 && Math.abs(output(14, 0, 16) - 8192) < .05,
            "top and bottom engines share the hot tank's power including a torque-only update");
        test.expect(Math.abs(output(8, 2, 18) - 4096) < .05 && Math.abs(output(14, 2, 18) - 8192) < .05,
            "adding a fourth engine changes the rating of every existing shaft");
        test.expect("Blowing1".equals(Blocks.state(world, x + 20, y + 2, z + 17)),
            "a top whistle also reacts to a signal over its unfilled tank");
        continuousFeed();
        extensions();
        speed(2, 5, -30, "signal eight partly closes the reversed engine");
        speed(8, 4, 0, "a full signal shuts one engine");
        speed(9, 4, 64, "its share is now available to its neighbour");
        state(2, "Reverse");
        state(4, "Note13");
        double water = port(2, 3).amount() / 32_000.0;
        gauge(1 + (int) (water * 14), "Water" + (1 + (int) (water * 15)));
        save(2, SteamPart.Engine.CODEC, "Reversed");
        save(3, SteamPart.Gauge.CODEC, "Mode");
        save(4, SteamPart.Whistle.CODEC, "Note");
        register(false, "C6 · High");
        save(4, SteamPart.Whistle.CODEC, "Register");
        register(false, "C4 · Low");
        save(4, SteamPart.Whistle.CODEC, "Register");
        register(true, "C6 · High");
        test.expect(SteamPower.changeRegister(world, x + 2, y + 2, z + 4, false) == null,
            "cannot change a register on an engine");
        adjust(3, false);
        Controls.configure(world, x + 3, y + 2, z + 4, 15);
        put(7, 2, 4, "air");
        fuel(9, 3, false);
    }

    private <T extends SteamPart> void save(int h, BuilderCodec<T> codec, String setting) {
        SteamPart part = SteamPower.at(world, x + 2, y + h, z + 4);
        var data = codec.encode(codec.getInnerClass().cast(part), new ExtraInfo());
        T copy = codec.decode(data, new ExtraInfo());
        test.expect(data.asDocument().containsKey(setting) && data.asDocument().getNumber("Steam").intValue() > 0
            && data.equals(codec.encode(copy, new ExtraInfo())), "save and reload steam with " + setting);
    }

    private void extensions() {
        int wx = x + 20, wy = y + 1, wz = z + 18;
        var top = Blocks.rotation(world, wx, wy + 1, wz - 1);
        var end = Blocks.rotate(top, 0, 1, 0);
        test.expect(top.equals(SteamPlacement.align(world, new Vector3i(wx, wy + 1, wz - 1).add(end), SteamPower.EXTENSION)),
            "a top whistle takes extensions along its horizontal mouth");
        String manual = SteamPower.adjust(world, wx, wy, wz, false);
        test.expect(manual != null && manual.contains("Note 2 / 13"), "set the short whistle's own tuning");
        for (int i = 1; i <= 6; i++) {
            var at = new Vector3i(wx, wy + i, wz);
            var face = SteamPlacement.align(world, at, SteamPower.EXTENSION);
            test.expect(face != null && Direction.of(Blocks.rotate(face, 0, 1, 0)) == UP
                && Blocks.place(world, wx, wy + i, wz, SteamPower.EXTENSION, face), "fit extension " + i);
            String note = SteamPower.changeRegister(world, wx, wy, wz, false);
            test.expect(note != null && note.contains("Note " + (13 - 2 * i) + " / 13"), "full extension " + i + " · " + note);
            String shorten = SteamPower.adjust(world, wx, wy + i, wz, false);
            String half = SteamPower.adjust(world, wx, wy, wz, true);
            test.expect(shorten != null && shorten.contains("Half") && half != null && half.contains("Middle")
                && half.contains("Note " + (14 - 2 * i) + " / 13"), "half extension " + i + " · " + half);
            SteamPower.adjust(world, wx, wy + i, wz, false);
        }
        test.later(6, () -> {
            test.expect(Inspector.inspect(world, wx, wy, wz).stream().anyMatch(s -> s.contains("6.0 extensions") && s.contains("Sounding")),
                "a live six-section whistle reports its sounding pitch");
            for (int i = 6; i > 0; i--) Blocks.place(world, wx, wy + i, wz, "air", UP);
            test.later(5, () -> test.expect("Blowing2".equals(Blocks.state(world, wx, wy, wz)),
                "removing all tubes restores manual tuning"));
        });
    }

    private void continuousFeed() {
        for (int i : new int[] {2, 14}) {
            String changed = SteamPower.adjust(world, x + i, y + 2, z + 18, true);
            test.expect(changed != null && changed.contains("continuous water feed"), "request fresh feed at one connected engine");
        }
        var engine = (SteamPart.Engine) SteamPower.at(world, x + 14, y + 2, z + 18);
        var state = SteamPart.Engine.CODEC.encode(engine.clone(), new ExtraInfo());
        var restored = SteamPart.Engine.CODEC.decode(state, new ExtraInfo());
        test.expect(state.asDocument().getBoolean("FreshFeed").getValue()
            && state.equals(SteamPart.Engine.CODEC.encode(restored, new ExtraInfo())), "continuous feed survives save and reload");
        test.later(8, () -> {
            int isolated = port(14, 17).amount(), supplied = port(2, 17).amount(), source = port(3, 20).amount();
            test.expect(KineticTank.at(world, x + 15, y + 1, z + 16).boiler().freshFeed(),
                "one valve changes the whole joined boiler");
            test.later(120, () -> {
                speed(15, 18, 0, "the disconnected feed stops even with water still in storage");
                test.expect(isolated > 1_000 && isolated == port(14, 17).amount(), "no stored water is used while waiting for a feed");
                speed(3, 19, -64, "a working feed pump sustains full steam power");
                test.expect(Math.abs(port(2, 17).amount() - supplied) <= 10 && port(3, 20).amount() < source - 600,
                    "a working boiler takes only its water bill from the supply");
                put(3, 2, 18, "air");
            });
        });
    }

    private void register(boolean backwards, String pitch) {
        var change = SteamPower.changeRegister(world, x + 2, y + 4, z + 4, backwards);
        test.expect(change != null && change.contains(pitch), "whistle selects " + pitch);
    }

    private void closed() {
        speed(2, 5, 0, "the closed throttle stops the shaft");
        gauge(15, "Heat16");
        int before = port(2, 3).amount();
        test.later(10, () -> {
            test.expect(before == port(2, 3).amount(), "a sealed boiler at pressure takes no more water");
            put(3, 4, 4, CONSTANT);
        });
    }

    private void blowing() {
        state(4, "Blowing13");
        int before = port(2, 3).amount();
        adjust(4, false);
        test.later(12, () -> test.expect(before == port(2, 3).amount(), "a sounding whistle costs no water"));
    }

    private void retuned() {
        state(4, "Blowing1");
        register(true, "C4 · Middle");
        register(true, "C3 · Low");
        put(3, 4, 4, "air");
        adjust(3, false);
        Controls.configure(world, x + 3, y + 2, z + 4, 0);
        var shaft = BlockType.getAssetMap().getAsset("Kinetic_Shaft");
        var at = new Vector3i(x + 8, y + 2, z + 5);
        var auto = KineticPlacement.decide(world, shaft, at, null, null, null, false);
        var axial = KineticPlacement.decide(world, shaft, at, null, null, null, true);
        test.expect(auto.rotation() != null && KineticBlock.of(shaft).front(auto.rotation()) == Direction.EAST
            && axial.rotation() == null, "the crank suggests a shared shaft and crouching keeps manual placement");
        test.place(x + 8, y + 2, z + 5, "Kinetic_Shaft", Direction.EAST);
        test.place(x + 9, y + 2, z + 5, "Kinetic_Encased_Shaft", Direction.EAST);
        test.place(x + 10, y + 2, z + 5, "Kinetic_Shaft", Direction.EAST);
    }

    private void expanded() {
        state(4, Blocks.DEFAULT_STATE);
        speed(2, 5, -64, "removing the signal reopens the reversed engine");
        speed(8, 4, 64, "two fires support two full engines");
        speed(9, 4, 64, "the second engine also receives full pressure");
        speed(10, 5, 64, "two steam cranks turn the same shaft parallel to the tank");
        var line = KineticNetworks.of(world).node(x + 10, y + 2, z + 5);
        test.expect(line != null && line.network().capacity() == 32_768 && line.network().size() == 5,
            "an encased transverse shaft and a plain one add both engines exactly once");
        gauge(15, "Level16");
        put(2, 0, 3, "air");
        put(20, 4, 10, "air");
        put(8, 0, 2, "air");
        put(9, 0, 3, "air");
        put(2, 0, 10, "air");
        test.expect(Fluids.set(world, x + 2, y, z + 10, "Lava_Source", 1), "heat the passive vessel from a lava cell");
    }

    private void cut() {
        speed(2, 5, 0, "removing the fire stops the shaft");
        gauge(0, Blocks.DEFAULT_STATE);
        speed(10, 5, 0, "the common shaft also stops when the fires go out");
        speed(20, 11, 0, "shrinking below four sections invalidates pressure");
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 14, y + 3, z + 11)),
            "residual pressure vents from the dry boiler");
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 20, y + 3, z + 11)),
            "the gauge follows the resized tank");
        put(20, 4, 10, TANK);
        put(8, 0, 2, BURNER);
        test.later(4, () -> fuel(8, 2, true));
    }

    private void finish() {
        speed(3, 19, 0, "breaking the inlet stops the pump after its paid steam runs out");
        test.expect(port(2, 17).amount() > 300, "the boiler keeps stored water after the inlet breaks");
        speed(8, 4, 64, "one fierce Burner replaces two ordinary fires");
        speed(9, 4, 64, "both engines recover after a cold start");
        speed(20, 11, 64, "a repaired boiler raises fresh steam");
        speed(2, 11, 16, "a lava cell heats a starter boiler");
        test.expect(output(2, 2, 11) == 2_048, "the lava source gives the passive rating");
        // Remove the live pressure sender before the idle-network checks in the other yard.
        clear();
    }
}
