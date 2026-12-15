package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MotionPlacement;
import com.hytaleinfinite.signals.Pistons;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPiston;
import com.hytaleinfinite.signals.SignalTimer;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Real strokes across power boundaries, including an overlap where one lamp replaces another. */
final class MovingLampTests {
    private static final String LAMP = "Signals_Lamp";
    private static final String POWER = "Signals_Constant";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String STICK = "Ingredient_Stick";
    private static final int[] LANES = {3, 8, 13, 18, 23};
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final SignalNetwork signals;
    private long fadeStart = -1;
    private int fadeSamples;
    private boolean blinked;

    MovingLampTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        signals = SignalNetwork.of(world);
    }

    int schedule() {
        test.step(0, this::clear);
        test.step(10, this::build);
        test.step(24, this::drive);
        for (int t = 25; t < 56; t++) {
            test.step(t, this::watch);
        }
        test.step(56, this::extended);
        for (int t = 57; t < 75; t++) {
            test.step(t, this::fade);
        }
        test.step(75, this::release);
        test.step(112, this::home);
        test.step(116, this::clear);
        return 116;
    }

    private void clear() {
        // An interrupted run can leave the three test sticks in the chest.
        if (is(18, 3, CHEST)) {
            var chest = ItemLookup.find(world, x + 18, y + 4, z + 3, UP);
            if (chest != null) {
                chest.extract(64, item -> STICK.equals(item.getItemId()), false);
            }
        }
        for (int h = 6; h >= 1; h--) {
            for (int i = 1; i <= 23; i++) {
                for (int k = 1; k <= 26; k++) {
                    if (Blocks.type(world, x + i, y + h, z + k) != BlockType.EMPTY) {
                        Blocks.place(world, x + i, y + h, z + k, "air", UP);
                    }
                    if (Fluids.fluid(world, x + i, y + h, z + k) != null) {
                        Fluids.set(world, x + i, y + h, z + k, null, 0);
                    }
                }
            }
        }
    }

    private void put(int i, int h, int k, String id) {
        test.place(x + i, y + h, z + k, id, UP);
    }

    private boolean is(int i, int k, String id) {
        BlockType block = Blocks.withoutState(Blocks.type(world, x + i, y + 4, z + k));
        return block != null && id.equals(block.getId());
    }

    private boolean movable(int i, int k) {
        return BlockMotion.movable(world, BlockPos.pack(x + i, y + 4, z + k));
    }

    private boolean lamp(int i, int k, boolean powered, int remaining) {
        if (!is(i, k, LAMP)) {
            return false;
        }
        boolean lit = powered || remaining > 0;
        var light = Blocks.type(world, x + i, y + 4, z + k).getLight();
        var timer = SignalTimer.at(world, x + i, y + 4, z + k);
        return timer != null && timer.remaining() == remaining
            && SignalInputs.level(world, x + i, y + 4, z + k) == (powered ? 15 : 0)
            && (lit ? "On" : Blocks.DEFAULT_STATE).equals(Blocks.state(world, x + i, y + 4, z + k))
            && (lit ? light != null && light.red == 15 && light.green == 13 && light.blue == 9 : light == null);
    }

    private void build() {
        for (int k : LANES) {
            String base = k == 3 || k == 18 ? Pistons.NORMAL : Pistons.STICKY;
            test.place(x + 4, y + 4, z + k, base, EAST);
            put(5, 4, k, k == 23 ? POWER : LAMP);
        }
        put(6, 3, 3, POWER);
        put(5, 3, 8, POWER);
        put(5, 3, 13, POWER);
        put(6, 3, 13, POWER);
        put(6, 4, 18, LAMP);
        put(6, 3, 18, POWER);
        put(5, 4, 22, LAMP);
        put(6, 4, 24, LAMP);

        test.place(x + 16, y + 4, z + 3, Pistons.NORMAL, EAST);
        put(17, 4, 3, LAMP);
        put(18, 3, 3, "Rock_Stone");
        put(18, 4, 3, CHEST);
        put(21, 3, 3, "Rock_Stone");
        put(21, 4, 3, "Signals_Button");

        test.place(x + 18, y + 4, z + 12, LinearMotion.POLE, NORTH);
        test.place(x + 17, y + 4, z + 13, "Kinetic_Creative_Motor", EAST);
        Vector3i at = new Vector3i(x + 18, y + 4, z + 13);
        var rotation = MotionPlacement.align(world, at, LinearMotion.STICKY, SOUTH);
        test.expect(Blocks.place(world, at.x, at.y, at.z, LinearMotion.STICKY, rotation), "place mechanical lamp piston");
        put(18, 4, 14, LAMP);
        put(18, 3, 15, POWER);
    }

    private void drive() {
        test.expect(lamp(5, 3, false, 0) && lamp(5, 8, true, 0) && lamp(5, 13, true, 0),
            "moving lamps begin dark, lit and lit on separate lanes");
        test.expect(lamp(5, 18, false, 0) && lamp(6, 18, true, 0), "adjacent lamps have independent power");
        test.expect(is(5, 23, POWER) && lamp(5, 22, true, 0) && lamp(6, 24, false, 0),
            "constant powers only the first witness and cannot drive its piston through the front");
        test.expect(movable(5, 3) && movable(5, 8) && movable(5, 23), "both lamp states and solid power source can travel");
        test.expect(!movable(16, 3) && !movable(18, 3) && is(21, 3, "Signals_Button") && !movable(21, 3)
            && !movable(17, 13), "piston, chest, timed button and motor remain fixed");
        var chest = ItemLookup.find(world, x + 18, y + 4, z + 3, UP);
        test.expect(chest != null && chest.insert(new ItemStack(STICK, 3), false) == 3, "stock chest behind lamp");
        for (int k : LANES) {
            put(3, 4, k, POWER);
        }
        put(15, 4, 3, POWER);
        test.expect(KineticSource.set(world, x + 17, y + 4, z + 13, 128), "advance mechanical lamp piston");
    }

    private void watch() {
        int i = is(6, 13, LAMP) ? 6 : 5;
        if (!is(i, 13, LAMP) || !"On".equals(Blocks.state(world, x + i, y + 4, z + 13))) {
            blinked = true;
        }
    }

    private void extended() {
        test.expect(is(5, 3, Pistons.HEAD) && lamp(6, 3, true, 0), "pushed dark lamp lights at its destination");
        test.expect(is(5, 8, Pistons.STICKY_HEAD) && lamp(6, 8, false, 0), "pushed lit lamp goes dark away from power");
        test.expect(!blinked && lamp(6, 13, true, 0), "lamp stays lit between two powered cells");
        var pair = SignalPiston.at(world, x + 4, y + 4, z + 18);
        test.expect(pair != null && pair.lastMoved() == 2 && is(5, 18, Pistons.HEAD)
            && lamp(6, 18, true, 0) && lamp(7, 18, false, 0), "replacing a lit lamp in one stroke rechecks both lamps");
        test.expect(is(6, 23, POWER) && lamp(5, 22, false, 0) && lamp(6, 24, true, 0),
            "pushed constant releases its old neighbor and powers its new one");
        test.expect(lamp(17, 3, false, 0) && is(18, 3, CHEST) && is(19, 3, BlockType.EMPTY_KEY),
            "chest blocks the whole lamp stroke");
        var drive = LinearDrive.at(world, x + 18, y + 4, z + 13);
        test.expect(drive != null && drive.length() == 1 && is(18, 14, LinearMotion.STICKY_HEAD)
            && lamp(18, 15, true, 0), "mechanical piston pushes a lamp onto power");
        put(6, 3, 13, "air");
    }

    private void fade() {
        if (fadeSamples == 5 || SignalInputs.level(world, x + 6, y + 4, z + 13) != 0) {
            return;
        }
        long now = signals.stepCount();
        if (fadeStart < 0) {
            fadeStart = now;
        }
        if (now - fadeStart == fadeSamples) {
            int remaining = 4 - fadeSamples++;
            test.expect(lamp(6, 13, false, remaining), "moved lamp afterglow has " + remaining + " steps left");
        }
    }

    private void release() {
        test.expect(fadeSamples == 5 && lamp(6, 13, false, 0), "moved lamp completes one four-step fade");
        for (int k : LANES) {
            put(3, 4, k, "air");
        }
        put(15, 4, 3, "air");
        test.expect(KineticSource.set(world, x + 17, y + 4, z + 13, -128), "reverse mechanical lamp piston");
    }

    private void home() {
        test.expect(is(5, 3, BlockType.EMPTY_KEY) && SignalTimer.at(world, x + 5, y + 4, z + 3) == null
            && lamp(6, 3, true, 0), "normal piston leaves lit lamp without an old timer");
        test.expect(is(5, 18, BlockType.EMPTY_KEY) && lamp(6, 18, true, 0) && lamp(7, 18, false, 0),
            "normal piston leaves exactly two lamps at their new positions");
        test.expect(lamp(5, 8, true, 0) && is(6, 8, BlockType.EMPTY_KEY)
            && lamp(5, 13, true, 0) && is(6, 13, BlockType.EMPTY_KEY), "sticky pistons pull both lamps back onto power");
        test.expect(is(5, 23, POWER) && is(6, 23, BlockType.EMPTY_KEY) && lamp(5, 22, true, 0) && lamp(6, 24, false, 0),
            "pulled constant restores power without a ghost source");
        var drive = LinearDrive.at(world, x + 18, y + 4, z + 13);
        test.expect(drive != null && drive.length() == 0 && lamp(18, 14, false, 0) && is(18, 15, BlockType.EMPTY_KEY),
            "mechanical piston pulls lamp off power");
        var chest = ItemLookup.find(world, x + 18, y + 4, z + 3, UP);
        var stack = chest == null ? null : chest.extract(64, item -> STICK.equals(item.getItemId()), false);
        test.expect(stack != null && stack.getQuantity() == 3 && lamp(17, 3, false, 0), "blocked lamp retains all chest stock");
        test.expect(DroppedItems.within(world, new Vector3d(x + 1, y, z + 1), new Vector3d(x + 24, y + 7, z + 26)).isEmpty(),
            "moving lamps, sources and blocked strokes drop nothing");
    }
}
