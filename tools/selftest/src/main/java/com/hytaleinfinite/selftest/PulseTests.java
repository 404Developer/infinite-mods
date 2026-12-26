package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalTimer;

/** Compare the actual source, wire, receiver, emitted light and delays on every clock step. */
final class PulseTests {
    private static final String BUTTON = "Signals_Button";
    private static final String LAMP = "Signals_Lamp";
    private static final String WIRE = "Signals_Wire";
    private static final String LEVER = "Signals_Lever";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final SignalNetwork signals;
    private long pressed;
    private int checked;
    private long idle;

    PulseTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        signals = SignalNetwork.of(world);
    }

    void schedule(int start) {
        test.step(start, this::build);
        test.step(start + 5, this::press);
        for (int i = 6; i <= 150; i++) {
            test.step(start + i, this::check);
        }
        test.step(start + 151, () -> test.expect(checked >= 52, "two complete button cycles observed"));
    }

    private void put(int i, int row, String id) {
        test.place(x + i, y, z + row, id, Direction.UP);
    }

    private void build() {
        SignalNetwork.Clock clock = new SignalNetwork.Clock();
        for (int rate : new int[] {10, 20, 30, 45, 60}) {
            int steps = 0;
            for (int i = 0; i < rate; i++) {
                steps += clock.advance(rate);
            }
            test.expect(steps == 20, "one second gives exactly twenty steps at " + rate + " ticks per second");
        }
        // Each group is exactly a tenth of a second. Rounding at a rate change loses a step.
        int elapsed = 0;
        for (int i = 0; i < 10; i++) {
            elapsed += clock.advance(30) + clock.advance(40) + clock.advance(40) + clock.advance(60);
        }
        test.expect(elapsed == 20, "a changing clock still gives exactly twenty steps per second");
        for (String id : new String[] {BUTTON, LAMP}) {
            BlockType held = BlockType.getAssetMap().getAsset(id);
            test.expect(held != null && held.getCustomModelAnimation() == null && held.getLight() == null,
                id + " is still and unlit in hand");
        }
        for (String event : new String[] {"SFX_Signals_Press", "SFX_Signals_Release"}) {
            test.expect(SoundEvent.getAssetMap().getIndexOrDefault(event, -1) >= 0, event + " is registered");
        }
        put(0, 14, BUTTON);
        put(1, 14, WIRE);
        put(2, 14, LAMP);
        put(3, 14, WIRE);
        put(4, 14, LAMP);
        put(7, 13, BUTTON);
        put(7, 14, LAMP);
        // Build the wall run backwards. Its button is at the top of the plan.
        test.place(x + 9, y, z + 15, LAMP, Direction.UP);
        test.place(x + 9, y, z + 14, WIRE, Direction.EAST);
        test.place(x + 9, y, z + 13, BUTTON, Direction.EAST);
        put(11, 14, BUTTON);
        put(12, 14, WIRE);
        put(13, 14, LAMP);
        put(14, 14, LEVER);
    }

    private void use(int i, int row) {
        test.expect(LeverInteraction.use(world, x + i, y, z + row), "operate control " + i + " at step " + checked);
    }

    private void press() {
        test.expect(!LeverInteraction.use(world, x + 2, y, z + 14), "the lamp has no manual switch");
        pressed = signals.stepCount();
        use(0, 14);
        use(7, 13);
        use(9, 13);
        use(11, 14);
        test.expect(!LeverInteraction.use(world, x, y, z + 14), "two clicks in one sample give one pulse");
    }

    private boolean lit(int i, int row) {
        var block = Blocks.type(world, x + i, y, z + row);
        var light = block.getLight();
        return "On".equals(Blocks.state(world, x + i, y, z + row)) && light != null && light.red == 15;
    }

    private void saved(int i, int expected) {
        SignalTimer timer = SignalTimer.at(world, x + i, y, z + 14);
        var encoded = SignalTimer.CODEC.encode(timer, new ExtraInfo());
        SignalTimer saved = SignalTimer.CODEC.decode(encoded, new ExtraInfo());
        test.expect(saved.remaining() == expected && timer.clone().remaining() == expected,
            "save at step " + checked + " keeps " + expected + " steps, got " + saved.remaining());
    }

    private void check() {
        int step = (int) (signals.stepCount() - pressed);
        if (step == checked || step > 52) {
            return;
        }
        checked = step;
        int output = step <= 20 || step > 25 && step <= 45 ? 15 : 0;
        boolean glow = step <= 24 || step > 25 && step <= 49;
        test.expect(signals.strength(x, y, z + 14) == output && signals.strength(x + 1, y, z + 14) == output
            && SignalInputs.level(world, x + 2, y, z + 14) == output && lit(2, 14) == glow,
            "floor pulse step " + step + " expects level " + output + " and lit " + glow);
        test.expect(signals.strength(x + 9, y, z + 14) == output && lit(9, 15) == glow,
            "rotated wall pulse agrees at step " + step);
        test.expect(signals.strength(x + 3, y, z + 14) == 0 && !lit(4, 14), "lamp isolates the far wire at step " + step);
        test.expect(lit(13, 14) == (step <= 34), "lamp survives handoff and last-step repower at step " + step);
        test.expect(lit(7, 14) == (step <= 34), "replacing a pressed button cancels its timer at step " + step);
        switch (step) {
            case 3 -> {
                var button = Blocks.type(world, x, y, z + 14);
                test.expect(button.getCustomModelAnimation() != null && !button.isLooping(), "one press movement");
                var light = Blocks.type(world, x + 2, y, z + 14).getLight();
                test.expect(light != null && light.red == 15 && light.green == 13 && light.blue == 9,
                    "the powered lamp casts warm golden light");
            }
            case 5 -> {
                put(7, 13, "air");
                put(7, 13, LEVER);
                use(7, 13);
            }
            case 8 -> saved(0, 13);
            case 13 -> {
                idle = SelfTest.solves(signals, x, y, z);
                test.expect(!LeverInteraction.use(world, x, y, z + 14), "pressing a held button cannot extend it");
            }
            case 18 -> test.expect(idle > 0 && SelfTest.solves(signals, x, y, z) == idle, "a running timer needs no network solve");
            case 20, 22, 26 -> use(14, 14);
            case 21 -> {
                var button = Blocks.type(world, x, y, z + 14);
                test.expect("Off_2".equals(Blocks.state(world, x, y, z + 14))
                    && button.getCustomModelAnimation() != null && !button.isLooping(), "one release movement");
            }
            case 23 -> saved(2, 2);
            case 25 -> {
                test.expect(Blocks.type(world, x + 2, y, z + 14).getLight() == null, "the released lamp stops emitting light");
                use(0, 14);
                use(9, 13);
            }
            case 30 -> {
                use(14, 14);
                use(7, 13);
            }
        }
    }
}
