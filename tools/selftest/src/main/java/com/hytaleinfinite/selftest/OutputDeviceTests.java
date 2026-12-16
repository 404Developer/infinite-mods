package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.ControlDevice;
import com.hytaleinfinite.signals.ControlInteraction;
import com.hytaleinfinite.signals.Controls;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.Pistons;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.EnumSet;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.signals.Controls.*;

/** Real signal edges, paired shutters, rotated targets and competing inventory transactions. */
final class OutputDeviceTests {
    private static final String STONE = "Rock_Stone";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String STICK = "Ingredient_Stick";
    private static final String SEED = "Plant_Seeds_Wheat";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final Direction[] FACES = {SOUTH, EAST, NORTH, WEST};
    private static final int[] LEVELS = {15, 13, 8, 1};
    private static final List<Outlet> OUTLETS = List.of(new Outlet(3, 20, SOUTH), new Outlet(8, 22, EAST),
        new Outlet(13, 24, NORTH), new Outlet(18, 22, WEST));

    private record Outlet(int i, int k, Direction front) {
        ItemStack sample(int count) {
            return new ItemStack(STICK, count).withMetadata("ControlSample", Codec.STRING, front.name());
        }
    }

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private int full;
    private ControlDevice saved;
    private ItemPort oldPort;
    private int pulses;
    private boolean high;
    private final StringBuilder flight = new StringBuilder();
    private long lastFlightSample;
    private long longestInterval;
    private final EnumSet<Direction> advanced = EnumSet.noneOf(Direction.class);
    private final EnumSet<Direction> offAxis = EnumSet.noneOf(Direction.class);

    OutputDeviceTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(0, () -> clear(-1));
        test.step(6, this::build);
        test.step(11, () -> {
            for (int i = 1; i <= 3; i++) key(16, 14, "program" + i);
        });
        test.step(15, () -> {
            test.expect("EmptyIntake".equals(state(16, 14)), "empty canister filler faces inward");
            feed(16, 14, new ItemStack(FluidContainers.EMPTY, 2));
        });
        test.step(18, this::start);
        test.step(23, this::moving);
        test.step(30, this::blockOutlets);
        test.step(36, this::open);
        test.step(42, this::clearOutlets);
        test.step(46, this::next);
        test.step(50, () -> {
            test.expect("Intake".equals(state(16, 14)), "drawing fluid animates toward the canister");
            key(16, 14, "program4");
            test.expect(device(16, 14).remaining() == 0, "changing programs cancels the previous animation");
        });
        test.step(54, this::releaseInputs);
        test.step(55, this::checkTransfers);
        test.step(64, this::drain);
        test.step(66, this::switchOutlets);
        for (int t = 67; t <= 84; t++) test.step(t, this::trackOutlets);
        test.step(68, () -> test.expect("Pulse".equals(state(16, 14)), "emptying a canister animates toward the tank"));
        test.step(72, this::checkDrain);
        test.step(86, this::closed);
        test.step(91, this::collectOutlets);
        test.step(97, this::reverse);
        test.step(114, this::released);
        test.step(119, () -> test.expect(DroppedItems.spawn(world,
            new Vector3d(x + 23.65, y + .87, z + 21.5), new Vector3d(0, -.5, 0), new ItemStack(STICK)) != null,
            "drop an item parallel to the face without moving into it"));
        for (int t = 120; t <= 146; t++) {
            test.step(t, () -> test.expect(device(24, 21).strength() == 0, "a falling item beside the face does not score"));
        }
        test.step(132, this::replaced);
        test.step(149, this::checkSingle);
        // Sample different phases of the world and circuit clocks. Each release must produce
        // exactly one rising edge, leave the spare in the machine and allow the item to be picked up.
        for (int round = 0; round < 8; round++) {
            int begin = 150 + round * 49;
            test.step(begin, this::toss);
            for (int t = begin + 1; t <= begin + 35; t++) {
                test.step(t, this::observe);
            }
            boolean first = round == 0;
            test.step(begin + 36, () -> collect(first));
        }
        test.step(196, this::interrupt);
        test.step(200, this::removeMoving);
        test.step(208, this::cleanup);
        test.step(535, () -> clear(0));
        test.step(544, () -> {
            sweep();
            clear(-1);
        });
        return 545;
    }

    private long pos(int i, int k) { return pack(x + i, y, z + k); }
    private ControlDevice device(int i, int k) { return Controls.at(world, pos(i, k)); }
    private String state(int i, int k) { return Blocks.state(world, x + i, y, z + k); }
    private float frame(int i, int k) { return BlockFrames.of(world).frame(x + i, y, z + k); }
    private int amount(int i, int k) { return device(i, k).contents().stream().mapToInt(ItemStack::getQuantity).sum(); }
    private FluidPort tank() { return FluidLookup.find(world, x + 17, y, z + 14, WEST); }
    private ItemPort port(int i, int k, Direction side) { return ItemLookup.find(world, x + i, y, z + k, side); }
    private SimpleItemContainer chest(int i) {
        return BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x + i, y, z + 14).getItemContainer();
    }

    private void put(int i, int k, String id, Direction front) {
        test.expect(Blocks.place(world, x + i, y, z + k, id, SignalPlacement.along(front.dx, front.dz)),
            "place " + id + " at " + BlockPos.toString(pos(i, k)));
    }

    private void key(int i, int k, String mode) {
        String result = ControlInteraction.adjust(world, pos(i, k), true);
        test.expect(mode.equals(result), "wrench selects " + mode + " at " + i + ", " + k + " got " + result);
    }

    private void toggle(int i, int k, boolean latch) {
        String result = ControlInteraction.adjust(world, pos(i, k), false);
        test.expect((latch ? "latched" : "released").equals(result), "manual override at " + i + ", " + k);
    }

    private void lever(int i, int k) {
        test.expect(LeverInteraction.use(world, x + i, y, z + k), "switch at " + i + ", " + k);
    }

    private void clear(int bottom) {
        for (int i = 0; i < 28; i++) {
            for (int k = 0; k < 28; k++) {
                for (int h = 2; h >= bottom; h--) {
                    if (Blocks.type(world, x + i, y + h, z + k) != BlockType.EMPTY) {
                        Blocks.place(world, x + i, y + h, z + k, "air", UP);
                    }
                }
            }
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y - 1, z), new Vector3d(x + 28, y + 4, z + 28),
            ContainerPort.of(new SimpleItemContainer((short) 48)));
    }

    private void build() {
        sweep();
        put(3, 3, DOOR, SOUTH);
        put(4, 3, DOOR, SOUTH);
        put(9, 4, GATE, EAST);
        put(9, 3, GATE, EAST);
        put(14, 3, DOOR, NORTH);
        put(15, 3, DOOR, SOUTH);
        for (int n = 0; n < FACES.length; n++) {
            int i = 3 + 6 * n;
            var front = FACES[n];
            put(i, 8, PAD, front);
            put(i - front.dx, 8 - front.dz, "Signals_Display", front);
        }
        // Keep the floor until the last scattered supplies have been collected.
        for (int i = 1; i <= 24; i++) {
            for (int k = 12; k <= 16; k++) {
                Blocks.place(world, x + i, y - 1, z + k, STONE, UP);
            }
        }
        put(3, 14, DISPENSER, EAST);
        put(4, 14, CHEST, SOUTH);
        put(5, 14, DISPENSER, WEST);
        put(10, 14, DISPENSER, EAST);
        put(11, 14, DISPENSER, EAST);
        put(12, 14, CHEST, SOUTH);
        put(16, 14, DISPENSER, EAST);
        put(17, 14, "Circuitry_Fluid_Tank", SOUTH);
        put(21, 14, DISPENSER, EAST);
        put(22, 14, STONE, SOUTH);
        for (int i = 1; i <= 26; i++) {
            for (int k = 19; k <= 25; k++) {
                Blocks.place(world, x + i, y - 1, z + k, STONE, UP);
            }
        }
        for (var o : OUTLETS) {
            put(o.i, o.k, DISPENSER, o.front);
            put(o.i - o.front.dx, o.k - o.front.dz, "Signals_Lever", SOUTH);
            if (o.front != SOUTH) put(o.i + o.front.dx, o.k + o.front.dz, STONE, SOUTH);
        }
        // A sideways stop can close the south lane, just as in the workshop.
        test.place(x + 4, y, z + 21, Pistons.NORMAL, WEST);
        put(5, 21, "Signals_Lever", SOUTH);
        put(22, 21, DISPENSER, EAST);
        put(24, 21, PAD, WEST);
        for (long p : new long[]{pos(2, 3), pos(2, 14), pos(6, 14), pos(10, 13), pos(11, 13),
                pos(15, 14), pos(20, 14), pos(21, 21)}) {
            if (Blocks.type(world, x(p), y - 1, z(p)) == BlockType.EMPTY) {
                Blocks.place(world, x(p), y - 1, z(p), STONE, UP);
            }
            put(x(p) - x, z(p) - z, "Signals_Lever", SOUTH);
        }
    }

    private void feed(int i, int k, ItemStack stack) {
        var port = port(i, k, UP);
        int start = amount(i, k);
        test.expect(port != null && port.insert(stack, true) == stack.getQuantity() && amount(i, k) == start
            && port.insert(stack, false) == stack.getQuantity(), "stock supply at " + i + ", " + k);
    }

    private void switchOutlets() {
        for (var o : OUTLETS) lever(o.i - o.front.dx, o.k - o.front.dz);
    }

    private void blockOutlets() {
        var stop = Blocks.type(world, x + 3, y, z + 21);
        test.expect(stop != null && Pistons.HEAD.equals(stop.getId()),
            "the west-facing stop has closed the south outlet");
        switchOutlets();
    }

    private void clearOutlets() {
        for (var o : OUTLETS) {
            test.expect("Blocked".equals(state(o.i, o.k)) && device(o.i, o.k).contents().equals(List.of(o.sample(2))),
                "a blocked " + o.front + " outlet retains both tagged items");
            if (o.front == SOUTH) lever(5, 21);
            else put(o.i + o.front.dx, o.k + o.front.dz, "air", SOUTH);
        }
    }

    private void releaseInputs() {
        for (var o : OUTLETS) {
            test.expect(Blocks.type(world, x + o.i + o.front.dx, y, z + o.k + o.front.dz) == BlockType.EMPTY
                    && device(o.i, o.k).powered() && amount(o.i, o.k) == 2,
                "clearing the " + o.front + " outlet under a held input never ejects stock");
        }
        switchOutlets();
    }

    /** Inspect real dropped items during the flight, before they have settled or been picked up. */
    private void trackOutlets() {
        for (var ref : DroppedItems.within(world, new Vector3d(x + 1, y - .1, z + 19),
                new Vector3d(x + 20, y + 2, z + 26))) {
            var item = ref.getStore().getComponent(ref, ItemComponent.getComponentType());
            var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            if (body == null || item == null || ItemStack.isEmpty(item.getItemStack())) continue;
            var label = item.getItemStack().getFromMetadataOrNull("ControlSample", Codec.STRING);
            var p = body.getPosition();
            for (var o : OUTLETS) {
                if (!o.front.name().equals(label)) continue;
                double dx = p.x - (x + o.i + .5), dz = p.z - (z + o.k + .5);
                double along = dx * o.front.dx + dz * o.front.dz;
                double across = dx * o.front.dz - dz * o.front.dx;
                if (Math.abs(across) > .02 || along < .75 || p.y > y + .52) offAxis.add(o.front);
                // The item starts at 1.1875. Require visible motion beyond the outlet.
                if (along > 1.3) advanced.add(o.front);
            }
        }
    }

    private void collectOutlets() {
        var bin = new SimpleItemContainer((short) 8);
        int total = DroppedItems.collect(world, new Vector3d(x + 1, y - .1, z + 19),
            new Vector3d(x + 20, y + 2, z + 26), ContainerPort.of(bin));
        var received = Containers.stacks(bin);
        test.expect(total == OUTLETS.size(), "one loose item per unblocked edge, got " + total);
        for (var o : OUTLETS) {
            test.expect(advanced.contains(o.front) && !offAxis.contains(o.front)
                    && received.contains(o.sample(1)) && device(o.i, o.k).contents().equals(List.of(o.sample(1))),
                o.front + " release stays centered, carries its tag and leaves the spare, advanced "
                    + advanced.contains(o.front) + ", drift " + offAxis.contains(o.front));
        }
        switchOutlets();
    }

    private int aim(int n, double distance) {
        var f = FACES[n];
        int i = 3 + n * 6;
        var block = new Vector3i(x + i, y, z + 8);
        var eye = new Vector3d(block.x + .5 + 2 * f.dx + f.dz * distance,
            block.y + .5, block.z + .5 + 2 * f.dz - f.dx * distance);
        var ray = new Vector3d(-f.dx, 0, -f.dz);
        return ControlInteraction.hit(world, pos(i, 8), BlockHit.of(world, block, eye, ray));
    }

    private void start() {
        test.expect(device(3, 3).leaf() == -1 && device(4, 3).leaf() == 1 && device(9, 4).leaf() == -1
            && device(9, 3).leaf() == 1, "paired leaves follow each doorway's local X axis");
        test.expect(device(14, 3).leaf() == 0 && device(15, 3).leaf() == 0, "opposite facings stay independent");
        test.expect(Blocks.origin(world, x + 4, y + 1, z + 3) == pos(4, 3), "upper door owns the same latch");
        key(9, 3, "hold3");
        test.expect(device(9, 4).setting() == 1, "right leaf updates both hold times");
        toggle(9, 3, true);
        toggle(14, 3, true);
        lever(2, 3);
        for (int n = 0; n < FACES.length; n++) {
            test.expect(aim(n, (15 - LEVELS[n]) / 32.0 + (n == 0 ? 0 : 1.0 / 32)) == LEVELS[n],
                "rotated target ring " + n);
        }
        test.expect(aim(0, .46) == 1 && ControlInteraction.hit(world, pos(3, 8), new BlockHit(NORTH, 0, 0, -.5)) == 0
            && ControlInteraction.hit(world, pos(3, 8), new BlockHit(SOUTH, 0, 0, 0)) == 0,
            "back and missed interactions cannot score");
        var max = new ItemStack(IRON, 1).getItem().getMaxStack();
        var chest = chest(4);
        for (short slot = 0; slot < chest.getCapacity(); slot++) {
            chest.setItemStackForSlot(slot, new ItemStack(IRON, max - (slot == 0 ? 1 : 0)), false);
        }
        full = max * chest.getCapacity();
        feed(3, 14, new ItemStack(IRON, 3));
        feed(5, 14, new ItemStack(IRON, 2));
        feed(10, 14, new ItemStack(STICK, 1).withMetadata("ControlSample", Codec.STRING, "Copper"));
        test.expect(port(3, 14, EAST) == null && !port(3, 14, DOWN).canInsert()
            && !port(3, 14, WEST).canExtract(), "separate delivery, return and supply faces");
        for (var o : OUTLETS) {
            key(o.i, o.k, "program1");
            var rear = port(o.i, o.k, o.front.opposite());
            test.expect(port(o.i, o.k, o.front) == null && rear != null && rear.canInsert(),
                "supply port stays behind the " + o.front + " outlet");
            feed(o.i, o.k, o.sample(2));
        }
        lever(5, 21);
        test.expect("ReadyIntake".equals(state(16, 14)), "loaded canister filler keeps the intake arrows");
        test.expect(tank().insert("Water", 999, false) == 999, "just short of a dose");
        var special = new ItemStack(FluidContainers.EMPTY, 1).withMetadata("ControlSample", Codec.STRING, "Copper");
        test.expect(port(16, 14, UP).insert(special, true) == 0, "canister conversion protects tagged items");
        key(21, 14, "program1");
        key(21, 14, "program2");
        test.expect(port(21, 14, UP).insert(new ItemStack(STONE, 1), false) == 0, "planter rejects building material");
        feed(21, 14, new ItemStack(SEED, 2));
        for (int i : new int[]{2, 6, 15, 20}) {
            lever(i, 14);
        }
        lever(10, 13);
        lever(11, 13);
    }

    private ControlDevice roundTrip(ControlDevice device) {
        var restored = ControlDevice.CODEC.decode(ControlDevice.CODEC.encode(device, new ExtraInfo()), new ExtraInfo());
        for (var copy : List.of(restored, device.clone())) {
            test.expect(copy.leaf() == device.leaf() && copy.latched() == device.latched()
                && copy.setting() == device.setting() && copy.powered() == device.powered()
                && copy.travel() == device.travel() && copy.remaining() == device.remaining()
                && copy.strength() == device.strength() && copy.contents().equals(device.contents()),
                "settings, inventory and running clocks survive save and copy");
        }
        return restored;
    }

    private void moving() {
        double travel = device(3, 3).travel();
        test.expect(travel > 0 && travel < 1 && travel == device(4, 3).travel() && frame(3, 3) == frame(4, 3)
            && Math.abs(frame(3, 3) - 24 * travel) < .01 && state(3, 3).equals("Moving")
            && state(4, 3).equals("MovingRight"), "one input drives both mirrored leaves through matching frames");
        roundTrip(device(4, 3));
        roundTrip(device(9, 4));
        roundTrip(device(3, 8));
        for (int n = 0; n < FACES.length; n++) {
            int i = 3 + 6 * n;
            var front = FACES[n];
            int value = LEVELS[n];
            test.expect(device(i, 8).strength() == value && state(i, 8).equals("Power" + value)
                && SignalNetwork.of(world).strength(x + i, y, z + 8) == value
                && SignalInputs.level(world, x + i - front.dx, y, z + 8 - front.dz) == value,
                "graded contact reaches the rear display at " + value + " with strongest same-tick hit winning");
        }
    }

    private void open() {
        test.expect(state(3, 3).equals("Open") && state(4, 3).equals("OpenRight") && frame(4, 3) < 0
            && Blocks.origin(world, x + 3, y + 1, z + 3) == pos(3, 3), "both leaves retract while retaining upper cells");
        for (int i = 3; i <= 4; i++) {
            for (int h = 0; h < 2; h++) {
                for (var box : Blocks.boxes(world, x + i, y + h, z + 3)) {
                    test.expect(i == 3 ? box.max.x <= .26 : box.min.x >= .74, "paired opening has clear passage");
                }
            }
        }
        test.expect(state(9, 3).equals("OpenRight") && state(9, 4).equals("Open")
            && device(14, 3).travel() == 1 && device(15, 3).travel() == 0, "paired and single manual latches");
        lever(2, 3);
        toggle(9, 4, false);
        toggle(14, 3, false);
        test.expect(device(3, 8).strength() == 0 && Blocks.DEFAULT_STATE.equals(state(3, 8)),
            "short target pulse returns to rest");
        key(3, 8, "pulse1");
        test.expect(aim(0, .25) == 8, "mid ring score");
        test.expect(amount(3, 14) == 2 && amount(5, 14) == 2 && device(5, 14).blocked()
            && Containers.stacks(chest(4)).stream().mapToInt(ItemStack::getQuantity).sum() == full,
            "only the first outlet wins the final space in a full chest");
        saved = roundTrip(device(3, 14));
        test.expect(saved.powered() && amount(10, 14) == 0 && amount(11, 14) == 1 && chest(12).isEmpty(),
            "a simultaneous second dispenser cannot forward newly arrived stock");
        test.expect(device(16, 14).blocked() && "BlockedIntake".equals(state(16, 14))
            && amount(16, 14) == 2 && tank().amount() == 999,
            "short tank keeps the entire partial dose");
        test.expect(state(21, 14).equals("Blocked") && amount(21, 14) == 2
            && Blocks.type(world, x + 22, y, z + 14).getId().equals(STONE), "planting never replaces a solid block");
        lever(11, 13);
        lever(15, 14);
        lever(20, 14);
        put(22, 14, "air", SOUTH);
        test.expect(Blocks.place(world, x + 22, y - 1, z + 14, "Soil_Dirt_Tilled", UP), "provide tilled ground");
    }

    private void next() {
        test.expect(tank().insert("Water", 1, false) == 1, "complete the dose");
        lever(11, 13);
        lever(15, 14);
        lever(20, 14);
        test.expect(amount(3, 14) == 2 && amount(5, 14) == 2 && device(3, 8).strength() == 8,
            "a held signal cannot retrigger the dispenser and a longer target pulse persists");
        lever(2, 14);
        lever(6, 14);
        chest(4).removeItemStackFromSlot((short) 0, 1);
    }

    private void checkTransfers() {
        test.expect(device(3, 3).travel() == 1 && device(3, 3).remaining() > 0, "release holds the door open for one second");
        test.expect(state(9, 4).equals("Closed") && state(9, 3).equals("ClosedRight"), "the opposite leaf releases the pair");
        test.expect(amount(11, 14) == 0 && Containers.stacks(chest(12)).equals(
            List.of(new ItemStack(STICK, 1).withMetadata("ControlSample", Codec.STRING, "Copper"))),
            "next edge delivers exactly one tagged item");
        test.expect(!device(21, 14).blocked() && amount(21, 14) == 1
            && Blocks.withoutState(Blocks.type(world, x + 22, y, z + 14)).getId().equals("Plant_Crop_Wheat_Block"),
            "a new rising edge plants one wheat seed in the cleared space");
        var bottom = port(16, 14, DOWN);
        var preview = bottom.extract(1, any -> true, true);
        test.expect(FluidContainers.fluid(preview).equals("Water") && amount(16, 14) == 2 && tank().amount() == 0,
            "one complete canister waits below the supply");
        var recovered = roundTrip(device(16, 14));
        var can = bottom.extract(1, any -> true, false);
        test.expect(can != null && can.equals(preview) && amount(16, 14) == 1
            && recovered.contents().size() == 2, "separate return inventory, preview and saved stacks");
        test.expect("Ready".equals(state(16, 14)), "emptying program restores the outward arrows at rest");
        if (can != null) {
            feed(16, 14, can);
        }
        lever(15, 14);
        lever(2, 14);
    }

    private void drain() {
        test.expect(amount(3, 14) == 1 && saved.contents().getFirst().getQuantity() == 2
            && SignalReadings.read(world, x + 3, y, z + 14, SignalReadings.Kind.ITEMS).level() > 0,
            "another rising edge advances one item without altering the saved copy");
        lever(15, 14);
    }

    private void checkDrain() {
        test.expect(tank().amount() == 1000 && tank().fluid().equals("Water")
            && FluidContainers.empty(port(16, 14, DOWN).extract(1, any -> true, false))
            && amount(16, 14) == 1, "draining the same canister restores precisely one measure");
        test.expect(device(3, 8).strength() == 0 && SignalNetwork.of(world).strength(x + 3, y, z + 8) == 0,
            "longer pulse releases the line");
        test.expect(Inspector.inspect(world, x + 16, y, z + 14).stream().anyMatch(line -> line.contains("Empty canisters")),
            "Probe reports current dispenser program");
        lever(15, 14);
        feed(16, 14, new ItemStack(FluidContainers.LAVA, 1));
    }

    private void closed() {
        test.expect(state(3, 3).equals("Closed") && state(4, 3).equals("ClosedRight")
            && device(3, 3).travel() == 0 && !device(4, 3).latched(), "timed return finishes at both jambs");
        toggle(14, 3, true);
        key(3, 3, "hold3");
        key(4, 3, "hold6");
        key(3, 3, "hold0");
        lever(2, 3);
        lever(15, 14);
        oldPort = port(5, 14, UP);
        put(5, 14, "air", SOUTH);
    }

    private void reverse() {
        test.expect(device(14, 3).travel() > 0 && device(14, 3).travel() < 1, "door can reverse before the last frame");
        toggle(14, 3, false);
        var recovered = new SimpleItemContainer((short) 8);
        DroppedItems.collect(world, new Vector3d(x + 1, y - .1, z + 11), new Vector3d(x + 9, y + 4, z + 18),
            ContainerPort.of(recovered));
        int bars = Containers.stacks(recovered).stream().filter(s -> s.getItemId().equals(IRON))
            .mapToInt(ItemStack::getQuantity).sum();
        test.expect(bars == 2, "breaking the blocked dispenser returns exactly two bars, got " + bars);
        test.expect(tank().amount() == 1000 && tank().fluid().equals("Water") && device(16, 14).blocked()
            && amount(16, 14) == 2 && port(16, 14, DOWN).extract(1, any -> true, true) == null,
            "a mismatched tank preserves its contents and the full canister");
        put(5, 14, DISPENSER, WEST);
    }

    private void released() {
        test.expect(device(14, 3).travel() == 0 && frame(14, 3) < 0, "mid-stroke release closes and clears the animation");
        test.expect(device(3, 3).travel() == 1 && device(4, 3).travel() == 1,
            "zero hold never closes against a continuous input");
        lever(2, 3);
        test.expect(oldPort.insert(new ItemStack(STICK, 1), false) == 0 && amount(5, 14) == 0,
            "a retained automation port cannot write into a replacement");
    }

    private void replaced() {
        test.expect(device(4, 3).travel() == 0 && device(3, 3).travel() == 0, "zero hold has no post-signal delay");
        put(3, 3, "air", SOUTH);
        key(22, 21, "program1");
    }

    private void checkSingle() {
        test.expect(device(4, 3).leaf() == 0 && state(4, 3).equals("Closed"), "surviving leaf becomes a single door");
        key(24, 21, "pulse1");
        sweep();
    }

    private void toss() {
        high = device(24, 21).strength() > 0;
        test.expect(!high, "the target is ready for the next throw");
        pulses = 0;
        flight.setLength(0);
        lastFlightSample = System.nanoTime();
        longestInterval = 0;
        int missing = 2 - amount(22, 21);
        if (missing > 0) {
            feed(22, 21, new ItemStack(STICK, missing));
        }
        lever(21, 21);
    }

    private void observe() {
        long now = System.nanoTime();
        longestInterval = Math.max(longestInterval, now - lastFlightSample);
        lastFlightSample = now;
        boolean live = device(24, 21).strength() > 0;
        if (live && !high) pulses++;
        high = live;
        if (pulses == 0 && flight.length() < 170) {
            for (var ref : DroppedItems.within(world, new Vector3d(x + 22, y - .1, z + 20),
                    new Vector3d(x + 25, y + 2, z + 23))) {
                var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
                if (body != null) {
                    var p = body.getPosition();
                    flight.append(Math.round(100 * (x + 24.5 - p.x))).append('/').append(Math.round(100 * (p.y - y))).append(' ');
                }
            }
        }
    }

    private void collect(boolean first) {
        var output = new SimpleItemContainer((short) 8);
        int collected = DroppedItems.collect(world, new Vector3d(x + 20, y - .1, z + 19),
            new Vector3d(x + 27, y + 2, z + 24), ContainerPort.of(output));
        boolean ok = pulses == 1 && collected == 1 && amount(22, 21) == 1
            && Containers.stacks(output).getFirst().getItemId().equals(STICK);
        test.expect(ok, "a loose item reaches the target, scores once and remains collectible"
            + (ok ? "" : " · pulses " + pulses + ", drops " + collected + ", left " + amount(22, 21)
                + ", TPS " + world.getTps() + ", longest tick " + longestInterval / 1_000_000 + " ms, depth/height " + flight));
        lever(21, 21);
        if (first) {
            put(3, 3, DOOR, SOUTH);
        }
    }

    private void interrupt() {
        test.expect(device(4, 3).leaf() == 1 && device(3, 3).leaf() == -1, "repair rejoins both leaves");
        toggle(4, 3, true);
    }

    private void removeMoving() {
        test.expect(frame(9, 3) < 0 && frame(4, 3) > 0 && frame(3, 3) > 0, "only moving shutters own animation frames");
        put(4, 3, "air", SOUTH);
    }

    private void cleanup() {
        test.expect(frame(4, 3) < 0 && device(3, 3).leaf() == 0 && device(3, 3).latched(),
            "breaking a moving partner drops its pose and keeps the surviving latch");
    }
}
