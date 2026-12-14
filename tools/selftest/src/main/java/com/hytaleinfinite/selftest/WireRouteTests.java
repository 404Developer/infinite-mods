package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPart;

import static com.hytaleinfinite.api.world.Direction.*;

/** Drive two axes at different strengths, then swap in a bus without breaking either supply. */
record WireRouteTests(SelfTest test, World world, int x, int y, int z) {
    private static final String WIRE = "Signals_Wire";
    private static final String SWITCH = "Signals_Lever";
    private static final String DISPLAY = "Signals_Display";

    int schedule() {
        int at = 544;
        for (Direction normal : Direction.ALL) {
            Direction a = normal.axis() == EAST.axis() ? UP : EAST;
            Direction b = normal.axis() == SOUTH.axis() ? UP : SOUTH;
            test.step(at, this::clear);
            test.step(at + 2, () -> {
                place(a, -3, SWITCH, normal);
                place(a, -2, WIRE, normal);
                place(a, -1, WIRE, normal);
                place(a, 1, DISPLAY, UP);
                place(b, -1, SWITCH, normal);
                place(b, 1, WIRE, normal);
                place(b, 2, DISPLAY, UP);
                test.place(x, y, z, "Signals_Crossing", normal);
            });
            test.step(at + 5, () -> flip(a, -3));
            test.step(at + 8, () -> {
                check(a, b, 13, 0);
                flip(b, -1);
            });
            test.step(at + 11, () -> {
                check(a, b, 13, 14);
                test.expect(SignalNetwork.of(world).strength(x, y, z) == 15, "crossing reports the stronger of two lines");
                test.expect("Both".equals(Blocks.state(world, x, y, z)), "both insulated traces light on " + normal);
                flip(a, -3);
            });
            test.step(at + 14, () -> {
                check(a, b, 0, 14);
                test.place(x, y, z, "Signals_Junction", normal);
            });
            test.step(at + 17, () -> {
                check(a, b, 15, 14);
                wrench(a);
            });
            test.step(at + 20, () -> {
                check(a, b, 0, 14);
                wrench(a);
                wrench(b.opposite());
            });
            test.step(at + 23, () -> {
                check(a, b, 0, 0);
                flip(a, -3);
            });
            test.step(at + 26, () -> {
                check(a, b, 13, 12);
                wrench(b.opposite());
            });
            test.step(at + 29, () -> {
                check(a, b, 15, 14);
                test.place(x, y, z, "Signals_Crossing", normal);
            });
            test.step(at + 32, () -> check(a, b, 13, 14));
            at += 34;
        }
        test.step(at, this::clear);
        return at + 2;
    }

    private void clear() {
        for (Direction side : ALL) {
            for (int i = 1; i <= 3; i++) {
                Blocks.place(world, x + side.dx * i, y + side.dy * i, z + side.dz * i, "air", UP);
            }
        }
        Blocks.place(world, x, y, z, "air", UP);
    }

    private void place(Direction d, int n, String key, Direction normal) {
        test.place(x + n * d.dx, y + n * d.dy, z + n * d.dz, key, normal);
    }

    private void flip(Direction d, int n) {
        test.expect(LeverInteraction.use(world, x + n * d.dx, y + n * d.dy, z + n * d.dz), "toggle wire supply " + d);
    }

    private void wrench(Direction d) {
        var hit = new BlockHit(d, .45 * d.dx, .45 * d.dy, .45 * d.dz);
        test.expect(SignalPart.adjust(world, x, y, z, hit), "toggle junction end " + d);
    }

    private void check(Direction a, Direction b, int along, int across) {
        int first = SignalInputs.level(world, x + a.dx, y + a.dy, z + a.dz);
        int second = SignalInputs.level(world, x + 2 * b.dx, y + 2 * b.dy, z + 2 * b.dz);
        test.expect(first == along && second == across, "wire route " + a + "/" + b + " expects "
            + along + "/" + across + ", got " + first + "/" + second);
    }
}
