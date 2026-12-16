package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalNetwork;

/** Steps, ordinary supports and changes to the terrain while power is flowing. */
record StepTests(SelfTest test, World world, int x, int y, int z) {
    private static final String WIRE = "Signals_Wire";
    private static final String LEVER = "Signals_Lever";
    private static final String BUTTON = "Signals_Button";
    private static final String LAMP = "Signals_Lamp";
    private static final String STONE = "Rock_Stone";
    private static final String STAIRS = "Rock_Stone_Stairs";

    int schedule(int t) {
        test.step(0, this::clear);
        test.step(t, this::build);
        test.step(t + 5, this::enable);
        test.step(t + 10, this::powered);
        test.step(t + 15, this::reversed);
        test.step(t + 20, this::cut);
        test.step(t + 22, () -> use(9, 0, 0));
        test.step(t + 25, this::restored);
        test.step(t + 30, this::missingTread);
        // The replacement button starts its own full twenty-step pulse at t + 22.
        test.step(t + 56, this::released);
        test.step(t + 68, this::quiet);
        return t + 69;
    }

    private void clear() {
        for (int i = 0; i <= 24; i++) {
            for (int j = -1; j <= 11; j++) {
                for (int h = -2; h <= 4; h++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", Direction.UP);
                }
            }
        }
    }

    private void put(int i, int h, int j, String id) {
        test.place(x + i, y + h, z + j, id, Direction.UP);
    }

    private void use(int i, int h, int j) {
        test.expect(LeverInteraction.use(world, x + i, y + h, z + j), "use switch " + i + "," + h + "," + j);
    }

    private void wire(int i, int h, int j, int expected) {
        int actual = SignalNetwork.of(world).strength(x + i, y + h, z + j);
        test.expect(actual == expected, "wire " + i + "," + h + "," + j + " expected " + expected + ", got " + actual);
    }

    private boolean empty(int i, int h, int j) {
        return Blocks.isClear(Blocks.type(world, x + i, y + h, z + j));
    }

    private void input(int i, int h, int j, int expected) {
        int actual = SignalInputs.level(world, x + i, y + h, z + j);
        test.expect(actual == expected, "lamp " + i + "," + h + "," + j + " expected " + expected + ", got " + actual);
    }

    private void build() {
        // Three consecutive rises and a level landing. Install from the high end.
        for (int i = 6; i >= 0; i--) {
            int top = Math.clamp(i - 1, 0, 3);
            for (int h = -1; h < top; h++) {
                put(i, h, 0, STONE);
            }
            put(i, top, 0, i == 0 || i == 6 ? LEVER : WIRE);
        }
        put(5, 3, 1, LAMP);
        // Wall button on one face, wires on top and behind, second control on the same stone.
        put(10, 0, 0, STONE);
        test.place(x + 9, y, z, BUTTON, Direction.WEST);
        test.place(x + 10, y, z - 1, LEVER, Direction.NORTH);
        put(10, 1, 0, WIRE);
        put(11, 0, 0, WIRE);
        put(12, 0, 0, WIRE);
        put(13, 0, 0, LAMP);
        put(10, 0, 1, LAMP);
        put(18, 0, 0, "Wood_Hardwood_Planks");
        put(18, 1, 0, BUTTON);
        put(19, 0, 0, WIRE);
        put(20, 0, 0, LAMP);
        put(18, 0, 1, STONE);
        put(18, 0, 2, WIRE);

        for (int row : new int[]{6, 10}) {
            put(0, 0, row, LEVER);
            put(1, 0, row, WIRE);
            put(2, 0, row, STONE);
            put(3, 0, row, row == 6 ? LAMP : WIRE);
        }
        put(1, -1, 6, STONE);
        put(1, -2, 6, LAMP);
        put(4, 0, 10, LAMP);

        // One low junction climbs in four directions. Feed from the north.
        put(12, 0, 9, WIRE);
        for (Direction side : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            put(12 + side.dx, 0, 9 + side.dz, STONE);
            put(12 + side.dx, 1, 9 + side.dz, WIRE);
        }
        put(12, 1, 7, LEVER);

        // A stair-shaped block carries an upward wire but is not a solid conductor.
        put(17, 0, 6, STAIRS);
        test.place(x + 16, y, z + 6, LEVER, Direction.WEST);
        put(18, 0, 6, WIRE);
        put(20, 0, 10, LEVER);
        put(21, 0, 10, WIRE);
        put(22, 0, 10, STAIRS);
        put(22, 1, 10, WIRE);
        put(23, 1, 10, LEVER);
        put(22, 0, 4, LEVER);
        put(7, 0, 9, BUTTON);
    }

    private void enable() {
        use(0, 0, 0);
        use(9, 0, 0);
        use(18, 1, 0);
        use(0, 0, 6);
        use(0, 0, 10);
        use(12, 1, 7);
        use(16, 0, 6);
        use(20, 0, 10);
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 22, y, z + 4)), "a bare switch has no leads");
        use(22, 0, 4);
        use(7, 0, 9);
    }

    private void powered() {
        test.expect("On".equals(Blocks.state(world, x + 22, y, z + 4)), "the original unwired on state still works");
        put(21, 0, 4, WIRE);
        put(22, 0, 3, WIRE);
        put(8, 0, 9, WIRE);
        for (int i = 1; i <= 5; i++) {
            wire(i, Math.min(i - 1, 3), 0, 16 - i);
        }
        input(5, 3, 1, 11);
        test.expect("Bright10Up2From8".equals(Blocks.state(world, x + 1, y, z)), "the pulse climbs the east riser from the west");
        test.expect("Bright15Up15From1".equals(Blocks.state(world, x + 12, y, z + 9)),
            "the northern input feeds the other three climbing arms");
        wire(12, 0, 9, 14);
        wire(11, 1, 9, 13);
        wire(13, 1, 9, 13);
        wire(12, 1, 10, 13);
        test.expect(Inspector.inspect(world, x + 10, y, z).contains("Strong signal: 15 / 15"), "probe reads the mounted block");
        wire(10, 1, 0, 15);
        wire(11, 0, 0, 15);
        wire(12, 0, 0, 14);
        input(13, 0, 0, 14);
        input(10, 0, 1, 15);
        wire(19, 0, 0, 15);
        input(20, 0, 0, 15);
        wire(18, 0, 2, 0);
        input(3, 0, 6, 15);
        input(1, -2, 6, 15);
        wire(3, 0, 10, 0);
        input(4, 0, 10, 0);
        wire(18, 0, 6, 0);
        wire(22, 1, 10, 14);
        test.expect("Bright10From8".equals(Blocks.state(world, x + 22, y + 1, z + 10)),
            "the high lead still shows a pulse entering from the stair's low side");

        use(0, 0, 0);
        use(6, 3, 0);
        use(20, 0, 10);
        use(23, 1, 10);
    }

    private void reversed() {
        test.expect("High_9".equals(Blocks.state(world, x + 22, y, z + 4))
            && Blocks.type(world, x + 22, y, z + 4).getCustomModelAnimation() == null,
            "the live lever adds only north and west cables without another throw");
        wire(21, 0, 4, 15);
        wire(22, 0, 3, 15);
        test.expect("High_2".equals(Blocks.state(world, x + 7, y, z + 9))
            && !LeverInteraction.use(world, x + 7, y, z + 9), "a wired press stays held without restarting the pulse");
        wire(8, 0, 9, 15);
        put(21, 0, 4, "air");
        put(22, 0, 3, "air");
        for (int i = 1; i <= 5; i++) {
            wire(i, Math.min(i - 1, 3), 0, 10 + i);
        }
        test.expect("Bright10Up2From2".equals(Blocks.state(world, x + 1, y, z)),
            "switching ends sends the pulse down the same riser");
        wire(21, 0, 10, 0);
        // Only ordinary blocks change. There are no switch or wire events to wake the circuit.
        put(2, 2, 0, STONE);
        put(10, 0, 0, "air");
        put(2, 0, 6, "air");
    }

    private void cut() {
        test.expect("High".equals(Blocks.state(world, x + 22, y, z + 4)), "removing both cables keeps the lever on");
        wire(22, 0, 4, 15);
        use(22, 0, 4);
        wire(1, 0, 0, 0);
        wire(2, 1, 0, 0);
        wire(3, 2, 0, 13);
        test.expect(!Blocks.state(world, x + 2, y + 1, z).contains("Up"), "a solid cap removes the climbing strip");
        wire(11, 0, 0, 0);
        input(3, 0, 6, 0);
        test.expect(empty(10, 1, 0) && empty(9, 0, 0) && empty(10, 0, -1),
            "removing the shared stone detaches the floor wire, held button and wall lever");
        put(2, 2, 0, "air");
        put(10, 0, 0, "Soil_Dirt");
        test.place(x + 9, y, z, BUTTON, Direction.WEST);
        test.place(x + 10, y, z - 1, LEVER, Direction.NORTH);
        put(10, 1, 0, WIRE);
        put(2, 0, 6, STONE);
    }

    private void restored() {
        wire(1, 0, 0, 11);
        wire(11, 0, 0, 15);
        input(3, 0, 6, 15);
        put(4, 2, 0, "air");
        use(10, 0, -1);
    }

    private void missingTread() {
        wire(1, 0, 0, 0);
        wire(4, 3, 0, 0);
        test.expect(empty(4, 3, 0), "a removed tread returns its wire and opens the run");
        put(4, 2, 0, STONE);
        put(4, 3, 0, WIRE);
    }

    private void released() {
        test.expect("Off_2".equals(Blocks.state(world, x + 7, y, z + 9)), "the rewired button released on its own");
        wire(8, 0, 9, 0);
        wire(22, 0, 4, 0);
        wire(1, 0, 0, 11);
        wire(9, 0, 0, 0);
        wire(11, 0, 0, 15);
        wire(19, 0, 0, 0);
        input(20, 0, 0, 0);
        use(10, 0, -1);
        use(6, 3, 0);
    }

    private void quiet() {
        wire(11, 0, 0, 0);
        input(13, 0, 0, 0);
        wire(1, 0, 0, 0);
        wire(5, 3, 0, 0);
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 13, y, z)), "no lamp remains lit behind the block");
    }
}
