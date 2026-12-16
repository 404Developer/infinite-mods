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
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.SignalNetwork;
import com.hytaleinfinite.signals.SurfacePlacement;
import com.hytaleinfinite.signals.SurfaceWires;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.signals.SurfaceWires.ITEM;
import static com.hytaleinfinite.signals.SurfaceWires.WIRE;

/** Paid corner routing, isolated parallel faces, deliberate branches and guarded hand changes. */
record AutoWireTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone";

    int schedule() {
        test.step(0, this::clear);
        test.step(3, this::prepare);
        test.step(8, this::faces);
        test.step(13, this::reload);
        test.step(17, () -> {
            put(cell(2), "air", UP);
            put(cell(4), "air", UP);
        });
        test.step(25, () -> {
            refunds(cell(2), 5, 1);
            refunds(cell(4), 6, 0);
            clear();
        });
        test.step(30, this::collect);
        return 31;
    }

    private Vector3i cell(int lane) {
        return new Vector3i(x + 4 + 6 * lane, y + 3, z + 8);
    }

    private static Vector3i step(Vector3i p, Direction d) {
        return new Vector3i(p).add(d.dx, d.dy, d.dz);
    }

    private static int bit(Direction d) {
        return 1 << d.ordinal();
    }

    private int fitted(Vector3i p) {
        return SurfaceWires.fitted(world, p.x, p.y, p.z);
    }

    private void put(Vector3i p, String id, Direction normal) {
        test.place(p.x, p.y, p.z, id, normal);
    }

    private void clear() {
        for (int i = 0; i < 5; i++) {
            Vector3i p = cell(i);
            for (int dx = -1; dx <= 1; dx++) for (int dy = 2; dy >= -2; dy--) for (int dz = -2; dz <= 2; dz++) {
                if (!Blocks.isClear(Blocks.type(world, p.x + dx, p.y + dy, p.z + dz))) {
                    Blocks.place(world, p.x + dx, p.y + dy, p.z + dz, "air", UP);
                }
            }
        }
    }

    private void collect() {
        DroppedItems.collect(world, new Vector3d(x, y, z), new Vector3d(x + 30, y + 10, z + 16),
            ContainerPort.of(new SimpleItemContainer((short) 16)));
    }

    private void prepare() {
        collect();
        prepareBranch(cell(0), ITEM);
        prepareBranch(cell(3), WIRE);
        for (var p : List.of(cell(2), cell(4))) {
            for (Direction side : ALL) put(step(p, side), STONE, UP);
            put(p, WIRE, UP);
        }
        // Two possible wall backings. Only one has a run approaching the floor strip from above.
        var corner = cell(1);
        for (var d : List.of(DOWN, NORTH, EAST)) put(step(corner, d), STONE, UP);
        put(corner, WIRE, UP);
        var above = step(corner, UP);
        put(step(above, NORTH), STONE, UP);
        put(above, WIRE, SOUTH);
    }

    private void prepareBranch(Vector3i p, String item) {
        for (var d : List.of(UP, DOWN, EAST)) put(step(p, d), STONE, UP);
        put(p, item, UP);
    }

    private void branch(Vector3i p, String item) {
        var ceiling = step(p, UP);
        var top = new BlockHit(DOWN, 0, -.5, 0);
        var separate = SurfacePlacement.resolve(world, p, ceiling, top, null, item);
        var bag = new SimpleItemContainer((short) 1);
        bag.setItemStackForSlot((short) 0, new ItemStack(item, 2));
        var stock = ContainerPort.of(bag);
        test.expect(separate != null && separate.cell().equals(p) && separate.support() == UP
                && "add".equals(SurfacePlacement.against(world, p, UP, item, stock, false))
                && fitted(p) == (bit(UP) | bit(DOWN)) && count(stock, item) == 1,
            item + " fits the opposite line without an automatic jumper");
        var centre = new BlockHit(UP, 0, -.4375, 0);
        var use = SurfacePlacement.fit(world, p, centre, item, stock, false);
        var wrench = SurfaceWires.adjust(world, p.x, p.y, p.z, centre, false, stock, false);
        test.expect("support".equals(use) && "support".equals(wrench)
                && SurfacePlacement.resolve(world, p, null, null, centre, item) == null
                && SurfacePlacement.resolve(world, p, ceiling, top, null, item) == null
                && fitted(p) == (bit(DOWN) | bit(UP)) && count(stock, item) == 1,
            "a centre click, wrench or replay cannot silently bridge " + item + " lines, got " + use + "/" + wrench);
        var east = step(p, EAST);
        var side = new BlockHit(WEST, -.5, 0, 0);
        var branch = SurfacePlacement.resolve(world, p, east, side, null, item);
        test.expect(branch != null && branch.cell().equals(p) && branch.support() == EAST
                && "add".equals(SurfacePlacement.against(world, p, EAST, item, stock, false))
                && fitted(p) == (bit(DOWN) | bit(UP) | bit(EAST)) && ItemStack.isEmpty(bag.getItemStack((short) 0)),
            "a deliberate third " + item + " strip bridges the two independent faces");
    }

    private void faces() {
        branch(cell(0), ITEM);
        branch(cell(3), WIRE);
        fill(cell(2), 4);
        fill(cell(4), 5);
        var corner = cell(1);
        var hit = new BlockHit(UP, 0, -.4375, 0);
        var route = SurfacePlacement.resolve(world, corner, null, null, hit, WIRE);
        var manual = SurfacePlacement.resolve(world, corner, null, null, hit, ITEM);
        var edge = new BlockHit(UP, .08, -.4375, 0);
        var aimed = SurfacePlacement.resolve(world, corner, null, null, edge, ITEM);
        var chosen = SurfacePlacement.resolve(world, corner, null, null, edge, WIRE);
        test.expect(route != null && route.cell().equals(corner) && route.support() == NORTH && manual == null
                && aimed != null && aimed.support() == EAST && chosen != null && chosen.support() == EAST
                && fitted(corner) == bit(DOWN),
            "Signal Wire follows the incoming run at centre, but an aimed edge picks the wall with either roll");
    }

    private static int count(ItemPort stock, String id) {
        var stack = stock.extract(64, item -> id.equals(item.getItemId()), true);
        return ItemStack.isEmpty(stack) ? 0 : stack.getQuantity();
    }

    /** Keep the old roll in slot zero. The wrench should use the ordinary stock first. */
    private void fill(Vector3i p, int ordinary) {
        var bag = new SimpleItemContainer((short) 2);
        bag.setItemStackForSlot((short) 0, new ItemStack(ITEM));
        bag.setItemStackForSlot((short) 1, new ItemStack(WIRE, ordinary));
        var stock = ContainerPort.of(bag);
        int mask = bit(DOWN);
        int left = ordinary;
        for (var wall : List.of(NORTH, SOUTH, WEST, EAST)) {
            var edge = new BlockHit(UP, .08 * wall.dx, -.4375, .08 * wall.dz);
            String result = SurfaceWires.adjust(world, p.x, p.y, p.z, edge, false, stock, false);
            mask |= bit(wall);
            left--;
            test.expect("add".equals(result) && fitted(p) == mask && count(stock, ITEM) == 1
                    && count(stock, WIRE) == left,
                "wrench extends the floor strip onto " + wall + " using ordinary stock at " + p + ", got " + result);
        }
        String result = SurfaceWires.add(world, p.x, p.y, p.z, UP, stock, false);
        test.expect("add".equals(result) && fitted(p) == 63 && count(stock, WIRE) == 0
                && count(stock, ITEM) == (left == 0 ? 0 : 1),
            "the last face at " + p + " uses a legacy piece only when ordinary stock runs out");
    }

    private void reload() {
        var type = ChunkStore.REGISTRY.getData().getComponentType("SignalsSurfaceWire");
        for (int lane : List.of(2, 4)) {
            var p = cell(lane);
            var before = SurfaceWires.at(world, p.x, p.y, p.z);
            boolean loaded = CabinGlueTests.reload(world, BlockPos.pack(p.x, p.y, p.z), type, null);
            var after = SurfaceWires.at(world, p.x, p.y, p.z);
            int paid = lane == 2 ? 63 ^ bit(UP) : 63;
            test.expect(loaded && after != null && after != before && after.faces() == 63
                    && after.ordinaryFaces() == paid && fitted(p) == 63,
                "reload preserves all six faces and the exact ordinary payment mask " + paid + " at " + p);
        }
    }

    private void refunds(Vector3i p, int ordinary, int legacy) {
        var stock = ContainerPort.of(new SimpleItemContainer((short) 3));
        int total = DroppedItems.collect(world, new Vector3d(p).sub(1, 1, 1), new Vector3d(p).add(2, 2, 2), stock);
        test.expect(fitted(p) == 0 && total == 6 && count(stock, WIRE) == ordinary && count(stock, ITEM) == legacy,
            "breaking six saved faces at " + p + " returns " + ordinary + " ordinary and " + legacy
                + " legacy pieces, got " + total + " including " + count(stock, WIRE) + " ordinary");
    }

    private void wall(int lane, String id, boolean backed) {
        var p = cell(lane);
        put(step(p, NORTH), STONE, UP);
        if (backed) put(step(p, DOWN), STONE, UP);
        put(step(step(p, SOUTH), DOWN), STONE, UP);
        put(p, id, SOUTH);
    }

    private PlaceBlockEvent place(PretendPlayer visitor, int lane, ItemStack held, boolean cancel) {
        var p = step(cell(lane), SOUTH);
        visitor.stand(p.x + .5, p.y + 1, p.z + .5);
        var event = new PlaceBlockEvent(world.getChunkStore(), held, p, RotationTuple.NONE);
        if (cancel) event.setCancelled(true);
        var actor = visitor.ref().getReference();
        actor.getStore().invoke(actor, event);
        return event;
    }

    void use(PretendPlayer visitor, Runnable then) {
        wall(0, WIRE, true);
        wall(1, ITEM, true);
        wall(2, WIRE, false);
        var p = cell(3);
        prepareBranch(p, WIRE);
        put(new Vector3i(p).add(-1, -2, 0), STONE, UP);
        // Power comes in from the north on the floor. Only the ceiling reaches the display.
        put(step(step(p, NORTH), DOWN), STONE, UP);
        put(step(p, NORTH), WIRE, UP);
        put(step(step(p, NORTH), NORTH), "Signals_Constant", UP);
        put(step(step(p, SOUTH), UP), STONE, UP);
        put(step(p, SOUTH), WIRE, DOWN);
        put(step(step(p, SOUTH), SOUTH), "Signals_Display", UP);
        test.later(6, () -> {
            test.expect(SignalNetwork.of(world).strength(p.x, p.y, p.z) == 14
                    && SignalInputs.level(world, p.x, p.y, p.z + 2) == 0,
                "the ordinary floor run starts live with the ceiling display dark");
            click(visitor);
        });
        test.later(14, () -> {
            checkBridge(p, true);
            var hit = BlockHit.of(world, p, new Vector3d(p).add(.5, .5, .5), new Vector3d(1, 0, 0));
            var refund = ContainerPort.of(new SimpleItemContainer((short) 2));
            String result = SurfaceWires.adjust(world, p.x, p.y, p.z, hit, true, refund, false);
            test.expect(hit.face() == WEST && hit.x() > .3 && "peel".equals(result)
                    && count(refund, WIRE) == 1 && count(refund, ITEM) == 0,
                "peeling the east jumper returns exactly one Signal Wire");
        });
        test.later(22, () -> {
            checkBridge(p, false);
            clear();
        });
        test.later(27, () -> {
            collect();
            then.run();
        });
    }

    private void checkBridge(Vector3i p, boolean joined) {
        var network = SignalNetwork.of(world);
        int mask = bit(DOWN) | bit(UP) | (joined ? bit(EAST) : 0);
        var actual = List.of(network.surfaceLevel(p.x, p.y, p.z, DOWN), network.surfaceLevel(p.x, p.y, p.z, UP),
            network.surfaceLevel(p.x, p.y, p.z, EAST), SignalInputs.level(world, p.x, p.y, p.z + 2));
        var expected = joined ? List.of(14, 14, 14, 13) : List.of(14, 0, 0, 0);
        test.expect(fitted(p) == mask && actual.equals(expected),
            "ordinary floor, ceiling, jumper and display expected " + expected + ", got " + actual);
    }

    private void click(PretendPlayer visitor) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var head = store.getComponent(actor, HeadRotation.getComponentType());
        var player = store.getComponent(actor, Player.getComponentType());
        var home = new Vector3d(store.getComponent(actor, TransformComponent.getComponentType()).getPosition());
        var look = new Rotation3f(head.getRotation());
        var mode = player.getGameMode();
        var items = bar.getInventory();
        byte active = bar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var before = items.getItemStack(slot);
        try {
            if (active < 0) bar.setActiveSlot((byte) slot, actor, store);
            var down = new Rotation3f();
            down.setPitch((float) (-Math.PI / 2));
            head.setRotation(down);
            if (head.getDirection().y > -.99) {
                down.setPitch((float) (Math.PI / 2));
                head.setRotation(down);
            }
            if (mode != GameMode.Adventure) Player.setGameMode(actor, GameMode.Adventure, store);
            var held = new ItemStack(WIRE, 2);
            items.setItemStackForSlot(slot, held, false);
            var denied = place(visitor, 0, held, true);
            var stale = place(visitor, 0, new ItemStack(ITEM, 2), false);
            test.expect(denied.isCancelled() && stale.isCancelled() && held.equals(items.getItemStack(slot))
                    && fitted(cell(0)) == bit(NORTH),
                "cancelled or stale right-clicks cannot charge a wire or redirect the player's hand");
            var noFloor = place(visitor, 2, held, false);
            test.expect(!noFloor.isCancelled() && fitted(cell(2)) == bit(NORTH) && held.equals(items.getItemStack(slot)),
                "a missing corner backing leaves the supported next tread available for native placement");

            Player.setGameMode(actor, GameMode.Creative, store);
            items.setItemStackForSlot(slot, held, false);
            var fold = place(visitor, 0, held, false);
            var extend = place(visitor, 0, held, false);
            test.expect(fold.isCancelled() && !fold.isConsumeItem() && !extend.isCancelled()
                    && Blocks.isClear(Blocks.type(world, cell(0).x, cell(0).y, cell(0).z + 1))
                    && fitted(cell(0)) == (bit(NORTH) | bit(DOWN)) && held.equals(items.getItemStack(slot)),
                "creative turns once for free, then permits the next straight wire");

            Player.setGameMode(actor, GameMode.Adventure, store);
            items.setItemStackForSlot(slot, new ItemStack(ITEM, 1), false);
            var last = place(visitor, 1, items.getItemStack(slot), false);
            test.expect(last.isCancelled() && !last.isConsumeItem() && ItemStack.isEmpty(items.getItemStack(slot))
                    && fitted(cell(1)) == (bit(NORTH) | bit(DOWN)),
                "the final legacy wire on the hotbar pays for one face exactly once");
            bridge(visitor, head, items, slot);
        } finally {
            if (ItemStack.isEmpty(before)) items.removeItemStackFromSlot(slot, false);
            else items.setItemStackForSlot(slot, before, false);
            if (active < 0) bar.setActiveSlot(active, actor, store);
            if (player.getGameMode() != mode) Player.setGameMode(actor, mode, store);
            visitor.stand(home.x, home.y, home.z);
            head.setRotation(look);
        }
    }

    /** Stand west of the gap. Click the ceiling, then the exposed east backing between the two strips. */
    private void bridge(PretendPlayer visitor, HeadRotation head, ItemContainer items, short slot) {
        var p = cell(3);
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        visitor.stand(p.x - .5, p.y - 1, p.z + .5);
        var eye = BlockHit.eye(store, actor);
        if (!test.expect(eye != null, "sight the space between floor and ceiling")) return;
        items.setItemStackForSlot(slot, new ItemStack(WIRE, 2), false);
        int mask = bit(DOWN);
        for (var side : List.of(UP, EAST)) {
            var target = new Vector3d(p).add(.5 + .5 * side.dx, .5 + .5 * side.dy, .5);
            head.setRotation(Rotation3f.lookAt(target.sub(eye)));
            var seen = KineticPlacement.clicked(world, store, actor, p);
            var hit = seen == null ? null : BlockHit.of(world, store, actor, seen);
            if (!test.expect(step(p, side).equals(seen) && hit != null && hit.face() == side.opposite()
                    && hit.x() * side.dx + hit.y() * side.dy < -.49,
                    "aim at the free " + side + " backing, saw " + seen + " " + hit)) return;
            var event = new PlaceBlockEvent(world.getChunkStore(), items.getItemStack(slot), new Vector3i(p), RotationTuple.NONE);
            store.invoke(actor, event);
            mask |= bit(side);
            var left = items.getItemStack(slot);
            var data = SurfaceWires.at(world, p.x, p.y, p.z);
            boolean paid = side == UP ? !ItemStack.isEmpty(left) && WIRE.equals(left.getItemId()) && left.getQuantity() == 1
                : ItemStack.isEmpty(left);
            test.expect(event.isCancelled() && !event.isConsumeItem() && paid && fitted(p) == mask
                    && data != null && data.ordinaryFaces() == data.faces(),
                "right-click on " + side + " buys one ordinary wire and leaves " + Integer.bitCount(mask) + " paid faces");
        }
    }
}
