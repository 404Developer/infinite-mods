package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.bearing.Bearings;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Three indexers, a two-hand clock, a turntable, and a selection that must stay put. */
record BearingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String CONSTANT = "Signals_Constant";
    private static final String STONE = "Rock_Stone";
    private static final String DIRT = "Soil_Dirt";
    private static final int LEFT = 4;
    private static final int CENTER = 13;
    private static final int RIGHT = 22;
    private static final int INDEX = 5;
    private static final int OTHER = 16;
    private static final int GLUED = 24;

    int schedule() {
        test.step(0, this::clear);
        test.step(32, this::build);
        test.step(46, this::power);
        test.step(60, this::attach);
        test.step(100, this::first);
        test.step(120, this::reverse);
        test.step(165, this::returned);
        test.step(225, this::half);
        test.step(312, this::last);
        return 314;
    }

    private void clear() {
        for (int i : new int[]{LEFT, CENTER, RIGHT}) {
            for (int j : new int[]{INDEX, OTHER, GLUED}) {
                if (j == GLUED && i != LEFT) {
                    continue;
                }
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        for (int h = 2; h <= 3; h++) {
                            Blocks.place(world, x + i + dx, y + h, z + j + dz, "air", UP);
                        }
                    }
                }
                Blocks.place(world, x + i - 1, y + 1, z + j, "air", UP);
                Blocks.place(world, x + i, y + 1, z + j, "air", UP);
                Blocks.place(world, x + i, y, z + j, "air", UP);
            }
        }
        Blocks.place(world, x + CENTER + 1, y + 1, z + OTHER, "air", UP);
        Blocks.place(world, x + CENTER + 1, y, z + OTHER, "air", UP);
        Blocks.place(world, x + CENTER, y + 1, z + GLUED, "air", UP);
        for (int i = CENTER - 1; i <= CENTER + 10; i++) for (int j = GLUED - 1; j <= GLUED + 1; j++) {
            Blocks.place(world, x + i, y + 2, z + j, "air", UP);
        }
    }

    private void put(int i, int h, int j, String id) {
        test.expect(Blocks.place(world, x + i, y + h, z + j, id, RotationTuple.NONE), "bearing rig places " + id);
    }

    private boolean has(int i, int h, int j, String id) {
        var type = Blocks.type(world, x + i, y + h, z + j);
        return type != null && ("air".equals(id) ? Blocks.isClear(type) : id.equals(type.getId()));
    }

    private void drive(int i, int j, String id) {
        test.place(x + i, y, z + j, MOTOR, UP);
        put(i, 1, j, id);
    }

    private Bearing part(int i, int j) {
        return Bearing.at(world, x + i, y + 1, z + j);
    }

    private void build() {
        for (int i : new int[]{LEFT, CENTER, RIGHT}) {
            drive(i, INDEX, Bearings.MECHANICAL);
            put(i, 2, INDEX, Bearings.CHASSIS);
            put(i, 2, INDEX + 1, STONE);
            put(i, 2, INDEX + 2, DIRT);
        }
        put(RIGHT - 1, 1, INDEX, CONSTANT);
        drive(LEFT, OTHER, Bearings.CLOCKWORK);
        put(LEFT, 2, OTHER, Bearings.CHASSIS);
        put(LEFT, 2, OTHER - 1, STONE);
        put(LEFT, 3, OTHER, Bearings.CHASSIS);
        put(LEFT, 3, OTHER - 1, DIRT);
        put(LEFT, 3, OTHER - 2, DIRT);
        put(CENTER, 1, OTHER, Bearings.TABLE);
        test.place(x + CENTER + 1, y, z + OTHER, MOTOR, UP);
        test.place(x + CENTER + 1, y + 1, z + OTHER, "Kinetic_Cogwheel", UP);
        put(RIGHT, 1, OTHER, Bearings.MECHANICAL);
        put(RIGHT, 2, OTHER, Bearings.CHASSIS);
        put(RIGHT + 1, 2, OTHER, Bearings.TABLE);
        drive(LEFT, GLUED, Bearings.MECHANICAL);
        put(LEFT, 2, GLUED, Bearings.CHASSIS);
        put(LEFT, 2, GLUED + 1, "Kinetic_Adhesive_Block");
        put(LEFT, 3, GLUED + 1, STONE);
        put(CENTER, 1, GLUED, Bearings.MECHANICAL);
        put(CENTER, 2, GLUED, Bearings.CHASSIS);
        for (int i = 1; i <= 9; i++) {
            put(CENTER + i, 2, GLUED, STONE);
        }
    }

    private void power() {
        for (int i : new int[]{LEFT, CENTER, RIGHT}) {
            test.expect(KineticSource.set(world, x + i, y, z + INDEX, 30), "indexer has a drive below");
        }
        KineticSource.set(world, x + LEFT, y, z + OTHER, 60);
        KineticSource.set(world, x + CENTER + 1, y, z + OTHER, 20);
        KineticSource.set(world, x + LEFT, y, z + GLUED, 30);
    }

    private void saved(Bearing b) {
        var data = Bearing.CODEC.encode(b, new ExtraInfo());
        var restored = Bearing.CODEC.decode(data, new ExtraInfo());
        test.expect(restored != null && data.equals(Bearing.CODEC.encode(restored, new ExtraInfo()))
            && data.equals(Bearing.CODEC.encode(b.clone(), new ExtraInfo())), "bearing settings, selection and progress survive save");
    }

    private void attach() {
        for (int i : new int[]{LEFT, CENTER, RIGHT}) {
            test.expectSpeed(x + i, y + 1, z + INDEX, 30, "the rear shaft drives the bearing");
            test.expect("Quarter turn".equals(Bearings.cycle(world, x + i, y + 1, z + INDEX)), "wrench selects a single turn");
            test.expect(Bearings.toggle(world, x + i, y + 1, z + INDEX) && part(i, INDEX).size() == 3,
                "F captures the radial deck and both attached blocks");
        }
        // After capture this cell lies inside the swept arc but outside both endpoint configurations.
        put(CENTER + 1, 2, INDEX + 1, STONE);
        test.expect(!Bearings.toggle(world, x + RIGHT, y + 1, z + OTHER) && !part(RIGHT, OTHER).attached(),
            "reject the entire load if any connected block owns data");
        var issue = part(RIGHT, OTHER).issue();
        test.expect(issue != null && Bearings.TABLE.equals(issue.block()) && issue.pos() == BlockPos.pack(x + RIGHT + 1, y + 2, z + OTHER)
            && Inspector.inspect(world, x + RIGHT, y + 1, z + OTHER).contains(issue.location()),
            "attachment identifies the exact unmovable turntable on the probe");
        test.expect(Bearings.toggle(world, x + CENTER, y + 1, z + GLUED) && part(CENTER, GLUED).size() == 10
            && Bearings.toggle(world, x + CENTER, y + 1, z + GLUED) && !part(CENTER, GLUED).attached(),
            "a nine-block arm now fits and releases without severing its last block");
        test.expect("Quarter turn".equals(Bearings.cycle(world, x + LEFT, y + 1, z + GLUED))
            && Bearings.toggle(world, x + LEFT, y + 1, z + GLUED) && part(LEFT, GLUED).size() == 3,
            "adhesive carries the upper stone with its radial mount");
        test.expect(Bearings.toggle(world, x + LEFT, y + 1, z + OTHER)
            && part(LEFT, OTHER).size() == 5 && part(LEFT, OTHER).twoHands(), "clock captures separate hour and minute hands");
        test.expect(Bearing.target(0, 12) == 0 && Bearing.target(3, 12) == 3 && Bearing.target(30, 60) == 2
            && Bearing.target(45, 60) == 1 && Bearing.target(6, 24) == 3 && Bearing.target(58, 60) == 0,
            "north at midnight, east at three and a full turn every hour for minutes");
        test.expectSpeed(x + CENTER, y + 1, z + OTHER, -20, "turntable meshes with its side gear");
        var port = ItemLookup.find(world, x + CENTER, y + 1, z + OTHER, UP);
        test.expect(port != null && ItemLookup.find(world, x + CENTER, y + 1, z + OTHER, DOWN) == null
            && ItemLookup.find(world, x + LEFT, y + 1, z + OTHER, UP) == null, "only the display offers an item port, never below");
        var stack = new ItemStack("Kinetic_Cogwheel", 3);
        test.expect(port != null && port.insert(stack, true) == 1 && part(CENTER, OTHER).sample() == null
            && port.insert(stack, false) == 1 && port.insert(stack, false) == 0 && part(CENTER, OTHER).sample().getQuantity() == 1,
            "accept exactly one item including competing insertions");
        saved(part(CENTER, OTHER));
    }

    private boolean atEast(int i) {
        return has(i, 2, INDEX, Bearings.CHASSIS) && has(i + 1, 2, INDEX, STONE) && has(i + 2, 2, INDEX, DIRT)
            && has(i, 2, INDEX + 1, "air") && has(i, 2, INDEX + 2, "air");
    }

    private boolean atSouth(int i) {
        return has(i, 2, INDEX, Bearings.CHASSIS) && has(i, 2, INDEX + 1, STONE) && has(i, 2, INDEX + 2, DIRT)
            && has(i + 1, 2, INDEX, "air") && has(i + 2, 2, INDEX, "air");
    }

    private void first() {
        test.expect(atEast(LEFT) && !part(LEFT, INDEX).attached(), "positive index carries +Z toward +X and releases");
        test.expect(has(LEFT + 1, 2, GLUED, "Kinetic_Adhesive_Block") && has(LEFT + 1, 3, GLUED, STONE)
            && has(LEFT, 3, GLUED + 1, "air"), "adhesive keeps both decks together on landing");
        test.expect(atSouth(CENTER) && part(CENTER, INDEX).state() == Bearing.State.BLOCKED
            && has(CENTER + 1, 2, INDEX + 1, STONE), "an obstruction in the swept corner keeps the original assembly intact");
        test.expect(Inspector.inspect(world, x + CENTER, y + 1, z + INDEX).stream().anyMatch(line -> line.contains("clear the entire arc")),
            "the probe explains why the bearing stalled");
        var jam = part(CENTER, INDEX).issue();
        test.expect(jam != null && STONE.equals(jam.block()) && jam.pos() == BlockPos.pack(x + CENTER + 1, y + 2, z + INDEX + 1)
            && Inspector.inspect(world, x + CENTER, y + 1, z + INDEX).contains(jam.location()),
            "the probe names the obstruction at its actual sweep coordinate");
        saved(part(CENTER, INDEX));
        test.expect(atSouth(RIGHT) && part(RIGHT, INDEX).state() == Bearing.State.PAUSED, "an incoming signal holds the deck");
        var visible = Bearings.shown(world, x + CENTER, y + 1, z + OTHER);
        test.expect(visible.size() == 1 && "Kinetic_Cogwheel".equals(visible.getFirst().getItemId()), "the display visibly carries its item");
        var fill = SignalReadings.read(world, x + CENTER, y + 1, z + OTHER, SignalReadings.Kind.ITEMS);
        test.expect(fill != null && fill.level() == 15, "occupied turntable reads as full");
        test.expect("Orbit".equals(Bearings.cycle(world, x + CENTER, y + 1, z + OTHER)), "wrench selects orbit on the table");
        test.expect(part(CENTER, OTHER).state() == Bearing.State.TURNING && part(CENTER, OTHER).phase() >= 0
            && part(CENTER, OTHER).phase() < 1, "reverse rotation wraps the turntable phase");
        put(CENTER + 1, 2, INDEX + 1, "air");
        put(RIGHT - 1, 1, INDEX, "air");
        put(CENTER - 1, 1, OTHER, CONSTANT);
        KineticSource.set(world, x + LEFT, y, z + INDEX, -30);
    }

    private void reverse() {
        test.expectSpeed(x + LEFT, y + 1, z + INDEX, -30, "negative input reaches the bearing");
        test.expect(Bearings.toggle(world, x + LEFT, y + 1, z + INDEX), "can attach again after completion");
        test.expect(part(CENTER, OTHER).state() == Bearing.State.PAUSED, "signal pauses the displayed item");
        Bearing display = part(CENTER, OTHER);
        double phase = display.phase();
        test.later(7, () -> test.expect(display.phase() == phase && display == part(CENTER, OTHER), "the paused sample holds its angle"));
        test.expect(atEast(CENTER) && !part(CENTER, INDEX).attached(), "the jammed quarter turn resumes exactly once");
        test.expect(part(CENTER, INDEX).issue() == null, "a successful retry clears the previous obstruction");
        var clock = part(LEFT, OTHER);
        saved(clock);
        test.expect(handAt(clock.index(), 2, 1, STONE) && handAt(clock.upperIndex(), 3, 2, DIRT),
            "both physical clock hands match their independent readings");
        test.expect("Minutes below".equals(Bearings.cycle(world, x + LEFT, y + 1, z + OTHER)), "the clock can exchange hands");
    }

    private boolean handAt(int index, int height, int radius, String id) {
        int dx = switch (index) { case 1 -> -radius; case 3 -> radius; default -> 0; };
        int dz = switch (index) { case 0 -> -radius; case 2 -> radius; default -> 0; };
        return has(LEFT + dx, height, OTHER + dz, id);
    }

    private void returned() {
        test.expect(atSouth(LEFT) && !part(LEFT, INDEX).attached(), "reverse input returns the same pieces to their starting cells");
        test.expect(atEast(RIGHT) && !part(RIGHT, INDEX).attached(), "removing the signal completes the held quarter turn");
        test.expect("Half turn".equals(Bearings.cycle(world, x + LEFT, y + 1, z + INDEX))
            && Bearings.toggle(world, x + LEFT, y + 1, z + INDEX), "program half a turn");
        test.expect(Bearings.toggle(world, x + RIGHT, y + 1, z + INDEX), "rearm after unpausing");
        put(RIGHT + 2, 2, INDEX, "air");
        var port = ItemLookup.find(world, x + CENTER, y + 1, z + OTHER, UP);
        test.expect(port != null && port.extract(1, s -> false, false) == null && port.extract(1, s -> true, true) != null
            && port.extract(1, s -> true, false) != null && port.extract(1, s -> true, false) == null, "extract the displayed item once");
        put(CENTER - 1, 1, OTHER, "air");
    }

    private void half() {
        test.expect(has(LEFT, 2, INDEX - 1, STONE) && has(LEFT, 2, INDEX - 2, DIRT)
            && !part(LEFT, INDEX).attached(), "half turn points the arm north");
        test.expect(has(RIGHT + 1, 2, INDEX, STONE) && part(RIGHT, INDEX).state() == Bearing.State.CHANGED
            && !part(RIGHT, INDEX).attached(), "a changed selection releases without recreating a missing block");
        test.expect("Full turn".equals(Bearings.cycle(world, x + LEFT, y + 1, z + INDEX))
            && Bearings.toggle(world, x + LEFT, y + 1, z + INDEX), "program a full turn");
        test.expect(Bearings.shown(world, x + CENTER, y + 1, z + OTHER).isEmpty(), "the empty table has no ghost sample");
        test.expect("24 hours below".equals(Bearings.cycle(world, x + LEFT, y + 1, z + OTHER)), "clock supports 24-hour mode");
    }

    private void last() {
        test.expect(has(LEFT, 2, INDEX - 1, STONE) && has(LEFT, 2, INDEX - 2, DIRT)
            && !part(LEFT, INDEX).attached(), "a full turn completes four successful indexes");
        test.expect(Bearings.toggle(world, x + LEFT, y + 1, z + OTHER) && !part(LEFT, OTHER).attached(),
            "a second F releases the clock hands in place");
    }
}
