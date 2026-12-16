package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventItemMerging;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import com.hytaleinfinite.signals.SurfacePlacement;
import com.hytaleinfinite.signals.SurfaceWires;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Run the same wires around a block, up a wall and back down a stepped path. Count real refunds. */
final class SurfaceWireTests {
    private static final String ROCK = "Rock_Stone";
    private static final String SOURCE = "Signals_Constant";
    private static final String DISPLAY = "Signals_Display";
    private final SelfTest test;
    private final World world;
    private final SignalNetwork network;
    private final ItemPort stock = ContainerPort.of(new SimpleItemContainer((short) 4));
    private Map<Vector3d, UUID> bendIds = Map.of();
    private final int x;
    private final int y;
    private final int z;

    SurfaceWireTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.network = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(114, this::clear);
        test.step(122, this::build);
        test.step(131, this::fit);
        test.step(156, this::powered);
        test.step(169, this::interrupted);
        test.step(182, this::reverse);
        test.step(195, this::bridge);
        test.step(208, this::separate);
        test.step(221, this::cut);
        test.step(234, this::finish);
        test.step(245, () -> {
            collect();
            strips(0, false);
            checkCaps(new HashMap<>(), false);
        });
        return 246;
    }

    private void put(int i, int h, int j, String id) {
        test.place(x + i, y + h, z + j, id, UP);
    }

    private void backing(int i, int h, int j, Direction side) {
        put(i + side.dx, h + side.dy, j + side.dz, ROCK);
    }

    private void wire(int i, int h, int j, Direction side) {
        backing(i, h, j, side);
        test.place(x + i, y + h, z + j, SurfaceWires.ITEM, side.opposite());
    }

    private void clear() {
        for (int h = 8; h >= 0; h--) {
            for (int i = 0; i <= 27; i++) {
                for (int j = 0; j <= 27; j++) {
                    var block = Blocks.type(world, x + i, y + h, z + j);
                    if (block != null && !BlockType.EMPTY_KEY.equals(block.getId())) {
                        Blocks.place(world, x + i, y + h, z + j, "air", UP);
                    }
                }
            }
        }
    }

    private void build() {
        collect();
        // Catch the pieces that fall when the backing is removed.
        for (int i = 1; i <= 24; i++) {
            for (int j = 1; j <= 13; j++) {
                put(i, 0, j, ROCK);
            }
        }
        put(2, 3, 2, SOURCE);
        for (int i = 3; i <= 5; i++) {
            wire(i, 3, 2, DOWN);
        }
        backing(5, 3, 2, NORTH);
        wire(5, 4, 2, NORTH);
        wire(5, 5, 2, NORTH);
        backing(5, 5, 2, UP);
        wire(6, 5, 2, UP);
        backing(7, 5, 2, UP);
        test.place(x + 7, y + 5, z + 2, "Signals_Wire", DOWN);
        put(8, 5, 2, DISPLAY);

        wraps();
        // The three outer pieces rest on one cube.
        put(3, 5, 7, SOURCE);
        wire(4, 5, 7, DOWN);
        test.place(x + 5, y + 4, z + 7, SurfaceWires.ITEM, EAST);
        test.place(x + 4, y + 3, z + 7, SurfaceWires.ITEM, DOWN);
        put(4, 3, 8, DISPLAY);

        put(3, 4, 11, SOURCE);
        for (int i = 4; i <= 7; i++) {
            wire(i, 4, 11, DOWN);
            if (i > 4) {
                backing(i, 4, 11, UP);
            }
        }
        wire(8, 4, 11, UP);
        backing(6, 4, 11, NORTH);
        // Both readers face north. Their mounts determine which of the parallel lines each sees.
        reader(5, UP);
        reader(7, DOWN);
        backing(5, 4, 12, UP);
        backing(7, 4, 12, DOWN);
        backing(7, 4, 12, UP);

        put(16, 3, 14, SOURCE);
        wire(16, 3, 13, DOWN);
        wire(16, 3, 12, DOWN);
        backing(16, 3, 12, NORTH);
        wire(16, 4, 12, NORTH);
        put(16, 5, 12, DISPLAY);

        put(1, 2, 16, SOURCE);
        wire(2, 2, 16, DOWN);
        wire(3, 3, 16, DOWN);
        wire(4, 3, 16, DOWN);
        wire(5, 2, 16, DOWN);
        put(6, 2, 16, DISPLAY);

        for (Direction side : ALL) {
            int i = 3 + 4 * side.ordinal();
            Direction along = side.axis() == SOUTH.axis() ? EAST : SOUTH;
            put(i - along.dx, 4, 21 - along.dz, SOURCE);
            wire(i, 4, 21, side);
            put(i + along.dx, 4, 21 + along.dz, DISPLAY);
            backing(16, 5, 5, side);
        }
        put(16, 5, 5, SurfaceWires.ITEM);
        // Equal supplies should agree even when built in the reverse order.
        for (int i : new int[]{3, 15}) {
            int sign = i == 3 ? 1 : -1;
            put(i - 2 * sign, 3, 25, SOURCE);
            for (int n = -1; n <= 1; n++) {
                wire(i + sign * n, 3, 25, DOWN);
            }
            put(i + 2 * sign, 3, 25, SOURCE);
        }
    }

    private void reader(int i, Direction normal) {
        backing(i, 4, 10, normal.opposite());
        test.expect(Blocks.place(world, x + i, y + 4, z + 10, "Signals_Repeater",
            SignalPlacement.mounted(normal, 0, 0, -1)), "mount a " + normal + " reader");
        put(i, 4, 9, DISPLAY);
    }

    private static BlockHit hit(Direction d) {
        return new BlockHit(d.opposite(), .47 * d.dx, .47 * d.dy, .47 * d.dz);
    }

    private void wrench(int i, int h, int j, Direction d, boolean remove, ItemPort inventory, String expected) {
        String result = SurfaceWires.adjust(world, x + i, y + h, z + j, hit(d), remove, inventory, false);
        test.expect(expected.equals(result), "surface wrench " + d + " expected " + expected + ", got " + result);
    }

    private void add(int i, int h, int j, Direction d) {
        wrench(i, h, j, d, false, stock, "add");
    }

    private void fit() {
        wrench(5, 3, 2, NORTH, false, stock, "need");
        wrench(5, 3, 2, DOWN, true, stock, "last");
        test.expect(stock.insert(new ItemStack(SurfaceWires.ITEM, 21), false) == 21, "stock the wire bag");
        add(5, 3, 2, NORTH);
        add(5, 5, 2, UP);
        add(16, 3, 12, NORTH);
        for (int i = 5; i <= 7; i++) {
            add(i, 4, 11, UP);
        }
        for (Direction side : ALL) {
            if (side != DOWN) {
                add(16, 5, 5, side);
            }
        }
        wrench(16, 5, 5, SOUTH, false, stock, "support");
        test.expect(count(stock) == 10, "eleven extra pieces cost exactly eleven wires");
    }

    private void powered() {
        level(5, 3, 2, DOWN, 13);
        level(5, 3, 2, NORTH, 13);
        level(5, 4, 2, NORTH, 12);
        level(5, 5, 2, NORTH, 11);
        level(5, 5, 2, UP, 11);
        level(6, 5, 2, UP, 10);
        input(8, 5, 2, 9);
        state(5, 3, 2, "P5");
        test.expect(test.animationRate(x + 5, y + 3, z + 2) == 1, "inside bend carries a running pulse");
        level(5, 4, 7, WEST, 14);
        test.expect(test.animationRate(x + 4, y + 5, z + 7) == 1 && test.animationRate(x + 5, y + 4, z + 7) == 1,
            "both strips carry the pulse into the shared outer edge");
        bends(false, Supply.TOP);
        input(4, 3, 8, 13);
        level(6, 4, 11, DOWN, 13);
        level(6, 4, 11, UP, 0);
        state(6, 4, 11, "P3_1");
        input(5, 4, 9, 15);
        input(7, 4, 9, 0);
        var probe = Inspector.inspect(world, x + 6, y + 4, z + 11);
        test.expect(probe.contains("Wire against down · 13 / 15") && probe.contains("Wire against up · 0 / 15"),
            "probe identifies both lines and their individual strengths");
        for (Direction d : new Direction[]{UP, DOWN}) {
            test.expect(SurfacePlacement.extension(world, new Vector3i(x + 7, y + 4, z + 11),
                new Vector3i(x + 7, y + 4, z + 12), hit(d)) == d, "placement follows the touched " + d + " wire");
        }
        input(16, 5, 12, 13);
        state(16, 3, 12, "P5_3");
        input(6, 2, 16, 12);
        state(3, 3, 16, "L1_45");
        strips(2, true);
        for (Direction side : ALL) {
            int i = 3 + 4 * side.ordinal();
            Direction along = side.axis() == SOUTH.axis() ? EAST : SOUTH;
            level(i, 4, 21, side, 15);
            input(i + along.dx, 4, 21 + along.dz, 15);
            test.expect(installed(i, 4, 21) == 1 << side.ordinal()
                && test.animationRate(x + i, y + 4, z + 21) == 1, "mounted live trace on " + side);
        }
        for (int i : new int[]{3, 15}) {
            state(i, 3, 25, "L1_72");
            level(i, 3, 25, DOWN, 14);
        }
        state(16, 5, 5, "D63");
        var parts = SurfaceWires.at(world, x + 16, y + 5, z + 5);
        if (parts != null) {
            var data = SurfaceWires.CODEC.encode(parts, new ExtraInfo());
            var loaded = SurfaceWires.CODEC.decode(data, new ExtraInfo());
            test.expect(loaded.faces() == 63 && parts.clone().faces() == 63, "all six mounts survive save and copy");
        }
        test.expect(collect() == 0, "intact wires do not scatter items");
        put(5, 4, 1, "air");
        put(16, 3, 14, "air");
        put(5, 5, 7, ROCK);
        // Occupy one edge of each wrapped block and light its other eleven.
        put(12, 6, 5, SOURCE);
        put(23, 6, 5, SOURCE);
        put(9, 4, 11, SOURCE);
        put(2, 3, 16, ROCK);
    }

    private void interrupted() {
        input(8, 5, 2, 0);
        input(16, 5, 12, 0);
        state(16, 3, 12, "D5_3");
        level(5, 3, 2, NORTH, 13);
        input(4, 3, 8, 0);
        bends(true, Supply.TOP);
        input(6, 2, 16, 0);
        strips(1, false);
        state(6, 4, 11, "P3");
        input(5, 4, 9, 15);
        input(7, 4, 9, 15);
        level(7, 4, 11, UP, 14);
        level(7, 4, 11, DOWN, 12);
        test.expect(collect() == 1, "one loose wall trace falls once");
        wire(5, 4, 2, NORTH);
        put(5, 5, 7, "air");
        put(12, 6, 5, "air");
        put(23, 6, 5, "air");
        put(3, 4, 11, "air");
        put(2, 3, 16, "air");
        put(1, 2, 16, DISPLAY);
        put(6, 2, 16, SOURCE);
    }

    private void reverse() {
        input(8, 5, 2, 9);
        input(4, 3, 8, 13);
        input(1, 2, 16, 12);
        bends(false, Supply.TOP);
        for (Run run : RUNS) {
            put(run.source, 5, run.row, "air");
        }
        state(3, 3, 16, "L1_63");
        strips(2, true);
        state(6, 4, 11, "P3_2");
        level(4, 4, 11, DOWN, 0);
        input(5, 4, 9, 0);
        input(7, 4, 9, 15);
        add(6, 4, 11, NORTH);
    }

    private void bridge() {
        bends(false, Supply.OFF);
        for (Run run : RUNS) {
            put(run.edge, 3, run.row - 1, SOURCE);
        }
        state(6, 4, 11, "P7");
        input(5, 4, 9, 15);
        input(7, 4, 9, 15);
        level(6, 4, 11, NORTH, 13);
        level(4, 4, 11, DOWN, 11);
        var full = ContainerPort.of(new SimpleItemContainer((short) 1));
        full.insert(new ItemStack(ROCK, 1), false);
        wrench(6, 4, 11, NORTH, true, full, "full");
        test.expect(installed(6, 4, 11) == 7 && count(stock) == 9, "no change when a refund will not fit");
        wrench(6, 4, 11, NORTH, true, stock, "peel");
        test.expect(count(stock) == 10, "peeling returns one wire");
        put(5, 3, 11, "air");
    }

    private void separate() {
        bends(false, Supply.BOTTOM);
        for (Run run : RUNS) {
            put(run.edge + 1, 4, run.row, "air");
        }
        level(4, 4, 11, DOWN, 0);
        state(6, 4, 11, "P3_2");
        level(5, 4, 11, UP, 12);
        input(5, 4, 9, 0);
        input(7, 4, 9, 15);
        test.expect(SurfacePlacement.extension(world, new Vector3i(x + 5, y + 4, z + 11),
            new Vector3i(x + 5, y + 4, z + 12), hit(UP)) == UP, "extend ceiling after original mount is gone");
        test.expect(installed(5, 4, 11) == 2 && collect() == 1, "ceiling survives loss of the original floor");
        for (Direction side : new Direction[]{DOWN, NORTH, WEST}) {
            put(16 + side.dx, 5 + side.dy, 5 + side.dz, "air");
        }
    }

    private void cut() {
        bends(false, Supply.GAP);
        state(16, 5, 5, "D42");
        test.expect(collect() == 3, "three simultaneous support failures return exactly three items");
        for (Direction side : new Direction[]{UP, SOUTH, EAST}) {
            put(16 + side.dx, 5 + side.dy, 5 + side.dz, "air");
        }
    }

    private void finish() {
        test.expect(installed(16, 5, 5) == 0 && Blocks.isClear(Blocks.type(world, x + 16, y + 5, z + 5))
            && collect() == 3, "remaining mounts clear the block and drop once");
        clear();
    }

    private int installed(int i, int h, int j) {
        return SurfaceWires.installed(world, x + i, y + h, z + j);
    }

    private void state(int i, int h, int j, String expected) {
        String actual = Blocks.state(world, x + i, y + h, z + j);
        test.expect(expected.equals(actual), "surface appearance " + expected + ", got " + actual);
    }

    private void input(int i, int h, int j, int expected) {
        int got = SignalInputs.level(world, x + i, y + h, z + j);
        test.expect(got == expected, "display at " + i + "/" + h + "/" + j + " expected " + expected + ", got " + got);
    }

    private void level(int i, int h, int j, Direction side, int expected) {
        int got = network.surfaceLevel(x + i, y + h, z + j, side);
        test.expect(got == expected, "surface " + i + "/" + h + "/" + j + " on " + side
            + " expected " + expected + ", got " + got);
    }

    private static int count(ItemPort bag) {
        ItemStack stack = bag.extract(64, s -> SurfaceWires.ITEM.equals(s.getItemId()), true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }

    private int collect() {
        var drops = ContainerPort.of(new SimpleItemContainer((short) 32));
        DroppedItems.collect(world, new Vector3d(x, y - 1, z), new Vector3d(x + 27, y + 9, z + 27), drops);
        return count(drops);
    }

    /** The three runs reach an outside turn at 13, 10 and 5. The last transitions to Surface Wire. */
    private record Run(int source, int edge, int row, boolean mixed) {}
    private static final Run[] RUNS = {new Run(19, 22, 10, false), new Run(12, 18, 15, false), new Run(8, 19, 18, true)};
    private enum Supply { TOP, OFF, BOTTOM, GAP }

    private void wraps() {
        // Each cube has six physical wires and twelve separate square joins.
        for (int i : new int[]{11, 22}) {
            put(i, 5, 5, ROCK);
            String item = i == 11 ? SurfaceWires.WIRE : SurfaceWires.ITEM;
            for (Direction normal : ALL) {
                test.place(x + i + normal.dx, y + 5 + normal.dy, z + 5 + normal.dz, item, normal);
            }
        }
        for (Run run : RUNS) {
            put(run.source, 5, run.row, SOURCE);
            for (int i = run.source + 1; i <= run.edge; i++) {
                put(i, 4, run.row, ROCK);
                put(i, 5, run.row, "Signals_Wire");
            }
            test.place(x + run.edge + 1, y + 4, z + run.row, "Signals_Wire", EAST);
            test.place(x + run.edge, y + 3, z + run.row, run.mixed ? SurfaceWires.ITEM : "Signals_Wire", DOWN);
        }
    }

    /** The two faces meet just outside the cube. Its eight corners and the entire inside stay clear. */
    private static void edge(Map<Vector3d, String> wanted, int i, int h, int j,
                             Direction a, Direction b, String color) {
        String width = a.dx == 0 && b.dx == 0 ? "X" : a.dy == 0 && b.dy == 0 ? "Y" : "Z";
        Vector3d at = new Vector3d(i + .5, h + .5, j + .5)
            .add((a.dx + b.dx) * .53125, (a.dy + b.dy) * .53125, (a.dz + b.dz) * .53125);
        wanted.put(at, "Signals_Surface_Bend_" + width + "_" + color);
    }

    private void bends(boolean blocked, Supply supply) {
        var wanted = new HashMap<Vector3d, String>();
        if (!blocked) {
            edge(wanted, 4, 4, 7, UP, EAST, "");
        }
        edge(wanted, 4, 4, 7, DOWN, EAST, blocked ? "Off" : "");
        for (Direction a : ALL) {
            int expected = blocked ? (a == EAST || a == UP ? 15 : 14) : 0;
            int level = network.strength(x + 11 + a.dx, y + 5 + a.dy, z + 5 + a.dz);
            test.expect(level == expected, "ordinary wire around the " + a + " face expected " + expected + ", got " + level);
            for (Direction b : ALL) {
                if (a.axis() >= b.axis() || blocked && a == EAST && b == UP) {
                    continue;
                }
                edge(wanted, 11, 5, 5, a, b, blocked ? "" : "Off");
                edge(wanted, 22, 5, 5, a, b, blocked ? "" : "Off");
            }
        }
        for (Run run : RUNS) {
            int strength = network.strength(x + run.edge, y + 5, z + run.row);
            int target = switch (supply) {
                case TOP -> 16 - (run.edge - run.source);
                case BOTTOM -> 13;
                case OFF, GAP -> 0;
            };
            test.expect(strength == target, "outer wire row " + run.row + " expected " + target + ", got " + strength);
            if (supply == Supply.GAP) {
                continue;
            }
            String band = target == 0 ? "Off" : target <= 5 ? "Low_" : target <= 10 ? "Warm_" : "";
            edge(wanted, run.edge, 4, run.row, UP, EAST, band);
            edge(wanted, run.edge, 4, run.row, DOWN, EAST, run.mixed && target > 0 ? "" : band);
        }
        checkCaps(wanted, !blocked && supply == Supply.TOP);
    }

    /** Inspect real item entities, independently of the wire system's records of which ones exist. */
    private void checkCaps(Map<Vector3d, String> wanted, boolean allPhases) {
        var found = new HashMap<Vector3d, UUID>();
        var shades = new HashSet<String>();
        Query<EntityStore> query = Query.and(ItemComponent.getComponentType(), TransformComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var item = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack();
                if (item == null || !item.getItemId().startsWith("Signals_Surface_Bend_")) {
                    continue;
                }
                var at = new Vector3d(chunk.getComponent(i, TransformComponent.getComponentType()).getPosition()).sub(x, y, z);
                if (at.x < 0 || at.x > 27 || at.y < 0 || at.y > 8 || at.z < 0 || at.z > 27) {
                    continue;
                }
                String expected = wanted.remove(at);
                String name = item.getItemId();
                if (expected == null) {
                    test.expect(false, "extra or misplaced outside bend " + name + " at " + at);
                    continue;
                }
                String shade = name.substring(name.lastIndexOf('_') + 1);
                boolean lit = shade.equals("Base") || shade.equals("On") || shade.equals("Crest");
                test.expect(expected.endsWith("_Off") ? name.equals(expected) : lit && name.equals(expected + shade),
                    "bend at " + at + " expected " + expected + ", got " + name);
                if (lit) {
                    shades.add(shade);
                }
                var type = chunk.getArchetype();
                var scale = chunk.getComponent(i, EntityScaleComponent.getComponentType());
                test.expect(scale != null && scale.getScale() == 2 && item.getOverrideDroppedItemAnimation()
                    && type.contains(PreventPickup.getComponentType()) && type.contains(PreventItemMerging.getComponentType())
                    && type.contains(Intangible.getComponentType()) && type.contains(EntityStore.REGISTRY.getNonSerializedComponentType()),
                    "bend at " + at + " fills one square edge and is display-only");
                var id = chunk.getComponent(i, UUIDComponent.getComponentType()).getUuid();
                test.expect(!bendIds.containsKey(at) || id.equals(bendIds.get(at)), "bend keeps its entity at " + at);
                found.put(at, id);
            }
        });
        bendIds = found;
        test.expect(wanted.isEmpty(), "missing outside bends " + wanted);
        if (allPhases) {
            // The six phases are present simultaneously, independent of elapsed time or world speed.
            test.expect(shades.size() == 3, "the red crest moves across the square joins, saw " + shades);
        }
    }

    private void strips(int expected, boolean lit) {
        int[] total = {0};
        Query<EntityStore> query = Query.and(ItemComponent.getComponentType(), PreventPickup.getComponentType(),
            TransformComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(query, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var at = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                if (at.x < x || at.x > x + 27 || at.y < y || at.y > y + 8 || at.z < z || at.z > z + 27) {
                    continue;
                }
                var item = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack();
                if (item == null || !item.getItemId().startsWith("Signals_Surface_Rise_")) {
                    continue;
                }
                total[0]++;
                String id = "Signals_Surface_Rise_Y_X_" + (lit ? "On" : "Off");
                test.expect(id.equals(item.getItemId()) && Math.abs(at.y - y - 2.5625) < .001
                    && Math.abs(at.z - z - 16.5) < .001 && Math.abs(Math.abs(at.x - x - 4) - 1.03125) < .001,
                    "step strip is centred and lit with its tread");
            }
        });
        test.expect(total[0] == expected, "expected " + expected + " step strips, got " + total[0]);
    }
}
