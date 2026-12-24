package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Locale;

import static com.hytaleinfinite.api.world.Direction.*;

/**
 * What a signal step costs with a lot of loaded wiring. A measurement, not a check: run it alone,
 * with {@code gradlew selfTest -PkineticTest=signalsCost}, on a computer that isn't busy.
 */
final class WiringCostTests {
    private static final int ROW = 32, ROWS = 16, LAYERS = 10;
    private static final int[] FLOORS = {193, 225, 257, 289};
    private static final int COLUMN = (ROW - 1) * ROWS * LAYERS * FLOORS.length;
    /** Steps thrown away while the server warms up, then steps that count. */
    private static final int WARM = 400, COUNTED = 400, AT_ONCE = 40;
    private static final int[][] STAGES = {{5_000, 0}, {10_000, 0}, {20_000, 0}, {20_000, 5_000}};

    private final SelfTest test;
    private final World world;
    private final SignalNetwork network;
    private final Method tick;
    private final int x, z, far;
    private int wires, repeaters;

    WiringCostTests(SelfTest test, World world, int x, int z, int far) {
        this.test = test;
        this.world = world;
        this.network = SignalNetwork.of(world);
        this.x = x;
        this.z = z;
        this.far = far;
        try {
            tick = SignalNetwork.class.getDeclaredMethod("tick", World.class);
            tick.setAccessible(true);
        } catch (NoSuchMethodException e) {
            throw new IllegalStateException(e);
        }
    }

    void run(Runnable then) {
        test.place(far, 200, z + 4, "Rock_Stone", UP);
        test.place(far + 1, 200, z + 4, "Rock_Stone", UP);
        test.place(far, 201, z + 4, "Signals_Lever", UP);
        test.place(far + 1, 201, z + 4, "Signals_Lamp", UP);
        stage(0, then);
    }

    private void stage(int n, Runnable then) {
        if (n == STAGES.length) then.run();
        else fill(STAGES[n], () -> test.later(30, () -> {
            var still = new double[COUNTED];
            var switching = new double[COUNTED];
            measure(still, false, -WARM, () -> measure(switching, true, -WARM, () -> {
                test.log(String.format(Locale.ROOT, "COST %d wires, %d repeaters · nothing changing %s · a far lever switching every step %s",
                    wires, repeaters, summary(still), summary(switching)));
                stage(n + 1, then);
            }));
        }));
    }

    private static String summary(double[] ms) {
        double mean = Arrays.stream(ms).average().orElse(0);
        Arrays.sort(ms);
        return String.format(Locale.ROOT, "%.3f ms (median %.3f, worst %.3f)", mean, ms[ms.length / 2], ms[ms.length - 1]);
    }

    /** Rows of wire, each with its own source, stacked in one column of the world. */
    private void fill(int[] want, Runnable then) {
        for (int budget = 2_000; budget > 0 && wires < want[0]; budget--, wires++) {
            // The last few rows go above the repeaters.
            if (wires < COLUMN) put(x, wires, "Signals_Wire");
            else put(x + ROW, wires - COLUMN + (ROW - 1) * ROWS * 12, "Signals_Wire");
        }
        for (int budget = 2_000; budget > 0 && repeaters < want[1]; budget--, repeaters++) put(x + ROW, repeaters, "Signals_Repeater");
        if (wires < want[0] || repeaters < want[1]) test.later(1, () -> fill(want, then));
        else then.run();
    }

    private void put(int west, int n, String id) {
        // The first cell of each row is its source and isn't counted.
        int cell = n % (ROW - 1), row = n / (ROW - 1), layer = row / ROWS;
        int px = west + cell + 1, py = FLOORS[layer / LAYERS] + layer % LAYERS * 3, pz = z + row % ROWS * 2;
        if (cell == 0) {
            test.place(west, py, pz, "Rock_Stone", UP);
            test.place(west, py + 1, pz, "Signals_Constant", UP);
        }
        test.place(px, py, pz, "Rock_Stone", UP);
        if (id.equals("Signals_Wire")) test.place(px, py + 1, pz, id, UP);
        else if (!Blocks.place(world, px, py + 1, pz, id, SignalPlacement.along(1, 0))) test.fail("could not aim a repeater");
    }

    private void measure(double[] into, boolean toggle, int from, Runnable then) {
        for (int n = 0; n < AT_ONCE && from < into.length; n++, from++) {
            int before = SignalInputs.level(world, far + 1, 201, z + 4);
            if (toggle && !LeverInteraction.use(world, far, 201, z + 4)) test.fail("no far lever");
            long step = network.stepCount(), spent = 0;
            while (network.stepCount() == step) {
                long start = System.nanoTime();
                try {
                    tick.invoke(network, world);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
                spent += System.nanoTime() - start;
            }
            if (toggle && SignalInputs.level(world, far + 1, 201, z + 4) == before) test.fail("the far lever did nothing");
            if (from >= 0) into[from] = spent / 1e6;
        }
        int next = from;
        test.later(1, () -> { if (next < into.length) measure(into, toggle, next, then); else then.run(); });
    }
}
