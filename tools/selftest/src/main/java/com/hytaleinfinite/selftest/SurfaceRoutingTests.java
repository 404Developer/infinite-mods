package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.LeverInteraction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SurfaceWires;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.signals.SurfaceWires.ITEM;
import static com.hytaleinfinite.signals.SurfaceWires.WIRE;

/** Exercise a real placement ray at each bend and a pair of independent circuits inside one gap. */
final class SurfaceRoutingTests {
    private static final String STONE = "Rock_Stone";
    private static final String LEVER = "Signals_Lever";
    private static final String DISPLAY = "Signals_Display";
    private final SelfTest test;
    private final World world;
    private final SignalNetwork network;
    private final int x, y, z;
    private final List<Gap> gaps = new ArrayList<>();
    private final List<Run> runs = new ArrayList<>();

    SurfaceRoutingTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.network = SignalNetwork.of(world);
        this.x = x;
        this.y = y;
        this.z = z;
        for (Direction wall : List.of(NORTH, SOUTH, WEST, EAST)) {
            var centre = new Vector3i(x + 15 + 6 * wall.dx, y + 5, z + 15 + 6 * wall.dz);
            gaps.add(new Gap(centre, wall, ITEM));
            gaps.add(new Gap(new Vector3i(centre).add(6 * wall.dz, 0, -6 * wall.dx), wall, WIRE));
            for (Aim aim : Aim.values()) {
                int lane = 3 * aim.ordinal() - 7;
                int i = x + 15 + 13 * wall.dx + lane * wall.dz;
                int j = z + 15 + 13 * wall.dz - lane * wall.dx;
                runs.add(new Run(new Vector3i(i, y + 3, j), wall, WIRE, aim));
                runs.add(new Run(new Vector3i(i, y + 10, j), wall, ITEM, aim));
            }
        }
    }

    private static Vector3i offset(Vector3i p, Direction d, int n) {
        return new Vector3i(p).add(d.dx * n, d.dy * n, d.dz * n);
    }

    private static int bit(Direction side) { return 1 << side.ordinal(); }

    private int faces(Vector3i p) { return SurfaceWires.fitted(world, p.x, p.y, p.z); }

    private int level(Vector3i p, Direction side) { return network.surfaceLevel(p.x, p.y, p.z, side); }

    private int strength(Vector3i p) { return network.strength(p.x, p.y, p.z); }

    private void put(Vector3i p, String id, Direction normal) { test.place(p.x, p.y, p.z, id, normal); }

    private void toggle(Vector3i p) {
        test.expect(LeverInteraction.use(world, p.x, p.y, p.z), "toggle routing lever at " + p);
    }

    private void clear() {
        for (int h = y + 13; h >= y + 2; h--) {
            for (int i = x + 1; i <= x + 29; i++) {
                for (int j = z + 1; j <= z + 29; j++) {
                    if (!Blocks.isClear(Blocks.type(world, i, h, j))) {
                        Blocks.place(world, i, h, j, "air", UP);
                    }
                }
            }
        }
    }

    private static ItemPort bag() { return ContainerPort.of(new SimpleItemContainer((short) 8)); }

    private int collect() {
        return DroppedItems.collect(world, new Vector3d(x, y, z), new Vector3d(x + 31, y + 16, z + 31), bag());
    }

    private static boolean one(ItemPort bag, String id) {
        var stack = bag.extract(2, item -> true, true);
        return !ItemStack.isEmpty(stack) && id.equals(stack.getItemId()) && stack.getQuantity() == 1;
    }

    /** Aim from the air between the strips at the actual hitbox of the piece being peeled. */
    private void peel(Vector3i p, Direction side, String id) {
        var hit = BlockHit.of(world, p, new Vector3d(p).add(.5, .5, .5), new Vector3d(side.dx, side.dy, side.dz));
        var refund = bag();
        String result = SurfaceWires.adjust(world, p.x, p.y, p.z, hit, true, refund, false);
        test.expect(hit.face() == side.opposite() && hit.x() * side.dx + hit.y() * side.dy + hit.z() * side.dz > .3
                && "peel".equals(result) && one(refund, id),
            "peel just the " + side + " " + id + " at " + p + ", got " + result + " with hit " + hit);
    }

    // Each lever feeds its own wall from above or below. The two displays sit to
    // the left and right, separated from the shared space by single-face leads.
    private record Gap(Vector3i cell, Direction first, String item) {
        Direction second() { return first.opposite(); }
        Vector3i feed(Direction wall, int n) { return offset(cell, wall == first ? UP : DOWN, n); }
        Direction out(Direction wall) { return Direction.of(-wall.dz, 0, wall.dx); }
        Vector3i exit(Direction wall, int n) { return offset(cell, out(wall), n); }
    }

    int schedule() {
        test.step(12, this::clear);
        test.step(20, this::buildGaps);
        test.step(28, () -> {
            for (Gap gap : gaps) {
                checkGap(gap, gap.first, true, true);
                checkGap(gap, gap.second(), false, true);
                reload(gap);
                toggle(gap.feed(gap.first, 2));
                toggle(gap.feed(gap.second(), 2));
            }
        });
        test.step(36, () -> {
            for (Gap gap : gaps) {
                checkGap(gap, gap.first, false, true);
                checkGap(gap, gap.second(), true, true);
                toggle(gap.feed(gap.first, 2));
            }
        });
        test.step(44, () -> {
            test.expect(collect() == 0, "building parallel lines leaves no spare pieces");
            for (Gap gap : gaps) {
                bothLive(gap);
                put(offset(gap.cell, gap.first, 1), "air", UP);
            }
        });
        test.step(54, this::refit);
        test.step(64, () -> {
            for (Gap gap : gaps) {
                bothLive(gap);
                peel(gap.cell, gap.second(), gap.item);
            }
        });
        test.step(74, () -> {
            for (Gap gap : gaps) {
                checkGap(gap, gap.first, true, true);
                checkGap(gap, gap.second(), true, false);
                test.expect(faces(gap.cell) == bit(gap.first), "peeling leaves the live " + gap.first + " line");
            }
            test.expect(collect() == 0, "neither support loss nor peeling pays twice");
        });
        // Leave the second backing bare for the visitor's placement comparison.
        return 75;
    }

    private void buildGaps() {
        collect();
        for (Gap gap : gaps) {
            var p = gap.cell;
            put(offset(p, DOWN, 3), STONE, UP);
            for (Direction wall : List.of(gap.first, gap.second())) {
                put(offset(p, wall, 1), STONE, UP);
                for (int n = 1; n <= 2; n++) {
                    var feed = gap.feed(wall, n);
                    var exit = gap.exit(wall, n);
                    put(offset(feed, wall, 1), STONE, UP);
                    put(offset(exit, wall, 1), STONE, UP);
                    put(feed, n == 1 ? gap.item : LEVER, wall.opposite());
                    put(exit, n == 1 ? gap.item : DISPLAY, n == 1 ? wall.opposite() : UP);
                }
            }
            put(p, gap.item, gap.first.opposite());
            var stock = bag();
            stock.insert(new ItemStack(gap.item), false);
            fitOpposite(gap, gap.second(), stock);
            toggle(gap.feed(gap.first, 2));
        }
    }

    private void fitOpposite(Gap gap, Direction wall, ItemPort stock) {
        var p = gap.cell;
        String result = SurfaceWires.add(world, p.x, p.y, p.z, wall, gap.item, stock, false);
        test.expect("add".equals(result) && faces(p) == (bit(wall) | bit(wall.opposite()))
                && ItemStack.isEmpty(stock.extract(1, item -> true, true)),
            "fit one paid piece against " + wall + " at " + p + ", got " + result);
    }

    private void reload(Gap gap) {
        var p = gap.cell;
        var type = ChunkStore.REGISTRY.getData().getComponentType("SignalsSurfaceWire");
        var before = SurfaceWires.at(world, p.x, p.y, p.z);
        if (!test.expect(before != null, "parallel faces have saved data at " + p)) return;
        // Early worlds recorded the faces only. Such a world must never refund a new wire instead.
        var legacy = ITEM.equals(gap.item) ? new BsonDocument("Faces", new BsonInt32(before.faces())) : null;
        boolean loaded = CabinGlueTests.reload(world, BlockPos.pack(p.x, p.y, p.z), type, legacy);
        var after = SurfaceWires.at(world, p.x, p.y, p.z);
        int local = bit(DOWN) | bit(UP);
        test.expect(loaded && after != null && before != after && after.faces() == local
                && after.ordinaryFaces() == (legacy == null ? local : 0)
                && faces(p) == (bit(gap.first) | bit(gap.second())),
            "reload two independent " + gap.item + " faces and their payment at " + p);
    }

    private void bothLive(Gap gap) {
        checkGap(gap, gap.first, true, true);
        checkGap(gap, gap.second(), true, true);
    }

    private void checkGap(Gap gap, Direction wall, boolean on, boolean intact) {
        var p = gap.cell;
        var display = gap.exit(wall, 2);
        int middle = on && intact ? 14 : 0;
        int end = on && intact ? 13 : 0;
        int mask = faces(p);
        boolean present = (mask & bit(wall)) != 0;
        // A single surviving ordinary strip returns to its plain block, retaining its backing.
        boolean plain = WIRE.equals(gap.item) && Integer.bitCount(mask) == 1;
        int measured = plain && present ? strength(p) : level(p, wall);
        var actual = List.of(strength(gap.feed(wall, 1)), measured, strength(gap.exit(wall, 1)),
            SignalInputs.level(world, display.x, display.y, display.z),
            SignalInputs.level(world, display.x, display.y, display.z, gap.out(wall).opposite()));
        var expected = List.of(on ? 15 : 0, middle, end, end, end);
        var probe = Inspector.inspect(world, p.x, p.y, p.z);
        String line = plain && present ? "Wire signal: " + middle + " / 15"
            : "Wire against " + wall.name().toLowerCase(Locale.ROOT) + " · " + middle + " / 15";
        var fitted = SurfaceWires.at(world, p.x, p.y, p.z);
        var block = Blocks.withoutState(Blocks.type(world, p.x, p.y, p.z));
        boolean paid = plain ? fitted == null && block != null && WIRE.equals(block.getId())
            : fitted != null && fitted.ordinaryFaces() == (WIRE.equals(gap.item) ? fitted.faces() : 0);
        test.expect(present == intact && paid && actual.equals(expected) && probe.contains(line) == intact,
            "parallel " + wall + " circuit at " + p + " expected " + expected + ", got " + actual + " " + probe);
    }

    private void refit() {
        for (Gap gap : gaps) {
            var p = gap.cell;
            checkGap(gap, gap.first, true, false);
            checkGap(gap, gap.second(), true, true);
            var stock = bag();
            int found = DroppedItems.collect(world, new Vector3d(p).sub(2, 4, 2), new Vector3d(p).add(3, 3, 3), stock);
            test.expect(faces(p) == bit(gap.second()) && found == 1 && one(stock, gap.item),
                "the missing " + gap.first + " backing returns exactly one " + gap.item + ", got " + found);
            put(offset(p, gap.first, 1), STONE, UP);
            fitOpposite(gap, gap.first, stock);
        }
    }

    private enum Aim {
        WALL_STRIP, FLOOR_UNDER_STRIP, FLOOR_EDGE, FLOOR_CENTRE, WIRED_TREAD, WALL_ABOVE_FLOOR;

        boolean bareFloor() {
            return this == FLOOR_UNDER_STRIP || this == FLOOR_CENTRE || this == FLOOR_EDGE;
        }

        boolean extend() {
            return this == FLOOR_EDGE || this == FLOOR_CENTRE || this == WALL_ABOVE_FLOOR;
        }
    }

    /** The source runs to the first face of the corner. Its other face must reach the display. */
    private record Run(Vector3i cell, Direction wall, String item, Aim aim) {
        Direction first() { return aim == Aim.WALL_ABOVE_FLOOR ? DOWN : wall; }
        Direction missing() { return first() == DOWN ? wall : DOWN; }
        Vector3i input(int n) { return offset(cell, missing().opposite(), n); }
        Vector3i output(int n) { return offset(cell, first().opposite(), n); }
        String label() { return item + " " + wall + " " + aim + " at " + cell; }

        // The ordinary wire's placement box can fill the cell above a tread. Look across the
        // run from a solid tile beside the target so the ray never passes through that wire.
        Vector3i sideStep() {
            return new Vector3i(click().block).add(wall.dz, 0, -wall.dx);
        }

        Vector3d stance() {
            return aim.bareFloor() ? new Vector3d(sideStep()).add(.5, 1, .5)
                : new Vector3d(cell).add(.5 - 1.7 * wall.dx, .125, .5 - 1.7 * wall.dz);
        }

        Click click() {
            var next = output(1);
            return switch (aim) {
                case WALL_STRIP -> new Click(cell, wall.opposite(),
                    new Vector3d(cell).add(.5 + .44 * wall.dx, .44, .5 + .44 * wall.dz));
                case FLOOR_UNDER_STRIP -> new Click(offset(cell, DOWN, 1), UP, new Vector3d(cell).add(.5, 0, .5));
                case FLOOR_EDGE, FLOOR_CENTRE -> {
                    double edge = aim == Aim.FLOOR_EDGE ? .38 : 0;
                    yield new Click(offset(next, DOWN, 1), UP,
                        new Vector3d(next).add(.5 + edge * wall.dx, 0, .5 + edge * wall.dz));
                }
                case WIRED_TREAD -> new Click(next, UP, new Vector3d(next).add(.5, .06, .5));
                case WALL_ABOVE_FLOOR -> new Click(offset(next, wall, 1), wall.opposite(),
                    new Vector3d(next).add(.5 + .5 * wall.dx, .5, .5 + .5 * wall.dz));
            };
        }
    }

    private record Click(Vector3i block, Direction face, Vector3d point) {
        Vector3i target() { return offset(block, face, 1); }
    }

    private void buildRun(Run run) {
        if (run.aim.bareFloor()) {
            put(run.sideStep(), STONE, UP);
        }
        for (int n = 0; n <= 3; n++) {
            var in = run.input(n);
            var out = run.output(n);
            put(offset(in, run.first(), 1), STONE, UP);
            put(offset(out, run.missing(), 1), STONE, UP);
            put(in, n == 3 ? LEVER : run.item, run.first().opposite());
            if (n > 1 || n == 1 && !run.aim.extend()) {
                put(out, n == 3 ? DISPLAY : run.item, n == 3 ? UP : run.missing().opposite());
            }
        }
        toggle(run.input(3));
    }

    void use(PretendPlayer player, Runnable then) {
        runs.forEach(this::buildRun);
        test.later(8, () -> {
            for (Run run : runs) {
                checkRun(run, false);
                if (run.wall == NORTH && run.aim == Aim.WALL_STRIP) {
                    var p = run.cell;
                    var probe = Inspector.inspect(world, p.x, p.y, p.z);
                    test.expect(probe.stream().anyMatch(line -> line.toLowerCase(Locale.ROOT).contains("right-click")),
                        run.item + " inspection explains right-click placement before the bend, got " + probe);
                }
            }
            placeWires(player);
        });
        test.later(16, () -> {
            for (Gap gap : gaps) {
                bothLive(gap);
                toggle(gap.feed(gap.first, 2));
            }
            for (Run run : runs) {
                checkRun(run, true);
                peel(run.cell, run.missing(), run.item);
            }
        });
        test.later(24, () -> {
            for (Gap gap : gaps) {
                checkGap(gap, gap.first, false, true);
                checkGap(gap, gap.second(), true, true);
            }
            for (Run run : runs) {
                checkRun(run, false);
                test.expect(faces(run.output(1)) == bit(run.missing()),
                    run.label() + " keeps the first piece beyond the bend");
            }
            test.expect(collect() == 0, "folding and peeling leave no loose duplicates");
            clear();
        });
        test.later(29, () -> {
            collect();
            then.run();
        });
    }

    private void checkRun(Run run, boolean joined) {
        var p = run.cell;
        var display = run.output(3);
        var actual = List.of(strength(run.input(2)), strength(run.input(1)), strength(p), level(p, run.missing()),
            strength(run.output(1)), strength(run.output(2)), SignalInputs.level(world, display.x, display.y, display.z),
            SignalInputs.level(world, display.x, display.y, display.z, run.first()));
        var expected = joined ? List.of(15, 14, 13, 13, 12, 11, 11, 11) : List.of(15, 14, 13, 0, 0, 0, 0, 0);
        var block = Blocks.withoutState(Blocks.type(world, p.x, p.y, p.z));
        boolean original = block != null && run.item.equals(block.getId());
        int mask = bit(run.first()) | (joined ? bit(run.missing()) : 0);
        if (joined) {
            test.expect(WireBendTests.square(Blocks.boxes(world, p.x, p.y, p.z), run.wall),
                run.label() + " right-click forms a square elbow without a notch");
        }
        test.expect(actual.equals(expected) && faces(p) == mask && (joined ? level(p, run.first()) == 13 : original),
            run.label() + " expected " + expected + " with faces " + mask + ", got " + actual + " with " + faces(p));
    }

    private void placeWires(PretendPlayer player) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var body = store.getComponent(ref, Player.getComponentType());
        var position = store.getComponent(ref, TransformComponent.getComponentType());
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (!test.expect(head != null && body != null && position != null && hotbar != null,
                "routing visitor has a hand, position and sight line")) {
            return;
        }
        var home = new Vector3d(position.getPosition());
        var facing = new Rotation3f(head.getRotation());
        var mode = body.getGameMode();
        var bar = hotbar.getInventory();
        byte active = hotbar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var saved = bar.getItemStack(slot);
        try {
            if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
            if (active < 0) hotbar.setActiveSlot((byte) slot, ref, store);
            for (Gap gap : gaps) {
                opposite(player, head, bar, slot, gap);
            }
            for (Run run : runs) {
                rightClick(player, head, bar, slot, run);
            }
        } finally {
            player.stand(home.x, home.y, home.z);
            head.setRotation(facing);
            if (ItemStack.isEmpty(saved)) bar.removeItemStackFromSlot(slot, false);
            else bar.setItemStackForSlot(slot, saved, false);
            if (active < 0) hotbar.setActiveSlot(active, ref, store);
            if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, store);
        }
    }

    /** Rebuild the peeled line with the selected roll, then retry the same click. */
    private void opposite(PretendPlayer player, HeadRotation head, ItemContainer bar, short slot, Gap gap) {
        var p = gap.cell;
        var wall = gap.second();
        var ref = player.ref().getReference();
        player.stand(p.x + .5, p.y - 1, p.z + .5);
        head.setRotation(Rotation3f.lookAt(wall.dx, 0, wall.dz));
        var seen = KineticPlacement.clicked(world, ref.getStore(), ref, p);
        if (!test.expect(offset(p, wall, 1).equals(seen), "sight the exposed " + wall + " backing at " + p)) {
            return;
        }
        var last = new ItemStack(gap.item);
        bar.setItemStackForSlot(slot, last, false);
        var stale = place(player, p, new ItemStack(WIRE.equals(gap.item) ? ITEM : WIRE));
        test.expect(stale.isCancelled() && last.equals(bar.getItemStack(slot)) && faces(p) == bit(gap.first),
            "a changed roll cannot buy the opposite face at " + p);

        var fitted = place(player, p, bar.getItemStack(slot));
        int both = bit(gap.first) | bit(wall);
        test.expect(fitted.isCancelled() && !fitted.isConsumeItem() && ItemStack.isEmpty(bar.getItemStack(slot))
                && faces(p) == both,
            "right-click fits the opposite " + wall + " line with the last " + gap.item + " at " + p);
        bar.setItemStackForSlot(slot, last, false);
        var again = place(player, p, last);
        test.expect(again.isCancelled() && last.equals(bar.getItemStack(slot)) && faces(p) == both,
            "a replay cannot bridge the opposite lines or spend another " + gap.item + " at " + p);
    }

    private void rightClick(PretendPlayer player, HeadRotation head, ItemContainer bar, short slot, Run run) {
        var p = run.cell;
        var click = run.click();
        var ref = player.ref().getReference();
        var feet = run.stance();
        player.stand(feet.x, feet.y, feet.z);
        var eye = BlockHit.eye(ref.getStore(), ref);
        if (eye == null) {
            test.fail("missing eye for " + run.label());
            return;
        }
        head.setRotation(Rotation3f.lookAt(new Vector3d(click.point).sub(eye)));
        var seen = KineticPlacement.clicked(world, ref.getStore(), ref, click.target());
        var hit = seen == null ? null : BlockHit.of(world, ref.getStore(), ref, seen);
        if (!test.expect(click.block.equals(seen) && hit != null && hit.face() == click.face
                && (hit.x() != 0 || hit.y() != 0 || hit.z() != 0)
                && (!run.aim.bareFloor() || new Vector3d(seen).add(.5 + hit.x(), .5 + hit.y(), .5 + hit.z())
                    .distance(click.point) < .04),
                run.label() + " aimed at " + click.block + " from " + eye + ", saw " + seen + " " + hit)) {
            return;
        }

        var next = run.output(1);
        var single = new ItemStack(run.item, 1);
        bar.setItemStackForSlot(slot, single.withQuantity(2), false);
        var fold = place(player, click.target(), bar.getItemStack(slot));
        var remaining = bar.getItemStack(slot);
        int expectedNext = run.aim.extend() ? 0 : bit(run.missing());
        if (!test.expect(fold.isCancelled() && !fold.isConsumeItem()
                && single.equals(remaining) && remaining.getQuantity() == 1
                && faces(p) == (bit(run.wall) | bit(DOWN)) && faces(next) == expectedNext,
                run.label() + " first right-click buys one bend, got " + remaining
                    + " and masks " + faces(p) + "/" + faces(next))) {
            return;
        }
        if (!run.aim.extend()) {
            var replay = place(player, click.target(), remaining);
            test.expect(replay.isCancelled() && single.equals(bar.getItemStack(slot))
                    && faces(p) == (bit(run.wall) | bit(DOWN)) && faces(next) == expectedNext,
                run.label() + " repeating a completed bend cannot spend another piece");
            return;
        }

        // A bare tread takes a second click. PlaceBlockEvent is a preflight, so finish only
        // the ordinary, uncancelled placement using the target and rotation the server chose.
        var extend = place(player, click.target(), remaining);
        var rotation = extend.getRotation();
        if (test.expect(!extend.isCancelled() && extend.isConsumeItem() && next.equals(extend.getTargetBlock())
                && rotation != null && Direction.of(Blocks.rotate(rotation, 0, -1, 0)) == run.missing()
                && Blocks.isClear(Blocks.type(world, next.x, next.y, next.z)) && single.equals(bar.getItemStack(slot)),
                run.label() + " next right-click permits one ordinary placement on " + run.missing())) {
            test.expect(Blocks.place(world, next.x, next.y, next.z, run.item, rotation)
                    && bar.removeItemStackFromSlot(slot, remaining, 1, true, true).succeeded()
                    && ItemStack.isEmpty(bar.getItemStack(slot)) && faces(next) == bit(run.missing()),
                run.label() + " spends the final piece on the next block");
        }
    }

    private PlaceBlockEvent place(PretendPlayer player, Vector3i target, ItemStack held) {
        var event = new PlaceBlockEvent(world.getChunkStore(), held, new Vector3i(target), RotationTuple.NONE);
        var ref = player.ref().getReference();
        ref.getStore().invoke(ref, event);
        return event;
    }
}
