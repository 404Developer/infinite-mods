package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.IndustrialDoors;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import static com.hytaleinfinite.api.world.Direction.*;

/** Exercise real signal inputs, panel roles and the free passage between the two outside jambs. */
record IndustrialDoorTests(SelfTest test, World world, int x, int y, int z) {
    private static final String DOOR = "Circuitry_Industrial_Door";
    private static final String ART = "Blocks/Infinite/Circuitry/Fittings/Industrial_Door";

    private record Panel(int dx, int dz, Direction front, int tier) {
        Panel(int dx, int dz, Direction front) { this(dx, dz, front, 0); }
        Panel upper() { return new Panel(dx, dz, front.opposite(), tier + 1); }
        Direction feed() { return front.axis() == 2 ? NORTH : EAST; }
    }

    private static final Panel SINGLE = new Panel(2, 4, SOUTH);
    private static final Panel[] PAIR = {new Panel(5, 4, SOUTH), new Panel(6, 4, SOUTH)};
    // Ordered in world +X and +Z. The perpendicular pair touches the far end of the wide span.
    private static final Panel[] WIDE = {
        new Panel(3, 10, NORTH), new Panel(4, 10, SOUTH), new Panel(5, 10, NORTH), new Panel(6, 10, SOUTH)
    };
    private static final Panel[] CORNER = {new Panel(7, 10, WEST), new Panel(7, 11, EAST)};

    private static final Panel COLUMN = new Panel(12, 7, WEST);
    private static final Panel THIRD = COLUMN.upper().upper();
    private static final Panel[] BANK = {
        new Panel(12, 4, SOUTH), new Panel(13, 4, NORTH), new Panel(14, 4, SOUTH), new Panel(15, 4, NORTH),
        new Panel(16, 4, NORTH), new Panel(17, 4, SOUTH), new Panel(18, 4, NORTH)
    };

    private int baseY(Panel p) { return y + 1 + 2 * p.tier; }

    int schedule() {
        stackedDoors();
        test.step(0, this::clear);
        test.step(12, this::build);
        test.step(22, () -> {
            panel(SINGLE, "", Blocks.DEFAULT_STATE, false, true, true);
            test.expect(canStack(SINGLE), "native placement accepts a door above a closed roller");
            test.place(x + SINGLE.dx, baseY(SINGLE) + 3, z + SINGLE.dz, "Rock_Stone", UP);
            test.expect(!canStack(SINGLE), "a low ceiling prevents stacking");
            test.place(x + SINGLE.dx, baseY(SINGLE) + 3, z + SINGLE.dz, "air", UP);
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
            test.expect(canStack(SINGLE), "native placement accepts a door above an open roller");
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

        // The upper panel and the base share one receiver.
        test.step(72, () -> test.place(x + SINGLE.dx, y + 2, z + SINGLE.dz - 1, "Signals_Constant", UP));
        test.step(84, () -> {
            span(1, SINGLE);
            test.place(x + SINGLE.dx, y + 2, z + SINGLE.dz - 1, "air", UP);
        });
        test.step(94, () -> span(0, SINGLE));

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
        // Measure both one-wide sizes alone so a missing cue cannot mask a duplicate.
        singleMotor(276, SINGLE, false);
        singleMotor(296, COLUMN, true);
        test.step(326, this::clear);
        return 327;
    }

    private boolean canStack(Panel p) {
        int bx = x + p.dx, by = baseY(p) + 2, bz = z + p.dz;
        return BlockOperations.testPlaceBlock(world.getChunkStore().getStore(), world.getChunkStore(),
            Blocks.section(world, bx, by, bz), bx, by, bz, BlockType.getAssetMap().getAsset(DOOR),
            SignalPlacement.along(p.front.dx, p.front.dz).index());
    }

    private void singleMotor(int start, Panel p, boolean stacked) {
        String size = stacked ? "one by four" : "one by two";
        motors(start - 1, start + 9, 1, size + " opening");
        motors(start + 9, start + 19, 1, size + " closing");
        test.step(start, () -> power(p, true));
        test.step(start + 10, () -> {
            if (stacked) {
                tall(1, 0, p);
            } else {
                span(1, p);
            }
            power(p, false);
        });
        test.step(start + 20, () -> {
            if (stacked) {
                tall(0, 0, p);
            } else {
                span(0, p);
            }
        });
    }

    private void stackedDoors() {
        // Separate counting windows from the other fixture, which moves at ticks 72 and 82.
        motors(23, 35, 3, "single, pair and four-wide opening");
        motors(35, 45, 2, "single and four-wide closing while the pair stays powered");
        test.step(22, () -> {
            full(0, 0, 0);
            tall(0, 0, COLUMN);
            interiorSweep();
            test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Circuitry_Door", -1) >= 0,
                "industrial door motor is registered");
            test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Circuitry_Door_Tall", -1) >= 0,
                "the four-high door has a longer motor cue");
        });
        test.step(46, () -> {
            power(BANK[5].upper(), true);
            power(THIRD, true);
        });
        test.step(56, () -> {
            full(0, 32, 0);
            tall(0, 0, COLUMN);
            span(1, THIRD);
            power(COLUMN.upper(), true);
            power(BANK[6], true);
        });
        test.step(66, () -> {
            full(0, 32, 1);
            tall(0, 1, COLUMN);
            span(1, THIRD);
            power(BANK[5].upper(), false);
            power(THIRD, false);
        });
        test.step(76, () -> {
            full(0, 0, 1);
            tall(0, 1, COLUMN);
            span(0, THIRD);
            power(COLUMN.upper(), false);
            power(COLUMN, true);
            power(BANK[6], false);
        });
        test.step(86, () -> {
            tall(1, 0, COLUMN);
            span(0, THIRD);
            power(COLUMN, false);
        });

        // A gap resets the horizontal count. The seventh column now joins the right-hand section.
        test.step(96, () -> {
            tall(0, 0, COLUMN);
            // With the lowest base gone, the second and third rows form a new pair.
            remove(COLUMN);
            power(THIRD, true);
            power(BANK[0], true);
        });
        test.step(108, () -> {
            full(1, 0, 0);
            removeColumn(BANK[2]);
            gap(COLUMN);
            tall(0, 1, COLUMN.upper());
            place(COLUMN);
        });
        test.step(120, () -> {
            gap(BANK[2]);
            gap(BANK[2].upper());
            tall(1, 0, BANK[0], BANK[1]);
            tall(0, 0, BANK[3], BANK[4], BANK[5], BANK[6]);
            placeColumn(BANK[2]);
            tall(0, 0, COLUMN);
            span(1, THIRD);
            power(THIRD, false);
        });
        test.step(132, () -> {
            full(1, 0, 0);
            span(0, THIRD);
            power(BANK[6], true);
        });
        test.step(144, () -> {
            full(1, 0, 1);
            removeColumn(BANK[0]);
        });
        test.step(156, () -> {
            tall(32, 0, BANK[1], BANK[2], BANK[3], BANK[4], BANK[5], BANK[6]);
            placeColumn(BANK[0]);
            power(BANK[6], false);
        });
        test.step(168, () -> {
            full(1, 0, 0);
            power(BANK[0], false);
        });
        test.step(180, () -> full(0, 0, 0));

        // No other door changes in these windows. Both inputs arrive together.
        motors(183, 193, 1, "twelve panels opening together");
        motors(193, 203, 0, "one of two inputs released");
        motors(203, 213, 1, "twelve panels closing together");
        test.step(184, () -> {
            power(BANK[0], true);
            power(BANK[5].upper(), true);
        });
        test.step(194, () -> {
            full(1, 32, 0);
            power(BANK[0], false);
        });
        test.step(204, () -> {
            full(0, 32, 0);
            power(BANK[5].upper(), false);
        });
        test.step(214, () -> full(0, 0, 0));
        reloadPanels();
    }

    private void motors(int start, int end, int expected, String event) {
        long[] before = new long[1];
        test.step(start, () -> before[0] = IndustrialDoors.motorSounds(world));
        test.step(end, () -> {
            long count = IndustrialDoors.motorSounds(world) - before[0];
            test.expect(count == expected, "industrial door motor count for " + event + " (expected " + expected + ", got " + count + ")");
        });
    }

    // Replay the actual saved state IDs without unloading the shared test chunk. Restore in
    // ascending order, unlike the initial build, once with the same power and once without it.
    private void reloadPanels() {
        Map<Panel, String> saved = new LinkedHashMap<>();
        test.step(201, () -> {
            for (Panel p : BANK) {
                for (Panel part : new Panel[]{p, p.upper()}) {
                    saved.put(part, Blocks.type(world, x + part.dx, baseY(part), z + part.dz).getId());
                }
            }
        });
        test.step(218, () -> {
            for (Panel p : BANK) {
                removeColumn(p);
            }
            power(BANK[5].upper(), true);
        });
        test.step(230, () -> saved.forEach(this::place));
        test.step(242, () -> {
            full(0, 32, 0);
            for (Panel p : BANK) {
                removeColumn(p);
            }
            power(BANK[5].upper(), false);
        });
        test.step(254, () -> saved.forEach(this::place));
        test.step(266, () -> full(0, 0, 0));
    }

    private void full(int lower, int upper, int extra) {
        tall(lower, upper, BANK[0], BANK[1], BANK[2], BANK[3], BANK[4], BANK[5]);
        tall(extra, 0, BANK[6]);
    }

    /** The inside panels formerly shrank to a one-texel edge in the open state. Check the native
     * block footprint, separately from solid collision and the target of a player's click. */
    private void interiorSweep() {
        var door = BlockType.getAssetMap().getAsset(DOOR);
        var open = door.getBlockForState("LowerMiddleOpen");
        var closed = door.getBlockForState("LowerMiddleClosed");
        if (!test.expect(open != null && closed != null && open.getMaterial() == BlockMaterial.Empty
                && closed.getMaterial() == BlockMaterial.Solid && (DOOR + "_Seal").equals(open.getInteractionHitboxType()),
                "industrial shutter interior opens without solid collision or a full-height use target")) return;
        var boxes = BlockBoundingBoxes.getAssetMap();
        var sweep = boxes.getAsset(open.getHitboxTypeIndex());
        var curtain = boxes.getAsset(closed.getHitboxTypeIndex());
        var target = boxes.getAsset(open.getInteractionHitboxTypeIndex());
        if (!test.expect(sweep != null && curtain != null && target != null, "industrial shutter has separate seal and panel bounds")) return;
        for (Direction facing : new Direction[]{SOUTH, WEST, NORTH, EAST}) {
            int rotation = SignalPlacement.along(facing.dx, facing.dz).index();
            Box raised = sweep.get(rotation).getBoundingBox();
            Box down = curtain.get(rotation).getBoundingBox();
            Box seal = target.get(rotation).getBoundingBox();
            int across = facing.axis() == 0 ? 2 : 0;
            test.expect(raised.min.equals(down.min) && raised.max.equals(down.max)
                    && raised.min.y == 0 && raised.max.y == 2 && raised.min.get(across) == 0 && raised.max.get(across) == 1
                    && seal.min.y == 0 && seal.max.y <= .032 && seal.max.get(across) - seal.min.get(across) == 1,
                "industrial shutter keeps a full moving panel facing " + facing + " and leaves the opening clear");
        }
    }

    private void tall(int lower, int upper, Panel... panels) {
        boolean open = (lower | upper) != 0;
        row("Lower", lower, open, panels);
        Panel[] top = new Panel[panels.length];
        for (int i = 0; i < panels.length; i++) {
            top[i] = panels[i].upper();
        }
        row("Upper", upper, open, top);
    }

    private void placeColumn(Panel p) {
        place(p);
        place(p.upper());
    }

    private void removeColumn(Panel p) {
        remove(p.upper());
        remove(p);
    }

    private void clear() {
        clear(2, 8, 3, 11, 4);
        clear(12, 18, 3, 4, 4);
        clear(12, 13, 7, 7, 6);
    }

    private void clear(int x0, int x1, int z0, int z1, int height) {
        for (int i = x0; i <= x1; i++) {
            for (int k = z0; k <= z1; k++) {
                for (int h = 0; h <= height; h++) {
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
        for (int i = BANK.length - 1; i >= 0; i--) {
            Panel p = BANK[i];
            test.place(x + p.dx, y, z + p.dz, "Rock_Stone", UP);
            placeColumn(p);
        }
        test.place(x + COLUMN.dx, y, z + COLUMN.dz, "Rock_Stone", UP);
        placeColumn(COLUMN);
        place(THIRD);
    }

    private void place(Panel p) {
        place(p, DOOR);
    }

    private void place(Panel p, String id) {
        test.expect(Blocks.place(world, x + p.dx, baseY(p), z + p.dz, id, SignalPlacement.along(p.front.dx, p.front.dz)),
            "place industrial door " + p);
    }

    private void power(Panel p, boolean on) {
        test.place(x + p.dx + p.feed().dx, baseY(p), z + p.dz + p.feed().dz, on ? "Signals_Constant" : "air", UP);
    }

    private void remove(Panel p) {
        test.place(x + p.dx, baseY(p), z + p.dz, "air", UP);
    }

    private void gap(Panel p) {
        test.expect(BlockType.EMPTY_KEY.equals(Blocks.type(world, x + p.dx, baseY(p), z + p.dz).getId())
                && BlockType.EMPTY_KEY.equals(Blocks.type(world, x + p.dx, baseY(p) + 1, z + p.dz).getId()),
            "removing industrial door " + p + " leaves both cells clear");
    }

    /** Each bit marks the base next to a source. The whole span must agree even at unpowered bases. */
    private void span(int sources, Panel... panels) {
        row("", sources, sources != 0, panels);
    }

    private void row(String tier, int sources, boolean open, Panel... panels) {
        for (int i = 0; i < panels.length; i++) {
            Panel p = panels[i];
            boolean first = i == 0, last = i == panels.length - 1;
            String role = tier.isEmpty() ? "" : "Solo";
            if (panels.length > 1) {
                // Local +X points along the row for south-facing and west-facing panels.
                boolean forward = p.front == SOUTH || p.front == WEST;
                role = !first && !last ? "Middle" : first == forward ? "West" : "East";
            }
            panel(p, tier + role, open ? "Open" : "Closed", (sources & (1 << i)) != 0, first, last);
        }
    }

    private void panel(Panel p, String role, String action, boolean fed, boolean first, boolean last) {
        int a = x + p.dx, b = baseY(p), c = z + p.dz;
        BlockType type = Blocks.type(world, a, b, c);
        String expected = role + action;
        String actual = Blocks.state(world, a, b, c);
        int level = SignalInputs.level(world, a, b, c);
        String label = "industrial door " + p + " " + expected;
        if (!test.expect(type != null && DOOR.equals(Blocks.withoutState(type).getId())
                && expected.equals(actual) && level == (fed ? 15 : 0)
                && Direction.of(Blocks.rotate(Blocks.rotation(world, a, b, c), 0, 0, 1)) == p.front
                && Blocks.base(world, a, b + 1, c) == BlockPos.pack(a, b, c)
                && Blocks.base(world, a, b, c) == BlockPos.pack(a, b, c)
                && Blocks.spaces(world, a, b, c).length == 2,
            label + " occupies two cells with input " + (fed ? 15 : 0) + " (got " + actual + ", " + level + ")")) {
            return;
        }
        boolean open = "Open".equals(action);
        boolean single = role.isEmpty();
        boolean lower = role.startsWith("Lower");
        String track = lower ? "Lower_" : role.startsWith("Upper") ? "Upper_" : "";
        String model = ART + (single ? open ? "_Open" : "" : "_" + expected) + ".blockymodel";
        String texture = ART + (single ? "" : "_" + role) + ".png";
        String clip = Blocks.DEFAULT_STATE.equals(action) ? null : ART + "_Roll_" + track + action + ".blockyanim";
        String hitbox = single ? DOOR + (open ? "_Open" : "") : DOOR + "_" + role + "_" + action;
        var textures = type.getCustomModelTexture();
        String actualTexture = textures == null || textures.length == 0 ? null : textures[0].getTexture();
        test.expect(model.equals(type.getCustomModel()) && texture.equals(actualTexture)
                && Objects.equals(clip, type.getCustomModelAnimation())
                && (clip == null || (!type.isLooping() && type.getCustomModelAnimationSpeed() > 0))
                && hitbox.equals(type.getHitboxType())
                && type.getInteractionSoundEventId() == null && type.getAmbientSoundEventId() == null,
            label + " uses the matching model, texture, motion, hitbox and Java-only motor (got " + type.getCustomModel() + ", "
                + actualTexture + ", " + type.getCustomModelAnimation() + ", " + type.getHitboxType() + ")");
        test.expect(passage(Blocks.boxes(world, a, b, c), p.front.axis(), open, first, last, lower),
            label + (open ? " clears the full opening between exterior posts" : " blocks the opening with a thin curtain"));
    }

    /** Test the real rotated boxes. A header may occupy the very top, but no post may divide the opening. */
    private static boolean passage(Box[] boxes, int depth, boolean open, boolean first, boolean last, boolean lower) {
        int across = depth == 0 ? 2 : 0;
        double low = first ? .125 : 0;
        double high = last ? .875 : 1;
        for (Box box : boxes) {
            if (box.min.get(depth) < .25 || box.max.get(depth) > .75) {
                return false;
            }
            if (open && box.min.y < (lower ? 2 : 1.9) && box.max.y > 0 && box.min.get(across) < high && box.max.get(across) > low) {
                return false;
            }
        }
        for (double height : new double[]{.0625, .5, 1.5, lower ? 1.99 : 1.875}) {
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
