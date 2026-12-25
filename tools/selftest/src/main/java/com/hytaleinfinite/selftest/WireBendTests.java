package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SignalPlacement;
import com.hytaleinfinite.signals.SurfacePlacement;
import com.hytaleinfinite.signals.SurfaceUse;
import com.hytaleinfinite.signals.SurfaceWires;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.signals.SurfaceWires.ITEM;
import static com.hytaleinfinite.signals.SurfaceWires.WIRE;

/** Wire a floor straight into a wall. Two paid pieces meet inside one cell and cost one signal step. */
final class WireBendTests {
    private static final String STONE = "Rock_Stone";
    private static final String LEVER = "Signals_Lever";
    private static final String DISPLAY = "Signals_Display";
    private final SelfTest test;
    private final World world;
    private final SignalNetwork network;
    private final int x, y, z;
    private final List<Bend> bends = new ArrayList<>();

    private record Bend(Vector3i cell, Direction wall, Direction first, String floorItem, String wallItem, ItemPort bag) {
        Direction other(Direction side) { return side == DOWN ? wall : DOWN; }
        String item(Direction side) { return side == DOWN ? floorItem : wallItem; }
        Vector3i along(Direction side, int n) { return offset(cell, other(side).opposite(), n); }
        Vector3i end(Direction side) { return along(side, side == DOWN ? 4 : 3); }
        String label() { return "bend at " + cell + " from " + first + " to " + other(first); }
    }

    WireBendTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.network = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
        // Both installation orders for each pair of materials, with the wall in all four directions.
        for (Direction wall : List.of(NORTH, SOUTH, WEST, EAST)) {
            for (int pair = 0; pair < 4; pair++) {
                int i = wall.dx == 0 ? 9 + 4 * pair : 15 + 12 * wall.dx;
                int j = wall.dz == 0 ? 9 + 4 * pair : 15 + 12 * wall.dz;
                Direction first = (wall.sign() > 0) == (pair % 2 == 0) ? wall : DOWN;
                bends.add(new Bend(new Vector3i(x + i, y + 2, z + j), wall, first,
                    (pair & 1) == 0 ? ITEM : WIRE, (pair & 2) == 0 ? ITEM : WIRE, bag(2)));
            }
        }
    }

    int schedule() {
        test.step(13, this::clear);
        test.step(20, this::build);
        test.step(30, this::join);
        test.step(40, this::forward);
        test.step(50, this::reload);
        test.step(60, this::reverse);
        test.step(70, this::restore);
        test.step(80, this::detach);
        test.step(90, this::recover);
        test.step(100, this::breakBends);
        test.step(108, this::finish);
        test.step(115, () -> collect(bag(16)));
        return 116;
    }

    private static Vector3i offset(Vector3i at, Direction d, int n) {
        return new Vector3i(at).add(n * d.dx, n * d.dy, n * d.dz);
    }

    private static int bit(Direction side) { return 1 << side.ordinal(); }

    private static ItemPort bag(int size) { return ContainerPort.of(new SimpleItemContainer((short) size)); }

    private static int count(ItemPort stock, String id) {
        var stack = stock.extract(64, s -> id.equals(s.getItemId()), true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }

    private void put(Vector3i at, String id, Direction normal) {
        test.place(at.x, at.y, at.z, id, normal);
    }

    private void clear() {
        for (int h = y + 5; h >= y; h--) {
            for (int i = x + 1; i <= x + 29; i++) {
                for (int j = z + 1; j <= z + 29; j++) {
                    if (!Blocks.isClear(Blocks.type(world, i, h, j))) {
                        Blocks.place(world, i, h, j, "air", UP);
                    }
                }
            }
        }
    }

    private int collect(ItemPort stock) {
        return DroppedItems.collect(world, new Vector3d(x, y, z), new Vector3d(x + 31, y + 9, z + 31), stock);
    }

    private int collect(Vector3i p, ItemPort stock) {
        return DroppedItems.collect(world, new Vector3d(p).sub(1.5, 2, 1.5), new Vector3d(p).add(2.5, 4, 2.5), stock);
    }

    private void build() {
        collect(bag(16));
        for (Bend b : bends) {
            put(offset(b.cell, DOWN, 2), STONE, UP); // Catch a refund when the floor block itself goes.
            for (Direction side : List.of(DOWN, b.wall)) {
                int length = side == DOWN ? 4 : 3;
                for (int n = 0; n <= length; n++) {
                    Vector3i p = b.along(side, n);
                    put(offset(p, side, 1), STONE, UP);
                    if (n > 0 && n < length) {
                        put(p, side == DOWN ? WIRE : ITEM, side.opposite());
                    }
                }
            }
            put(b.cell, b.item(b.first), b.first.opposite());
            supply(b, b.first);
        }
    }

    private void supply(Bend b, Direction from) {
        put(b.end(b.other(from)), DISPLAY, UP);
        put(b.end(from), LEVER, from.opposite());
        toggle(b, from);
    }

    private void toggle(Bend b, Direction side) {
        Vector3i lever = b.end(side);
        test.expect(LeverInteraction.use(world, lever.x, lever.y, lever.z), b.label() + " switch on " + side);
    }

    /** Aim inside the central six texels, even when the end we need has no drawn arm yet. */
    private BlockHit aim(Vector3i p, Direction plane, Direction edge) {
        var eye = new Vector3d(p).add(.5, .5, .5).sub(2 * plane.dx, 2 * plane.dy, 2 * plane.dz)
            .add(.07 * edge.dx, .07 * edge.dy, .07 * edge.dz);
        var hit = BlockHit.of(world, p, eye, new Vector3d(plane.dx, plane.dy, plane.dz));
        test.expect(hit.face() == plane.opposite() && hit.x() * plane.dx + hit.y() * plane.dy + hit.z() * plane.dz > .3,
            "contact the actual strip against " + plane + " in " + p);
        return hit;
    }

    private void join() {
        choices();
        for (Bend b : bends) {
            single(b, b.first);
            flow(b, b.first, b.first, true);
            Direction next = b.other(b.first);
            String held = b.item(next);
            String other = ITEM.equals(held) ? WIRE : ITEM;
            var hit = aim(b.cell, b.first, next);
            b.bag.insert(new ItemStack(other, 1), false);
            String empty = SurfacePlacement.fit(world, b.cell, hit, held, b.bag, false);
            test.expect("need".equals(empty) && fitted(b.cell) == bit(b.first) && count(b.bag, other) == 1,
                b.label() + " cannot substitute the other wire for an empty hand, got " + empty);
            b.bag.insert(new ItemStack(held, 2), false);
            String result = SurfacePlacement.fit(world, b.cell, hit, held, b.bag, false);
            String again = SurfacePlacement.against(world, b.cell, next, held, b.bag, false);
            test.expect("add".equals(result) && "support".equals(again) && count(b.bag, held) == 1
                    && count(b.bag, other) == 1 && fitted(b.cell) == (bit(DOWN) | bit(b.wall)),
                b.label() + " costs one " + held + " including a repeated click, got " + result + "/" + again);
        }
    }

    private int fitted(Vector3i p) { return SurfaceWires.fitted(world, p.x, p.y, p.z); }

    private void choices() {
        var p = new Vector3i(x + 15, y + 2, z + 15);
        for (Direction side : List.of(DOWN, NORTH, EAST)) {
            put(offset(p, side, 1), STONE, UP);
        }
        put(p, ITEM, UP);
        var items = new SimpleItemContainer((short) 1);
        var paid = ContainerPort.of(items);
        paid.insert(new ItemStack(WIRE, 2), false);
        var centre = aim(p, DOWN, DOWN);
        var north = aim(p, DOWN, NORTH);
        String tie = SurfacePlacement.fit(world, p, centre, WIRE, paid, false);
        String bare = SurfacePlacement.against(world, p, SOUTH, WIRE, paid, false);
        String wrong = SurfacePlacement.fit(world, p, north, STONE, paid, false);
        test.expect("support".equals(tie) && "support".equals(bare) && "missing".equals(wrong)
                && fitted(p) == bit(DOWN) && count(paid, WIRE) == 2,
            "ambiguous, unsupported and unrelated clicks leave both choices alone, got " + tie + "/" + bare + "/" + wrong);
        String pick = SurfacePlacement.fit(world, p, north, WIRE, paid, true);
        String repeat = SurfacePlacement.fit(world, p, north, WIRE, paid, false);
        test.expect("add".equals(pick) && "support".equals(repeat) && fitted(p) == (bit(DOWN) | bit(NORTH))
                && count(paid, WIRE) == 2, "creative north edge is free and a replay cannot jump east, got " + pick + "/" + repeat);

        // A second player fits a different material during the first hand's inventory notification.
        var rival = bag(1);
        rival.insert(new ItemStack(ITEM, 1), false);
        var listener = items.registerChangeEvent(event -> {
            if (count(rival, ITEM) == 1) {
                SurfacePlacement.against(world, p, EAST, ITEM, rival, false);
            }
        });
        try {
            String interrupted = SurfacePlacement.against(world, p, EAST, WIRE, paid, false);
            var joint = SurfaceWires.at(world, p.x, p.y, p.z);
            test.expect("missing".equals(interrupted) && count(paid, WIRE) == 2 && count(rival, ITEM) == 0
                    && fitted(p) == (bit(DOWN) | bit(NORTH) | bit(EAST)) && joint != null
                    && joint.ordinaryFaces() == local(Blocks.rotation(world, p.x, p.y, p.z), NORTH),
                "one east face costs only the winning player's surface piece, got " + interrupted);
        } finally {
            listener.unregister();
        }
    }

    private void forward() {
        for (Bend b : bends) {
            joined(b, b.first, true);
            for (Direction side : List.of(DOWN, b.wall)) {
                var next = b.along(side, 1);
                var rotation = SignalPlacement.facing(world, next, b.cell);
                test.expect(Direction.of(Blocks.rotate(rotation, 0, -1, 0)) == side
                        && SurfacePlacement.extension(world, b.cell, next, aim(b.cell, side, b.other(side).opposite())) == side,
                    b.label() + " extends along the " + side + " plane");
            }
            toggle(b, b.first);
        }
    }

    private void reload() {
        var type = ChunkStore.REGISTRY.getData().getComponentType("SignalsSurfaceWire");
        for (Bend b : bends) {
            joined(b, b.first, false);
            var p = b.cell;
            var before = SurfaceWires.at(world, p.x, p.y, p.z);
            test.expect(CabinGlueTests.reload(world, BlockPos.pack(p.x, p.y, p.z), type, null)
                    && SurfaceWires.at(world, p.x, p.y, p.z) != before, b.label() + " loads a fresh component from its codec");
            supply(b, b.other(b.first));
        }
    }

    private void reverse() {
        var full = bag(1);
        full.insert(new ItemStack(STONE), false);
        for (Bend b : bends) {
            var p = b.cell;
            Direction next = b.other(b.first);
            joined(b, next, true);
            var hit = aim(p, next, b.first.opposite());
            String blocked = SurfaceWires.adjust(world, p.x, p.y, p.z, hit, true, full, false);
            test.expect("full".equals(blocked) && fitted(p) == (bit(DOWN) | bit(b.wall)),
                b.label() + " stays complete when there is no room for the refund, got " + blocked);
            String peel = SurfaceWires.adjust(world, p.x, p.y, p.z, hit, true, b.bag, false);
            test.expect("peel".equals(peel) && count(b.bag, b.item(next)) == 2
                    && count(b.bag, WIRE) + count(b.bag, ITEM) == 3, b.label() + " refunds only " + b.item(next));
        }
    }

    private void restore() {
        for (Bend b : bends) {
            Direction next = b.other(b.first);
            single(b, b.first);
            flow(b, next, b.first, true);
            String result = SurfacePlacement.against(world, b.cell, next, b.item(next), b.bag, false);
            test.expect("add".equals(result) && count(b.bag, WIRE) == 1 && count(b.bag, ITEM) == 1,
                b.label() + " refits the peeled piece against its backing, got " + result);
        }
    }

    private void detach() {
        test.expect(collect(bag(16)) == 0, "promotion, save, peel and refit leave no loose copies");
        for (Bend b : bends) {
            joined(b, b.other(b.first), true);
            put(offset(b.cell, b.first, 1), "air", UP);
        }
    }

    private void recover() {
        for (Bend b : bends) {
            Direction remaining = b.other(b.first);
            single(b, remaining);
            flow(b, remaining, remaining, true);
            var loose = bag(2);
            int found = collect(b.cell, loose);
            String id = b.item(b.first);
            test.expect(found == 1 && count(loose, id) == 1, b.label() + " lost support returns one " + id + ", got " + found);
            put(offset(b.cell, b.first, 1), STONE, UP);
            String result = SurfacePlacement.against(world, b.cell, b.first, id, loose, false);
            test.expect("add".equals(result) && count(loose, id) == 0, b.label() + " reuses the fallen piece, got " + result);
        }
    }

    private void breakBends() {
        test.expect(collect(bag(16)) == 0, "delayed support updates do not double-refund wire");
        for (Bend b : bends) {
            joined(b, b.other(b.first), true);
            put(b.cell, "air", UP);
        }
    }

    private void finish() {
        for (Bend b : bends) {
            var loose = bag(2);
            int total = collect(b.cell, loose);
            int plain = (WIRE.equals(b.floorItem) ? 1 : 0) + (WIRE.equals(b.wallItem) ? 1 : 0);
            var display = b.end(b.first);
            test.expect(total == 2 && count(loose, WIRE) == plain && count(loose, ITEM) == 2 - plain
                    && fitted(b.cell) == 0 && SignalInputs.level(world, display.x, display.y, display.z) == 0,
                b.label() + " breaks the circuit and drops the two paid pieces, got " + total + " with " + count(loose, WIRE) + " ordinary");
        }
        clear();
    }

    private void single(Bend b, Direction side) {
        var p = b.cell;
        var block = Blocks.withoutState(Blocks.type(world, p.x, p.y, p.z));
        test.expect(fitted(p) == bit(side) && block != null && b.item(side).equals(block.getId()),
            b.label() + " has only " + b.item(side) + " against " + side + ", mask " + fitted(p));
    }

    private static int local(RotationTuple r, Direction support) {
        for (Direction side : ALL) {
            if (Direction.of(Blocks.rotate(r, side.dx, side.dy, side.dz)) == support) {
                return bit(side);
            }
        }
        throw new IllegalArgumentException("No local support for " + support);
    }

    private void joined(Bend b, Direction source, boolean lit) {
        var p = b.cell;
        var joint = SurfaceWires.at(world, p.x, p.y, p.z);
        var rotation = Blocks.rotation(world, p.x, p.y, p.z);
        int floor = local(rotation, DOWN);
        int wall = local(rotation, b.wall);
        int both = floor | wall;
        int paid = (WIRE.equals(b.floorItem) ? floor : 0) | (WIRE.equals(b.wallItem) ? wall : 0);
        test.expect(fitted(p) == (bit(DOWN) | bit(b.wall)) && joint != null && joint.faces() == both
                && joint.ordinaryFaces() == paid, b.label() + " stores local mask " + both + " with ordinary mask " + paid);
        String expected = lit ? "P" + both + "_3" + (local(rotation, source) == Math.min(floor, wall) ? "" : "_2")
            : "D" + both + "_3";
        String actual = Blocks.state(world, p.x, p.y, p.z);
        var block = Blocks.type(world, p.x, p.y, p.z);
        boolean animated = block != null && block.getCustomModelAnimation() != null;
        test.expect(expected.equals(actual) && animated == lit && (!lit || test.animationRate(p.x, p.y, p.z) == 1),
            b.label() + " pulse from " + source + " expected " + expected + ", got " + actual);
        test.expect(square(Blocks.boxes(world, p.x, p.y, p.z), b.wall),
            b.label() + " has a continuous square six-by-two strip in state " + actual);
        flow(b, source, null, lit);
    }

    /** Sample every texel through the turn and one beyond each side. The seam must be filled exactly once. */
    static boolean square(Box[] boxes, Direction wall) {
        for (int across = -4; across < 4; across++) {
            double offset = (across + .5) / 32;
            for (int depth = 0; depth < 32; depth++) {
                double toward = .5 - (depth + .5) / 32;
                double x = .5 + toward * wall.dx + offset * wall.dz;
                double z = .5 + toward * wall.dz - offset * wall.dx;
                for (int height = 0; height < 32; height++) {
                    boolean filled = across >= -3 && across < 3 && (height < 2 || depth < 2);
                    int layers = 0;
                    for (var box : boxes) {
                        if (box.containsPosition(x, (height + .5) / 32, z)) layers++;
                    }
                    if (layers != (filled ? 1 : 0)) return false;
                }
            }
        }
        return true;
    }

    private int strength(Vector3i p) { return network.strength(p.x, p.y, p.z); }

    private int plane(Bend b, Direction side, @Nullable Direction only) {
        var p = b.cell;
        if (only == side && WIRE.equals(b.item(side))) {
            return strength(p);
        }
        return network.surfaceLevel(p.x, p.y, p.z, side);
    }

    /** Read in floor-to-wall order. A broken line can still be live on the side with the switch. */
    private void flow(Bend b, Direction source, @Nullable Direction only, boolean lit) {
        var actual = List.of(strength(b.along(DOWN, 3)), strength(b.along(DOWN, 2)), strength(b.along(DOWN, 1)),
            plane(b, DOWN, only), plane(b, b.wall, only), strength(b.along(b.wall, 1)), strength(b.along(b.wall, 2)));
        int turn = lit && (only == null || only == source) ? (source == DOWN ? 12 : 13) : 0;
        List<Integer> expected;
        if (!lit) {
            expected = List.of(0, 0, 0, 0, 0, 0, 0);
        } else if (source == DOWN) {
            expected = only == null ? List.of(15, 14, 13, 12, 12, 11, 10) : List.of(15, 14, 13, turn, 0, 0, 0);
        } else {
            expected = only == null ? List.of(10, 11, 12, 13, 13, 14, 15) : List.of(0, 0, 0, 0, turn, 14, 15);
        }
        var p = b.end(b.other(source));
        int received = SignalInputs.level(world, p.x, p.y, p.z);
        int contact = SignalInputs.level(world, p.x, p.y, p.z, source);
        int target = lit && only == null ? 10 : 0;
        test.expect(actual.equals(expected) && received == target && contact == target,
            b.label() + " from " + source + " expected " + expected + " display " + target
                + ", got " + actual + " display " + received + " via " + contact);
    }

    private static boolean held(@Nullable ItemStack stack, String id, int quantity) {
        return !ItemStack.isEmpty(stack) && id.equals(stack.getItemId()) && stack.getQuantity() == quantity;
    }

    /** Drive the same placement listener and Use path as a player, with their actual selected stack. */
    void use(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var body = store.getComponent(ref, Player.getComponentType());
        if (!test.expect(head != null && hotbar != null && body != null, "wire visitor has aim and a hotbar")) {
            then.run();
            return;
        }
        var home = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var oldRotation = new Rotation3f(head.getRotation());
        var mode = body.getGameMode();
        var bar = hotbar.getInventory();
        byte active = hotbar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var oldHand = bar.getItemStack(slot);
        try {
            if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
            if (active < 0) hotbar.setActiveSlot((byte) slot, ref, store);
            var down = new Rotation3f();
            down.setPitch((float) (-Math.PI / 2));
            head.setRotation(down);
            if (head.getDirection().y > -.99) {
                down.setPitch((float) (Math.PI / 2));
                head.setRotation(down);
            }
            test.expect(head.getDirection().y < -.99, "aim straight down beside a wall wire");

            var wall = fixture(11, ITEM, NORTH);
            player.stand(wall.x + .5, wall.y + 1, wall.z + .5);
            bar.setItemStackForSlot(slot, new ItemStack(WIRE, 3), false);
            var stale = place(player, wall, new ItemStack(ITEM, 3));
            test.expect(stale.isCancelled() && fitted(wall) == bit(NORTH) && held(bar.getItemStack(slot), WIRE, 3),
                "reject a placement after the selected wire changes");
            var first = place(player, wall, bar.getItemStack(slot));
            test.expect(first.isCancelled() && fitted(wall) == (bit(NORTH) | bit(DOWN))
                    && held(bar.getItemStack(slot), WIRE, 2),
                "clicking the floor below an occupied wall wire buys exactly one ordinary piece");
            var again = place(player, wall, bar.getItemStack(slot));
            test.expect(again.isCancelled() && fitted(wall) == (bit(NORTH) | bit(DOWN))
                    && held(bar.getItemStack(slot), WIRE, 2),
                "a duplicate placement neither buys a third piece nor replaces the corner");

            var edge = fixture(15, ITEM, NORTH);
            var next = offset(edge, SOUTH, 1);
            put(offset(next, DOWN, 1), STONE, UP);
            player.stand(next.x + .5, next.y + 1, next.z + .1);
            var fold = place(player, next, bar.getItemStack(slot));
            var extend = place(player, next, bar.getItemStack(slot));
            test.expect(fold.isCancelled() && !extend.isCancelled() && fitted(edge) == (bit(NORTH) | bit(DOWN))
                    && held(bar.getItemStack(slot), WIRE, 1) && Blocks.isClear(Blocks.type(world, next.x, next.y, next.z)),
                "first click on the next tread folds the wire and the second permits normal placement");

            // Aim at the middle of the lowest wall strip from a standing player's eye height.
            var slant = new Rotation3f();
            slant.setPitch(down.pitch() / 2);
            head.setRotation(slant);
            var look = head.getDirection();
            Direction side = Direction.of((int) Math.round(look.x), 0, (int) Math.round(look.z));
            var eye = BlockHit.eye(store, ref);
            if (test.expect(side != null && eye != null && look.y < -.5, "sight the wall wire from above")) {
                var last = fixture(23, ITEM, side);
                double height = eye.y - store.getComponent(ref, TransformComponent.getComponentType()).getPosition().y;
                double distance = (.5 - height) / look.y;
                double dx = .5 + .4375 * side.dx - distance * look.x;
                double dz = .5 + .4375 * side.dz - distance * look.z;
                player.stand(last.x + dx, last.y, last.z + dz);
                test.expect(SurfaceUse.use(world, ref, last) && fitted(last) == (bit(side) | bit(DOWN))
                        && ItemStack.isEmpty(bar.getItemStack(slot)), "F spends the last ordinary wire to run down onto the floor");

                // Clicking the wall sends a native placement targeting the already wired tread.
                var elbow = fixture(27, ITEM, side);
                var tread = offset(elbow, side.opposite(), 1);
                put(offset(tread, DOWN, 1), STONE, UP);
                put(tread, WIRE, UP);
                bar.setItemStackForSlot(slot, new ItemStack(ITEM, 2), false);
                player.stand(elbow.x + dx, elbow.y, elbow.z + dz);
                var meet = place(player, tread, bar.getItemStack(slot));
                test.expect(meet.isCancelled() && fitted(elbow) == (bit(side) | bit(DOWN))
                        && fitted(tread) == bit(DOWN) && held(bar.getItemStack(slot), ITEM, 1),
                    "when both cells are occupied the new piece goes on the clicked wall and leaves the floor run intact");
            }
            head.setRotation(down);
            var floor = fixture(19, WIRE, DOWN);
            player.stand(floor.x + .5, floor.y + 1, floor.z + .5);
            bar.setItemStackForSlot(slot, new ItemStack(ITEM, 2), false);
            boolean added = SurfaceUse.use(world, ref, floor);
            boolean replay = SurfaceUse.use(world, ref, floor);
            test.expect(added && !replay && fitted(floor) == (bit(DOWN) | bit(NORTH))
                    && held(bar.getItemStack(slot), ITEM, 1),
                "F fits a surface piece to a plain floor wire once");
        } finally {
            player.stand(home.x, home.y, home.z);
            head.setRotation(oldRotation);
            if (ItemStack.isEmpty(oldHand)) bar.removeItemStackFromSlot(slot, false);
            else bar.setItemStackForSlot(slot, oldHand, false);
            if (active < 0) hotbar.setActiveSlot(active, ref, store);
            if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, store);
            clear();
        }
        test.later(5, () -> {
            collect(bag(8));
            emptyHand(player, then);
        });
    }

    /** With no wire in hand the same key switches a wire on its own, and leaves a run alone. */
    private void emptyHand(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var bar = hotbar.getInventory();
        short slot = (short) Math.max(0, hotbar.getActiveSlot());
        ItemStack oldHand = bar.getItemStack(slot);
        bar.setItemStackForSlot(slot, new ItemStack(STONE, 1), false);
        var lone = fixture(7, WIRE, DOWN);
        var run = fixture(19, WIRE, DOWN);
        put(offset(run, SOUTH, 1), WIRE, UP);
        test.later(5, () -> {
            boolean dot = SurfaceUse.use(world, ref, lone), line = SurfaceUse.use(world, ref, run);
            test.expect(dot && !line && held(bar.getItemStack(slot), STONE, 1), "F without wire in hand reshapes only the lone wire");
            test.later(4, () -> {
                test.expect("Dark".equals(state(lone)) || "default".equalsIgnoreCase(state(lone)), "the lone wire is drawn as a dot, " + state(lone));
                test.expect(SurfaceUse.use(world, ref, lone), "F switches it back");
                test.later(4, () -> {
                    test.expect("Dark15".equals(state(lone)), "the lone wire is drawn as a cross again, " + state(lone));
                    if (ItemStack.isEmpty(oldHand)) bar.removeItemStackFromSlot(slot, false);
                    else bar.setItemStackForSlot(slot, oldHand, false);
                    clear();
                    test.later(5, () -> {
                        collect(bag(8));
                        then.run();
                    });
                });
            });
        });
    }

    private String state(Vector3i p) { return Blocks.state(world, p.x, p.y, p.z); }

    private Vector3i fixture(int i, String id, Direction side) {
        var p = new Vector3i(x + i, y + 2, z + 15);
        put(offset(p, side == DOWN ? NORTH : side, 1), STONE, UP);
        put(offset(p, DOWN, 1), STONE, UP);
        put(p, id, side.opposite());
        return p;
    }

    private PlaceBlockEvent place(PretendPlayer player, Vector3i p, ItemStack held) {
        var event = new PlaceBlockEvent(world.getChunkStore(), held, new Vector3i(p), RotationTuple.NONE);
        var ref = player.ref().getReference();
        ref.getStore().invoke(ref, event);
        return event;
    }
}
