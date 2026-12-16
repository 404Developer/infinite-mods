package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.gadgets.Gadgets;
import com.hytaleinfinite.kinetic.gadgets.WorkshopDoor;
import com.hytaleinfinite.signals.LeverInteraction;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Sliding door timing and a real Adventure hotbar, including stale confirmations and stock conservation. */
record GadgetTests(SelfTest test, World world, int x, int y, int z) {
    private static final String DIRT = "Soil_Dirt", STONE = "Rock_Stone", BRICK = "Rock_Stone_Brick";
    private static final String SHAFT = "Kinetic_Shaft", COPPER = "Ingredient_Bar_Copper";
    private static final int LEFT = 8, GATE = 5;

    int schedule() {
        int span = Math.max(10, world.getTps() / 2 + 7);
        test.step(2, this::build);
        test.step(10, () -> {
            for (String id : List.of(Gadgets.TERRAIN, Gadgets.PICKUP, Gadgets.GUIDE)) {
                var tool = Item.getAssetMap().getAsset(id);
                test.expect(tool != null && tool.getMaxStack() == 1, id + " loads as a single tool");
            }
            test.expect(paired(Blocks.DEFAULT_STATE) && solid(), "paired workshop doors block the centre");
            test.expect(Inspector.inspect(world, x + LEFT, y + 1, z + GATE).stream().anyMatch(s -> s.contains("2 wide")),
                "door probe describes both panels");
            test.expect(WorkshopDoor.toggle(world, x + LEFT + 1, y + 2, z + GATE), "use upper handle on right panel");
            var saved = panel();
            if (test.expect(saved != null && saved.latched(), "handle latches both panels")) {
                var data = WorkshopDoor.CODEC.encode(saved, new ExtraInfo());
                var copy = WorkshopDoor.CODEC.decode(data, new ExtraInfo());
                test.expect(copy.latched() && copy.mode() == 0 && data.equals(WorkshopDoor.CODEC.encode(saved.clone(), new ExtraInfo())),
                    "door latch and spring survive save and clone");
            }
        });
        test.step(13, () -> test.expect(paired("Opening") && solid(), "opening leaves stay solid until fully retracted"));
        test.step(10 + span, () -> {
            var state = SignalReadings.read(world, x + LEFT, y + 1, z + GATE, SignalReadings.Kind.ACTIVITY);
            test.expect(paired("Open") && !solid() && state != null && state.level() == 15, "passable door reads open");
            test.expect(WorkshopDoor.toggle(world, x + LEFT, y + 1, z + GATE), "lower handle releases both panels");
        });
        test.step(13 + span, () -> test.expect(paired("Closing") && !solid(), "door still passable while closing"));
        test.step(10 + 2 * span, () -> {
            test.expect(paired(Blocks.DEFAULT_STATE) && solid(), "door collision returns");
            cycle();
            cycle();
            test.expect(panel() != null && panel().mode() == 2 && !WorkshopDoor.toggle(world, x + LEFT, y + 1, z + GATE),
                "signal-only mode locks both handles");
            lever();
        });
        test.step(10 + 3 * span, () -> {
            test.expect(paired("Open") && !solid(), "one side input opens both leaves");
            lever();
        });
        test.step(10 + 4 * span, () -> {
            test.expect(paired(Blocks.DEFAULT_STATE), "signal loss closes the row");
            cycle();
            cycle();
            test.expect(WorkshopDoor.toggle(world, x + LEFT, y + 1, z + GATE), "set and open timed spring");
        });
        test.step(10 + 5 * span, () -> test.expect(paired("Open"), "timed handle opens the pair"));
        int end = 10 + 5 * span + 3 * world.getTps();
        test.step(end, () -> {
            test.expect(paired(Blocks.DEFAULT_STATE) && solid(), "spring closes the pair after three seconds");
            cycle();
            cycle();
        });
        return end + 2;
    }

    private void build() {
        for (int i = LEFT - 1; i <= LEFT + 1; i++) put(i, 0, GATE, STONE);
        put(LEFT, 1, GATE, Gadgets.DOOR);
        put(LEFT + 1, 1, GATE, Gadgets.DOOR);
        put(LEFT - 1, 1, GATE, "Signals_Lever");
        for (int i = 4; i <= 6; ++i) for (int j = 12; j <= 14; ++j) put(i, 1, j, DIRT);
        put(14, 1, 13, BRICK);
        put(22, 1, 13, SHAFT);
        for (int i : new int[]{5, 14, 22}) put(i, 1, 17, STONE);
        for (int i = 20; i <= 24; i++) for (int j = 21; j <= 24; j++) put(i, 1, j, STONE);
        put(22, 1, 19, STONE);
    }

    private void put(int i, int h, int j, String id) {
        test.place(x + i, y + h, z + j, id, Direction.UP);
    }

    private WorkshopDoor panel() { return WorkshopDoor.at(world, x + LEFT, y + 1, z + GATE); }

    private boolean paired(String state) {
        for (int i = LEFT; i <= LEFT + 1; ++i) {
            int a = x + i;
            if (!state.equals(Blocks.state(world, a, y + 1, z + GATE))
                    || WorkshopDoor.at(world, a, y + 2, z + GATE) == null) return false;
        }
        return true;
    }

    private boolean solid() {
        for (var box : Blocks.boxes(world, x + LEFT, y + 1, z + GATE)) {
            if (box.min.x < .5 && box.max.x > .5 && box.min.y < 1.8 && box.max.y > .1) return true;
        }
        return false;
    }

    private void cycle() {
        test.expect(WorkshopDoor.cycle(world, x + LEFT + 1, y + 1, z + GATE) != null, "wrench sets the spring");
    }

    private void lever() {
        test.expect(LeverInteraction.use(world, x + LEFT - 1, y + 1, z + GATE), "toggle workshop signal");
    }

    private int count(ItemContainer bag, String id) {
        int quantity = 0;
        for (short i = 0; i < bag.getCapacity(); ++i) {
            var stack = bag.getItemStack(i);
            if (!ItemStack.isEmpty(stack) && id.equals(stack.getItemId())) quantity += stack.getQuantity();
        }
        return quantity;
    }

    private int cells(int a, int b, int h, int radius, String id) {
        int count = 0;
        for (int i = a - radius; i <= a + radius; ++i) for (int j = b - radius; j <= b + radius; ++j) {
            var type = Blocks.type(world, x + i, y + h, z + j);
            if (type != null && id.equals(type.getId())) count++;
        }
        return count;
    }

    private static void slot(ItemContainer bag, short i, ItemStack stack) {
        if (Objects.equals(stack, bag.getItemStack(i))) return;
        if (ItemStack.isEmpty(stack)) bag.removeItemStackFromSlot(i, false);
        else bag.setItemStackForSlot(i, stack, false);
    }

    private static void stance(MovementStatesComponent movement, boolean crouch) {
        var state = new MovementStates();
        state.onGround = true;
        state.crouching = crouch;
        movement.setMovementStates(state);
    }

    private void click(PretendPlayer visitor, Vector3i at, boolean primary, String description) {
        test.expect(Gadgets.use(world, visitor.ref(), at, primary), description);
    }

    /** Execute the normal delayed transactions, restoring the entire affected inventory and body afterwards. */
    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var body = store.getComponent(ref, Player.getComponentType());
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (!test.expect(body != null && motion != null && head != null && hotbar != null, "gadget visitor has a hotbar")) {
            then.run();
            return;
        }
        var oldMode = body.getGameMode();
        var oldPosition = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var oldMotion = motion.getMovementStates();
        var oldRotation = new Rotation3f(head.getRotation());
        if (oldMode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        var bar = hotbar.getInventory();
        byte active = hotbar.getActiveSlot();
        short hand = (short) Math.max(0, active);
        short supply = (short) ((hand + 1) % bar.getCapacity());
        if (active < 0) hotbar.setActiveSlot((byte) hand, ref, store);
        var bag = InventoryComponent.getCombined(store, ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var before = new ItemStack[bag.getCapacity()];
        for (short i = 0; i < before.length; i++) {
            before[i] = bag.getItemStack(i);
            if (!ItemStack.isEmpty(before[i]) && (DIRT.equals(before[i].getItemId())
                    || BRICK.equals(before[i].getItemId()))) slot(bag, i, null);
        }
        var drops = new ArrayList<Ref<EntityStore>>();
        Runnable restore = () -> {
            for (var drop : drops) if (drop != null && drop.isValid()) store.removeEntity(drop, RemoveReason.REMOVE);
            for (short i = 0; i < before.length; i++) slot(bag, i, before[i]);
            if (active < 0) hotbar.setActiveSlot(active, ref, store);
            if (oldMode != GameMode.Adventure) Player.setGameMode(ref, oldMode, store);
            motion.setMovementStates(oldMotion);
            head.setRotation(oldRotation);
            visitor.stand(oldPosition.x, oldPosition.y, oldPosition.z);
            then.run();
        };
        stance(motion, false);
        head.setRotation(new Rotation3f());
        visitor.stand(x + 5.5, y + 2, z + 17.5);
        slot(bar, hand, new ItemStack(Gadgets.TERRAIN));
        slot(bar, supply, new ItemStack(DIRT, 8));
        var pad = new Vector3i(x + 5, y + 1, z + 13);
        var brick = new Vector3i(x + 14, y + 1, z + 13);
        var shaft = new Vector3i(x + 22, y + 1, z + 13);
        var tray = new Vector3i(x + 22, y + 1, z + 23);
        var rotation = Blocks.rotation(world, shaft.x, shaft.y, shaft.z);
        int click = Math.max(5, world.getTps() / 4 + 3);
        visitor.forgetParticles();
        test.later(3, () -> {
            test.expect(!Gadgets.use(world, visitor.ref(), shaft, false), "reject remote gadget input");
            click(visitor, pad, false, "preview an earth stroke");
            test.expect(!Gadgets.use(world, visitor.ref(), pad, false), "reject duplicate input in the same tick");
        });
        test.later(3 + click, () -> {
            test.expect(cells(5, 13, 2, 1, DIRT) == 0 && count(bag, DIRT) == 8
                && visitor.particles().stream().anyMatch(s -> s.startsWith("Kinetic_Blueprint_Outline ")),
                "private preview without world or inventory changes");
            click(visitor, pad, false, "attempt the stroke one short");
        });
        test.later(3 + 2 * click, () -> {
            test.expect(cells(5, 13, 2, 1, DIRT) == 0 && count(bag, DIRT) == 8, "all nine inputs are required");
            slot(bar, supply, new ItemStack(DIRT, 9));
            click(visitor, pad, false, "preview with stock");
        });
        test.later(3 + 3 * click, () -> {
            put(4, 2, 12, BRICK);
            click(visitor, pad, false, "change one cell before confirmation");
        });
        test.later(3 + 4 * click, () -> {
            test.expect(cells(5, 13, 2, 1, DIRT) == 0 && count(bag, DIRT) == 9, "changed plan only previews");
            click(visitor, pad, false, "confirm the reduced earth stroke");
        });
        test.later(3 + 5 * click, () -> {
            test.expect(cells(5, 13, 2, 1, DIRT) == 8 && cells(5, 13, 2, 1, BRICK) == 1 && count(bag, DIRT) == 1,
                "pay eight matching blocks and preserve the new obstacle");
            click(visitor, new Vector3i(pad).add(0, 1, 0), true, "turn the terrain dial");
        });
        test.later(3 + 6 * click, () -> {
            var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(bar.getItemStack(hand), new ExtraInfo()), new ExtraInfo());
            test.expect(Integer.valueOf(1).equals(saved.getFromMetadataOrNull("GadgetMode", Codec.INTEGER)),
                "tool mode survives an item save");
            visitor.stand(x + 14.5, y + 2, z + 17.5);
            slot(bar, hand, new ItemStack(Gadgets.GUIDE));
            slot(bar, supply, new ItemStack(BRICK, 3));
            click(visitor, brick, false, "preview a three-brick guide");
        });
        test.later(3 + 7 * click, () -> click(visitor, brick, false, "confirm guide"));
        test.later(3 + 8 * click, () -> {
            test.expect(cells(14, 13, 1, 2, BRICK) + cells(14, 13, 2, 2, BRICK) == 4
                && ItemStack.isEmpty(bar.getItemStack(supply)), "guide copies a row and charges three bricks");
            visitor.stand(x + 22.5, y + 2, z + 17.5);
            slot(bar, hand, new ItemStack(WrenchInteraction.ID));
            test.expect(Blocks.setState(world, shaft.x, shaft.y, shaft.z, "Reverse"),
                "model a stopped shaft after running in reverse");
            click(visitor, shaft, false, "turn the stationary shaft");
        });
        int shafts = count(bag, SHAFT);
        test.later(3 + 9 * click, () -> {
            test.expect(!rotation.equals(Blocks.rotation(world, shaft.x, shaft.y, shaft.z)), "wrench changes shaft axis");
            stance(motion, true);
            click(visitor, shaft, false, "preview dismantling");
        });
        test.later(3 + 10 * click, () -> {
            test.expect(Blocks.type(world, shaft.x, shaft.y, shaft.z) != BlockType.EMPTY, "first click keeps the shaft");
            click(visitor, shaft, false, "confirm dismantling");
        });
        int copper = count(bag, COPPER);
        test.later(3 + 11 * click, () -> {
            test.expect(Blocks.type(world, shaft.x, shaft.y, shaft.z) == BlockType.EMPTY && count(bag, SHAFT) == shafts + 1,
                "dismantle one shaft for exactly one refund");
            stance(motion, false);
            visitor.stand(x + 22.5, y + 2, z + 19.5);
            slot(bar, hand, new ItemStack(Gadgets.PICKUP));
            var drop = DroppedItems.spawn(world, new Vector3d(tray.x + .5, tray.y + 1.2, tray.z + .5),
                new Vector3d(), new ItemStack(COPPER, 3));
            drops.add(drop);
            if (drop != null) store.getComponent(drop, ItemComponent.getComponentType()).setPickupDelay(0);
        });
        test.later(3 + 12 * click, () -> click(visitor, tray, false, "collect visible drops"));
        test.later(3 + 13 * click, () -> {
            test.expect(count(bag, COPPER) == copper + 3 && drops.getFirst() != null && !drops.getFirst().isValid(),
                "pickup moves exactly one loose stack into the visitor's inventory");
            test.expect(WorkshopDoor.toggle(world, x + LEFT, y + 1, z + GATE), "open door for safety test");
        });
        int open = 3 + 13 * click + world.getTps() / 2 + 7;
        test.later(open, () -> {
            visitor.stand(x + LEFT + .5, y + 1, z + GATE + .5);
            test.expect(WorkshopDoor.toggle(world, x + LEFT, y + 1, z + GATE), "try closing on an occupant");
        });
        test.later(open + 4, () -> {
            test.expect(paired("Open") && panel() != null && panel().obstructed(), "both doors stay clear of the visitor");
            restore.run();
        });
    }
}
