package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.signals.SensorInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** A line with forty blocks between its hooks, and the one pulse it gives when something breaks it. */
final class TripwireParityTests {
    private static final String HOOK = "Signals_Tripwire_Hook", POST = "Signals_Wire_Post", STONE = "Rock_Stone",
        PISTON = "Signals_Piston", LEVER = "Signals_Lever";
    /** Between the hooks of a turned rig. */
    private static final int GAP = 5;

    private final SelfTest test;
    private final World world;
    private final SignalNetwork signals;
    private final int x, y, z;
    private final List<Rig> rigs = new ArrayList<>();

    /** Needs the yard to the east as well. */
    TripwireParityTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        signals = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
        int i = 0;
        for (var front : List.of(EAST, SOUTH, WEST, NORTH)) {
            rigs.add(new Rig(test, world, x + 8 + 16 * (i & 1), y, z + 12 + 12 * (i >> 1), front));
            i++;
        }
    }

    int schedule() {
        test.step(20, () -> {
            span(1, 41, HOOK, "armed");
            span(3, 42, HOOK, "length");
            span(5, 33, POST, "range");
            test.place(x + 22, y - 1, z + 1, STONE, UP); // Catches the stick, or it lands in a yard below.
            for (var rig : rigs) {
                rig.floor(-GAP / 2 - 1, 0, 0, HOOK);
                rig.floor(GAP / 2 + 1, 0, 0, HOOK);
                string(rig, "armed");
            }
            test.expect(Inspector.inspect(world, x + 2, y, z + 3).stream().anyMatch(line -> line.contains("40 blocks")),
                "an unpaired hook says how far its line can go · " + Inspector.inspect(world, x + 2, y, z + 3));
        });
        // Something lands in the middle of the long line.
        test.step(30, () -> {
            expect(0, 0, "a quiet line");
            test.expect(long1(0) == 0 && long1(41) == 0, "the long line starts quiet");
            DroppedItems.drop(world, x + 22.5, y + .2, z + 1.5, new ItemStack("Ingredient_Stick"));
        });
        test.step(45, () -> test.expect(long1(0) == 15 && long1(41) == 15,
            "a drop on a forty-block line trips both hooks, read " + long1(0) + " and " + long1(41)));
        test.step(46, () -> {
            var store = world.getEntityStore().getStore();
            for (var drop : DroppedItems.within(world, new Vector3d(x, y - 1, z), new Vector3d(x + 45, y + 2, z + 3))) {
                store.removeEntity(drop, RemoveReason.REMOVE);
            }
        });

        // A block set down in the line breaks it.
        test.step(60, () -> middle(STONE));
        watch(60, 1, "a block set down in the line");
        test.step(110, () -> middle("air"));
        watch(110, 0, "clearing the line again");
        test.step(150, () -> middle(STONE));
        watch(150, 1, "a second block set down in the line");
        test.step(200, () -> middle("air"));

        // So does one pushed into it.
        test.step(210, () -> {
            for (var rig : rigs) {
                rig.put(0, 0, 1, STONE);
                rig.put(0, 0, 2, PISTON, SOUTH);
                rig.floor(1, 0, 2, LEVER);
            }
        });
        test.step(230, () -> { for (var rig : rigs) rig.use(1, 0, 2); });
        watch(230, 1, "a block pushed into the line");
        test.step(280, () -> {
            for (var rig : rigs) {
                test.expect(rig.is(0, 0, 0, STONE), "the piston pushed its block into the line at " + rig.where(0, 0, 0));
                rig.use(1, 0, 2);
            }
        });
        test.step(300, () -> middle("air"));

        // A spool or a wrench cuts it without a sound.
        test.step(320, () -> { for (var rig : rigs) string(rig, "removed"); });
        watch(320, 0, "cutting the line with a spool");
        test.step(360, () -> { for (var rig : rigs) string(rig, "armed"); });
        watch(360, 0, "a new line");
        test.step(400, () -> {
            for (var rig : rigs) {
                test.expect("cleared".equals(SensorInteraction.configure(world, rig.pos(GAP / 2 + 1, 0, 0), null, true)), "cut with a wrench");
            }
        });
        watch(400, 0, "cutting the line with a wrench");
        return 460;
    }

    private void span(int k, int length, String id, String result) {
        for (int i : new int[]{0, length}) {
            test.place(x + 2 + i, y - 1, z + k, STONE, UP);
            test.place(x + 2 + i, y, z + k, id, UP);
        }
        var player = UUID.randomUUID();
        SensorInteraction.select(world, player, BlockPos.pack(x + 2, y, z + k));
        var said = SensorInteraction.select(world, player, BlockPos.pack(x + 2 + length, y, z + k));
        test.expect(result.equals(said), id + " " + length + " away is " + result + ", said " + said);
    }

    private int long1(int i) { return signals.strength(x + 2 + i, y, z + 1); }

    private void string(Rig rig, String result) {
        var player = UUID.randomUUID();
        SensorInteraction.select(world, player, rig.pos(-GAP / 2 - 1, 0, 0));
        var said = SensorInteraction.select(world, player, rig.pos(GAP / 2 + 1, 0, 0));
        test.expect(result.equals(said), "a short line is " + result + ", said " + said + " · " + rig.where(0, 0, 0));
    }

    private void middle(String id) { for (var rig : rigs) rig.put(0, 0, 0, id); }

    private void expect(int first, int second, String when) {
        for (var rig : rigs) {
            int a = rig.level(-GAP / 2 - 1, 0, 0), b = rig.level(GAP / 2 + 1, 0, 0);
            test.expect(a == first && b == second, when + " gives " + first + " and " + second + ", read " + a + " and " + b + " · " + rig.where(0, 0, 0));
        }
    }

    /** Counts whole signal steps, so the length of a pulse doesn't depend on the server's own speed. */
    private void watch(int from, int pulses, String after) {
        int[][] high = new int[rigs.size()][2], rises = new int[rigs.size()][2];
        long[] step = {-1};
        for (int t = 1; t <= 36; t++) {
            test.step(from + t, () -> {
                long now = signals.stepCount();
                if (now == step[0]) return;
                step[0] = now;
                for (int i = 0; i < rigs.size(); i++) {
                    for (int end = 0; end < 2; end++) {
                        int level = rigs.get(i).level(end == 0 ? -GAP / 2 - 1 : GAP / 2 + 1, 0, 0);
                        if (level > 0 && high[i][end] == 0) rises[i][end]++;
                        if (level > 0) high[i][end]++;
                    }
                }
            });
        }
        test.step(from + 38, () -> {
            for (int i = 0; i < rigs.size(); i++) {
                var rig = rigs.get(i);
                test.expect(high[i][0] == 10 * pulses && high[i][1] == 10 * pulses, after + " gives " + pulses
                    + " half-second pulse at both hooks, read " + high[i][0] + " and " + high[i][1] + " steps · " + rig.where(0, 0, 0));
            }
            expect(0, 0, "half a second after " + after + " the line");
        });
    }
}
