package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.Objects;

import static com.hytaleinfinite.api.world.Direction.*;

/** Exercise real signal inputs, panel roles and the free passage between the two outside jambs. */
record IndustrialDoorTests(SelfTest test, World world, int x, int y, int z) {
    private static final String DOOR = "Circuitry_Industrial_Door";
    private static final String ART = "Blocks/Infinite/Circuitry/Fittings/Industrial_Door";

    private record Panel(int dx, int dz, Direction front) {
        Direction feed() { return front.axis() == 2 ? NORTH : EAST; }
    }

    private static final Panel SINGLE = new Panel(2, 4, SOUTH);
    private static final Panel[] PAIR = {new Panel(5, 4, SOUTH), new Panel(6, 4, SOUTH)};
    // Ordered in world +X and +Z. The perpendicular pair touches the far end of the wide span.
    private static final Panel[] WIDE = {
        new Panel(3, 10, NORTH), new Panel(4, 10, SOUTH), new Panel(5, 10, NORTH), new Panel(6, 10, SOUTH)
    };
    private static final Panel[] CORNER = {new Panel(7, 10, WEST), new Panel(7, 11, EAST)};

    int schedule() {
        test.step(0, this::clear);
        test.step(12, this::build);
        test.step(22, () -> {
            panel(SINGLE, "", Blocks.DEFAULT_STATE, false, true, true);
            span(0, PAIR);
            span(0, WIDE);
            span(0, CORNER);
        });

        // Each feed is the only live one for a full observation window. Check again after release.
        for (int i = 0; i < WIDE.length; i++) {
            int index = i;
            int start = 24 + 24 * i;
            test.step(start, () -> power(WIDE[index], true));
            test.step(start + 12, () -> {
                span(1 << index, WIDE);
                span(0, CORNER);
                power(WIDE[index], false);
            });
            test.step(start + 20, () -> span(0, WIDE));
        }

        test.step(24, () -> {
            power(SINGLE, true);
            power(PAIR[0], true);
        });
        test.step(36, () -> {
            span(1, SINGLE);
            span(1, PAIR);
            power(SINGLE, false);
            power(PAIR[1], true);
        });
        test.step(46, () -> {
            span(0, SINGLE);
            span(3, PAIR);
            power(PAIR[0], false);
        });
        test.step(56, () -> {
            span(2, PAIR);
            power(PAIR[1], false);
        });
        test.step(66, () -> span(0, PAIR));

        // A signal alongside the upper filler alone must not drive the base.
        test.step(72, () -> test.place(x + SINGLE.dx, y + 2, z + SINGLE.dz - 1, "Signals_Constant", UP));
        test.step(84, () -> {
            span(0, SINGLE);
            test.place(x + SINGLE.dx, y + 2, z + SINGLE.dz - 1, "air", UP);
        });

        test.step(124, () -> power(CORNER[0], true));
        test.step(136, () -> {
            span(1, CORNER);
            span(0, WIDE);
            power(CORNER[0], false);
            power(CORNER[1], true);
        });
        test.step(148, () -> {
            span(2, CORNER);
            span(0, WIDE);
            power(CORNER[1], false);
        });
        test.step(160, () -> {
            span(0, CORNER);
            power(WIDE[0], true);
            power(WIDE[3], true);
        });
        test.step(172, () -> {
            span(9, WIDE);
            power(WIDE[3], false);
        });
        test.step(184, () -> span(1, WIDE));

        // Leave the source in place throughout. Only a change to the span can trigger these updates.
        test.step(216, () -> remove(WIDE[1]));
        test.step(228, () -> {
            gap(WIDE[1]);
            span(1, WIDE[0]);
            span(0, WIDE[2], WIDE[3]);
            place(WIDE[1]);
        });
        test.step(240, () -> {
            span(1, WIDE);
            remove(WIDE[0]);
        });
        test.step(252, () -> {
            gap(WIDE[0]);
            span(0, WIDE[1], WIDE[2], WIDE[3]);
            place(WIDE[0]);
        });
        test.step(264, () -> {
            span(1, WIDE);
            power(WIDE[0], false);
        });
        test.step(276, () -> span(0, WIDE));
        test.step(286, this::clear);
        return 287;
    }

    private void clear() {
        for (int i = 2; i <= 8; i++) {
            for (int k = 3; k <= 11; k++) {
                for (int h = 0; h <= 3; h++) {
                    Blocks.place(world, x + i, y + h, z + k, "air", UP);
                }
            }
        }
    }

    private void build() {
        // Build out of order so joining a gap is needed even for the initial closed span.
        for (Panel p : new Panel[]{SINGLE, PAIR[1], PAIR[0], CORNER[1], CORNER[0], WIDE[2], WIDE[0], WIDE[3], WIDE[1]}) {
            test.place(x + p.dx, y, z + p.dz, "Rock_Stone", UP);
            place(p);
        }
    }

    private void place(Panel p) {
        test.expect(Blocks.place(world, x + p.dx, y + 1, z + p.dz, DOOR, SignalPlacement.along(p.front.dx, p.front.dz)),
            "place industrial door " + p);
    }

    private void power(Panel p, boolean on) {
        test.place(x + p.dx + p.feed().dx, y + 1, z + p.dz + p.feed().dz, on ? "Signals_Constant" : "air", UP);
    }

    private void remove(Panel p) {
        test.place(x + p.dx, y + 1, z + p.dz, "air", UP);
    }

    private void gap(Panel p) {
        test.expect(Blocks.isClear(Blocks.type(world, x + p.dx, y + 1, z + p.dz))
                && Blocks.isClear(Blocks.type(world, x + p.dx, y + 2, z + p.dz)),
            "removing industrial door " + p + " leaves both cells clear");
    }

    /** Each bit marks the base next to a source. The whole span must agree even at unpowered bases. */
    private void span(int sources, Panel... panels) {
        for (int i = 0; i < panels.length; i++) {
            Panel p = panels[i];
            boolean first = i == 0, last = i == panels.length - 1;
            String role = "";
            if (panels.length > 1) {
                // Local +X points along the row for south-facing and west-facing panels.
                boolean forward = p.front == SOUTH || p.front == WEST;
                role = !first && !last ? "Middle" : first == forward ? "West" : "East";
            }
            panel(p, role, sources == 0 ? "Closed" : "Open", (sources & (1 << i)) != 0, first, last);
        }
    }

    private void panel(Panel p, String role, String action, boolean fed, boolean first, boolean last) {
        int a = x + p.dx, b = y + 1, c = z + p.dz;
        BlockType type = Blocks.type(world, a, b, c);
        String expected = role + action;
        String actual = Blocks.state(world, a, b, c);
        int level = SignalInputs.level(world, a, b, c);
        String label = "industrial door " + p + " " + expected;
        if (!test.expect(type != null && DOOR.equals(Blocks.withoutState(type).getId())
                && expected.equals(actual) && level == (fed ? 15 : 0)
                && Direction.of(Blocks.rotate(Blocks.rotation(world, a, b, c), 0, 0, 1)) == p.front
                && Blocks.base(world, a, b + 1, c) == BlockPos.pack(a, b, c)
                && Blocks.isClear(Blocks.type(world, a, b + 2, c)),
            label + " occupies two cells with input " + (fed ? 15 : 0) + " (got " + actual + ", " + level + ")")) {
            return;
        }
        boolean open = "Open".equals(action);
        boolean single = role.isEmpty();
        String model = ART + (single ? "" : "_" + expected) + ".blockymodel";
        String texture = ART + (single ? "" : "_" + role) + ".png";
        String clip = Blocks.DEFAULT_STATE.equals(action) ? null : ART + (single ? "_" : "_Roll_") + action + ".blockyanim";
        String hitbox = single ? DOOR + (open ? "_Open" : "") : DOOR + "_" + role + "_" + action;
        var textures = type.getCustomModelTexture();
        String actualTexture = textures == null || textures.length == 0 ? null : textures[0].getTexture();
        test.expect(model.equals(type.getCustomModel()) && texture.equals(actualTexture)
                && Objects.equals(clip, type.getCustomModelAnimation()) && (clip == null || !type.isLooping())
                && hitbox.equals(type.getHitboxType()),
            label + " uses the matching model, texture, motion and hitbox (got " + type.getCustomModel() + ", "
                + actualTexture + ", " + type.getCustomModelAnimation() + ", " + type.getHitboxType() + ")");
        test.expect(passage(Blocks.boxes(world, a, b, c), p.front.axis(), open, first, last),
            label + (open ? " clears the full opening between exterior posts" : " blocks the opening with a thin curtain"));
    }

    /** Test the real rotated boxes. A header may occupy the very top, but no post may divide the opening. */
    private static boolean passage(Box[] boxes, int depth, boolean open, boolean first, boolean last) {
        int across = depth == 0 ? 2 : 0;
        double low = first ? .125 : 0;
        double high = last ? .875 : 1;
        for (Box box : boxes) {
            if (box.min.get(depth) < .25 || box.max.get(depth) > .75) {
                return false;
            }
            if (open && box.min.y < 1.9 && box.max.y > 0 && box.min.get(across) < high && box.max.get(across) > low) {
                return false;
            }
        }
        for (double height : new double[]{.5, 1.5}) {
            if (solid(boxes, across, .5, height) == open || solid(boxes, across, .0625, height) != (!open || first)
                    || solid(boxes, across, .9375, height) != (!open || last)) {
                return false;
            }
        }
        return true;
    }

    private static boolean solid(Box[] boxes, int axis, double at, double height) {
        int depth = axis == 0 ? 2 : 0;
        for (Box box : boxes) {
            if (box.min.get(axis) <= at && box.max.get(axis) >= at && box.min.y <= height && box.max.y >= height
                    && box.min.get(depth) <= .5 && box.max.get(depth) >= .5) {
                return true;
            }
        }
        return false;
    }
}
