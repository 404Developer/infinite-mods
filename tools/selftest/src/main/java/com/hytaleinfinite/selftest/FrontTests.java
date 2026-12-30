package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionSyncData;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.BlockEntity;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.PropComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventItemMerging;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.CisternPage;
import com.hytaleinfinite.stowage.NetworkPage;
import com.hytaleinfinite.stowage.NetworkTool;
import com.hytaleinfinite.stowage.SharedPage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Inspect native networked entities, not the drawing plan, after real inventory and page actions. */
final class FrontTests {
    private static final long QUAD = pack(2054, 105, 2055), JARS = offset(QUAD, 4, 0, 0),
        PLAIN = offset(QUAD, 2, 0, 0), SINGLE = offset(QUAD, 7, 0, 0), BARREL = offset(QUAD, 11, 0, 0);
    private static final String IRON = "Ingredient_Bar_Iron", COPPER = "Ingredient_Bar_Copper";
    private final World world;
    private final VendingTests vending;
    private final PretendPlayer a, b;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer belt, pockets;
    private MachinePermissions.Registration claim;
    private int step, plainContacts;
    private List<Visual> previous;
    private record Visual(Ref<EntityStore> ref, String key, Vector3d at) {}

    FrontTests(World world, PretendPlayer a, PretendPlayer b, BiConsumer<Boolean,String> check) {
        this.world = world;
        vending = new VendingTests(world,check);
        this.a = a;
        this.b = b;
        this.check = check;
        PeerWorld.prepare(world, x(QUAD), y(QUAD), z(QUAD), () -> true);
    }

    private void test(boolean ok, String message) {
        check.accept(ok, "Front " + step + " / " + message);
    }

    private void put(long p, String id) {
        if (!Blocks.place(world, x(p), y(p), z(p), id, RotationTuple.NONE)) throw new AssertionError("Cannot place " + id);
    }

    private Cabinet store(long p) { return Cabinet.at(world, p); }

    private List<Visual> visuals(long p) {
        var result = new ArrayList<Visual>();
        var db = world.getEntityStore().getStore();
        var transform = TransformComponent.getComponentType();
        var face = p == 0 ? SOUTH : SOUTH.toWorld(Blocks.rotation(world, x(p), y(p), z(p)));
        db.forEachChunk(Query.and(transform, PropComponent.getComponentType()), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var at = chunk.getComponent(i, transform).getPosition();
                if (p == 0) {
                    if (at.z < 2067 || at.z > 2069 || at.y < 104 || at.y >= 120) continue;
                } else {
                    double dx = at.x - x(p) - .5, dz = at.z - z(p) - .5;
                    double dy = at.y - y(p) - .5;
                    double depth = dx * face.dx + dy * face.dy + dz * face.dz;
                    if (depth < .5 || depth > .6 || Math.abs(dx - face.dx * depth) > .5
                            || Math.abs(dy - face.dy * depth) > .5 || Math.abs(dz - face.dz * depth) > .5) continue;
                }
                var ref = chunk.getReferenceTo(i);
                var block = db.getComponent(ref, BlockEntity.getComponentType());
                var item = db.getComponent(ref, ItemComponent.getComponentType());
                var scale = db.getComponent(ref, EntityScaleComponent.getComponentType());
                var network = db.getComponent(ref, NetworkId.getComponentType());
                if (network == null || scale == null || !(scale.getScale() > 0 && scale.getScale() < 1)
                        || db.getComponent(ref, Intangible.getComponentType()) == null
                        || db.getComponent(ref, EntityStore.REGISTRY.getNonSerializedComponentType()) == null)
                    throw new AssertionError("Unprotected or invisible front prop at " + at);
                if (block != null && item == null) {
                    String key = block.getBlockTypeKey();
                    result.add(new Visual(ref, key.substring(key.lastIndexOf("Read") + 4), new Vector3d(at)));
                } else if (item != null && item.getItemStack().getQuantity() == 1
                        && db.getComponent(ref, PreventPickup.getComponentType()) != null
                        && db.getComponent(ref, PreventItemMerging.getComponentType()) != null) {
                    result.add(new Visual(ref, item.getItemStack().getItemId(), new Vector3d(at)));
                } else throw new AssertionError("Collectible or ambiguous cabinet prop " + at);
            }
        });
        return result;
    }

    private void expect(long p, String... keys) {
        var actual = visuals(p).stream().map(Visual::key).sorted().toList();
        test(actual.equals(List.of(keys).stream().sorted().toList()), "At " + p + " expected " + List.of(keys) + ", saw " + actual);
    }

    private void hand(ItemStack item) { belt.setItemStackForSlot((short) 0, item, false); }
    private void aim(long p, int x, int y, boolean sneak) {
        var pose = Blocks.rotation(world, x(p), y(p), z(p));
        var face = SOUTH.toWorld(pose);
        var across = EAST.toWorld(pose);
        var up = UP.toWorld(pose);
        a.stand(x(p) + .5 + face.dx * 2, y(p) + (face.dy == 0 ? 0 : face.dy > 0 ? 1 : -4), z(p) + .5 + face.dz * 2);
        var ref = a.ref().getReference();
        var movement = new MovementStates();
        movement.crouching = sneak;
        ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType()).setMovementStates(movement);
        var point = new Vector3d(x(p) + .5, y(p) + .5, z(p) + .5)
            .add(.5 * face.dx, .5 * face.dy, .5 * face.dz)
            .add(x * across.dx / 32d, x * across.dy / 32d, x * across.dz / 32d)
            .add((y - 16) * up.dx / 32d, (y - 16) * up.dy / 32d, (y - 16) * up.dz / 32d);
        ref.getStore().getComponent(ref, HeadRotation.getComponentType())
            .setRotation(Rotation3f.lookAt(BlockHit.eye(ref.getStore(), ref), point));
    }

    private void tap(long p, int x, int y) {
        aim(p, x, y, true);
        var page = SharedPage.placed(a.ref(), BlockModule.getBlockEntity(world, x(p), y(p), z(p)));
        test(page == null, "Crouched quick transfer targeted at " + x + ", " + y);
    }

    /** Run the installed block interaction as well as the direct factory tests. */
    private void use(int height, boolean sneak) {
        aim(QUAD, -7, height, sneak);
        var ref = a.ref().getReference();
        var at = new BlockPosition(x(QUAD), y(QUAD), z(QUAD));
        var block = Blocks.type(world, at.x, at.y, at.z);
        var root = RootInteraction.getAssetMap().getAsset(block.getInteractions().get(InteractionType.Use));
        test(root != null && root.toPacket().requireNewClick, "Use requires a fresh click");
        boolean[] ran = {false};
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!ref.equals(chunk.getReferenceTo(i))) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Use, buffer);
                var meta = context.getMetaStore();
                meta.putMetaObject(Interaction.TARGET_CHUNK_GRID, world.getChunkStore());
                meta.putMetaObject(Interaction.TARGET_BLOCK, at);
                meta.putMetaObject(Interaction.TARGET_BLOCK_RAW, at);
                meta.putMetaObject(Interaction.TARGET_BLOCK_TYPE, block);
                meta.putMetaObject(Interaction.TARGET_BLOCK_ROTATION_INDEX, RotationTuple.NONE_INDEX);
                var chain = manager.initChain(InteractionType.Use, context, root, -1, at, false);
                if (!manager.applyRules(context, chain.getChainData(), InteractionType.Use, root)) return;
                var first = chain.getOrCreateInteractionEntry(0);
                var hit = new InteractionSyncData(first.getServerState());
                hit.blockPosition = at;
                hit.chunkGridNetworkId = context.getTargetChunkGridNetworkId();
                hit.state = InteractionState.Finished;
                hit.progress = 1;
                if (!first.setClientState(hit)) return;
                manager.executeChain(ref, buffer, chain);
                ran[0] = !Interaction.failed(chain.getServerState());
            }
        });
        test(ran[0], "Native block Use with a synchronised player");
    }

    private void begin() {
        if (a.hasPage()) a.dismiss();
        if (b.hasPage()) b.dismiss();
        a.keepUp(true);
        b.keepUp(true);
        var ref = a.ref().getReference();
        var db = ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, db);
        var hot = db.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte) 0, ref, db);
        belt = hot.getInventory();
        pockets = db.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        belt.clear();
        pockets.clear();
        for (var p : List.of(QUAD, JARS, SINGLE, BARREL)) {
            put(offset(p, DOWN), "Rock_Stone");
            put(offset(p, 0, -1, 2), "Rock_Stone");
            if (p == BARREL) for (var d : List.of(NORTH, EAST, WEST))
                put(offset(p, 2 * d.dx, -1, 2 * d.dz), "Rock_Stone");
        }
        put(QUAD, Cabinet.DRAWER + "_4");
        put(offset(PLAIN, DOWN), "Rock_Stone");
        put(PLAIN, "Stowage_Field_Barrel");
        put(JARS, "Stowage_Fluid_Drawer_4");
        put(SINGLE, Cabinet.DRAWER);
        put(BARREL, "Stowage_Iron_Limited_Barrel_3");
        b.stand(x(QUAD) + .5, y(QUAD), z(QUAD) + 2.5);
        aim(QUAD, -7, 9, false);
    }

    private void seed() {
        hand(new ItemStack(IRON, 37));
        tap(QUAD, -7, 5);
        test(store(QUAD).count(3) == 1 && belt.getItemStack((short) 0).getQuantity() == 36, "Pull stores one");
        tap(QUAD, -7, 9);
        test(store(QUAD).count(3) == 37 && store(QUAD).count(0) == 0 && Containers.stacks(belt).isEmpty(),
            "Face stores only the remainder of the active stack");
        hand(new ItemStack(COPPER, 8));
        tap(QUAD, -7, 9);
        test(store(QUAD).count(3) == 37 && belt.getItemStack((short) 0).getQuantity() == 8, "Type mismatch leaves the hand alone");
        tap(QUAD, 7, 23);
        test(store(QUAD).count(0) == 8, "Top front receives copper separately");
        test(Cabinet.toggleLock(world, QUAD, a.ref().getUuid(), null), "Lock a stock sample");
        tap(QUAD, 7, 23);
        test(store(QUAD).locked() && store(QUAD).count(0) == 0, "All eight returned, still locked");
        var tanks = FluidLookup.findAll(world, x(JARS), y(JARS), z(JARS), null);
        test(tanks.size() == 4 && tanks.get(3).insert("Water", 1234, false) == 1234, "Actual water in cell four");
        var item = ItemLookup.find(world, x(SINGLE), y(SINGLE), z(SINGLE), null);
        test(item.insert(new ItemStack(IRON, 11), false) == 11, "Load a single front by port");
        aim(QUAD, -7, 9, false);
        var menu = SharedPage.placed(a.ref(), BlockModule.getBlockEntity(world, x(QUAD), y(QUAD), z(QUAD)));
        test(menu != null && store(QUAD).count(3) == 37, "Ordinary Use opens a page");
        a.open(menu);
    }

    private void link(long p) {
        hand(new ItemStack(NetworkTool.LINK));
        aim(p, 7, 23, false);
        var page = NetworkPage.open(world, a.ref(), new Vector3i(x(p), y(p), z(p)));
        test(page != null, "Open the Linking Tool");
        a.open(page);
    }

    private void face(Direction direction) {
        for (var pose : RotationTuple.VALUES) {
            if (UP.toWorld(pose) != UP || SOUTH.toWorld(pose) != direction) continue;
            if (!pose.equals(Blocks.rotation(world, x(BARREL), y(BARREL), z(BARREL)))) {
                test(Blocks.reorient(world, x(BARREL), y(BARREL), z(BARREL), pose), "Turn three-way barrel " + direction);
            }
            hand(new ItemStack(IRON, 2));
            tap(BARREL, 0, 5);
            test(belt.getItemStack((short) 0).getQuantity() == 1, "Wide pull accepts one");
            tap(BARREL, -7, 9);
            hand(new ItemStack(COPPER, 3));
            tap(BARREL, -7, 23);
            test(store(BARREL).count(0) == 0 && store(BARREL).count(1) == 3 && store(BARREL).count(2) == 2,
                "Opposite ends of a wide front and a distinct upper cell " + direction);
            return;
        }
        throw new AssertionError("No horizontal turn");
    }

    private void inspectTurn() {
        expect(BARREL, COPPER, "Digit3", "Level1", IRON, "Digit2", "Level1");
        var pose = Blocks.rotation(world, x(BARREL), y(BARREL), z(BARREL));
        var face = SOUTH.toWorld(pose);
        var across = EAST.toWorld(pose);
        for (var part : visuals(BARREL)) {
            double dx = part.at.x - x(BARREL) - .5, dz = part.at.z - z(BARREL) - .5;
            double side = dx * across.dx + dz * across.dz;
            boolean low = part.at.y < y(BARREL) + .5;
            test(dx * face.dx + dz * face.dz > .5 && Math.abs(side + (low ? 0 : 7 / 32d)) < .001,
                "All parts follow the physical front " + face);
        }
        tap(BARREL, -7, 19);
        test(store(BARREL).count(1) == 2, "Empty hand on pull takes one");
        tap(BARREL, -7, 23);
        tap(BARREL, 7, 9);
        test(store(BARREL).contents().isEmpty(), "Empty hand on body takes the balance");
    }

    private static long tile(int x, int y) { return pack(2052 + x, 104 + y, 2067); }

    private void row(int row, boolean build) {
        for (int i = 0; i < 16; i++) {
            long p = tile(i, row);
            if (build) {
                if (row == 0) put(offset(p, DOWN), "Rock_Stone");
                put(p, Cabinet.DRAWER + "_4");
            }
            var items = ItemLookup.find(world, x(p), y(p), z(p), null);
            for (var id : List.of(IRON, COPPER, "Rock_Stone", "Ingredient_Bar_Gold")) {
                var stock = new ItemStack(id, 11);
                if (build) {
                    if (items.insert(stock, false) != 11) throw new AssertionError("Wall rejected " + id);
                } else {
                    int n = p == tile(7, 7) && id.equals(IRON) ? 12 : 11;
                    var paid = items.extract(20, s -> s.getItemId().equals(id), false);
                    if (!stock.withQuantity(n).equals(paid)) throw new AssertionError("Wall balance " + id);
                }
            }
            if (!build) put(p, "air");
        }
    }

    private void visitWall() {
        put(pack(2059, 109, 2072), "Rock_Stone");
        a.stand(2059.5, 110, 2072.5);
        b.stand(2059.5, 110, 2072.5);
        for (var player : List.of(a, b)) {
            var ref = player.ref().getReference();
            ref.getStore().getComponent(ref, HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(0, 0, -1));
        }
    }

    private void stress() {
        if (step >= 340 && step < 356) row(step - 340, true);
        if (step >= 458 && step < 474) row(473 - step, false);
        switch (step) {
            case 360 -> {
                test(visuals(0).isEmpty(), "No displays behind a 256-drawer wall");
                visitWall();
            }
            case 390 -> {
                previous = visuals(0);
                test(previous.size() == 504 && visuals(tile(7, 7)).size() == 12, "Two viewers see 42 complete fronts within "
                    + "the 512-prop budget, including the aimed drawer / " + previous.size() + " aimed " + visuals(tile(7, 7)).size());
            }
            case 423 -> {
                var current = visuals(0);
                test(current.size() == previous.size() && current.containsAll(previous),
                    "No entity replaced or moved over three more sweeps");
                var p = tile(7, 7);
                test(ItemLookup.find(world, x(p), y(p), z(p), null).insert(new ItemStack(IRON), false) == 1, "Change one physical balance");
            }
            case 439 -> {
                var current = visuals(0);
                test(current.size() == previous.size() && current.stream().filter(v -> !previous.contains(v)).count() == 1
                     && previous.stream().allMatch(v -> v.ref.isValid()) && current.stream().anyMatch(v -> v.key.equals("Pair12")),
                     "One glyph changes in place, all other props untouched");
                a.stand(2054.5, 105, 2057.5);
                b.stand(2054.5, 105, 2057.5);
            }
            case 455 -> {
                test(visuals(0).isEmpty() && previous.stream().noneMatch(v -> v.ref.isValid()),
                    "Distant wall retains no props");
                expect(QUAD, COPPER, "Digit0", "Level0", "Lock", "Pair37");
            }
            case 480 -> {
                test(visuals(0).isEmpty() && store(tile(7, 7)) == null, "Dismantled the balanced wall");
                aim(QUAD, -7, 9, false);
                var ref = a.ref().getReference();
                ref.getStore().getComponent(ref, HeadRotation.getComponentType()).setRotation(new Rotation3f());
                belt.clear();
                pockets.clear();
            }
        }
    }

    void play(int tick) {
        step = tick;
        vending.play(tick);
        if (tick >= 332 && tick <= 357) vertical(tick);
        switch (tick) {
            case 0 -> begin();
            case 5 -> seed();
            case 22 -> {
                expect(QUAD, COPPER, "Digit0", "Level0", "Lock", IRON, "Pair37", "Level1");
                expect(SINGLE, IRON, "Pair11", "Level1");
                expect(JARS, "Infinite_Canister_Water", "Pair12", "Pair34", "Level2");
                test(a.text("Detail").contains("Front 4"), "Ordinary Use selected the aimed fourth front / " + a.text("Detail"));
                previous = visuals(QUAD);
            }
            case 37 -> {
                test(visuals(QUAD).containsAll(previous), "Two observers and unchanged stock retain all references");
                a.click("Readout");
            }
            case 52 -> {
                expect(QUAD, COPPER, "Digit0", "Level0", "Lock", IRON, "Level1");
                a.click("Display");
            }
            case 67 -> {
                expect(QUAD, COPPER, "Digit0", "Level0", "Lock", "Level1");
                a.click("Readout");
            }
            case 82 -> {
                expect(QUAD, COPPER, "Digit0", "Level0", "Lock", "Pair37");
                a.dismiss();
            }
            case 90 -> {
                aim(JARS, -7, 9, false);
                hand(new ItemStack("Stowage_Capacity_8"));
                var menu = CisternPage.open(a.ref(), BlockModule.getBlockEntity(world, x(JARS), y(JARS), z(JARS)));
                test(menu != null, "Open a measured liquid cell");
                a.open(menu);
            }
            case 96 -> {
                test(a.text("Cell4Text").startsWith("Selected"), "Fluid menu targets the visible fourth front");
                a.click("Lock");
            }
            case 102 -> a.click("FitCapacity");
            case 117 -> {
                expect(JARS, "Infinite_Canister_Water", "Pair12", "Pair34", "Level1", "Lock", "Fitted1");
                a.dismiss();
                var liquid = FluidLookup.findAll(world, x(JARS), y(JARS), z(JARS), null).get(3);
                test(liquid.extract("Water", 1234, false) == 1234, "Drain the locked cell at its real fluid port");
            }
            case 131 -> {
                expect(JARS, "Infinite_Canister_Water", "Digit0", "Level0", "Lock", "Fitted1");
                link(JARS);
            }
            case 136 -> a.click("Locks");
            case 141 -> a.click("Upgrades");
            case 146 -> a.click("Samples");
            case 151 -> a.click("Fill");
            case 166 -> {
                expect(JARS, "Digit0");
                a.dismiss();
                hand(ItemStack.EMPTY);
                aim(QUAD, -7, 9, true);
                claim = MachinePermissions.register(c -> {
                    if (c.world() == world && c.x() == x(PLAIN) && c.y() == y(PLAIN) && c.z() == z(PLAIN)) plainContacts++;
                    return c.world() == world && c.x() == x(QUAD) && c.y() == y(QUAD)
                        && c.z() == z(QUAD) && a.ref().getUuid().equals(c.builder())
                        ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS;
                });
            }
            case 182 -> {
                expect(QUAD);
                tap(QUAD, -7, 9);
                test(store(QUAD).count(3) == 37 && Containers.stacks(pockets).size() == 1,
                    "Denied target stays concealed and loses nothing to the forbidden user");
                claim.close();
                test(store(PLAIN).displaySlot() < 0 && plainContacts == 0,
                    "An idle barrel with no display needs no observer permission checks, got " + plainContacts);
                put(PLAIN, "air");
                put(offset(PLAIN, DOWN), "air");
            }
            case 196 -> {
                expect(QUAD, COPPER, "Digit0", "Level0", "Lock", "Pair37");
                var removed = visuals(QUAD).stream().filter(v -> v.key.equals("Digit0") || v.key.equals(COPPER)).toList();
                for (var part : removed) part.ref.getStore().removeEntity(part.ref, RemoveReason.REMOVE);
                put(offset(SINGLE, SOUTH), "Rock_Stone");
            }
            case 210 -> {
                expect(QUAD, COPPER, "Digit0", "Level0", "Lock", "Pair37");
                expect(SINGLE);
                put(offset(SINGLE, SOUTH), "air");
            }
            case 217 -> face(SOUTH);
            case 236 -> face(EAST);
            case 255 -> face(NORTH);
            case 274 -> face(WEST);
            case 232, 251, 270, 289 -> inspectTurn();
            case 303 -> {
                test(Containers.stacks(pockets).stream().filter(s -> s.getItemId().equals(IRON)).mapToInt(ItemStack::getQuantity).sum() == 8
                    && Containers.stacks(pockets).stream().filter(s -> s.getItemId().equals(COPPER)).mapToInt(ItemStack::getQuantity).sum() == 20,
                    "One or a stack, all rotations balance");
                aim(SINGLE, 0, 16, true);
                hand(new ItemStack("Stowage_Packing_Tape"));
                var menu = SharedPage.placed(a.ref(), BlockModule.getBlockEntity(world, x(SINGLE), y(SINGLE), z(SINGLE)));
                test(menu != null, "A held tool still opens the menu while crouched");
                a.open(menu);
            }
            case 309 -> a.click("Controls");
            case 315 -> {
                expect(SINGLE, IRON, "Pair11", "Level1");
                a.click("PackStore");
            }
            case 331 -> {
                if (a.hasPage()) a.dismiss();
                expect(SINGLE);
                var cases = Containers.stacks(pockets).stream().filter(s -> s.getItemId().equals(Cabinet.DRAWER)).toList();
                test(store(SINGLE) == null && cases.size() == 1 && com.hytaleinfinite.stowage.Packed.read(cases.getFirst()).count(0) == 11,
                    "Tape returns the original eleven units once without display drops");
            }
            case 490 -> {
                hand(new ItemStack(IRON, 5));
                use(19, true);
            }
            case 511 -> {
                test(store(QUAD).count(1) == 1 && belt.getItemStack((short) 0).getQuantity() == 4 && !a.hasPage(),
                    "Use chain puts one on a crouched pull");
                use(23, true);
            }
            case 532 -> {
                test(store(QUAD).count(1) == 5 && Containers.stacks(belt).isEmpty() && !a.hasPage(),
                    "Use chain deposits only the held stack");
                use(23, true);
            }
            case 553 -> {
                test(store(QUAD).count(1) == 0 && store(QUAD).count(3) == 37 && Containers.stacks(pockets).size() == 1
                    && new ItemStack(IRON, 5).equals(Containers.stacks(pockets).getFirst()) && !a.hasPage(),
                    "Use chain collects exactly the five items in this compartment");
                use(9, false);
            }
            case 575 -> {
                test(a.hasPage() && a.text("Detail").contains("Front 4") && store(QUAD).count(3) == 37,
                    "Standing Use shows the selected drawer and never takes an item");
                a.dismiss();
            }
            case 584 -> {
                var ref = a.ref().getReference();
                ref.getStore().getComponent(ref, HeadRotation.getComponentType()).setRotation(new Rotation3f());
                pockets.clear();
            }
            default -> stress();
        }
    }

    private static final long FLOOR = pack(2053, 111, 2051), ROOF = pack(2058, 111, 2051);
    private static Vector3i at(long p) { return new Vector3i(x(p), y(p), z(p)); }

    private void placeFacing(long p, Direction face) {
        String id = Cabinet.DRAWER + "_4";
        var block = com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getAsset(id);
        var rotations = block.getVariantRotation().getRotations();
        test(java.util.Arrays.stream(rotations).map(SOUTH::toWorld).distinct().count() == 6, "All facing choices in loaded assets");
        var pose = java.util.Arrays.stream(rotations).filter(r -> SOUTH.toWorld(r) == face).findFirst().orElseThrow();
        put(offset(p, face.opposite()), "Rock_Stone");
        a.stand(x(p) + 2.5, y(p), z(p) + .5);
        test(a.place(new ItemStack(id), at(p), pose) && SOUTH.toWorld(Blocks.rotation(world,x(p),y(p),z(p))) == face,
            "Paid native placement facing " + face);
    }

    private boolean strike(long p, ItemStack held, boolean cancelled) {
        var actor = a.ref().getReference();
        var event = new DamageBlockEvent(world.getChunkStore(), held, at(p), Blocks.type(world, x(p), y(p), z(p)), 0, 1);
        event.setCancelled(cancelled);
        actor.getStore().invoke(actor, event);
        return event.isCancelled();
    }

    private void vertical(int tick) {
        switch (tick) {
            case 332 -> {
                belt.clear();
                pockets.clear();
                placeFacing(FLOOR, UP);
                placeFacing(ROOF, DOWN);
            }
            case 335 -> {
                hand(new ItemStack(COPPER, 4));
                pockets.setItemStackForSlot((short) 1, new ItemStack(COPPER, 7), false);
                pockets.setItemStackForSlot((short) 2, new ItemStack(IRON, 9), false);
                belt.setItemStackForSlot((short) 4, new ItemStack(COPPER, 13), false);
                tap(FLOOR, -7, 9);
                test(store(FLOOR).count(3) == 4, "First tap pays only the active slot");
                tap(FLOOR, -7, 9);
                test(store(FLOOR).count(3) == 24 && Containers.stacks(belt).isEmpty()
                    && Containers.stacks(pockets).equals(List.of(new ItemStack(IRON, 9))), "Second tap moves exact matches across both cargo areas");
                hand(new ItemStack(IRON, 6));
                aim(ROOF, 7, 23, false);
                var ceiling = BlockModule.getBlockEntity(world, x(ROOF), y(ROOF), z(ROOF));
                test(SharedPage.placed(a.ref(), ceiling) == null && store(ROOF).count(0) == 6 && store(ROOF).count(1) == 0,
                    "Standing Use starts an empty ceiling front using model-local axes");
                hand(new ItemStack(COPPER, 1));
                pockets.setItemStackForSlot((short) 4, new ItemStack(COPPER, 2), false);
                aim(FLOOR, -7, 9, false);
                var ref = BlockModule.getBlockEntity(world, x(FLOOR), y(FLOOR), z(FLOOR));
                test(SharedPage.placed(a.ref(),ref) == null && store(FLOOR).count(3) == 25
                    && SharedPage.placed(a.ref(),ref) == null && store(FLOOR).count(3) == 27,
                    "Standing double Use recognises only a matching, established sample");
                b.stand(x(ROOF) + .5, y(ROOF) - 4, z(ROOF) + .5);
            }
            case 353 -> {
                expect(FLOOR, COPPER, "Pair27", "Level1");
                expect(ROOF, IRON, "Digit6", "Level1");
                aim(FLOOR, -7, 9, false);
                var pick = new ItemStack("Tool_Pickaxe_Iron");
                hand(pick);
                test(!strike(FLOOR, pick, false) && !strike(FLOOR, null, false), "Neither a pick nor a mismatched hand is stolen");
                belt.clear();
                strike(FLOOR, null, true);
                var deny = MachinePermissions.register(c -> c.world() == world && c.x() == x(FLOOR) && c.z() == z(FLOOR)
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                try { test(!strike(FLOOR, null, false), "Leave denied interaction alone"); }
                finally { deny.close(); }
                test(store(FLOOR).count(3) == 27, "Cancelled, denied and tool hits did not touch stock");
                var actor = a.ref().getReference();
                BlockHarvestUtils.performBlockDamage(actor, actor, at(FLOOR), null, null, null, false, 1f, 0, false,
                    Blocks.sectionRef(world,x(FLOOR),y(FLOOR),z(FLOOR)), actor.getStore(), world.getChunkStore().getStore());
                test(store(FLOOR).count(3) == 26, "Bare hand harvest withdrawals intercept native damage");
                aim(ROOF, 7, 23, true);
                test(strike(ROOF, ItemStack.EMPTY, false) && store(ROOF).count(0) == 0, "Crouched hit collects the whole ceiling cell");
                test(strike(ROOF, null, false) && store(ROOF).count(0) == 0, "Repeating against an empty face leaves it intact");
                put(offset(ROOF,DOWN), "Rock_Stone");
                test(!strike(ROOF,null,false), "Occlusion never intercepts a hit");
                put(offset(ROOF,DOWN), "air");
                test(Containers.stacks(pockets).stream().mapToInt(ItemStack::getQuantity).sum() == 16, "9 + 1 + 6 paid once");
                a.stand(2054.5, 105, 2057.5);
                b.stand(2054.5, 105, 2057.5);
            }
        }
    }

    void verify() {
        vending.verify();
        test(SOUTH.toWorld(Blocks.rotation(world,x(FLOOR),y(FLOOR),z(FLOOR))) == UP && store(FLOOR).count(3) == 26
            && SOUTH.toWorld(Blocks.rotation(world,x(ROOF),y(ROOF),z(ROOF))) == DOWN && store(ROOF).count(0) == 0,
            "Paid vertical drawers, pose and exact balances survive restart");
        test(store(QUAD).locked() && store(QUAD).count(0) == 0 && store(QUAD).count(3) == 37
            && store(QUAD).hidden(3) && store(QUAD).showAmount(3) && !store(QUAD).showFill(3), "Saved choices and balances");
        var liquid = FluidLookup.findAll(world, x(JARS), y(JARS), z(JARS), null).get(3);
        test(liquid.amount() == 0 && liquid.capacity() == 32000 && liquid.insert("Lava", 1, true) == 0
            && liquid.insert("Water", 1, true) == 1, "Real lock and fittings survive concealment and restart");
        test(store(SINGLE) == null && store(tile(7, 7)) == null && visuals(0).isEmpty(), "No dismantled hosts in the saved world");
        expect(QUAD);
        expect(JARS);
    }
}
