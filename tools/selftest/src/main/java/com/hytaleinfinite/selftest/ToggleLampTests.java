package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.hytaleinfinite.api.world.Direction.*;

/** A lamp that each pulse flips, in every direction: when it flips, what reads it, what passes it and how it travels. */
final class ToggleLampTests {
    private static final String LAMP = "Signals_Toggle_Lamp", PLAIN = "Signals_Lamp", LEVER = "Signals_Lever", STONE = "Rock_Stone",
        COMPARATOR = "Signals_Comparator", POWER = "Signals_Constant", WIRE = "Signals_Wire", PISTON = "Signals_Piston";
    private static final String DARK = Blocks.DEFAULT_STATE, LIT = "On", DARK_POWERED = "High", LIT_POWERED = "OnHigh";

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Rig> pulses = new ArrayList<>(), walls = new ArrayList<>(), pushes = new ArrayList<>();

    ToggleLampTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        int n = 0;
        for (var front : List.of(EAST, SOUTH, WEST, NORTH)) {
            pulses.add(new Rig(test, world, x + 4 + n * 8, y, z + 4, front));
            walls.add(new Rig(test, world, x + 4 + n * 8, y, z + 14, front));
            pushes.add(new Rig(test, world, x + 4 + n * 8, y, z + 24, front));
            n++;
        }
    }

    int schedule() {
        test.step(4, () -> {
            for (var rig : pulses) {
                rig.floor(-2, 0, 0, LEVER);
                rig.put(-1, 0, 0, LAMP);
                rig.put(-2, 0, 1, PLAIN);
                rig.put(0, -1, 0, STONE);
                rig.aim(0, 0, 0, COMPARATOR, EAST);
                rig.put(-1, 0, -1, "Signals_Observer", NORTH);
            }
            for (var rig : walls) {
                // Neither the far lamp nor the wire on top may learn that a repeater drives this one.
                rig.put(-2, 0, 0, POWER);
                rig.put(-1, -1, 0, STONE);
                rig.aim(-1, 0, 0, "Signals_Repeater", EAST);
                rig.put(0, 0, 0, LAMP);
                rig.put(1, 0, 0, PLAIN);
                rig.put(0, 1, 0, WIRE);
                // A run climbs past its edge.
                rig.put(-2, 0, 3, POWER);
                rig.floor(-1, 0, 3, WIRE);
                rig.put(0, 0, 3, STONE);
                rig.put(0, 1, 3, WIRE);
                rig.put(-1, 1, 3, LAMP);
            }
        });
        test.step(24, () -> {
            for (var rig : pulses) {
                test.expect(DARK.equals(state(rig, -1, 0)) && rig.level(0, 0, 0) == 0, "a new Toggle Lamp is dark and reads zero, "
                    + state(rig, -1, 0) + " · " + rig.where(-1, 0, 0));
            }
            for (var rig : walls) {
                test.expect(LIT_POWERED.equals(state(rig, 0, 0)), "power that arrives lights it, " + state(rig, 0, 0) + " · " + rig.where(0, 0, 0));
                test.expect(rig.input(1, 0, 0) == 0 && rig.level(0, 1, 0) == 0, "no power passes through it, lamp " + rig.input(1, 0, 0)
                    + " and wire " + rig.level(0, 1, 0) + " · " + rig.where(0, 0, 0));
                test.expect(rig.level(0, 1, 3) == 14, "wire climbs past it, read " + rig.level(0, 1, 3) + " · " + rig.where(0, 1, 3));
            }
        });
        flip(30, true, LIT_POWERED, 15);
        flip(60, false, LIT, 15);
        flip(90, true, DARK_POWERED, 0);
        flip(120, false, DARK, 0);
        test.step(150, () -> {
            for (var rig : pulses) rig.put(-1, 0, 0, STONE);
            for (var rig : pulses) rig.use(-2, 0, 0);
        });
        test.step(160, () -> { for (var rig : pulses) rig.put(-1, 0, 0, LAMP); });
        test.step(170, () -> {
            for (var rig : pulses) test.expect(LIT_POWERED.equals(state(rig, -1, 0)), "one placed beside live power lights up, "
                + state(rig, -1, 0) + " · " + rig.where(-1, 0, 0));
        });
        int at = 4;
        at = push(at, "a lit lamp stays lit", LIT, LIT, rig -> { });
        at = push(at, "a dark lamp pushed onto power lights up", DARK, LIT_POWERED, rig -> rig.put(1, 0, 1, POWER));
        at = push(at, "a lit lamp pushed onto power goes out", LIT, DARK_POWERED, rig -> rig.put(1, 0, 1, POWER));
        at = push(at, "a lit lamp pushed off its power stays lit", LIT_POWERED, LIT, rig -> rig.put(0, 0, 1, POWER));
        at = push(at, "a lamp pushed from power to power doesn't flip", LIT_POWERED, LIT_POWERED, rig -> {
            rig.put(0, 0, 1, POWER);
            rig.put(1, 0, 1, POWER);
        });
        return Math.max(at, 172);
    }

    /** It flips in the very step in which a plain lamp beside the same lever sees the change. */
    private void flip(int at, boolean on, String state, int reading) {
        int[] rises = new int[pulses.size()], last = new int[pulses.size()], late = new int[pulses.size()];
        String[] before = new String[pulses.size()];
        test.step(at, () -> {
            for (int i = 0; i < before.length; i++) before[i] = state(pulses.get(i), -1, 0);
            for (var rig : pulses) rig.use(-2, 0, 0);
        });
        for (int t = 1; t < 28; t++) {
            test.step(at + t, () -> {
                for (int i = 0; i < before.length; i++) {
                    var rig = pulses.get(i);
                    boolean heard = rig.input(-2, 0, 1) > 0 == on;
                    if (!state(rig, -1, 0).equals(heard ? state : before[i])) late[i]++;
                    int level = rig.level(-1, 0, -1);
                    if (level > 0 && last[i] == 0) rises[i]++;
                    last[i] = level;
                }
            });
        }
        test.step(at + 28, () -> {
            for (int i = 0; i < before.length; i++) {
                var rig = pulses.get(i);
                test.expect(late[i] == 0, "a Toggle Lamp turns " + state + " in the step its input " + (on ? "rises, " : "falls, ") + late[i]
                    + " ticks off · " + rig.where(-1, 0, 0));
                test.expect(rig.level(0, 0, 0) == reading, "a comparator reads " + reading + " from " + state + ", got " + rig.level(0, 0, 0)
                    + " · " + rig.where(0, 0, 0));
                test.expect(rises[i] == 1, "an observer sees it turn " + state + " once, saw " + rises[i] + " · " + rig.where(-1, 0, 0));
            }
        });
    }

    private int push(int at, String what, String from, String to, Consumer<Rig> build) {
        test.step(at, () -> {
            for (var rig : pushes) {
                rig.put(-1, 0, 0, PISTON, EAST);
                build.accept(rig);
                rig.put(0, 0, 0, LAMP);
            }
        });
        test.step(at + 8, () -> {
            for (var rig : pushes) {
                Blocks.setState(world, rig.x(0, 0), rig.oy, rig.z(0, 0), from);
                rig.put(-2, 0, 0, POWER);
            }
        });
        test.step(at + 30, () -> {
            for (var rig : pushes) {
                test.expect(rig.is(1, 0, 0, LAMP) && to.equals(state(rig, 1, 0)), what + ", it is " + state(rig, 1, 0) + " · " + rig.where(1, 0, 0));
                for (int a = -2; a <= 1; a++) for (int l = 0; l <= 1; l++) rig.put(a, 0, l, "air");
            }
        });
        return at + 34;
    }

    private String state(Rig rig, int a, int h) {
        return Blocks.state(world, rig.x(a, 0), rig.oy + h, rig.z(a, 0));
    }
}
