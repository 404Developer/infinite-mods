package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalLogic;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;

import static com.hytaleinfinite.api.world.Direction.*;

/** Real circuits including simultaneous input changes, inventory changes and player contact. */
final class LogicTests {
    private static final String LEVER = "Signals_Lever";
    private static final String WIRE = "Signals_Wire";
    private static final String LAMP = "Signals_Lamp";
    private static final String REPEATER = "Signals_Repeater";
    private static final String COMPARATOR = "Signals_Comparator";
    private static final String STICK = "Ingredient_Stick";
    private final SelfTest test;
    private final World world;
    private final SignalNetwork signals;
    private final int x, y, z;
    private long startStep;
    private boolean pulseSent;
    private long idle;

    LogicTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.signals = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule(int at) {
        test.step(0, () -> {
            for (int i = -1; i <= 23; i++) {
                for (int j = -1; j <= 15; j++) {
                    for (int dy = -1; dy <= 2; dy++) {
                        Blocks.place(world, x + i, y + dy, z + j, "air", UP);
                    }
                }
            }
        });
        test.step(at, this::build);
        test.step(at + 8, this::enable);
        for (int t = 9; t < 26; t++) {
            test.step(at + t, this::trace);
        }
        for (int t = 9; t < 42; t++) {
            test.step(at + t, this::shortPulse);
        }
        test.step(at + 27, this::live);
        test.step(at + 38, this::locked);
        test.step(at + 46, this::halfFull);
        test.step(at + 55, this::unlock);
        test.step(at + 78, this::checkOff);
        test.step(at + 91, this::quiet);
        return at + 92;
    }

    private void put(int i, int j, String id) { test.place(x + i, y, z + j, id, UP); }
    private void diode(int i, int j, String id, Direction d) {
        test.expect(Blocks.place(world, x + i, y, z + j, id, SignalPlacement.along(d.dx, d.dz)), "place " + id + " facing " + d);
    }
    private void use(int i, int j) {
        test.expect(LeverInteraction.use(world, x + i, y, z + j), "change control " + i + "," + j);
    }
    private int level(int i, int j) { return signals.strength(x + i, y, z + j); }
    private SignalLogic control(int i, int j) { return SignalLogic.at(world, x + i, y, z + j); }
    private ItemContainer chest() {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + 16, y, z + 4).getItemContainer();
    }

    private ProcessingBenchBlock furnace() {
        return BlockModule.getComponent(ProcessingBenchBlock.getComponentType(), world, x + 21, y, z + 4);
    }

    private void loadTrays(int count) {
        var bench = furnace();
        if (bench == null) {
            test.fail("the comparator needs a processing bench");
            return;
        }
        for (var tray : new ItemContainer[]{bench.getInputContainer(), bench.getFuelContainer(), bench.getOutputContainer()}) {
            for (short i = 0; i < tray.getCapacity(); i++) {
                if (count == 0) {
                    tray.removeItemStackFromSlot(i, false);
                } else {
                    tray.setItemStackForSlot(i, new ItemStack(STICK, count), false);
                }
            }
        }
    }

    private void build() {
        for (Direction d : new Direction[]{NORTH, EAST, SOUTH, WEST}) {
            var r = SignalPlacement.along(d.dx, d.dz);
            test.expect(Direction.of(Blocks.rotate(r, 0, 0, 1)) == d && Blocks.rotate(r, 0, 1, 0).y == 1,
                "place toward " + d + " with the arrow visible from above");
        }
        for (int step = 0; step < 6; step++) {
            for (int j : new int[]{1, 5}) {
                int i = j == 1 ? step : 5 - step;
                if (i == 3) {
                    diode(i, j, REPEATER, EAST);
                } else {
                    put(i, j, i == 0 ? LEVER : i == 5 ? LAMP : WIRE);
                }
            }
        }
        diode(3, 4, REPEATER, SOUTH);
        put(3, 3, LEVER);
        put(8, 4, LEVER);
        put(9, 4, WIRE);
        put(10, 4, WIRE);
        diode(11, 4, COMPARATOR, EAST);
        put(12, 4, WIRE);
        put(13, 4, WIRE);
        put(11, 0, LEVER);
        for (int j = 1; j <= 3; j++) {
            put(11, j, WIRE);
        }
        put(16, 4, "Furniture_Crude_Chest_Small");
        put(16, 3, "Rock_Stone");
        diode(16, 2, COMPARATOR, NORTH);
        put(16, 1, WIRE);
        diode(17, 4, COMPARATOR, EAST);
        put(17, 5, LEVER);
        put(18, 4, WIRE);
        put(19, 4, LAMP);
        put(21, 4, "Bench_Furnace");
        diode(21, 3, COMPARATOR, NORTH);
        put(21, 2, WIRE);
        put(12, 14, LEVER);
        put(13, 14, WIRE);
        diode(14, 14, COMPARATOR, EAST);
        put(14, 12, LEVER);
        put(14, 13, WIRE);
        put(15, 14, WIRE);
        put(4, 11, "Rock_Stone");
        test.place(x + 3, y, z + 11, LEVER, WEST);
        test.place(x + 4, y + 1, z + 11, "Signals_Torch", UP);
        test.place(x + 5, y + 1, z + 11, WIRE, UP);
        test.place(x + 6, y + 1, z + 11, LAMP, UP);
        test.place(x + 19, y - 1, z + 9, "Rock_Stone", UP);
        test.place(x + 19, y - 1, z + 8, WIRE, UP);
        put(19, 9, "Signals_Pressure_Plate");
        put(20, 9, WIRE);
        put(21, 9, LAMP);
        put(18, 9, "Rock_Stone");
        put(17, 9, LAMP);
        put(19, 10, "Rock_Stone");
        put(19, 11, WIRE);
        // An output drives a solid block, but a wire on the side cannot lock a repeater.
        put(8, 11, LEVER);
        diode(9, 11, REPEATER, EAST);
        put(10, 11, "Rock_Stone");
        put(11, 11, WIRE);
        put(9, 10, WIRE);
        put(9, 9, LEVER);
        put(0, 14, LEVER);
        diode(1, 14, REPEATER, EAST);
        diode(2, 14, REPEATER, EAST);
        put(3, 14, WIRE);
    }

    private void enable() {
        test.expect(signals.strength(x + 5, y + 1, z + 11) == 15, "an unpowered mount leaves the torch on");
        test.expect(level(18, 4) == 0, "empty chest starts at zero");
        var bench = furnace();
        var empty = SignalReadings.read(world, x + 21, y, z + 4, SignalReadings.Kind.AUTO);
        if (test.expect(bench != null && empty != null && empty.kind() == SignalReadings.Kind.ITEMS
                && empty.capacity() == bench.getInputContainer().getCapacity() + bench.getFuelContainer().getCapacity()
                    + bench.getOutputContainer().getCapacity()
                && empty.amount() == 0 && level(21, 2) == 0, "an empty furnace counts input, fuel and output slots")) {
            bench.getOutputContainer().setItemStackForSlot((short) 0, new ItemStack(STICK, 1), false);
        }
        for (int j : new int[]{1, 5}) {
            for (int n = 0; n < 3; n++) {
                use(3, j);
            }
            test.expect(control(3, j).delay() == 4, "three clicks select a four-tenth delay");
            use(0, j);
        }
        use(8, 4);
        use(11, 0);
        use(17, 5);
        use(12, 14);
        use(14, 12);
        use(3, 11);
        use(8, 11);
        use(9, 9);
        for (int n = 0; n < 3; n++) {
            use(1, 14);
        }
        use(0, 14);
        chest().addItemStack(new ItemStack(STICK, 1));
        DroppedItems.drop(world, x + 19.5, y + .3, z + 9.5, new ItemStack(STICK, 1));
        startStep = signals.stepCount();
    }

    private void trace() {
        long age = signals.stepCount() - startStep;
        int expected = age > 8 ? 15 : 0;
        if (age > 0) {
            String look = age > 8 ? "Delay4On" : "Rise4_" + ((age + 1) / 2);
            test.expect(look.equals(Blocks.state(world, x + 3, y, z + 1))
                && look.equals(Blocks.state(world, x + 3, y, z + 5)), "both repeaters show the same rising phase " + look);
        }
        test.expect(level(3, 1) == expected && level(3, 5) == expected && level(4, 1) == expected
            && level(4, 5) == expected, "reverse build order, delayed output on step " + age + " expected "
                + expected + ", got " + level(3, 1) + "/" + level(3, 5));
        if (age == 4) {
            SignalLogic part = control(3, 1);
            SignalLogic copy = SignalLogic.CODEC.decode(SignalLogic.CODEC.encode(part));
            test.expect(copy.remaining() == 5 && copy.delay() == 4 && copy.output() == 0, "a save retains the running countdown");
        }
    }

    private void shortPulse() {
        long age = signals.stepCount() - startStep;
        if (age == 1 && !pulseSent) {
            use(0, 14);
            pulseSent = true;
        }
        int first = age >= 9 && age < 17 ? 15 : 0;
        int second = age >= 11 && age < 19 ? 15 : 0;
        if (age >= 9 && age < 17) {
            String look = "Fall4_" + ((age - 7) / 2);
            test.expect(look.equals(Blocks.state(world, x + 1, y, z + 14)),
                "the falling edge moves along the first repeater while its output stays high " + look);
        }
        test.expect(level(1, 14) == first && level(2, 14) == second && level(3, 14) == second,
            "a one-step pulse stretches to eight steps then travels through a second repeater at step " + age);
    }

    private void live() {
        test.expect(level(2, 1) == 14 && level(4, 1) == 15 && SignalInputs.level(world, x + 5, y, z + 1) == 15,
            "a repeater restores full output only at its front");
        test.expect(level(9, 10) == 15 && !control(9, 11).locked() && level(11, 11) == 15,
            "a side wire cannot lock a repeater and its front powers through a solid cube");
        test.expect(level(10, 4) == 14 && level(11, 3) == 13 && level(12, 4) == 14 && level(13, 4) == 13,
            "comparison passes the stronger rear signal without amplifying it");
        test.expect(level(13, 14) == 15 && level(14, 13) == 15 && level(15, 14) == 15,
            "equal rear and side levels pass in compare mode");
        test.expect(level(17, 5) == 15 && level(17, 4) == 1
            && Inspector.inspect(world, x + 17, y, z + 4).contains("Rear 1 / 15 · Strongest side 0 / 15"),
            "a direct side lever does not override a chest reading");
        test.expect(level(18, 4) == 1 && level(16, 1) == 1 && SignalInputs.level(world, x + 19, y, z + 4) == 1,
            "one item in a chest sends a strength of one directly and through a solid cube");
        test.expect(signals.strength(x + 5, y + 1, z + 11) == 0, "powering a mounting block turns the torch off");
        test.expect(level(19, 9) == 0, "a dropped item leaves the pressure plate up");
        use(3, 3);
        use(11, 4);
        use(14, 14);
        int full = new ItemStack(STICK, 1).getItem().getMaxStack();
        test.expect(level(21, 2) == 1, "the comparator detects one item in the furnace output");
        loadTrays(full);
        for (short i = 0; i < chest().getCapacity(); i++) {
            chest().setItemStackForSlot(i, new ItemStack(STICK, full));
        }
    }

    private void locked() {
        test.expect(control(3, 5).locked() && level(3, 5) == 15 && "Locked4On".equals(Blocks.state(world, x + 3, y, z + 5)),
            "an active repeater facing a side lights the lock and holds the output");
        test.expect(control(11, 4).subtract() && level(12, 4) == 1 && level(13, 4) == 0,
            "subtract mode gives 14 minus 13 and drops off after the first wire");
        test.expect(level(18, 4) == 15 && level(16, 1) == 15, "a full chest sends fifteen in both directions");
        test.expect(level(21, 2) == 15, "all three full furnace trays send fifteen");
        loadTrays(new ItemStack(STICK, 1).getItem().getMaxStack() / 2);
        test.expect(level(15, 14) == 0, "subtracting an equal side signal gives zero");
        int half = new ItemStack(STICK, 1).getItem().getMaxStack() / 2;
        for (short i = 0; i < chest().getCapacity(); i++) {
            chest().setItemStackForSlot(i, new ItemStack(STICK, half));
        }
        use(0, 1);
        use(0, 5);
        use(3, 11);
        use(11, 4);
        use(8, 4);
        use(8, 11);
    }

    private void halfFull() {
        test.expect(level(18, 4) == 8 && level(16, 1) == 8, "half-full slots send eight even when every slot is occupied");
        test.expect(level(21, 2) == 8, "half-full furnace slots send eight");
        loadTrays(0);
        chest().clear();
    }

    private void unlock() {
        test.expect(level(21, 2) == 0, "emptying all furnace trays drops the signal back to zero");
        test.expect(level(4, 1) == 0 && level(4, 5) == 15, "only the locked repeater stays high when both inputs fall");
        test.expect(level(18, 4) == 0 && level(12, 4) == 0 && level(11, 3) == 13, "emptying the chest and a stronger side both give zero");
        test.expect(level(11, 11) == 0 && level(9, 10) == 15, "the side cable cannot supply forward power");
        test.expect(signals.strength(x + 5, y + 1, z + 11) == 15, "the inverter relights after the falling edge");
        use(3, 3);
    }

    private void checkOff() {
        test.expect(!control(3, 5).locked() && level(4, 5) == 0, "unlocking applies the present input after the selected delay");
        idle = SelfTest.solves(signals, x, y, z);
    }

    private void quiet() {
        long now = SelfTest.solves(signals, x, y, z);
        test.expect(idle > 0 && now == idle, "idle logic and inventory checks do not re-solve wiring · " + idle + " to " + now);
    }

    void walk(PretendPlayer player, Runnable then) {
        player.stand(x + 19.5, y + .125, z + 9.5);
        test.later(5, () -> {
            test.expect(level(19, 9) == 15 && level(20, 9) == 15 && SignalInputs.level(world, x + 21, y, z + 9) == 15,
                "a player standing on a plate runs its lamp");
            test.expect(signals.strength(x + 19, y - 1, z + 8) == 15,
                "a pressure plate powers wire beside the solid block supporting it");
            test.expect(level(19, 11) == 0 && SignalInputs.level(world, x + 17, y, z + 9) == 0,
                "a plain block beside the plate relays no power to wire or a lamp on its far side");
            player.stand(x + 17.5, y + 1, z + 9.5);
            test.later(8, () -> test.expect(level(19, 9) == 15, "the pressure signal outlasts a short step"));
            test.later(36, () -> {
                test.expect(level(19, 9) == 0 && level(20, 9) == 0 && SignalInputs.level(world, x + 21, y, z + 9) == 0,
                    "an empty pressure plate releases on its next check");
                test.expect(signals.strength(x + 19, y - 1, z + 8) == 0, "the plate releases its supporting block too");
                then.run();
            });
        });
    }
}
