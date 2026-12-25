package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static com.hytaleinfinite.api.world.Direction.*;

/**
 * Random circuits, each built four times: turned a quarter turn, somewhere else, in another order.
 * All four play the same switches, then every copy is built again and plays them once more. Every
 * part must read the same on every step of all eight runs.
 */
final class RandomCircuitTests {
    /** Cells along a board. The gap keeps two boards from ever sharing power. */
    private static final int SIZE = 7, PITCH = SIZE + 3, ACROSS = 3, LAYERS = 6, STOREY = 5;
    private static final int[] FLOORS = {193, 225, 257, 289};
    private static final int BOARDS = ACROSS * ACROSS * LAYERS * FLOORS.length;
    static final int CIRCUITS = BOARDS / 4;
    private static final int STEPS = 160;
    /** Signal steps run at 20 a second, and a server ticks 30 times. */
    private static final int TICKS = STEPS * 3 / 2 + 6;
    private static final Direction[] TURNS = {EAST, SOUTH, WEST, NORTH};
    private static final String STONE = "Rock_Stone";
    private static final String[] PLATES = {"Repeater", "Repeater", "Comparator", "AND", "OR", "NOT", "NOR", "XOR", "NAND",
        "Toggle_Gate", "Pulse_Gate", "Latch", "Data_Latch", "Timer", "Diode", "Observer"};

    /** One part, for the copy that faces east. Plates are aimed, everything else has a mounting face. */
    private record Part(int ahead, int left, int h, String id, Direction way, boolean plate) {
        boolean wire() { return id.equals("Signals_Wire"); }
        boolean control() { return id.equals("Signals_Lever") || id.endsWith("_Button"); }
    }

    /** What to press, and when. */
    private record Press(int step, int part) {}
    private record Circuit(long seed, List<Part> parts, List<Press> score) {}

    private record Board(int x, int y, int z, Direction front) {
        int x(Part p) { return x + SIZE / 2 + (p.ahead - SIZE / 2) * front.dx + (p.left - SIZE / 2) * front.dz; }
        int z(Part p) { return z + SIZE / 2 + (p.ahead - SIZE / 2) * front.dz - (p.left - SIZE / 2) * front.dx; }
        Direction turn(Direction d) {
            return d.dy != 0 ? d : Direction.of(d.dx * front.dx - d.dz * front.dz, 0, d.dx * front.dz + d.dz * front.dx);
        }
    }

    private final SelfTest test;
    private final World world;
    private final SignalNetwork network;
    private final int x, z;
    private static final String TOGGLE_LAMP = "Signals_Toggle_Lamp";
    private final long seeds;
    private final Circuit[] circuits = new Circuit[CIRCUITS];
    private final Board[] boards = new Board[BOARDS];
    /** By circuit and step: what every part of the first copy read in the first run. */
    private final byte[][][] expected = new byte[CIRCUITS][][];
    private final boolean[] differs = new boolean[CIRCUITS];
    private long origin;
    private int seen, sampled, moving, reshaped;

    RandomCircuitTests(SelfTest test, World world, int x, int z, int set) {
        this.test = test;
        this.world = world;
        this.network = SignalNetwork.of(world);
        this.x = x;
        this.z = z;
        this.seeds = 202612240000L + set * 100_000L;
    }

    int schedule(int rounds) {
        int at = 2;
        for (int round = 0; round < rounds; round++) {
            int r = round;
            for (int run = 0; run < 2; run++) {
                int n = run;
                test.step(at, () -> build(r, n));
                for (int t = 1; t <= TICKS; t++) test.step(at + t, () -> sample(r, n));
                test.step(at + TICKS + 1, () -> finish(r, n));
                at += TICKS + 4;
            }
        }
        return at;
    }

    private static Circuit invent(long seed) {
        var random = new Random(seed);
        var parts = new ArrayList<Part>();
        boolean[][] raised = new boolean[SIZE][SIZE];
        for (int a = 0; a < SIZE; a++) for (int l = 0; l < SIZE; l++) {
            parts.add(new Part(a, l, 0, STONE, UP, false));
            if (random.nextInt(100) < 16) {
                raised[a][l] = true;
                parts.add(new Part(a, l, 1, STONE, UP, false));
            }
        }
        for (int a = 0; a < SIZE; a++) for (int l = 0; l < SIZE; l++) {
            int h = raised[a][l] ? 2 : 1;
            // A mounted part may hang on the side of a raised block instead of standing.
            var walls = new ArrayList<Direction>();
            for (var side : TURNS) {
                int i = a - side.dx, j = l + side.dz;
                if (h == 1 && i >= 0 && j >= 0 && i < SIZE && j < SIZE && raised[i][j]) walls.add(side);
            }
            Direction mount = walls.isEmpty() || random.nextInt(3) == 0 ? UP : walls.get(random.nextInt(walls.size()));
            int pick = random.nextInt(100);
            if (pick < 46) parts.add(new Part(a, l, h, "Signals_Wire", UP, false));
            else if (pick < 64) {
                parts.add(new Part(a, l, h, "Signals_" + PLATES[random.nextInt(PLATES.length)], TURNS[random.nextInt(4)], true));
            } else if (pick < 72) parts.add(new Part(a, l, h, "Signals_Torch", mount, false));
            else if (pick < 76) parts.add(new Part(a, l, h, "Signals_Lamp", UP, false));
            else if (pick < 80) parts.add(new Part(a, l, h, TOGGLE_LAMP, UP, false));
            else if (pick < 88) parts.add(new Part(a, l, h, "Signals_Lever", mount, false));
            else if (pick < 90) parts.add(new Part(a, l, h, pick % 2 == 0 ? "Signals_Button" : "Signals_Wooden_Button", mount, false));
        }
        var score = new ArrayList<Press>();
        for (int step = 1; step < STEPS; step++) {
            for (int i = 0; i < parts.size(); i++) {
                var part = parts.get(i);
                // Using a wire changes it only while it has no connection.
                if ((part.control() || part.wire()) && random.nextInt(24) == 0) score.add(new Press(step, i));
            }
        }
        return new Circuit(seed, parts, score);
    }

    private void build(int round, int run) {
        var random = new Random(seeds + round * 31L + run);
        // Give every copy another place on each run.
        var slots = new ArrayList<Integer>();
        for (int i = 0; i < BOARDS; i++) slots.add(i);
        Collections.shuffle(slots, random);
        for (int c = 0; c < CIRCUITS; c++) {
            if (run == 0) {
                circuits[c] = invent(seeds + round * 1000L + c);
                expected[c] = new byte[STEPS + 1][];
                differs[c] = false;
            }
            for (int copy = 0; copy < 4; copy++) {
                int slot = slots.get(c * 4 + copy);
                int layer = slot / (ACROSS * ACROSS), cell = slot % (ACROSS * ACROSS);
                boards[c * 4 + copy] = new Board(x + 1 + cell % ACROSS * PITCH, FLOORS[layer / LAYERS] + layer % LAYERS * STOREY,
                    z + 1 + cell / ACROSS * PITCH, TURNS[(copy + run) % 4]);
            }
        }
        // Blocks first, or the parts on them would fall off. Otherwise in any order at all.
        var jobs = new ArrayList<int[]>();
        for (int b = 0; b < BOARDS; b++) for (int p = 0; p < circuits[b / 4].parts.size(); p++) jobs.add(new int[]{b, p});
        Collections.shuffle(jobs, random);
        for (boolean stone : new boolean[]{true, false}) for (int[] job : jobs) {
            var part = circuits[job[0] / 4].parts.get(job[1]);
            if (part.id.equals(STONE) == stone) put(boards[job[0]], part);
        }
        origin = network.stepCount();
        seen = 0;
        sampled = 0;
        if (run == 0) moving = reshaped = 0;
    }

    private void put(Board board, Part part) {
        int px = board.x(part), py = board.y + part.h, pz = board.z(part);
        var way = board.turn(part.way);
        if (!part.plate) test.place(px, py, pz, part.id, way);
        else if (!Blocks.place(world, px, py, pz, part.id, SignalPlacement.along(way.dx, way.dz))) test.fail("could not aim " + part.id);
    }

    private byte read(Board board, Part part) {
        int px = board.x(part), py = board.y + part.h, pz = board.z(part);
        // A Toggle Lamp sends nothing by itself. What it has stored is its light.
        int level = !part.id.equals(TOGGLE_LAMP) ? Math.max(0, network.strength(px, py, pz))
            : Blocks.state(world, px, py, pz).startsWith("On") ? 15 : 0;
        return (byte) (level << 4 | SignalInputs.level(world, px, py, pz));
    }

    private void sample(int round, int run) {
        int step = (int) (network.stepCount() - origin);
        if (step == seen || step > STEPS) return;
        if (step != seen + 1) test.fail("a random circuit missed a step at " + seen);
        seen = step;
        for (int b = 0; b < BOARDS; b++) {
            var circuit = circuits[b / 4];
            var levels = new byte[circuit.parts.size()];
            for (int p = 0; p < levels.length; p++) levels[p] = read(boards[b], circuit.parts.get(p));
            sampled++;
            var first = expected[b / 4][step];
            if (first == null) {
                expected[b / 4][step] = levels;
                if (step > 1 && !Arrays.equals(levels, expected[b / 4][step - 1])) moving++;
            } else if (!Arrays.equals(first, levels) && !differs[b / 4]) {
                differs[b / 4] = true;
                int p = Arrays.mismatch(first, levels);
                test.fail("random circuit " + circuit.seed + " differs at step " + step + " in run " + run + ", copy " + b % 4
                    + " facing " + boards[b].front + ": " + circuit.parts.get(p) + " reads " + (levels[p] >> 4 & 15) + "/" + (levels[p] & 15)
                    + ", not " + (first[p] >> 4 & 15) + "/" + (first[p] & 15));
            }
        }
        for (int b = 0; b < BOARDS; b++) {
            var circuit = circuits[b / 4];
            for (var press : circuit.score) {
                if (press.step != step) continue;
                var part = circuit.parts.get(press.part);
                int px = boards[b].x(part), py = boards[b].y + part.h, pz = boards[b].z(part);
                if (part.wire()) {
                    if (LeverInteraction.use(world, px, py, pz)) reshaped++;
                    continue;
                }
                var control = MachineControls.at(Blocks.type(world, px, py, pz));
                // A button that is still down takes no second press.
                boolean pressed = control != null && control.press(world, px, py, pz);
                if (control == null || !pressed && part.id.equals("Signals_Lever")) test.fail("no switch to press on random circuit " + circuit.seed);
            }
        }
    }

    private void finish(int round, int run) {
        int wrong = 0;
        for (boolean d : differs) if (d) wrong++;
        test.expect(seen == STEPS && sampled == STEPS * BOARDS && wrong == 0, "round " + round + ", run " + run + ": " + CIRCUITS
            + " random circuits, 4 copies each, agree on all " + STEPS + " steps" + (wrong == 0 ? "" : " (" + wrong + " don't)"));
        if (run == 0) test.expect(moving > STEPS * CIRCUITS / 4, "the random circuits keep changing (" + moving + " of " + STEPS * CIRCUITS + " steps)");
        else test.expect(reshaped > 0 && reshaped % 8 == 0, "every copy switches the same lone wires between cross and dot ("
            + reshaped / 8 + " switches)");
        for (boolean stone : new boolean[]{false, true}) for (int b = 0; b < BOARDS; b++) {
            for (var part : circuits[b / 4].parts) {
                if (part.id.equals(STONE) == stone) test.place(boards[b].x(part), boards[b].y + part.h, boards[b].z(part), "air", UP);
            }
        }
    }
}
