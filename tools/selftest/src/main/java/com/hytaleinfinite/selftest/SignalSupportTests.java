package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SensorInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import com.hytaleinfinite.signals.SignalSensor;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Simultaneous support changes and equal-strength handoffs on all six world faces. */
final class SignalSupportTests {
    private static final String ROCK = "Rock_Stone";
    private static final String WIRE = "Signals_Wire";
    private static final String LEVER = "Signals_Lever";
    private static final String RECEIVER = "SelfTest_Machine";
    private static final String POST = "Signals_Wire_Post";
    private static final String LIGHT = "Signals_Light_Weighted_Pressure_Plate";
    private static final String HEAVY = "Signals_Heavy_Weighted_Pressure_Plate";
    private static final UUID SPOOL = new UUID(15, 700);
    private static final String[] FITTINGS = {
        "Wire", "Lever", "Button", "Crossing", "Junction", "Bundled_Wire", "Surface_Wire",
        "Channel_Tap", "Ribbon_Display", "Bundled_Gate", "Torch", "Repeater", "Comparator",
        "AND", "AND3", "NAND", "NAND3", "OR", "OR3", "NOR", "NOR3", "XOR", "XNOR", "NOT",
        "Diode", "Multiplexer", "Latch", "Data_Latch", "Data_Register", "Toggle_Gate",
        "Timer", "Pulse_Extender", "Pulse_Gate", "Pressure_Plate", "Daylight_Sensor"
    };
    private static final String[] COLOURS = {
        "White", "Orange", "Magenta", "Light_Blue", "Yellow", "Lime", "Pink", "Gray",
        "Light_Gray", "Cyan", "Purple", "Blue", "Brown", "Green", "Red", "Black"
    };

    private record Piece(int x, int y, int z, String item, Direction normal) {}
    private record Change(int before, int after, int first, int second, int peer) {}
    private record Pair(int x, Direction axis, List<Change> events) {}
    private final SelfTest test;
    private final World world;
    private final SignalNetwork network;
    private final int x, y, z;
    private final List<Piece> pieces = new ArrayList<>();
    private final Map<String, Piece> sensors = new HashMap<>();
    private final List<Pair> pairs = List.of(new Pair(3, EAST, new ArrayList<>()),
        new Pair(10, NORTH, new ArrayList<>()), new Pair(17, UP, new ArrayList<>()));

    // This existing test-only block has a real block entity and no production signal behaviour.
    private static WeakReference<SignalSupportTests> active = new WeakReference<>(null);
    static {
        SignalInputs.register(RECEIVER, (world, x, y, z, before, after) -> {
            SignalSupportTests run = active.get();
            if (run != null && run.world == world && y == run.y + 4 && z == run.z + 23) {
                run.record(x, before, after);
            }
        });
    }

    SignalSupportTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.network = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(31, this::clear);
        test.step(39, this::build);
        test.step(47, this::activate);
        test.step(55, this::reverse);
        test.step(63, this::share);
        test.step(71, this::detach);
        test.step(82, this::refund);
        test.step(90, this::restored);
        test.step(94, this::replacedWhileLive);
        test.step(99, this::finish);
        return 100;
    }

    private void clear() {
        for (int h = 11; h >= 0; h--) {
            for (int i = 0; i <= 27; i++) {
                for (int j = 0; j <= 27; j++) {
                    if (!Blocks.isClear(Blocks.type(world, x + i, y + h, z + j))) {
                        Blocks.place(world, x + i, y + h, z + j, "air", UP);
                    }
                }
            }
        }
    }

    private void put(int i, int h, int j, String id, Direction face) {
        test.place(x + i, y + h, z + j, id, face);
    }

    private void fit(String id, Direction normal) {
        int n = pieces.size();
        int i = 2 + n % 8 * 3, h = 4 + 5 * (n / 48), j = 2 + n / 8 % 6 * 3;
        put(i, h, j, ROCK, UP);
        put(i + normal.dx, h + normal.dy, j + normal.dz, id, normal);
        pieces.add(new Piece(i, h, j, id, normal));
    }

    private void build() {
        active = new WeakReference<>(this);
        drops();
        for (int i = 0; i <= 26; i++) {
            for (int j = 0; j <= 19; j++) {
                Blocks.place(world, x + i, y, z + j, ROCK, UP);
            }
        }
        for (String name : FITTINGS) {
            boolean floor = name.equals("Pressure_Plate") || name.equals("Daylight_Sensor");
            fit("Signals_" + name, floor ? UP : ALL[pieces.size() % 6]);
        }
        for (String colour : COLOURS) {
            fit("Signals_Insulated_" + colour, ALL[pieces.size() % 6]);
        }
        for (Direction side : ALL) {
            fit(WIRE, side);
        }
        fit("Signals_Wooden_Button", SOUTH);
        fit("Signals_Wooden_Pressure_Plate", UP);
        for (String id : List.of(POST, "Signals_Wire_Relay", "Signals_Tripwire_Hook", LIGHT, HEAVY,
                "Signals_Vibration_Sensor", "Signals_Trapped_Reader")) {
            fit(id, UP);
            sensors.put(id, pieces.getLast());
        }
        Piece post = sensors.get(POST);
        put(post.x, post.y, post.z + 3, ROCK, UP);
        put(post.x, post.y + 1, post.z + 3, POST, UP);
        for (Pair pair : pairs) {
            put(pair.x, 4, 23, RECEIVER, UP);
            for (int sign : new int[]{-1, 1}) {
                Direction along = pair.axis;
                Direction face = along.dy == 0 ? UP : EAST;
                int a = pair.x + sign * along.dx, h = 4 + sign * along.dy, b = 23 + sign * along.dz;
                put(a - face.dx, h - face.dy, b - face.dz, ROCK, UP);
                put(a, h, b, LEVER, face);
            }
        }
        // Adjacent floor and ceiling contacts cannot touch each other along the same edge.
        put(21, 8, 22, ROCK, UP);
        put(21, 7, 22, LEVER, DOWN);
        put(22, 6, 22, ROCK, UP);
        put(22, 7, 22, WIRE, UP);
        put(23, 6, 22, ROCK, UP);
        put(23, 7, 22, LEVER, UP);
        put(25, 5, 25, WIRE, UP); // An old unsupported run, before and after gaining a backing.
        put(24, 4, 25, ROCK, UP);
        put(24, 5, 25, LEVER, UP);
        put(25, 7, 22, "Signals_Observer", DOWN);
        put(25, 6, 22, ROCK, UP);
        // Turn a powered lead in place without replacing its component or firing a placement event.
        put(3, 7, 25, ROCK, UP);
        put(4, 7, 25, ROCK, UP);
        put(4, 9, 25, ROCK, UP);
        put(3, 8, 25, LEVER, UP);
        put(4, 8, 25, WIRE, UP);
    }

    private void rotateLead(Direction normal) {
        int a = x + 4, b = y + 8, c = z + 25;
        var ref = Blocks.sectionRef(world, a, b, c);
        var section = Blocks.section(world, a, b, c);
        var type = Blocks.type(world, a, b, c);
        int flags = SetBlockSettings.NO_UPDATE_STATE | SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK;
        test.expect(ref != null && section != null && type != null
            && BlockOperations.setBlock(world.getChunkStore(), ref, a, b, c, section.get(a, b, c), type,
                Blocks.rotationFacing(normal), FillerBlockUtil.NO_FILLER, flags), "turn a wire in place to " + normal);
    }

    private void record(int rx, int before, int after) {
        for (int i = 0; i < pairs.size(); i++) {
            Pair p = pairs.get(i);
            if (rx == x + p.x) {
                int peer = x + pairs.get((i + 1) % pairs.size()).x;
                p.events.add(new Change(before, after,
                    SignalInputs.level(world, rx, y + 4, z + 23, p.axis),
                    SignalInputs.level(world, rx, y + 4, z + 23, p.axis.opposite()),
                    SignalInputs.level(world, peer, y + 4, z + 23)));
            }
        }
    }

    private void expect(Change value) {
        for (Pair p : pairs) {
            test.expect(p.events.equals(List.of(value)),
                "one committed signal on " + p.axis + " and its opposite, expected " + value + " got " + p.events);
            p.events.clear();
        }
    }

    private void flip(int sign) {
        for (Pair p : pairs) {
            test.expect(LeverInteraction.use(world, x + p.x + sign * p.axis.dx, y + 4 + sign * p.axis.dy,
                z + 23 + sign * p.axis.dz), "toggle a signal across " + p.axis);
        }
    }

    private void use(int i, int h, int j) {
        test.expect(LeverInteraction.use(world, x + i, y + h, z + j), "operate a supported switch " + i + "," + j);
    }

    private void activate() {
        expect(new Change(0, 0, 0, 0, 0));
        flip(1);
        use(3, 8, 25);
        use(21, 7, 22);
        use(24, 5, 25);
        Piece post = sensors.get(POST);
        int px = x + post.x, py = y + post.y + 1, pz = z + post.z;
        test.expect("start".equals(SensorInteraction.select(world, SPOOL, BlockPos.pack(px, py, pz)))
            && "linked".equals(SensorInteraction.select(world, SPOOL, BlockPos.pack(px, py, pz + 3))),
            "link two supported wire posts");
        // A new valid floor must keep both ends, their saved link and the weights on the plates.
        put(post.x, post.y, post.z + 3, "Soil_Dirt", UP);
        for (String id : List.of(LIGHT, HEAVY)) {
            Piece p = sensors.get(id);
            long plate = BlockPos.pack(x + p.x, y + p.y + 1, z + p.z);
            for (int press = 0; press < 4; press++) SensorInteraction.configure(world, plate, null, false); // Every item.
            DroppedItems.drop(world, x + p.x + .5, y + p.y + 1.25, z + p.z + .5, new ItemStack(ROCK, id.equals(LIGHT) ? 7 : 11));
        }
        for (Piece piece : pieces) {
            Direction d = piece.normal;
            int i = x + piece.x + d.dx, h = y + piece.y + d.dy, j = z + piece.z + d.dz;
            var base = Blocks.withoutState(Blocks.type(world, i, h, j));
            test.expect(base != null && piece.item.equals(base.getId()), "supported " + piece.item + " on " + d);
            if (piece.item.equals("Signals_Button") || piece.item.equals("Signals_Wooden_Button")) {
                use(i - x, h - y, j - z);
            }
            if (SignalPlacement.turn(world, i, h, j)) {
                test.expect(Direction.of(Blocks.rotate(Blocks.rotation(world, i, h, j), 0, 1, 0)) == d,
                    "turning " + piece.item + " preserves the backing on " + d);
            }
        }
    }

    private void reverse() {
        expect(new Change(0, 15, 15, 0, 15));
        test.expect(network.strength(x + 4, y + 8, z + 25) == 15, "floor lead is live before rotation");
        rotateLead(DOWN);
        flip(1);
        flip(-1);
        test.expect(network.strength(x + 22, y + 7, z + 22) == 0, "ceiling switch cannot feed a floor run beside it");
        test.expect(network.strength(x + 25, y + 5, z + 25) == 15, "a legacy free run still carries its signal");
        put(25, 4, 25, ROCK, UP);
        use(23, 7, 22);
        put(25, 6, 22, "air", UP);
    }

    private void share() {
        expect(new Change(15, 15, 0, 15, 15));
        test.expect(network.strength(x + 4, y + 8, z + 25) == 0, "turning the lead to the ceiling disconnects it");
        rotateLead(UP);
        flip(1);
        test.expect(network.strength(x + 22, y + 7, z + 22) == 15, "a floor switch drives the matching floor lead");
        var watcher = Blocks.withoutState(Blocks.type(world, x + 25, y + 7, z + 22));
        test.expect(watcher != null && watcher.getId().equals("Signals_Observer"), "an observer survives its target's removal");
        put(25, 4, 25, "air", UP);
    }

    private void detach() {
        expect(new Change(15, 15, 15, 15, 15));
        test.expect(network.strength(x + 4, y + 8, z + 25) == 15, "returning it to the floor restores the connection");
        flip(1);
        flip(-1);
        test.expect(Blocks.isClear(Blocks.type(world, x + 25, y + 5, z + 25)),
            "a formerly free run detaches once its new backing is lost");
        Piece post = sensors.get(POST);
        var held = SignalSensor.at(world, x + post.x, y + post.y + 1, z + post.z + 3);
        test.expect(held != null && held.connections() == 1, "a solid floor replacement preserves the wire link");
        for (String id : List.of(LIGHT, HEAVY)) {
            Piece p = sensors.get(id);
            int actual = network.strength(x + p.x, y + p.y + 1, z + p.z);
            test.expect(actual == (id.equals(LIGHT) ? 7 : 2), "supported " + id + " stays held, got " + actual);
        }
        drops();
        for (Piece p : pieces) {
            put(p.x, p.y, p.z, "air", UP);
        }
    }

    private void refund() {
        expect(new Change(15, 0, 0, 0, 0));
        Map<String, Integer> due = new HashMap<>();
        for (Piece p : pieces) {
            Direction d = p.normal;
            due.merge(p.item, 1, Integer::sum);
            test.expect(Blocks.isClear(Blocks.type(world, x + p.x + d.dx, y + p.y + d.dy, z + p.z + d.dz)),
                "detached " + p.item + " from " + d);
        }
        var actual = drops();
        Piece post = sensors.get(POST);
        var held = SignalSensor.at(world, x + post.x, y + post.y + 1, z + post.z + 3);
        test.expect(held != null && held.connections() == 0, "a detached post releases its link on the supported end");
        for (String id : List.of(LIGHT, HEAVY)) {
            Piece p = sensors.get(id);
            test.expect(network.strength(x + p.x, y + p.y + 1, z + p.z) == 0, "detached " + id + " clears held weight");
        }
        test.expect(due.equals(actual), "exact supported wire and plate refunds for " + pieces.size() + " pieces"
            + (due.equals(actual) ? "" : " got " + actual));
        replaceReceivers();
        flip(-1);
    }

    private void replaceReceivers() {
        for (Pair p : pairs) {
            put(p.x, 4, 23, "air", UP);
            put(p.x, 4, 23, RECEIVER, UP);
        }
    }

    private void restored() {
        expect(new Change(0, 15, 0, 15, 15));
        test.expect(drops().isEmpty(), "no repeat refunds after timer expiry or receiver replacement");
        replaceReceivers();
    }

    private void replacedWhileLive() {
        // A real replacement must not restore the old owner's high, even at the same address.
        expect(new Change(0, 15, 0, 15, 15));
        flip(-1);
    }

    private void finish() {
        expect(new Change(15, 0, 0, 0, 0));
        active.clear();
        clear();
        drops();
    }

    private Map<String, Integer> drops() {
        var bag = new SimpleItemContainer((short) 96);
        DroppedItems.collect(world, new Vector3d(x, y - 1, z), new Vector3d(x + 27.9, y + 12, z + 27.9),
            ContainerPort.of(bag));
        Map<String, Integer> totals = new HashMap<>();
        for (short i = 0; i < bag.getCapacity(); i++) {
            ItemStack stack = bag.getItemStack(i);
            if (!ItemStack.isEmpty(stack) && stack.getItemId().startsWith("Signals_")) {
                totals.merge(stack.getItemId(), stack.getQuantity(), Integer::sum);
            }
        }
        return totals;
    }
}
