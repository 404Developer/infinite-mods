package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalBoundary;
import com.hytaleinfinite.signals.SignalLogic;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import com.hytaleinfinite.signals.SignalTimer;

import static com.hytaleinfinite.api.world.Direction.*;

/** Compare a live reference trace with the same circuit crossing a section in the opposite order. */
final class SignalRecoveryTests {
    private static final int LAST = 40;
    private static final String[] PARTS = {
        "Button", "Wire", "Repeater", "Wire", "Wire", "Lamp", "Observer", "Toggle_Gate", "Display"
    };
    private static final int LAMP = 5;
    private final SelfTest test;
    private final World world;
    private final SignalNetwork network;
    private final int x, y, z;
    private final Board live, interrupted;
    private final Sample[] trace = new Sample[LAST + 1];
    private int cursor, waits, holds, last;
    private long origin;
    private SignalTimer saved;

    SignalRecoveryTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        network = SignalNetwork.of(world);
        live = new Board(x + 4, z + 6, SOUTH);
        interrupted = new Board(x + 12, z + 17, NORTH);
    }

    int schedule() {
        new SignalStreamingTests(test, world, x, z).schedule();
        new OldTorchTests(test, world, x, z).schedule();
        test.step(0, this::clear);
        test.step(3, this::build);
        test.step(12, this::start);
        for (int t = 13; t <= 159; t++) test.step(t, this::read);
        test.step(161, () -> {
            test.expect(cursor == LAST && holds == 11, "both complete traces match across eleven staggered restores");
            clear();
        });
        return 437;
    }

    private record Sample(int button, int boost, int output, int face, boolean lit, int glow, int observer,
                          int delay, int toggle, boolean ringing) {}

    private final class Board {
        final int i, k;
        final Direction normal;

        Board(int i, int k, Direction normal) {
            this.i = i;
            this.k = k;
            this.normal = normal;
        }

        void clear() {
            for (int h = PARTS.length - 1; h >= 0; h--) {
                Blocks.place(world, i, y + h, k, "air", UP);
                Blocks.place(world, i, y + h, k - normal.dz, "air", UP);
            }
            Blocks.place(world, i + 1, y + 4, k - normal.dz, "air", UP);
        }

        void build() {
            for (int h = 0; h < PARTS.length; h++) test.place(i, y + h, k - normal.dz, "Rock_Stone", UP);
            for (int n = 0; n < PARTS.length; n++) {
                int h = normal == SOUTH ? n : PARTS.length - 1 - n;
                String id = "Signals_" + PARTS[h];
                if (h == 2 || h == 7) {
                    test.expect(Blocks.place(world, i, y + h, k, id, SignalPlacement.mounted(normal, 0, 1, 0)),
                        "place " + id + " pointing up the " + normal + " wall");
                } else {
                    test.place(i, y + h, k, id, h == 6 ? DOWN : h == LAMP || h == 8 ? UP : normal);
                }
            }
            // Beside the block that the upper wire is mounted on.
            test.place(i + 1, y + 4, k - normal.dz, "Signals_Bell", UP);
        }

        Sample sample() {
            var lamp = SignalTimer.at(world, i, y + LAMP, k);
            var eye = SignalLogic.at(world, i, y + 6, k);
            return new Sample(SignalTimer.at(world, i, y, k).remaining(), network.strength(i, y + 2, k),
                SignalInputs.level(world, i, y + LAMP, k), SignalInputs.level(world, i, y + LAMP, k, DOWN),
                "On".equals(Blocks.state(world, i, y + LAMP, k)), (lamp == null ? saved : lamp).remaining(),
                eye.output(), eye.remaining(), SignalInputs.level(world, i, y + 8, k),
                "Ring".equals(Blocks.state(world, i + 1, y + 4, k - normal.dz)));
        }
    }

    private void clear() {
        live.clear();
        interrupted.clear();
        for (int h = 3; h <= 5; h++) Blocks.place(world, x + 20, y + h, z + 6, "air", UP);
    }

    private void build() {
        live.build();
        interrupted.build();
        test.place(x + 20, y + 3, z + 6, "Signals_Display", UP);
        test.place(x + 20, y + 5, z + 6, "Rock_Stone", UP);
        test.place(x + 20, y + 4, z + 6, "Signals_Observer", UP);
    }

    private void start() {
        test.expect(((y + LAMP) & ChunkUtil.SIZE_MASK) == 0, "recovery boards cross the loaded section seam");
        for (Board board : new Board[] {live, interrupted}) {
            var data = SignalTimer.CODEC.encode(SignalTimer.at(world, board.i, y + LAMP, board.k), new ExtraInfo());
            int links = data.asDocument().getInt32("Boundary").getValue();
            test.expect((links & (1 << DOWN.ordinal())) != 0, "lamp remembers its lower wire on " + board.normal);
            test.expect(LeverInteraction.use(world, board.i, y, board.k), "start timed " + board.normal + " trace");
        }
        origin = network.stepCount();
        trace[0] = live.sample();
        test.expect(trace[0].equals(interrupted.sample()), "initial samples agree on both walls");
        reloadEye(true);
        new SignalSeamTests(test).run();
    }

    private void read() {
        int step = (int) (network.stepCount() - origin);
        if (step <= last || cursor == LAST) return;
        if (step != last + 1) test.fail("missed streamed trace step " + (last + 1));
        last = step;
        if (step <= LAST) {
            Sample sample = live.sample();
            trace[step] = sample;
            boolean on = step >= 3 && step <= 22;
            int glow = step >= 23 && step <= 26 ? 27 - step : 0;
            test.expect(sample.button == Math.max(0, 21 - step) && sample.boost == (on ? 15 : 0)
                    && sample.output == sample.face && (sample.output > 0) == on && sample.ringing == on
                    && sample.glow == glow && sample.lit == (on || glow > 0)
                    && sample.observer == (step == 5 || step == 6 || step == 29 || step == 30 ? 15 : 0)
                    && sample.toggle == (step >= 6 && step < 30 ? 15 : 0),
                "reference circuit step " + step + " " + sample);
        }
        if (step <= 14) {
            int read = SignalInputs.level(world, x + 20, y + 3, z + 6);
            test.expect(read == (step == 3 || step == 4 ? 15 : 0), "changed observer target across reload step " + step);
            if (step == 3 || step == 6) reloadEye(false);
        }

        boolean sleeping = SignalBoundary.paused(world, interrupted.i, y, interrupted.k);
        if (waits > 0) {
            test.expect(sleeping && SignalLogic.at(world, interrupted.i, y + 6, interrupted.k).sleeping()
                    && interrupted.sample().equals(trace[cursor]), "suspend the complete trace at step " + cursor);
            if (--waits == 0) finishLoad();
            return;
        }
        cursor++;
        Sample actual = interrupted.sample();
        test.expect(!sleeping && actual.equals(trace[cursor]),
            "resumed circuit step " + cursor + " expected " + trace[cursor] + ", got " + actual);
        switch (cursor) {
            case 1, 3, 5, 6, 20, 22, 23, 24, 26, 27, 29 -> beginLoad();
            default -> { }
        }
    }

    /** The section can deliver the placed lamp before the component that owns its timer. */
    private void beginLoad() {
        int i = interrupted.i, h = y + LAMP, k = interrupted.k;
        var timer = SignalTimer.at(world, i, h, k);
        var data = SignalTimer.CODEC.encode(timer, new ExtraInfo());
        saved = SignalTimer.CODEC.decode(data, new ExtraInfo()).clone();
        test.expect(data.equals(SignalTimer.CODEC.encode(saved, new ExtraInfo())), "timer keeps both level and faces at " + cursor);
        String state = Blocks.state(world, i, h, k);
        test.place(i, h, k, "air", UP);
        test.place(i, h, k, "Signals_Lamp", UP);
        if (!state.equals(Blocks.state(world, i, h, k))) Blocks.setState(world, i, h, k, state);
        var ref = BlockModule.getBlockEntity(world, i, h, k);
        world.getChunkStore().getStore().removeComponent(ref, SignalTimer.getComponentType());
        waits = 2 + holds++ % 4;
    }

    private void finishLoad() {
        int i = interrupted.i, h = y + LAMP, k = interrupted.k;
        var ref = BlockModule.getBlockEntity(world, i, h, k);
        world.getChunkStore().getStore().putComponent(ref, SignalTimer.getComponentType(), saved);
        BlockEntities.markChanged(world, i, h, k);
        saved = null;
    }

    /** Loading a changed target produces one pulse. Reloading an active or idle observer produces none. */
    private void reloadEye(boolean change) {
        int i = x + 20, h = y + 4, k = z + 6;
        var data = SignalLogic.CODEC.encode(SignalLogic.at(world, i, h, k), new ExtraInfo());
        test.place(i, h, k, "air", UP);
        if (change) test.place(i, h + 1, k, "Wood_Hardwood_Planks", UP);
        test.place(i, h, k, "Signals_Observer", UP);
        var eye = SignalLogic.at(world, i, h, k);
        SignalLogic.CODEC.decode(data, eye, new ExtraInfo());
        BlockEntities.markChanged(world, i, h, k);
        test.expect(data.equals(SignalLogic.CODEC.encode(eye, new ExtraInfo())), "observer state restored at step " + last);
    }
}
