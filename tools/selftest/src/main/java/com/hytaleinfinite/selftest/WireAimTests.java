package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.hytaleinfinite.api.world.Direction.*;

/** Wire powers the block it is on and what its ends point into, and nothing else beside it. */
final class WireAimTests {
    private static final String STONE = "Rock_Stone", WIRE = "Signals_Wire", LEVER = "Signals_Lever", LAMP = "Signals_Lamp",
        INSULATED = "Signals_Insulated_Red";
    private static final Direction[] TURNS = {EAST, SOUTH, WEST, NORTH};

    /** What a part at this place in the rig should read. */
    private record Reading(String what, int a, int h, int l, int due) {}
    private record Case(String name, Consumer<Rig> build, List<Reading> on) {}

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final List<Case> cases = new ArrayList<>();

    WireAimTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        cases.add(new Case("a straight line", rig -> {
            line(rig, WIRE);
            rig.put(0, 0, 1, LAMP);
            rig.put(0, 0, -1, LAMP);
            rig.put(0, 1, 0, LAMP);
            rig.put(2, 0, 0, LAMP);
        }, List.of(new Reading("a lamp beside its middle", 0, 0, 1, 0), new Reading("a lamp on its other side", 0, 0, -1, 0),
            new Reading("a lamp over its middle", 0, 1, 0, 0), new Reading("a lamp at its end", 2, 0, 0, 13),
            new Reading("a lamp under its middle", 0, -1, 0, 15))));
        cases.add(new Case("a branch", rig -> {
            line(rig, WIRE);
            rig.floor(0, 0, 1, WIRE);
            rig.put(0, 0, 2, LAMP);
            rig.put(1, 0, 1, LAMP);
        }, List.of(new Reading("a lamp the branch points at", 0, 0, 2, 13), new Reading("a lamp beside the branch", 1, 0, 1, 0))));
        cases.add(new Case("a line beside blocks", rig -> {
            line(rig, WIRE);
            rig.put(0, 0, 1, STONE);
            rig.put(0, 0, 2, LAMP);
            rig.put(2, 0, 0, STONE);
            rig.put(2, 1, 0, LAMP);
        }, List.of(new Reading("a lamp behind a block beside its middle", 0, 0, 2, 0),
            new Reading("a lamp on the block at its end", 2, 1, 0, 13))));
        cases.add(new Case("a line fed in the middle", rig -> {
            for (int a = -1; a <= 1; a++) rig.floor(a, 0, 0, WIRE);
            rig.floor(0, 0, -1, LEVER);
            rig.put(-2, 0, 0, LAMP);
            rig.put(2, 0, 0, LAMP);
            rig.put(0, 0, 1, LAMP);
        }, List.of(new Reading("a lamp at one end", -2, 0, 0, 14), new Reading("a lamp at the other end", 2, 0, 0, 14),
            new Reading("a lamp across from the switch", 0, 0, 1, 0))));
        cases.add(new Case("a run on a wall", rig -> {
            for (int a = -2; a <= 1; a++) {
                rig.put(a, 0, 1, STONE);
                rig.put(a, 0, 0, a == -2 ? LEVER : WIRE, SOUTH);
            }
            rig.put(0, 1, 0, LAMP);
            rig.put(0, -1, 0, LAMP);
            rig.put(0, 0, -1, LAMP);
            rig.put(2, 0, 0, LAMP);
            rig.put(0, 0, 2, LAMP);
        }, List.of(new Reading("a lamp over its middle", 0, 1, 0, 0), new Reading("a lamp under its middle", 0, -1, 0, 0),
            new Reading("a lamp in front of it", 0, 0, -1, 0), new Reading("a lamp at its end", 2, 0, 0, 13),
            new Reading("a lamp behind the wall", 0, 0, 2, 14))));
        cases.add(new Case("a run on a ceiling", rig -> {
            for (int a = -2; a <= 1; a++) {
                rig.put(a, 1, 0, STONE);
                rig.put(a, 0, 0, a == -2 ? LEVER : WIRE, DOWN);
            }
            rig.put(0, 0, 1, LAMP);
            rig.put(0, -1, 0, LAMP);
            rig.put(2, 0, 0, LAMP);
            rig.put(0, 2, 0, LAMP);
        }, List.of(new Reading("a lamp beside its middle", 0, 0, 1, 0), new Reading("a lamp under it", 0, -1, 0, 0),
            new Reading("a lamp at its end", 2, 0, 0, 13), new Reading("a lamp on top of the ceiling", 0, 2, 0, 14))));
        for (String machine : List.of("Signals_Piston", "Signals_Dropper", "Signals_Note_Block", "Signals_Gate", "Kinetic_Clutch")) {
            cases.add(new Case("a line passing " + machine, rig -> {
                line(rig, WIRE);
                rig.floor(0, 0, 1, machine);
                rig.floor(2, 0, 0, machine);
            }, List.of(new Reading("the one beside its middle", 0, 0, 1, 0), new Reading("the one at its end", 2, 0, 0, 13))));
        }
        cases.add(new Case("an insulated line", rig -> {
            line(rig, INSULATED);
            rig.put(0, 0, 1, LAMP);
        }, List.of(new Reading("a lamp beside its middle", 0, 0, 1, 15))));

        var rigs = new ArrayList<List<Rig>>();
        for (int k = 0; k < cases.size(); k++) rigs.add(rigs(k));
        var lone = rigs(cases.size());
        var joined = rigs(cases.size() + 1);

        test.step(4, () -> {
            for (int k = 0; k < cases.size(); k++) for (var rig : rigs.get(k)) cases.get(k).build.accept(rig);
            for (var rig : lone) lone(rig);
            for (var rig : joined) lone(rig);
        });
        test.step(16, () -> {
            for (int k = 0; k < cases.size(); k++) {
                for (var part : cases.get(k).on) {
                    expect(rigs.get(k), part.a, part.h, part.l, 0, part.what + " stays off before " + cases.get(k).name + " is switched on");
                }
                boolean middle = cases.get(k).name.equals("a line fed in the middle");
                for (var rig : rigs.get(k)) rig.use(middle ? 0 : -2, 0, middle ? -1 : 0);
            }
            for (var rig : lone) rig.use(0, 0, 2);
            for (var rig : joined) rig.use(0, 0, 2);
        });
        test.step(26, () -> {
            for (int k = 0; k < cases.size(); k++) {
                for (var part : cases.get(k).on) {
                    expect(rigs.get(k), part.a, part.h, part.l, part.due, cases.get(k).name + ": " + part.what);
                }
            }
            for (var rig : rigs.get(0)) {
                int along = rig.front.dx != 0 ? 10 : 5;
                test.expect(arms(rig, 0, 0, 0) == along && arms(rig, 1, 0, 0) == along, "a line passes a lamp without reaching for it, and its"
                    + " end is drawn to the lamp it powers · " + state(rig, 0) + " and " + state(rig, 1) + " at " + rig.where(0, 0, 0));
                test.expect(!LeverInteraction.use(world, rig.x(0, 0), rig.oy, rig.z(0, 0)) && arms(rig, 0, 0, 0) == along,
                    "using a wire in a line changes nothing");
            }
            cross(lone, "a lone wire");
        });

        // The same key turns it into a dot and back.
        test.step(30, () -> { for (var rig : lone) rig.use(0, 0, 0); });
        test.step(36, () -> {
            for (var rig : lone) {
                test.expect(rig.level(0, 0, 0) == 15 && arms(rig, 0, 0, 0) == 0, "a used lone wire is a dot, " + state(rig, 0));
                test.expect(saved(rig), "a dot is saved with its block");
            }
            for (int[] at : AROUND) expect(lone, at[0], 0, at[1], 0, "a lamp beside a dot");
            expect(lone, 1, -1, 0, 15, "a lamp beside the block under a dot");
            for (var rig : lone) rig.use(0, 0, 0);
        });
        test.step(42, () -> cross(lone, "a dot used again"));

        // Any connection turns a dot into ordinary wire for good.
        test.step(30, () -> { for (var rig : joined) rig.use(0, 0, 0); });
        test.step(36, () -> {
            for (var rig : joined) {
                rig.put(1, 0, 0, "air");
                rig.put(1, 0, 0, WIRE);
            }
        });
        test.step(44, () -> {
            expect(joined, -1, 0, 0, 15, "a lamp across from the wire that joined a dot");
            expect(joined, 0, 0, -1, 0, "a lamp beside a joined dot");
            for (var rig : joined) {
                rig.put(1, 0, 0, "air");
                rig.put(1, 0, 0, LAMP);
            }
        });
        test.step(52, () -> cross(joined, "a wire that was once a dot"));
        return 53;
    }

    private static final int[][] AROUND = {{1, 0}, {-1, 0}, {0, -1}};

    private List<Rig> rigs(int k) {
        var turned = new ArrayList<Rig>();
        for (int n = 0; n < 4; n++) turned.add(new Rig(test, world, x + 4 + n * 8, y + k / 4 * 6, z + 4 + k % 4 * 8, TURNS[n]));
        return turned;
    }

    /** A switch and three wires, with a lamp under the middle one. */
    private void line(Rig rig, String wire) {
        rig.floor(-2, 0, 0, LEVER);
        rig.floor(-1, 0, 0, wire);
        rig.put(0, -1, 0, LAMP);
        rig.put(0, 0, 0, wire);
        rig.floor(1, 0, 0, wire);
    }

    /** One wire fed by a switch through the block beside it, which gives it no direction. */
    private void lone(Rig rig) {
        rig.floor(0, 0, 0, WIRE);
        rig.put(0, 0, 1, STONE);
        rig.put(0, 0, 2, LEVER, NORTH);
        rig.put(1, -1, 0, LAMP);
        for (int[] at : AROUND) rig.put(at[0], 0, at[1], LAMP);
    }

    private void cross(List<Rig> rigs, String what) {
        for (var rig : rigs) test.expect(arms(rig, 0, 0, 0) == 15, what + " is a cross, " + state(rig, 0) + " at " + rig.where(0, 0, 0));
        for (int[] at : AROUND) expect(rigs, at[0], 0, at[1], 15, what + " powers the lamp beside it");
        expect(rigs, 1, -1, 0, 15, what + " powers the lamp beside the block under it");
    }

    private void expect(List<Rig> rigs, int a, int h, int l, int due, String what) {
        var wrong = new ArrayList<String>();
        for (var rig : rigs) if (rig.input(a, h, l) != due) wrong.add(rig.input(a, h, l) + " at " + rig.where(a, h, l));
        test.expect(wrong.isEmpty(), what + " reads " + due + (wrong.isEmpty() ? "" : ", got " + wrong));
    }

    private String state(Rig rig, int a) { return Blocks.state(world, rig.x(a, 0), rig.oy, rig.z(a, 0)); }

    /** The arms drawn on a wire, in north, east, south, west order. */
    private int arms(Rig rig, int a, int h, int l) {
        String state = Blocks.state(world, rig.x(a, l), rig.oy + h, rig.z(a, l));
        int from = 0;
        while (from < state.length() && !Character.isDigit(state.charAt(from))) from++;
        int to = from;
        while (to < state.length() && Character.isDigit(state.charAt(to))) to++;
        return from == to ? 0 : Integer.parseInt(state.substring(from, to));
    }

    private boolean saved(Rig rig) { return saved(rig, ChunkStore.REGISTRY.getData().getComponentType("InfiniteSignalPart")); }

    @SuppressWarnings("unchecked")
    private <T extends Component<ChunkStore>> boolean saved(Rig rig, ComponentType<ChunkStore, T> type) {
        T part = BlockEntities.get(type, world, rig.ox, rig.oy, rig.oz);
        var codec = ChunkStore.REGISTRY.getData().getComponentCodec(type);
        if (part == null || codec == null) return false;
        var data = codec.encode(part, new ExtraInfo());
        var copy = (T) codec.decode(data, new ExtraInfo()).clone();
        return data.asDocument().containsKey("Dot") && data.asDocument().getBoolean("Dot").getValue()
            && data.equals(codec.encode(copy, new ExtraInfo()));
    }
}
