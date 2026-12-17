package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;

import static com.hytaleinfinite.api.world.Direction.*;

/** Check storage changes through real sensor outputs, wires, comparators and receivers. */
record MonitorTests(SelfTest test, World world, int x, int y, int z) {
    private static final String CONSTANT = "Signals_Constant";
    private static final String DISPLAY = "Signals_Display";
    private static final String WIRE = "Signals_Wire";
    private static final String LAMP = "Signals_Lamp";
    private static final String SWITCH = "Kinetic_Threshold_Switch";
    private static final String READER = "Circuitry_Machine_Reader";
    private static final String TANK = "Circuitry_Fluid_Tank";
    private static final int CHEST_X = 3, TANK_X = 10;

    int schedule(int start) {
        test.step(0, this::clear);
        test.step(start, this::build);
        test.step(start + 8, () -> {
            line(true);
            put(9, 2, 2, CONSTANT);
        });
        test.step(start + 16, () -> {
            test.expect(wire(9, 1, 1) == 8, "the second constant leaves the wire at eight");
            display(9, 2, 1, 15);
            put(9, 2, 2, "air");
        });
        test.step(start + 24, () -> {
            display(9, 2, 1, 8);
            put(1, 1, 1, "air");
        });
        test.step(start + 32, () -> line(false));

        // Leave time for four steps of lamp afterglow after each falling edge.
        test.step(start + 10, () -> chest(0, false, 50));
        test.step(start + 20, () -> chest(50, false, 74));
        test.step(start + 30, () -> chest(74, false, 76));
        test.step(start + 40, () -> chest(76, true, 50));
        test.step(start + 50, () -> chest(50, true, 26));
        test.step(start + 60, () -> chest(26, true, 24));
        test.step(start + 70, () -> chest(24, false, 50));
        test.step(start + 80, () -> chest(50, false, 100));
        test.step(start + 90, () -> {
            chest(100, true, 100);
            put(CHEST_X + 1, 4, 7, "air");
        });
        test.step(start + 100, () -> {
            lamp(CHEST_X + 3, 4, 7, false);
            lamp(CHEST_X - 2, 4, 7, true);
            inventory().clear();
        });

        test.step(start + 11, () -> tank(0, 0, 0, 1));
        test.step(start + 21, () -> tank(1, 1, 1, 128_000));
        test.step(start + 31, () -> tank(128_000, 50, 8, 255_999));
        test.step(start + 41, () -> tank(255_999, 99, 14, 256_000));
        test.step(start + 51, () -> tank(256_000, 100, 15, 0));
        test.step(start + 61, () -> {
            tank(0, 0, 0, 0);
            put(TANK_X, 4, 7, "air");
        });
        test.step(start + 71, this::unlinked);
        test.step(start + 81, () -> tank(0, 0, 0, 0));

        test.step(start + 9, () -> {
            battery(0, 0, 0);
            charge(50_000);
        });
        test.step(start + 19, () -> {
            battery(50_000, 8, 8);
            put(3, 1, 10, CONSTANT);
        });
        test.step(start + 29, () -> {
            test.expect(wire(3, 1, 12) == 14, "the comparator has fourteen on its side");
            battery(50_000, 8, 0);
            charge(100_000);
        });
        test.step(start + 39, () -> {
            battery(100_000, 15, 15);
            test.expect(LeverInteraction.use(world, x + 3, y + 1, z + 13), "subtract the side wire from the battery reading");
        });
        test.step(start + 49, () -> {
            battery(100_000, 15, 1);
            put(3, 1, 10, "air");
        });
        test.step(start + 59, () -> {
            battery(100_000, 15, 15);
            charge(1);
        });
        test.step(start + 69, () -> {
            battery(1, 1, 1);
            charge(0);
        });
        test.step(start + 79, () -> battery(0, 0, 0));
        test.step(start + 12, this::startJob);
        test.step(start + 35, () -> activity(true));
        test.step(start + 124, this::finishJob);
        return start + 125;
    }

    private void clear() {
        for (int i = 0; i < 15; i++) {
            for (int j = 0; j < 15; j++) {
                for (int h = 0; h <= 6; h++) {
                    Blocks.place(world, x + i, y + h, z + j, "air", UP);
                }
            }
        }
    }

    private void put(int i, int h, int j, String id) {
        test.place(x + i, y + h, z + j, id, UP);
    }

    private int wire(int i, int h, int j) {
        return SignalNetwork.of(world).strength(x + i, y + h, z + j);
    }

    private void receiver(int i, int h, int j, int expected, String state) {
        int level = SignalInputs.level(world, x + i, y + h, z + j);
        String actual = Blocks.state(world, x + i, y + h, z + j);
        test.expect(SignalInputs.receiver(Blocks.type(world, x + i, y + h, z + j)) != null
            && level == expected && state.equals(actual), "receiver at " + i + "," + h + "," + j
            + " expected " + expected + " and " + state + ", got " + level + " and " + actual);
    }

    private void display(int i, int h, int j, int level) {
        receiver(i, h, j, level, level == 0 ? Blocks.DEFAULT_STATE : "Level" + level);
    }

    private void lamp(int i, int h, int j, boolean on) {
        receiver(i, h, j, on ? 15 : 0, on ? "On" : Blocks.DEFAULT_STATE);
    }

    private void build() {
        put(1, 1, 1, CONSTANT);
        for (Direction d : Direction.ALL) {
            if (d != EAST) {
                put(1 + d.dx, 1 + d.dy, 1 + d.dz, DISPLAY);
            }
        }
        // Sixteen wires around one bend, each with its own display directly above it.
        for (int n = 1; n <= 16; n++) {
            int i = 1 + Math.min(n, 12), j = 1 + Math.max(0, n - 12);
            put(i, 1, j, WIRE);
            put(i, 2, j, DISPLAY);
        }

        surround(CHEST_X, "Furniture_Crude_Chest_Small", SWITCH, LAMP);
        surround(TANK_X, TANK, READER, DISPLAY);

        // The battery reader points straight into the comparator. Two wires feed its side.
        put(1, 1, 13, "Circuitry_Battery");
        test.place(x + 2, y + 1, z + 13, READER, WEST);
        put(2, 1, 14, LAMP);
        test.expect(Blocks.place(world, x + 3, y + 1, z + 13, "Signals_Comparator", SignalPlacement.along(1, 0)),
            "place a comparator facing east away from the reader");
        put(3, 1, 11, WIRE);
        put(3, 1, 12, WIRE);
        put(4, 1, 13, WIRE);
        put(5, 1, 13, DISPLAY);
        put(10, 1, 13, "Circuitry_Pulverizer");
    }

    private void line(boolean powered) {
        for (Direction d : Direction.ALL) {
            if (d != EAST) {
                display(1 + d.dx, 1 + d.dy, 1 + d.dz, powered ? 15 : 0);
            }
        }
        for (int n = 1; n <= 16; n++) {
            int i = 1 + Math.min(n, 12), j = 1 + Math.max(0, n - 12);
            int expected = powered ? 16 - n : 0;
            int actual = wire(i, 1, j);
            test.expect(actual == expected, "wire " + n + " from the constant expected " + expected + ", got " + actual);
            display(i, 2, j, expected);
        }
    }

    /** Local +Y faces storage. On the east face only, run a wire between sensor and receiver. */
    private void surround(int i, String storage, String sensor, String receiver) {
        put(i, 4, 7, storage);
        put(i + 2, 4, 7, WIRE);
        put(i - 1, 4, 6, WIRE); // Only threshold switches power their sides.
        for (Direction d : Direction.ALL) {
            test.place(x + i + d.dx, y + 4 + d.dy, z + 7 + d.dz, sensor, d.opposite());
            put(i + outletX(d), 4 + 2 * d.dy, 7 + 2 * d.dz, receiver);
            Direction side = side(d);
            put(i + d.dx + side.dx, 4 + d.dy + side.dy, 7 + d.dz + side.dz, LAMP);
        }
    }

    private static int outletX(Direction d) {
        return d == EAST ? 3 : 2 * d.dx;
    }

    private void wires(int i, int level) {
        int front = wire(i + 2, 4, 7), side = wire(i - 1, 4, 6);
        int lateral = i == CHEST_X ? level : 0;
        test.expect(front == level && side == lateral, "storage at x+" + i + " expected " + level
            + " on its output wire and " + lateral + " beside the sensors, got " + front + " and " + side);
    }

    private static Direction side(Direction d) {
        return switch (d.axis()) {
            case 0 -> UP;
            case 1 -> SOUTH;
            default -> EAST;
        };
    }

    private void orientation(int i, Direction d) {
        int sx = x + i + d.dx, sy = y + 4 + d.dy, sz = z + 7 + d.dz;
        var type = Blocks.type(world, sx, sy, sz);
        var facing = Direction.of(Blocks.rotate(Blocks.rotation(world, sx, sy, sz), 0, 1, 0));
        test.expect(facing == d.opposite() && SignalOutputs.source(type) != null && SignalInputs.receiver(type) == null,
            "sensor at x+" + i + " on the " + d + " face still points into its storage and only supplies a signal");
        Direction side = side(d);
        lamp(i + d.dx + side.dx, 4 + d.dy + side.dy, 7 + d.dz + side.dz, i == CHEST_X);
        var output = SignalOutputs.source(type);
        test.expect(output != null && !output.sample(world, sx, sy, sz).emits(d.opposite()),
            "the storage face remains isolated at x+" + i + " on " + d);
    }

    private ItemContainer inventory() {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world,
            x + CHEST_X, y + 4, z + 7).getItemContainer();
    }

    private void chest(int percent, boolean on, int next) {
        var reading = SignalReadings.read(world, x + CHEST_X, y + 4, z + 7, Kind.AUTO);
        test.expect(reading != null && reading.kind() == Kind.ITEMS && reading.percent() == percent,
            "the switch measures stack fullness at " + percent + "%, got " + reading);
        wires(CHEST_X, on ? 15 : 0);
        int bars = percent == 0 ? 0 : percent == 100 ? 5 : 1 + percent / 25;
        String gauge = bars == 0 ? (on ? "On" : Blocks.DEFAULT_STATE) : (on ? "On" : "Level") + bars;
        for (Direction d : Direction.ALL) {
            String state = Blocks.state(world, x + CHEST_X + d.dx, y + 4 + d.dy, z + 7 + d.dz);
            test.expect(gauge.equals(state), d + " threshold at " + percent + "% should be " + gauge + ", got " + state);
            lamp(CHEST_X + outletX(d), 4 + 2 * d.dy, 7 + 2 * d.dz, on);
            if (percent == 100) {
                orientation(CHEST_X, d);
            }
        }
        if (next == percent) {
            return;
        }
        ItemContainer chest = inventory();
        int slots = chest.getCapacity();
        int max = new ItemStack("Ingredient_Stick", 1).getItem().getMaxStack();
        int total = (int) Math.round(slots * max * next / 100.0);
        // Keep every slot occupied even on the falling edge.
        for (short slot = 0; slot < slots; slot++) {
            int count = total / slots + (slot < total % slots ? 1 : 0);
            chest.setItemStackForSlot(slot, new ItemStack("Ingredient_Stick", count));
        }
    }

    private void tank(int amount, int percent, int level, int next) {
        var reading = SignalReadings.read(world, x + TANK_X, y + 4, z + 7, Kind.AUTO);
        test.expect(reading != null && reading.kind() == Kind.FLUID && reading.amount() == amount
            && reading.percent() == percent && reading.level() == level, "tank at " + amount + " mB reads " + reading);
        wires(TANK_X, level);
        for (Direction d : Direction.ALL) {
            reader(TANK_X + d.dx, 4 + d.dy, 7 + d.dz, "Fluid", level);
            display(TANK_X + outletX(d), 4 + 2 * d.dy, 7 + 2 * d.dz, level);
            if (level == 15) {
                orientation(TANK_X, d);
            }
        }
        if (amount != next) {
            var port = FluidLookup.find(world, x + TANK_X, y + 4, z + 7, null);
            int moved = next > amount ? port.insert("Water", next - amount, false) : port.extract("Water", amount - next, false);
            test.expect(moved == Math.abs(amount - next), "change tank contents to " + next + " mB");
        }
    }

    private void unlinked() {
        test.expect(SignalReadings.read(world, x + TANK_X, y + 4, z + 7, Kind.AUTO) == null,
            "missing storage has no measurement");
        for (Direction d : Direction.ALL) {
            String state = Blocks.state(world, x + TANK_X + d.dx, y + 4 + d.dy, z + 7 + d.dz);
            test.expect(Blocks.DEFAULT_STATE.equals(state), d + " reader distinguishes a missing tank from an empty one");
        }
        put(TANK_X, 4, 7, TANK);
    }

    private void reader(int i, int h, int j, String kind, int level) {
        String state = Blocks.state(world, x + i, y + h, z + j);
        boolean matches = level == 0 ? state.equals(kind + 0) : level == 15 ? state.equals(kind + 4)
            : state.equals(kind + 1) || state.equals(kind + 2) || state.equals(kind + 3);
        test.expect(matches, "reader at " + i + "," + h + "," + j + " measuring " + kind + " at " + level + " shows " + state);
    }

    private void charge(long amount) {
        var battery = EnergyLookup.find(world, x + 1, y + 1, z + 13, null);
        for (int i = 0; i < 100 && battery.getAmount() != amount; i++) {
            long change = amount - battery.getAmount();
            if (change > 0) {
                battery.insert(change, false);
            } else {
                battery.extract(-change, false);
            }
        }
        test.expect(battery.getAmount() == amount, "set battery charge through the energy port to " + amount + " E");
    }

    private void battery(long amount, int level, int output) {
        var reading = SignalReadings.read(world, x + 1, y + 1, z + 13, Kind.AUTO);
        test.expect(reading != null && reading.kind() == Kind.ENERGY && reading.amount() == amount && reading.level() == level,
            "battery at " + amount + " E reads " + reading);
        reader(2, 1, 13, "Energy", level);
        lamp(2, 1, 14, false);
        int comparator = wire(3, 1, 13), front = wire(4, 1, 13);
        test.expect(comparator == output && front == output,
            "battery reading " + level + " should give " + output + " at the comparator and wire, got " + comparator + " and " + front);
        display(5, 1, 13, output);
    }

    private void startJob() {
        activity(false);
        var items = ItemLookup.find(world, x + 10, y + 1, z + 13, UP);
        var energy = EnergyLookup.find(world, x + 10, y + 1, z + 13, UP);
        test.expect(items != null && items.insert(new ItemStack("Ore_Copper", 1), false) == 1,
            "load one pulverizer job for the activity reading");
        for (int i = 0; i < 10; i++) {
            energy.insert(240, false);
        }
        test.expect(energy.getAmount() == 2_400, "supply exactly one pulverizer job");
    }

    private void finishJob() {
        activity(false);
        var items = ItemLookup.find(world, x + 10, y + 1, z + 13, UP);
        test.expect(items.extract(64, s -> "Circuitry_Dust_Copper".equals(s.getItemId()), false) != null
            && items.extract(64, s -> "Circuitry_Dust_Small_Copper".equals(s.getItemId()), false) != null,
            "both copper products remain after sampling the active machine");
    }

    private void activity(boolean active) {
        var reading = SignalReadings.read(world, x + 10, y + 1, z + 13, Kind.ACTIVITY);
        test.expect(reading != null && reading.kind() == Kind.ACTIVITY && (reading.level() > 0) == active
            && "Working".equals(Blocks.state(world, x + 10, y + 1, z + 13)) == active,
            "pulverizer activity while " + (active ? "working" : "idle") + " reads " + reading);
    }
}
