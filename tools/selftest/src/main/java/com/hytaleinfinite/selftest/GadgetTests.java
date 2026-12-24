package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockPreviewVisibility;
import com.hypixel.hytale.protocol.BlockRotation;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.PlaceModeSelectInteraction;
import com.hypixel.hytale.protocol.SimpleInteraction;
import com.hypixel.hytale.protocol.UseBlockInteraction;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.protocol.packets.world.ServerSetBlock;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.builtin.audio.components.MusicPlayerBlock;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.io.adapter.PacketAdapters;
import com.hypixel.hytale.server.core.io.adapter.PlayerPacketWatcher;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockPlaceUtils;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.kinetic.workshop.Backtank;
import com.hytaleinfinite.kinetic.workshop.Headgear;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.GearAxles;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.assembly.Deployers;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.building.Cladding;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter;
import com.hytaleinfinite.kinetic.fluid.FluidPipe;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.gadgets.DriveFittings;
import com.hytaleinfinite.kinetic.gadgets.DrivePlacement;
import com.hytaleinfinite.kinetic.gadgets.Gadgets;
import com.hytaleinfinite.kinetic.gadgets.WrenchPage;
import com.hytaleinfinite.kinetic.power.ValveHandle;
import com.hytaleinfinite.kinetic.gadgets.WorkshopDoor;
import com.hytaleinfinite.kinetic.power.EnclosedDrives;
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

    private void wrenchCatalog() {
        var missed = new java.util.TreeSet<String>();
        var oversized = new java.util.TreeSet<String>();
        int ores = 0, parts = 0;
        for (var entry : Item.getAssetMap().getAssetMap().entrySet()) {
            var item = entry.getValue();
            String id = entry.getKey();
            if (!id.startsWith("Kinetic_") || !id.equals(item.getId()) || item.isState() || !item.hasBlockType()
                    || item.getCategories() == null || item.getCategories().length == 0) continue;
            var block = BlockType.getAssetMap().getAsset(item.getBlockId());
            if (block == null || block.isUnknown()) {
                missed.add(id);
                continue;
            }
            // Natural ore must pay the mining cost, including when placed in Creative.
            if (id.startsWith("Kinetic_Zinc_Ore_")) {
                ores++;
                if (Gadgets.wrenchable(block.getId())) missed.add(id);
                continue;
            }
            parts++;
            if (!Gadgets.wrenchable(block.getId())) missed.add(id);
            var hit = BlockBoundingBoxes.getAssetMap().getAsset(block.getHitboxTypeIndex());
            if (hit == null || hit.protrudesUnitBox() && !Gadgets.DOOR.equals(block.getId())) oversized.add(id);
        }
        test.expect(parts >= 705 && ores == 8 && missed.isEmpty(),
            "wrench recognizes " + parts + " visible placeable parts and leaves " + ores + " ores for mining · " + missed);
        test.expect(oversized.isEmpty(), "multi-cell wrench pickups have explicit handling · " + oversized);
    }

    int schedule() {
        int span = Math.max(10, world.getTps() / 2 + 7);
        test.step(2, this::build);
        test.step(3, this::wrenchCatalog);
        mixedDoors(span);
        test.step(10, () -> {
            for (String id : com.hytaleinfinite.kinetic.GroundMaterials.NATURAL) {
                var block = Item.getAssetMap().getAsset(id);
                test.expect(block != null && block.hasBlockType() && id.equals(block.getBlockId()),
                    "the natural terrain palette has a native placeable item for " + id);
            }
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
        put(LEFT, 0, GATE + 2, STONE);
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
            String expected = (i == LEFT ? "Left" : "Right") + (Blocks.DEFAULT_STATE.equals(state) ? "Closed" : state);
            if (!expected.equals(Blocks.state(world, a, y + 1, z + GATE))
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

    /** Four quarter turns on both axes, including a crosswise or opposite-facing mate. */
    private void mixedDoors(int span) {
        for (int turn = 0; turn < 4; turn++) {
            int a = x + 2 + 7 * turn;
            exercise(new Gate(a, z + 2, Direction.EAST, turn, (turn + 1) % 4), span);
            exercise(new Gate(a, z + 8, Direction.SOUTH, turn, (turn + 2) % 4), span);
        }
        // Removing a mate while open should never replace or reorient the survivor.
        var gate = new Gate(x + 17, z + 5, Direction.EAST, 1, 0);
        test.step(2, () -> buildGate(gate));
        test.step(10, () -> test.expect(WorkshopDoor.toggle(world, gate.x, y + 1, gate.z), "open removable pair"));
        test.step(10 + span, () -> {
            checkGate(gate, "Open");
            test.expect(Blocks.place(world, gate.x + 1, y + 1, gate.z, "air", Direction.UP), "remove the right leaf");
        });
        test.step(14 + span, () -> {
            test.expect("Open".equals(Blocks.state(world, gate.x, y + 1, gate.z))
                && turn(1).equals(Blocks.rotation(world, gate.x, y + 1, gate.z))
                && WorkshopDoor.at(world, gate.x + 1, y + 2, gate.z) == null
                && Blocks.type(world, gate.x + 1, y + 2, gate.z) == BlockType.EMPTY,
                "survivor reverts to its solo track, missing upper half is clear");
            test.expect(WorkshopDoor.toggle(world, gate.x, y + 2, gate.z), "operate surviving upper handle");
        });
        test.step(10 + 2 * span, () -> {
            test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, gate.x, y + 1, gate.z))
                && solidAt(Blocks.boxes(world, gate.x, y + 1, gate.z), 2, .5, 1.7), "single door closes normally");
            test.expect(Blocks.place(world, gate.x + 1, y + 1, gate.z, Gadgets.DOOR, turn(0)), "refit right leaf");
        });
        test.step(14 + 2 * span, () -> checkGate(gate, Blocks.DEFAULT_STATE));
    }

    private record Gate(int x, int z, Direction along, int first, int second) {
        int x(int i) { return x + i * along.dx; }
        int z(int i) { return z + i * along.dz; }
    }

    private static RotationTuple turn(int index) {
        return RotationTuple.of(Rotation.ofDegrees(90 * index), Rotation.None, Rotation.None);
    }

    private void buildGate(Gate gate) {
        // Vary placement order as well as facing.
        for (int i = 0; i < 2; i++) {
            int side = (gate.first + i) % 2;
            int a = gate.x(side), c = gate.z(side);
            test.place(a, y, c, STONE, Direction.UP);
            test.expect(Blocks.place(world, a, y + 1, c, Gadgets.DOOR, turn(side == 0 ? gate.first : gate.second)),
                "set workshop panel " + side + " in " + gate);
        }
    }

    private void exercise(Gate gate, int span) {
        test.step(2, () -> {
            buildGate(gate);
            test.place(gate.x(2), y, gate.z(2), STONE, Direction.UP);
            test.place(gate.x(2), y + 1, gate.z(2), "Signals_Lever", Direction.UP);
        });
        test.step(10, () -> {
            checkGate(gate, Blocks.DEFAULT_STATE);
            test.expect(WorkshopDoor.toggle(world, gate.x(1), y + 2, gate.z(1)), "mixed pair upper handle " + gate);
        });
        test.step(13, () -> checkGate(gate, "Opening"));
        test.step(10 + span, () -> {
            checkGate(gate, "Open");
            test.expect(WorkshopDoor.toggle(world, gate.x, y + 1, gate.z), "mixed pair opposite handle " + gate);
        });
        test.step(13 + span, () -> checkGate(gate, "Closing"));
        test.step(10 + 2 * span, () -> {
            checkGate(gate, Blocks.DEFAULT_STATE);
            test.expect(LeverInteraction.use(world, gate.x(2), y + 1, gate.z(2)), "power the second leaf " + gate);
        });
        test.step(10 + 3 * span, () -> {
            checkGate(gate, "Open");
            test.expect(!WorkshopDoor.toggle(world, gate.x, y + 1, gate.z), "signal locks both handles " + gate);
            test.expect(LeverInteraction.use(world, gate.x(2), y + 1, gate.z(2)), "release second input " + gate);
        });
        test.step(10 + 4 * span, () -> checkGate(gate, Blocks.DEFAULT_STATE));
    }

    private void checkGate(Gate gate, String phase) {
        boolean clear = "Open".equals(phase) || "Closing".equals(phase);
        boolean moving = "Opening".equals(phase) || "Closing".equals(phase);
        int across = gate.along.axis();
        for (int i = 0; i < 2; ++i) {
            int a = gate.x(i), b = y + 1, c = gate.z(i);
            var rotation = turn(i == 0 ? gate.first : gate.second);
            var outer = i == 0 ? gate.along.opposite() : gate.along;
            var expected = WorkshopDoor.pairedState(world, a, b, c, outer, phase);
            var block = Blocks.type(world, a, b, c);
            var actual = Blocks.state(world, a, b, c);
            String label = gate + " leaf " + i + " " + expected;
            if (!test.expect(block != null && expected.equals(actual) && rotation.equals(Blocks.rotation(world, a, b, c))
                    && Blocks.origin(world, a, b + 1, c) == BlockPos.pack(a, b, c)
                    && Blocks.spaces(world, a, b, c).length == 2
                    && moving == (block.getCustomModelAnimation() != null)
                    && (!moving || !block.isLooping() && block.getCustomModelAnimationSpeed() > 0),
                    label + " model, animation and stable two-cell footprint (got " + actual + ")")) continue;
            var boxes = Blocks.boxes(world, a, b, c);
            var hit = BlockBoundingBoxes.getAssetMap().getAsset(block.getInteractionHitboxTypeIndex());
            var variant = hit == null ? null : hit.get(rotation.index());
            Box[] targets = variant == null ? new Box[0] : variant.hasDetailBoxes() ? variant.getDetailBoxes()
                : new Box[]{variant.getBoundingBox()};
            boolean correct = true;
            for (double h : new double[]{.125, .75, 1.6, 1.92}) {
                double edge = i == 0 ? .04 : .96;
                correct &= solidAt(boxes, across, edge, h);
                for (double at : new double[]{.13, .5, .87, 1 - edge}) {
                    correct &= solidAt(boxes, across, at, h) != clear && solidAt(targets, across, at, h);
                }
            }
            if (clear) for (var box : boxes) {
                if (box.min.y < 1.96 && box.max.y > 0 && (i == 0 ? box.max.get(across) > .126 : box.min.get(across) < .874)) {
                    correct = false;
                }
            }
            test.expect(correct, label + " holds the outer post, clear centre and full-height interaction target");
        }
    }

    private static boolean solidAt(Box[] boxes, int across, double point, double height) {
        int depth = 2 - across;
        for (var box : boxes) {
            if (box.min.get(across) <= point && box.max.get(across) >= point && box.min.y <= height
                    && box.max.y >= height && box.min.get(depth) <= .5 && box.max.get(depth) >= .5) return true;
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
            click(visitor, shaft, true, "pick up a shaft in one crouched action");
        });
        test.later(3 + 10 * click, () -> {
            test.expect(Blocks.type(world, shaft.x, shaft.y, shaft.z) == BlockType.EMPTY && count(bag, SHAFT) == shafts + 1,
                "one crouched action picks up the stopped shaft");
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
            var right = new Vector3i(x + LEFT + 1, y + 2, z + GATE);
            test.expect(!Gadgets.useDoor(world, visitor.ref(), right), "ignore a remote door handle");
            visitor.stand(x + LEFT + .5, y + 1, z + GATE + 2.5);
            test.expect(Gadgets.useDoor(world, visitor.ref(), right), "open both panels from the upper right handle");
        });
        int open = 3 + 13 * click + world.getTps() / 2 + 7;
        test.later(open, () -> {
            test.expect(paired("Open") && Gadgets.useDoor(world, visitor.ref(), new Vector3i(x + LEFT, y + 1, z + GATE)),
                "close through the open left half");
            visitor.stand(x + LEFT + 1, y + 1, z + GATE + .5);
        });
        test.later(open + 4, () -> {
            test.expect(paired("Open") && panel() != null && panel().obstructed(), "both doors stay clear of the visitor");
            visitor.stand(x + LEFT + .5, y + 1, z + GATE + 2.5);
        });
        test.later(open + 8, () -> {
            test.expect(paired("Closing") && !solid(), "resume both panels after the visitor steps clear");
            visitor.stand(x + LEFT + 1.5, y + 1, z + GATE + .5);
        });
        test.later(open + 11, () -> {
            test.expect(paired("Open") && !solid(), "entering the right side cancels both closing panels");
            visitor.stand(x + LEFT + .5, y + 1, z + GATE + 2.5);
        });
        test.later(open + 18 + world.getTps() / 2, () -> {
            test.expect(paired(Blocks.DEFAULT_STATE) && solid(), "door seals after the last occupant leaves");
            var lime = new Vector3i(x + 5, y + 3, z + 13);
            test.place(lime.x, lime.y, lime.z, "Rock_Lime", Direction.UP);
            visitor.stand(lime.x + .5, lime.y - 1, lime.z + 4.5);
            stance(motion, true);
            slot(bar, hand, new ItemStack(Gadgets.TERRAIN));
            click(visitor, lime, true, "sample natural lime with the terrain tool");
            test.later(click, () -> {
                test.expect("Rock_Lime".equals(bar.getItemStack(hand).getFromMetadataOrNull("GadgetSample", Codec.STRING)),
                    "the native lime material travels with the tool");
                test.place(lime.x, lime.y, lime.z, "air", Direction.UP);
                beach(visitor, bar, hand, supply, motion, lime, click, "Soil_Sand",
                    () -> beach(visitor, bar, hand, supply, motion, lime, click, "Soil_Gravel",
                        () -> fittings(visitor, bar, hand, motion, head, click, restore)));
            });
        });
    }

    private void beach(PretendPlayer visitor, ItemContainer bar, short hand, short supply,
                       MovementStatesComponent motion, Vector3i at, int click, String id, Runnable then) {
        stance(motion, true);
        test.expect(DIRT.equals(Blocks.type(world, at.x, at.y - 1, at.z).getId()),
            "use the existing raised ground as the beach floor");
        test.place(at.x, at.y, at.z, id, Direction.UP);
        slot(bar, hand, new ItemStack(Gadgets.TERRAIN).withMetadata("GadgetSize", Codec.INTEGER, 0)
            .withMetadata("GadgetMode", Codec.INTEGER, 3));
        var one = new ItemStack(id, 1);
        slot(bar, supply, one);
        click(visitor, at, true, "sample a supported beach block · " + id);
        test.later(click, () -> {
            test.expect(id.equals(bar.getItemStack(hand).getFromMetadataOrNull("GadgetSample", Codec.STRING)),
                "terrain tool stores the beach material · " + id);
            stance(motion, false);
            test.place(at.x, at.y, at.z, STONE, Direction.UP);
            click(visitor, at, false, "preview resurfacing with " + id);
        });
        test.later(2 * click, () -> {
            test.place(at.x, at.y - 1, at.z, "air", Direction.UP);
            click(visitor, at, false, "remove the supporting floor before confirmation");
        });
        test.later(3 * click, () -> {
            test.expect(STONE.equals(Blocks.type(world, at.x, at.y, at.z).getId()) && one.equals(bar.getItemStack(supply)),
                "a missing floor rejects loose ground without charging · " + id);
            test.place(at.x, at.y - 1, at.z, DIRT, Direction.UP);
            click(visitor, at, false, "preview the supported beach again");
        });
        test.later(4 * click, () -> click(visitor, at, false, "confirm a supported " + id + " surface"));
        test.later(5 * click, () -> {
            test.expect(id.equals(Blocks.type(world, at.x, at.y, at.z).getId()) && count(bar, id) == 0,
                "resurface one cell with exactly one supported " + id);
            test.place(at.x, at.y, at.z, "air", Direction.UP);
            then.run();
        });
    }

    private void fittings(PretendPlayer visitor, ItemContainer bar, short hand, MovementStatesComponent motion,
                          HeadRotation head, int click, Runnable restore) {
        var ref = visitor.ref().getReference();
        var at = new Vector3i(x + 7, y + 4, z + 22);
        var shaft = new Vector3i(at).add(1, 0, 0);
        var end = new Vector3i(at).add(4, 0, 0);
        var cog = "Kinetic_Large_Cogwheel";
        var caseStack = new ItemStack("Kinetic_Verdigris_Casing", 3);
        var drive = RotationTuple.get(Blocks.rotationFacing(Direction.EAST));
        var side = RotationTuple.get(Blocks.rotationFacing(Direction.UP));
        var south = new Vector3i(0, 0, 1);
        stance(motion, false);
        for (int i = -1; i < 6; i++) {
            test.place(at.x + i, at.y, at.z, switch (i) {
                case -1 -> "Kinetic_Creative_Motor";
                case 0 -> cog;
                case 1, 3 -> SHAFT;
                case 2 -> "Kinetic_Encased_Shaft";
                default -> "air";
            }, Direction.EAST);
        }
        put(7, 1, 26, STONE);
        put(8, 1, 26, STONE);
        visitor.stand(at.x + .5, at.y - 2, at.z + 4.5);
        slot(bar, hand, caseStack);
        java.util.function.BiFunction<Vector3i, Double, PlaceBlockEvent> place = (from, fraction) -> {
            var eye = BlockHit.eye(ref.getStore(), ref);
            head.setRotation(Rotation3f.lookAt(eye, new Vector3d(from.x + fraction, from.y + .5, from.z + .5)));
            var event = new PlaceBlockEvent(world.getChunkStore(), bar.getItemStack(hand), new Vector3i(from).add(south), side);
            ref.getStore().invoke(ref, event);
            return event;
        };
        test.later(click, () -> {
            test.expect(KineticSource.set(world, at.x - 1, at.y, at.z, 18), "start the mixed shaft run");
            test.expect(place.apply(at, .5).isCancelled(), "use a block placement to cover the large cog");
        });
        test.later(click * 2, () -> {
            var type = Blocks.type(world, at.x, at.y, at.z);
            test.expect(GearAxles.fitted(type) && GearAxles.of(type) == GearAxles.BOTH
                    && caseStack.equals(bar.getItemStack(hand)) && cog.equals(Blocks.withoutState(type).getId()),
                "a fitted cog exposes both axles, keeps its item identity and leaves all casings in hand · "
                    + Blocks.state(world, at.x, at.y, at.z));
            test.expectSpeed(at.x + 3, at.y, at.z, 18, "the new cover keeps the far shaft turning");
            test.expect(EnclosedDrives.toggle(world, at.x, at.y, at.z, Direction.EAST), "close the fitted output only");
        });
        test.later(click * 3, () -> {
            test.expectSpeed(at.x + 3, at.y, at.z, 0, "the closed fitted end isolates the shaft");
            test.expectSpeed(at.x, at.y, at.z, 18, "the fitted gear keeps its input");
            test.expect(KineticSource.set(world, at.x - 1, at.y, at.z, -18), "reverse the fitted gear");
        });
        test.later(click * 4, () -> {
            test.expect("ReverseFittedVerdigrisAxleBack".equals(Blocks.state(world, at.x, at.y, at.z))
                    && EnclosedDrives.toggle(world, at.x, at.y, at.z, Direction.EAST),
                "reversal preserves both the cover and the blanked end · " + Blocks.state(world, at.x, at.y, at.z));
            visitor.stand(shaft.x + .5, shaft.y - 2, shaft.z + 4.5);
            test.expect(place.apply(shaft, .5).isCancelled(), "fit a turning shaft with the same casing");
        });
        test.later(click * 5, () -> {
            test.expectSpeed(at.x + 3, at.y, at.z, -18, "reopened gear transmits reverse power");
            test.expect("ReverseFittedVerdigris".equals(Blocks.state(world, shaft.x, shaft.y, shaft.z))
                    && caseStack.equals(bar.getItemStack(hand)), "the fitted shaft carries rotation and consumes no casing · "
                        + Blocks.state(world, shaft.x, shaft.y, shaft.z) + " · " + bar.getItemStack(hand));
            slot(bar, hand, new ItemStack("Kinetic_Steel_Girder", 2));
            test.expect(place.apply(shaft, .5).isCancelled(), "fit the beam over the level shaft");
        });
        test.later(click * 6, () -> {
            test.expect(Blocks.state(world, shaft.x, shaft.y, shaft.z).startsWith("ReverseFittedGirder_Steel_")
                    && bar.getItemStack(hand).getQuantity() == 2, "a girder carries its turning shaft without using the sample");
            test.expectSpeed(at.x + 3, at.y, at.z, -18, "the shaft turns through its girder");
            slot(bar, hand, new ItemStack("Kinetic_Metal_Bracket", 2));
            test.expect(place.apply(shaft, .5).isCancelled(), "replace the girder with a metal bracket");
        });
        test.later(click * 7, () -> {
            test.expect("ReverseFittedBracket_Metal".equals(Blocks.state(world, shaft.x, shaft.y, shaft.z))
                && bar.getItemStack(hand).getQuantity() == 2, "a turning shaft retains its bracket and both items");
            visitor.stand(at.x + .5, at.y - 2, at.z + 4.5);
            slot(bar, hand, new ItemStack("Kinetic_Wooden_Bracket", 2));
            test.expect(place.apply(at, .5).isCancelled(), "attach a wooden bracket around the large cog axle");
        });
        test.later(click * 8, () -> {
            test.expect("ReverseFittedBracket_Wooden".equals(Blocks.state(world, at.x, at.y, at.z))
                && GearAxles.of(Blocks.type(world, at.x, at.y, at.z)) == GearAxles.FIXED
                && bar.getItemStack(hand).getQuantity() == 2, "wooden supports leave both cog ends connected");
            test.expectSpeed(at.x + 3, at.y, at.z, -18, "two supports leave the drive running");
            visitor.stand(shaft.x + .5, shaft.y - 2, shaft.z + 4.5);
            slot(bar, hand, new ItemStack(SHAFT, 4));
            visitor.forgetParticles();
            var alternate = place.apply(shaft, .28);
            var preview = DriveFittings.preview(world, visitor.ref(), false);
            test.expect(!alternate.isCancelled() && end.equals(alternate.getTargetBlock()) && drive.equals(alternate.getRotation())
                    && preview != null && end.equals(preview.x(), preview.y(), preview.z()) && drive.equals(preview.rotation()),
                "a gear blocks the preferred end, so both the placement and preview use the far end");
            var event = place.apply(shaft, .72);
            test.expect(!event.isCancelled() && end.equals(event.getTargetBlock()) && drive.equals(event.getRotation()),
                "a shaft placed on a fitted run continues through an enclosed shaft to the first free cell · "
                    + event.getTargetBlock() + " " + event.getRotation());
        });
        test.later(click * 10, () -> {
            test.expect(visitor.particles().stream().anyMatch(s -> s.startsWith("Kinetic_Blueprint_Outline " + (end.x + .5))),
                "the player receives a private outline at the end of the shaft run");
            test.expect(visitor.particles().stream().anyMatch(s -> s.startsWith("Kinetic_Placement_East ")),
                "a private arrow points along the extension into the next open cell");
            var model = visitor.blueprint;
            test.expect(model != null && model.position.x() == end.x && model.position.y() == end.y && model.position.z() == end.z
                    && model.blocksChange.length == 1 && model.blocksChange[0].rotation == drive.index()
                    && Blocks.isClear(Blocks.type(world, end.x, end.y, end.z)) && bar.getItemStack(hand).getQuantity() == 4,
                "the held shaft previews the actual aligned rotation without building it or spending stock");
            test.place(end.x, end.y, end.z, STONE, Direction.UP);
            var normal = place.apply(shaft, .72);
            test.expect(!normal.isCancelled() && new Vector3i(shaft).add(south).equals(normal.getTargetBlock())
                    && bar.getItemStack(hand).getQuantity() == 4,
                "a wall and a gear leave the shaft at the originally clicked face · " + normal.getTargetBlock());
            stance(motion, true);
            var event = place.apply(shaft, .72);
            test.expect(!event.isCancelled() && new Vector3i(shaft).add(south).equals(event.getTargetBlock())
                    && side.equals(event.getRotation()), "crouch to place an independent shaft");
            slot(bar, hand, new ItemStack(WrenchInteraction.ID));
            click(visitor, shaft, false, "strip the cover from a turning shaft");
        });
        test.later(click * 11, () -> {
            test.expect(visitor.blueprint == null, "changing tools clears the private placement model");
            test.expect("Reverse".equals(Blocks.state(world, shaft.x, shaft.y, shaft.z)),
                "the wrench leaves the original shaft, still reversed");
            click(visitor, at, false, "strip the cover from the large cog");
        });
        test.later(click * 12, () -> {
            test.expect("Reverse".equals(Blocks.state(world, at.x, at.y, at.z)), "expose the original cog again");
            test.expectSpeed(at.x + 3, at.y, at.z, -18, "neither stripping action interrupts the axle");
            stance(motion, false);
            for (int i = -1; i < 6; i++) test.place(at.x + i, at.y, at.z, "air", Direction.UP);
            visitor.stand(at.x + .5, at.y - 2, at.z + 4.5);
            for (var id : new String[]{"Kinetic_Extension_Pole", "Kinetic_Gantry_Shaft", "Kinetic_Sail",
                    "Kinetic_Drill", "Kinetic_Mechanical_Saw", "Kinetic_Deployer", "Kinetic_Mobile_Roller",
                    "Kinetic_Harvester", "Kinetic_Seat", "Kinetic_Market_Cloth", "Kinetic_Display_Board",
                    "Kinetic_Number_Tube", "Kinetic_Cladding_Block", "Kinetic_Cladding_Step",
                    "Kinetic_Cladding_Panel", "Kinetic_Cladding_Bars"}) {
                var normal = switch (id) {
                    case "Kinetic_Extension_Pole", "Kinetic_Gantry_Shaft" -> Direction.EAST;
                    case "Kinetic_Sail", "Kinetic_Drill", "Kinetic_Mechanical_Saw", "Kinetic_Deployer",
                        "Kinetic_Mobile_Roller" -> Direction.SOUTH;
                    default -> Direction.UP;
                };
                test.place(at.x, at.y, at.z, id, normal);
                test.place(at.x + 1, at.y, at.z, id.equals("Kinetic_Sail") ? "Kinetic_Sail_Frame" : id, normal);
                slot(bar, hand, new ItemStack(id, 2));
                PlaceBlockEvent line;
                if (id.equals("Kinetic_Market_Cloth") || id.equals("Kinetic_Harvester") || id.equals("Kinetic_Seat")
                        || id.equals("Kinetic_Cladding_Block") || id.equals("Kinetic_Cladding_Step")) {
                    // Aim down at the right edge of the actual top face, including the thin cloth.
                    double depth = id.equals("Kinetic_Cladding_Step") ? .75 : .5;
                    visitor.stand(at.x + .5, at.y + 2, at.z + depth);
                    head.setRotation(Rotation3f.lookAt(BlockHit.eye(ref.getStore(), ref),
                        new Vector3d(at.x + .88, at.y + .04, at.z + depth)));
                    line = new PlaceBlockEvent(world.getChunkStore(), bar.getItemStack(hand), new Vector3i(at).add(0, 1, 0), side);
                    ref.getStore().invoke(ref, line);
                    visitor.stand(at.x + .5, at.y - 2, at.z + 4.5);
                } else {
                    line = place.apply(at, .86);
                }
                test.expect(!line.isCancelled() && new Vector3i(at).add(2, 0, 0).equals(line.getTargetBlock())
                        && Direction.of(Blocks.rotate(line.getRotation(), 0, 1, 0)) == normal,
                    "extend the aligned row of " + id + " · " + line.getTargetBlock() + " · " + line.getRotation());
                test.place(at.x, at.y, at.z, "air", Direction.UP);
                test.place(at.x + 1, at.y, at.z, "air", Direction.UP);
            }
            var beam = turn(1);
            Blocks.place(world, at.x, at.y, at.z, "Kinetic_Riveted_Girder", beam);
            Blocks.place(world, at.x + 1, at.y, at.z, "Kinetic_Steel_Girder", turn(3));
            var girder = new ItemStack("Kinetic_Lacquer_Girder", 3);
            slot(bar, hand, girder);
            var beamEvent = place.apply(at, .86);
            var beamPreview = DriveFittings.preview(world, visitor.ref(), false);
            test.expect(!beamEvent.isCancelled() && new Vector3i(at).add(2, 0, 0).equals(beamEvent.getTargetBlock())
                && beam.equals(beamEvent.getRotation()) && beamPreview != null && beamPreview.x() == at.x + 2
                && girder.equals(bar.getItemStack(hand)), "preview and extend the local beam axis through a reversed finish");
            Blocks.place(world, at.x + 1, at.y, at.z, "Kinetic_Verdigris_Girder", RotationTuple.NONE);
            test.expect(place.apply(at, .86).isCancelled(), "a crossbeam stops the girder helper");
            stance(motion, true);
            var independent = place.apply(at, .86);
            test.expect(!independent.isCancelled() && new Vector3i(at).add(south).equals(independent.getTargetBlock()),
                "crouching places an independent beam");
            stance(motion, false);
            test.place(at.x, at.y, at.z, "air", Direction.UP);
            test.place(at.x + 1, at.y, at.z, "air", Direction.UP);
            test.place(at.x, at.y, at.z, "Kinetic_Cogwheel", Direction.SOUTH);
            slot(bar, hand, new ItemStack("Kinetic_Large_Cogwheel", 3));
            for (String id : List.of(SHAFT, "Kinetic_Encased_Shaft", "Kinetic_Gantry_Shaft", "Kinetic_Cogwheel", "Kinetic_Large_Cogwheel",
                    "Kinetic_Encased_Cogwheel", "Kinetic_Encased_Large_Cogwheel")) {
                var settings = BlockType.getAssetMap().getAsset(id).toPacket().placementSettings;
                test.expect(settings != null && settings.previewVisibility == BlockPreviewVisibility.AlwaysHidden,
                    "only the drive helper draws the preview · " + id);
                var root = RootInteraction.getAssetMap().getAsset(Item.getAssetMap().getAsset(id)
                    .getInteractions().get(InteractionType.Secondary));
                var actions = Interaction.getAssetMap();
                test.expect(root != null && root.getInteractionIds().length == 1
                        && actions.getAsset(root.getInteractionIds()[0]).toPacket() instanceof UseBlockInteraction use
                        && actions.getAsset(use.failed).toPacket() instanceof PlaceModeSelectInteraction modes
                        && modes.fastPlaceInteractions == modes.defaultInteractions
                        && actions.getAsset(modes.defaultInteractions) instanceof DrivePlacement snap
                        && snap.toPacket() instanceof SimpleInteraction gate && gate.waitForDataFrom == WaitForDataFrom.Server
                        && gate.getClass() == SimpleInteraction.class
                        && gate.failed == actions.getIndex("Place_Drag")
                        && actions.getAsset(gate.next).toPacket().getClass() == SimpleInteraction.class,
                    "normal and fast clicks wait for the server before any client placement · " + id);
            }
            var cursor = new Vector3i(at).add(south);
            var corrected = new java.util.concurrent.atomic.AtomicBoolean();
            var watch = PacketAdapters.registerOutbound((PlayerPacketWatcher) (player, packet) -> {
                if (player == visitor.ref() && packet instanceof ServerSetBlock cell
                        && cursor.equals(cell.x, cell.y, cell.z) && cell.blockId == BlockType.EMPTY_ID) corrected.set(true);
            });
            test.later(3, () -> {
                PacketAdapters.deregisterOutbound(watch);
                test.expect(corrected.get(), "a redirected gear click clears the original cursor cell for the builder");
            });
            var gear = place.apply(at, .86);
            var ghost = DriveFittings.preview(world, visitor.ref(), true);
            test.expect(!gear.isCancelled() && ghost != null && ghost.rotation().equals(gear.getRotation())
                    && gear.getTargetBlock().equals(ghost.x(), ghost.y(), ghost.z())
                    && ghost.x() == at.x + 1 && Math.abs(ghost.y() - at.y) == 1 && ghost.z() == at.z
                    && bar.getItemStack(hand).getQuantity() == 3,
                "preview the same diagonal gear mesh as the placement event · " + ghost + " · " + gear.getTargetBlock());
            // Aim at the front face, not the block above. Exercise native prediction and placement
            // with the same mutable target vector the client interaction passes to the event.
            var small = new ItemStack("Kinetic_Cogwheel", 3);
            slot(bar, hand, small);
            visitor.stand(at.x + .5, at.y - 1.25, at.z + 4.4);
            head.setRotation(Rotation3f.lookAt(BlockHit.eye(ref.getStore(), ref),
                new Vector3d(at.x + .5, at.y + .86, at.z + .5)));
            var up = DriveFittings.preview(world, visitor.ref(), false);
            var aimed = new Vector3i(cursor);
            var rotation = Blocks.rotation(world, at.x, at.y, at.z);
            var face = new BlockRotation(rotation.yaw().toPacket(), rotation.pitch().toPacket(), rotation.roll().toPacket());
            boolean placed = BlockPlaceUtils.placeBlock(ref, small, small.getBlockKey(), bar, south, aimed, face, (byte) hand,
                false, Blocks.sectionRef(world, cursor.x, cursor.y, cursor.z), world.getChunkStore().getStore(),
                ref.getStore(), false, false, false);
            test.expect(placed && aimed.equals(at.x, at.y + 1, at.z) && up != null && aimed.equals(up.x(), up.y(), up.z())
                    && small.getBlockKey().equals(Blocks.withoutState(Blocks.type(world, aimed.x, aimed.y, aimed.z)).getId())
                    && Blocks.isClear(Blocks.type(world, cursor.x, cursor.y, cursor.z)),
                "the upper rim places one real gear above the axle and leaves the cursor cell clear · " + aimed);
            test.place(at.x, at.y + 1, at.z, "air", Direction.UP);
            test.place(at.x, at.y, at.z, "air", Direction.UP);
            for (var part : List.of("Kinetic_Cogwheel", "Kinetic_Encased_Cogwheel", SHAFT, "Kinetic_Gantry_Shaft")) {
                var axis = part.endsWith("_Shaft") ? Direction.UP : Direction.SOUTH;
                test.place(at.x, at.y, at.z, part, axis);
                slot(bar, hand, new ItemStack(part, 3));
                head.setRotation(Rotation3f.lookAt(BlockHit.eye(ref.getStore(), ref),
                    new Vector3d(at.x + .5, at.y + .86, at.z + .5)));
                stance(motion, true);
                test.expect(!assistedClick(ref) && bar.getItemStack(hand).getQuantity() == 3,
                    "a crouched click leaves manual placement in charge · " + part);
                stance(motion, false);
                var fit = DriveFittings.preview(world, visitor.ref(), false);
                test.expect(fit != null && new Vector3i(at).add(0, 1, 0).equals(fit.x(), fit.y(), fit.z())
                        && assistedClick(ref) && bar.getItemStack(hand).getQuantity() == 2
                        && part.equals(Blocks.withoutState(Blocks.type(world, fit.x(), fit.y(), fit.z())).getId())
                        && fit.rotation().equals(Blocks.rotation(world, fit.x(), fit.y(), fit.z()))
                        && Blocks.isClear(Blocks.type(world, cursor.x, cursor.y, cursor.z)),
                    "an assisted click spends one part at the preview and leaves the cursor empty · " + part + " · " + fit);
                test.place(at.x, at.y + 1, at.z, "air", Direction.UP);
                test.place(at.x, at.y, at.z, "air", Direction.UP);
            }
            for (var finish : List.of("Riveted", "Verdigris", "Steel", "Lacquer", "Gilt", "Porcelain")) {
                for (String shape : List.of("Ladder", "Scaffold")) {
                    String id = "Kinetic_" + finish + "_" + shape;
                    var type = BlockType.getAssetMap().getAsset(id);
                    test.expect(type != null && type.getMovementSettings() != null && type.getMovementSettings().isClimbable()
                        && com.hytaleinfinite.kinetic.blueprint.BlueprintStation.supply(new ItemStack(id)),
                        "climbable printable fitting · " + id);
                }
            }
            for (String ladder : List.of("Furniture_Crude_Ladder", "Kinetic_Riveted_Ladder", "Kinetic_Gilt_Scaffold")) {
                test.place(at.x, at.y, at.z, ladder, Direction.UP);
                test.place(at.x, at.y + 1, at.z, ladder, Direction.UP);
                slot(bar, hand, new ItemStack(ladder, 3));
                visitor.stand(at.x + .5, at.y - 1, at.z + 4.5);
                head.setRotation(Rotation3f.lookAt(BlockHit.eye(ref.getStore(), ref),
                    new Vector3d(at.x + .5, at.y + (ladder.endsWith("_Scaffold") ? .98 : .86), at.z + .5)));
                var climb = new PlaceBlockEvent(world.getChunkStore(), bar.getItemStack(hand), new Vector3i(at).add(south), side);
                ref.getStore().invoke(ref, climb);
                test.expect(!climb.isCancelled() && new Vector3i(at).add(0, 2, 0).equals(climb.getTargetBlock())
                        && side.equals(climb.getRotation()), "extend the upper end of a ladder or scaffold · " + climb.getTargetBlock());
                if (ladder.endsWith("_Scaffold")) {
                    for (double h : new double[] {.82, .17}) {
                        head.setRotation(Rotation3f.lookAt(BlockHit.eye(ref.getStore(), ref),
                            new Vector3d(at.x + .5, at.y + h, at.z + .94)));
                        var step = new PlaceBlockEvent(world.getChunkStore(), bar.getItemStack(hand), new Vector3i(at).add(south), side);
                        ref.getStore().invoke(ref, step);
                        var target = new Vector3i(at).add(h > .5 ? south : new Vector3i(0, -1, 0));
                        test.expect(step.isCancelled() == (h > .5) && target.equals(step.getTargetBlock()),
                            "leave an open gap alone or extend the lower rung · " + step.getTargetBlock() + " vs " + target);
                    }
                }
                test.place(at.x, at.y + 1, at.z, "air", Direction.UP);
                test.place(at.x, at.y, at.z, "air", Direction.UP);
            }
            visitor.stand(at.x + .5, at.y - 2, at.z + 4.5);
            slot(bar, hand, new ItemStack(WrenchInteraction.ID));
            for (int i = -1; i <= 1; i++) test.place(at.x + i, at.y, at.z, FluidPipe.BLOCK, Direction.UP);
        });
        var brace = new ItemStack("Kinetic_Steel_Brace", 2);
        test.later(click * 13, () -> {
            head.setRotation(Rotation3f.lookAt(BlockHit.eye(ref.getStore(), ref),
                new Vector3d(at.x + .5, at.y + .5, at.z + .5)));
            test.expect(MechanicalPumps.toggle(world, at.x, at.y, at.z, Direction.DOWN), "close a spare pipe socket");
            click(visitor, at, true, "wrench a straight pipe into a sight glass");
        });
        test.later(click * 14, () -> {
            var pipe = FluidPipe.at(world, at.x, at.y, at.z);
            test.expect(pipe.glass() && pipe.open(Direction.EAST) && !pipe.open(Direction.NORTH)
                && "Window".equals(Blocks.state(world, at.x, at.y, at.z)), "the window takes the line axis in place");
            click(visitor, at, true, "remove the sight glass");
        });
        test.later(click * 15, () -> {
            var pipe = FluidPipe.at(world, at.x, at.y, at.z);
            test.expect(!pipe.glass() && pipe.open(Direction.NORTH) && !pipe.open(Direction.DOWN),
                "the original pipe remembers its closed face after removing glass");
            slot(bar, hand, caseStack);
            test.expect(place.apply(at, .5).isCancelled(), "fit a casing onto the existing pipe");
        });
        test.later(click * 16, () -> {
            test.place(at.x, at.y + 1, at.z, FluidPipe.BLOCK, Direction.UP);
            var pipe = FluidPipe.at(world, at.x, at.y, at.z);
            test.expect(pipe.encased() && pipe.open(Direction.EAST) && !pipe.open(Direction.UP)
                && caseStack.equals(bar.getItemStack(hand)) && Blocks.state(world, at.x, at.y, at.z).startsWith("Cased"),
                "a fitted casing locks just the original sockets and stays in hand");
            slot(bar, hand, new ItemStack(WrenchInteraction.ID));
            click(visitor, at, true, "uncover the fluid line");
        });
        test.later(click * 17, () -> {
            var pipe = FluidPipe.at(world, at.x, at.y, at.z);
            test.expect(!pipe.encased() && pipe.open(Direction.UP), "uncovered joint accepts the new vertical branch");
            test.place(at.x, at.y + 1, at.z, "air", Direction.UP);
        });
        test.later(click * 18, () -> {
            slot(bar, hand, brace);
            test.expect(place.apply(at, .5).isCancelled(), "fit a brace around the line");
        });
        var bag = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        int[] count = {0};
        test.later(click * 19, () -> {
            var pipe = FluidPipe.at(world, at.x, at.y, at.z);
            test.expect(pipe.cover() == FluidPipe.Cover.BRACE && pipe.open(Direction.WEST) && !pipe.open(Direction.UP)
                && "Brace0".equals(Blocks.state(world, at.x, at.y, at.z)) && brace.equals(bar.getItemStack(hand)),
                "the brace keeps both ends clear and stops lateral branches");
            slot(bar, hand, new ItemStack(WrenchInteraction.ID));
            click(visitor, at, true, "remove the metal pipe brace");
        });
        test.later(click * 20, () -> {
            slot(bar, hand, new ItemStack("Kinetic_Wooden_Bracket", 2));
            test.expect(place.apply(at, .5).isCancelled(), "fit a wooden bracket around the pipe");
        });
        test.later(click * 21, () -> {
            var pipe = FluidPipe.at(world, at.x, at.y, at.z);
            var info = new com.hypixel.hytale.codec.ExtraInfo();
            var saved = FluidPipe.CODEC.decode(FluidPipe.CODEC.encode(pipe, info), new com.hypixel.hytale.codec.ExtraInfo());
            test.expect(saved.cover() == FluidPipe.Cover.WOOD_BRACE && pipe.open(Direction.EAST) && !pipe.open(Direction.UP)
                && "WoodBrace0".equals(Blocks.state(world, at.x, at.y, at.z)), "a saved wooden support also prevents lateral branches");
            slot(bar, hand, new ItemStack(WrenchInteraction.ID));
            stance(motion, true);
            count[0] = count(bag, FluidPipe.BLOCK);
            click(visitor, at, true, "recover the fitted pipe in one step");
        });
        test.later(click * 22, () -> {
            test.expect(Blocks.isClear(Blocks.type(world, at.x, at.y, at.z)) && count(bag, FluidPipe.BLOCK) == count[0] + 1,
                "a fitted line returns exactly one ordinary pipe");
            stance(motion, false);
            for (int i : new int[]{-1, 1}) test.place(at.x + i, at.y, at.z, "air", Direction.UP);
            colours(visitor, bar, hand, at, motion, click, () -> wrenchParts(visitor, at, motion, head, click, restore));
        });
    }

    private boolean assistedClick(Ref<EntityStore> ref) {
        boolean[] consumed = {false};
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!chunk.getReferenceTo(i).equals(ref)) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Secondary, buffer);
                consumed[0] = DrivePlacement.place(buffer, context);
            }
        });
        return consumed[0];
    }

    private void colours(PretendPlayer visitor, ItemContainer bar, short slot, Vector3i at, MovementStatesComponent motion,
                         int delay, Runnable then) {
        var blue = new ItemStack("Cloth_Block_Wool_Blue", 2);
        var red = new ItemStack("Cloth_Block_Wool_Red_Light");
        for (int i = -1; i <= 1; i++) test.place(at.x + i, at.y, at.z, "Kinetic_Sail", Direction.SOUTH);
        slot(bar, slot, blue);
        test.later(delay, () -> click(visitor, at, false, "copy the blue wool onto the stopped sail sheet"));
        test.later(2 * delay, () -> {
            test.expect(blue.equals(bar.getItemStack(slot)), "wool is a reusable colour sample");
            for (int i = -1; i <= 1; i++) test.expect("TintBlue".equals(Blocks.state(world, at.x + i, at.y, at.z)),
                "the three connected panels turn blue · " + i + " · " + Blocks.state(world, at.x + i, at.y, at.z));
            slot(bar, slot, red);
            stance(motion, true);
            click(visitor, at, false, "colour one panel while crouching");
        });
        test.later(3 * delay, () -> {
            test.expect("TintRedLight".equals(Blocks.state(world, at.x, at.y, at.z))
                && "TintBlue".equals(Blocks.state(world, at.x + 1, at.y, at.z)), "only the middle panel changes");
            slot(bar, slot, new ItemStack("Tool_Shears_Basic"));
            stance(motion, false);
            click(visitor, at, false, "remove canvas from an idle sail");
        });
        test.later(4 * delay, () -> {
            test.expect("Kinetic_Sail_Frame".equals(Blocks.type(world, at.x, at.y, at.z).getId())
                && Direction.of(Blocks.rotate(Blocks.rotation(world, at.x, at.y, at.z), 0, 1, 0)) == Direction.SOUTH,
                "shearing leaves the bare frame in its original plane");
            for (int i = -1; i <= 1; i++) test.place(at.x + i, at.y, at.z, "air", Direction.UP);
            test.place(at.x, at.y, at.z, "Kinetic_Valve_Handle", Direction.SOUTH);
            slot(bar, slot, blue);
        });
        test.later(5 * delay, () -> {
            test.expect(ValveHandle.configure(world, at.x, at.y, at.z, 180), "set the handle to a half turn");
            click(visitor, at, false, "colour the enamel on the handle");
        });
        test.later(6 * delay, () -> test.expect("TintBlue".equals(Blocks.state(world, at.x, at.y, at.z))
            && ValveHandle.at(world, at.x, at.y, at.z).angle() == 180 && ValveHandle.turn(world, at.x, at.y, at.z, true),
            "colour leaves the angle intact and the handle usable"));
        test.later(7 * delay, () -> {
            test.expect("ReverseTintBlue".equals(Blocks.state(world, at.x, at.y, at.z)),
                "the reverse animation preserves the colour · " + Blocks.state(world, at.x, at.y, at.z));
            test.place(at.x, at.y, at.z, "air", Direction.UP);
            test.place(at.x, at.y, at.z, "Kinetic_Water_Wheel", Direction.SOUTH);
            slot(bar, slot, new ItemStack("Wood_Tropicalwood_Planks", 3));
        });
        test.later(8 * delay, () -> click(visitor, at, false, "sample tropical wood on the one-cell paddle wheel"));
        test.later(9 * delay, () -> {
            test.expect("TintTropicalwood".equals(Blocks.state(world, at.x, at.y, at.z))
                && bar.getItemStack(slot).getQuantity() == 3, "small wheel changes without spending a plank");
            test.place(at.x, at.y, at.z, "air", Direction.UP);
            test.place(at.x, at.y, at.z, "Kinetic_Large_Water_Wheel", Direction.SOUTH);
            slot(bar, slot, new ItemStack("Wood_Hardwood_Planks"));
        });
        test.later(10 * delay, () -> click(visitor, at, false, "sample hardwood on the three-cell paddle wheel"));
        test.later(11 * delay, () -> {
            test.expect("TintHardwood".equals(Blocks.state(world, at.x, at.y, at.z)),
                "large wheel takes a separate wood finish · " + Blocks.state(world, at.x, at.y, at.z));
            test.place(at.x, at.y, at.z, "air", Direction.UP);
            slot(bar, slot, new ItemStack(WrenchInteraction.ID));
            then.run();
        });
    }

    private void fitFrame(Vector3i at, String id) {
        var hand = new SimpleItemContainer((short) 1);
        slot(hand, (short) 0, new ItemStack("Rock_Basalt"));
        var result = Cladding.use(world, BlockPos.pack(at.x, at.y, at.z), false, hand, (short) 0);
        test.expect("Finish fitted".equals(result) && ItemStack.isEmpty(hand.getItemStack((short) 0)),
            "pay for a real finish before wrench use on " + id);
    }

    private void wrenchParts(PretendPlayer visitor, Vector3i at, MovementStatesComponent motion,
                             HeadRotation head, int delay, Runnable restore) {
        var ref = visitor.ref().getReference();
        var bag = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        var eye = BlockHit.eye(ref.getStore(), ref);
        head.setRotation(Rotation3f.lookAt(eye, new Vector3d(at.x + .5, at.y + .5, at.z + .5)));
        test.place(at.x, at.y, at.z, "Kinetic_Creative_Motor", Direction.EAST);
        test.place(at.x + 1, at.y, at.z, SHAFT, Direction.EAST);
        test.later(4, () -> KineticSource.set(world, at.x, at.y, at.z, -37));
        test.later(delay, () -> {
            test.expectSpeed(at.x + 1, at.y, at.z, -37, "a running motor drives the test shaft");
            click(visitor, at, true, "turn a running motor from the south");
        });
        test.later(2 * delay, () -> {
            var axis = Direction.of(Blocks.rotate(Blocks.rotation(world, at.x, at.y, at.z), 0, 1, 0));
            test.expect(axis.dy != 0 && Float.valueOf(-37).equals(KineticSource.get(world, at.x, at.y, at.z)),
                "turn about the clicked face and retain configured speed");
            test.expectSpeed(at.x + 1, at.y, at.z, 0, "the old shaft stops after a live turn");
            test.place(at.x + 1, at.y, at.z, "air", Direction.UP);
            test.place(at.x, at.y, at.z, Deployer.BLOCK, Direction.UP);
        });
        var part = new ItemStack("Kinetic_Cogwheel", 3);
        test.later(3 * delay, () -> {
            var arm = Deployer.at(world, at.x, at.y, at.z);
            test.expect(arm.insert(part, false) == 3 && Deployers.filter(world, at.x, at.y, at.z, part),
                "supply and sample a wrench target");
            click(visitor, at, true, "turn a loaded hand with primary action");
        });
        test.later(4 * delay, () -> {
            var arm = Deployer.at(world, at.x, at.y, at.z);
            test.expect(arm != null && part.equals(arm.hand()) && part.getItemId().equals(arm.supply())
                    && Deployers.facing(world, at.x, at.y, at.z).dx != 0,
                "turning the hand retains inventory and matching settings");
            stance(motion, true);
            click(visitor, at, true, "pick up a loaded hand");
        });
        int prior = count(bag, Deployer.BLOCK), gears = count(bag, part.getItemId());
        test.later(5 * delay, () -> {
            var arm = Deployer.at(world, at.x, at.y, at.z);
            test.expect(arm == null && count(bag, Deployer.BLOCK) == prior + 1 && count(bag, part.getItemId()) == gears + 3,
                "one pickup returns the machine and all three parts held in its hand");
            Gadgets.use(world, visitor.ref(), at, true);
        });
        String[] parts = {"Clutch", "Gearshift", "Chain_Drive", "Adjustable_Chain_Drive", "Speed_Gauge", "Stress_Gauge",
            "Press", "Fan", "Mechanical_Saw", "Rotation_Speed_Controller", "Drill", "Gilt_Brace", "Steel_Pillar",
            "Riveted_Ladder", "Gilt_Scaffold", "Porcelain_Window", "Verdigris_Grate", "Lacquer_Stairs", "Mechanical_Piston", "Sticky_Mechanical_Piston",
            "Extension_Pole", "Cladding_Block", "Cladding_Panel", "Cladding_Step", "Cladding_Bars",
            "Gantry_Shaft", "Rope_Pulley", "Mechanical_Bearing", "Clockwork_Bearing", "Windmill_Bearing",
            "Large_Cogwheel", "Encased_Large_Cogwheel", "Water_Wheel", "Large_Water_Wheel", "Flywheel",
            "Sequenced_Gearshift", "Hand_Crank", "Valve_Handle", "Crushing_Wheel", "Elevator_Pulley"};
        test.later(6 * delay, () -> {
            test.expect(Blocks.isClear(Blocks.type(world, at.x, at.y, at.z)) && count(bag, Deployer.BLOCK) == prior + 1
                    && count(bag, part.getItemId()) == gears + 3,
                "repeating the pickup cannot pay for the hand or its contents twice");
            stance(motion, false);
        });
        for (int i = 0; i < parts.length; i++) {
            String id = "Kinetic_" + parts[i];
            int start = (7 + 2 * i) * delay;
            test.later(start, () -> {
                if (!Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))) test.place(at.x, at.y, at.z, "air", Direction.UP);
                test.place(at.x, at.y, at.z, id, Direction.UP);
                test.later(4, () -> {
                    if (Cladding.frame(id)) fitFrame(at, id);
                    click(visitor, at, true, "physical wrench action on " + id);
                });
            });
            test.later(start + delay, () -> {
                test.expect(!RotationTuple.NONE.equals(Blocks.rotation(world, at.x, at.y, at.z))
                        && id.equals(Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z)).getId()),
                    "turn the placed part in place " + id);
                if (Cladding.frame(id)) {
                    var frame = Cladding.at(world, BlockPos.pack(at.x, at.y, at.z));
                    test.expect(frame != null && "Rock_Basalt".equals(frame.material())
                            && Blocks.type(world, at.x, at.y, at.z).isState(),
                        "turn a finished " + id + " without losing its paid material or visible finish");
                }
                test.place(at.x, at.y, at.z, "air", Direction.UP);
            });
        }
        int wheel = (8 + 2 * parts.length) * delay;
        test.later(wheel, () -> {
            visitor.keepUp(true);
            test.place(at.x, at.y, at.z, "Kinetic_Mechanical_Piston", Direction.UP);
        });
        test.later(wheel + delay, () -> {
            var current = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
            current.setRotation(Rotation3f.lookAt(BlockHit.eye(ref.getStore(), ref),
                new Vector3d(at.x + .5, at.y + .5, at.z + .5)));
            var target = com.hytaleinfinite.kinetic.workshop.WorkshopAim.find(world, ref, 8);
            test.expect(at.equals(target), "aim at the piston before pressing the shortcut · " + target + " for " + at);
            test.expect(!visitor.hasPage(), "the preceding tool has released the screen before the wrench shortcut");
            visitor.input("Kinetic_Toolbox_Wheel", com.hypixel.hytale.protocol.InputActionTrigger.Started);
            // Input and page acknowledgements travel through the packet handler. Wait for the screen
            // before sending the hover, even if the server is draining a larger packet queue.
            test.when(visitor::hasPage, world.getTps(), () -> {
                test.expect(visitor.hasPage(), "the tool shortcut opens the wrench direction selector");
                visitor.hover("EAST", true);
                test.later(10, () -> {
                    var ghost = visitor.blueprint;
                    test.expect(ghost != null && ghost.position.x() == at.x && ghost.position.y() == at.y && ghost.position.z() == at.z
                        && ghost.blocksChange.length == 1 && ghost.blocksChange[0].rotation == Blocks.rotationFacing(Direction.EAST)
                        && RotationTuple.NONE.equals(Blocks.rotation(world, at.x, at.y, at.z)),
                        "hover projects one turned piston without turning the physical one");
                    visitor.hover("NORTH", false);
                    visitor.input("Kinetic_Toolbox_Wheel", com.hypixel.hytale.protocol.InputActionTrigger.Completed);
                    released(visitor, at, motion, bag, delay, restore);
                });
            });
        });
    }

    private void released(PretendPlayer visitor, Vector3i at, MovementStatesComponent motion,
                          ItemContainer bag, int delay, Runnable restore) {
        var ref = visitor.ref().getReference();
        test.later(2 * delay, () -> {
            test.expect(visitor.blueprint == null && !visitor.hasPage(), "the wrench projection closes after key release");
            test.expect(Direction.of(Blocks.rotate(Blocks.rotation(world, at.x, at.y, at.z), 0, 1, 0)) == Direction.EAST,
                "choose the exact working end of the piston");
            test.expect(BlockScreen.open(WrenchPage.ID, ref, ref.getStore(), world, at), "reopen the direction selector");
            test.place(at.x, at.y, at.z, "air", Direction.UP);
            test.place(at.x, at.y, at.z, SHAFT, Direction.UP);
            visitor.click("WEST");
        });
        test.later(3 * delay, () -> {
            test.expect(RotationTuple.NONE.equals(Blocks.rotation(world, at.x, at.y, at.z)),
                "a selection cannot turn the part that replaced the piston");
            test.place(at.x, at.y, at.z, "air", Direction.UP);
            musicBox(visitor, at, motion, bag, delay, () -> doorPickup(visitor, at, motion, bag, delay,
                () -> collectParts(visitor, at, motion, bag, delay, restore)));
        });
    }

    private void musicBox(PretendPlayer visitor, Vector3i at, MovementStatesComponent motion,
                          ItemContainer bag, int delay, Runnable then) {
        String id = "Kinetic_Music_Box";
        var tune = new ItemStack("Kinetic_Sunrise_Cylinder");
        int boxes = count(bag, id), cylinders = count(bag, tune.getItemId());
        stance(motion, false);
        test.place(at.x, at.y, at.z, id, Direction.UP);
        var before = BlockModule.getComponent(MusicPlayerBlock.getComponentType(), world, at.x, at.y, at.z);
        test.later(delay, () -> {
            var box = ItemLookup.find(world, at.x, at.y, at.z, Direction.UP);
            test.expect(box != null && box.insert(tune, false) == 1, "load a cylinder for the wrench check");
        });
        test.later(delay * 2, () -> click(visitor, at, true, "turn a playing Music Box"));
        test.later(delay * 3, () -> {
            var player = BlockModule.getComponent(MusicPlayerBlock.getComponentType(), world, at.x, at.y, at.z);
            test.expect(player != null && player == before && tune.getItemId().equals(player.getObservedItemId())
                    && !RotationTuple.NONE.equals(Blocks.rotation(world, at.x, at.y, at.z)),
                "turning keeps the same player and selected cylinder");
            stance(motion, true);
            click(visitor, at, true, "try to collect a loaded Music Box");
        });
        test.later(delay * 4, () -> {
            var box = ItemLookup.find(world, at.x, at.y, at.z, Direction.UP);
            test.expect(box != null && count(bag, id) == boxes && count(bag, tune.getItemId()) == cylinders
                    && tune.equals(box.extract(1, s -> true, false)) && box.extract(1, s -> true, true) == null,
                "loaded Music Box stays put until the only cylinder is removed");
        });
        test.later(delay * 5, () -> click(visitor, at, true, "collect the empty Music Box"));
        test.later(delay * 6, () -> {
            test.expect(Blocks.isClear(Blocks.type(world, at.x, at.y, at.z)) && count(bag, id) == boxes + 1
                    && count(bag, tune.getItemId()) == cylinders, "recover the empty Music Box exactly once");
            if (!Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))) test.place(at.x, at.y, at.z, "air", Direction.UP);
            then.run();
        });
    }

    private void doorPickup(PretendPlayer visitor, Vector3i at, MovementStatesComponent motion,
                            ItemContainer bag, int delay, Runnable then) {
        int panels = count(bag, Gadgets.DOOR);
        var above = new Vector3i(at).add(0, 1, 0);
        var mate = new Vector3i(at).add(1, 0, 0);
        test.place(at.x, at.y, at.z, Gadgets.DOOR, Direction.UP);
        test.place(mate.x, mate.y, mate.z, Gadgets.DOOR, Direction.UP);
        stance(motion, false);
        test.later(delay, () -> click(visitor, above, false, "cycle mode from the upper door handle"));
        test.later(2 * delay, () -> {
            var second = WorkshopDoor.at(world, mate.x, mate.y, mate.z);
            test.expect(second != null && second.mode() == 1 && WorkshopDoor.toggle(world, mate.x, mate.y, mate.z),
                "right-click still changes the whole row and either handle opens it");
            stance(motion, true);
            click(visitor, at, true, "request pickup while the doors are moving");
        });
        int swing = world.getTps() / 2 + 7;
        int close = 2 * delay + swing;
        test.later(close, () -> {
            test.expect(WorkshopDoor.at(world, above.x, above.y, above.z) != null && count(bag, Gadgets.DOOR) == panels
                    && WorkshopDoor.toggle(world, mate.x, mate.y, mate.z),
                "an opening door stays intact and can close from the other handle");
        });
        test.later(close + swing, () -> {
            var guard = BreakGuard.protect(world, above);
            click(visitor, at, true, "try to collect a door protected only at the top");
            test.later(delay, () -> {
                guard.close();
                test.expect(guard.denied() == 1 && count(bag, Gadgets.DOOR) == panels
                        && WorkshopDoor.at(world, above.x, above.y, above.z) != null,
                    "a denial at the upper filler keeps both cells and pays nothing");
                click(visitor, above, true, "pick up a closed panel from the top");
            });
            test.later(2 * delay, () -> {
                var second = WorkshopDoor.at(world, mate.x, mate.y, mate.z);
                test.expect(Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))
                        && Blocks.isClear(Blocks.type(world, above.x, above.y, above.z))
                        && Blocks.origin(world, above.x, above.y, above.z) == BlockPos.pack(above.x, above.y, above.z)
                        && count(bag, Gadgets.DOOR) == panels + 1 && second != null && second.mode() == 1
                        && Blocks.DEFAULT_STATE.equals(Blocks.state(world, mate.x, mate.y, mate.z)),
                    "both cells clear for one refund and the remaining panel keeps its mode");
                click(visitor, mate, true, "collect the last closed door from below");
            });
            test.later(3 * delay, () -> {
                test.expect(Blocks.isClear(Blocks.type(world, mate.x, mate.y, mate.z))
                        && Blocks.isClear(Blocks.type(world, mate.x, mate.y + 1, mate.z)) && count(bag, Gadgets.DOOR) == panels + 2,
                    "two panels return exactly two doors with no leftover upper blocks");
                for (var door : new Vector3i[]{at, mate}) if (!Blocks.isClear(Blocks.type(world, door.x, door.y, door.z)))
                    test.place(door.x, door.y, door.z, "air", Direction.UP);
                then.run();
            });
        });
    }

    private void collectParts(PretendPlayer visitor, Vector3i at, MovementStatesComponent motion,
                              ItemContainer bag, int delay, Runnable restore) {
        String tank = "Kinetic_Fluid_Tank", crafter = "Kinetic_Mechanical_Crafter";
        int tanks = count(bag, tank), crafters = count(bag, crafter), shafts = count(bag, SHAFT);
        stance(motion, true);
        test.place(at.x, at.y, at.z, tank, Direction.UP);
        test.later(delay, () -> {
            var store = KineticTank.at(world, at.x, at.y, at.z).fluidPort(null);
            test.expect(store.insert("Water", 700, false) == 700, "prime a tank before pickup");
            click(visitor, at, true, "request pickup of a wet tank");
        });
        test.later(2 * delay, () -> {
            var target = KineticTank.at(world, at.x, at.y, at.z);
            test.expect(target != null && count(bag, tank) == tanks && target.fluidPort(null).extract("Water", 700, false) == 700,
                "wrench cannot lose a partial bucket");
            click(visitor, at, true, "request pickup of a drained tank");
        });
        test.later(3 * delay, () -> {
            test.expect(Blocks.isClear(Blocks.type(world, at.x, at.y, at.z)) && count(bag, tank) == tanks + 1,
                "draining the tank releases one empty part");
            test.place(at.x, at.y, at.z, crafter, Direction.UP);
        });
        test.later(4 * delay, () -> {
            var station = MechanicalCrafter.at(world, at.x, at.y, at.z);
            test.expect(station.insert(new ItemStack(SHAFT), false) == 1, "prime a crafting cell before pickup");
            click(visitor, at, true, "request pickup of a loaded crafter");
        });
        test.later(5 * delay, () -> {
            var station = MechanicalCrafter.at(world, at.x, at.y, at.z);
            test.expect(station == null && count(bag, crafter) == crafters + 1 && count(bag, SHAFT) == shafts + 1,
                "an uncommitted crafting ingredient returns with the empty machine");
        });
        String press = "Kinetic_Repackager";
        int presses = count(bag, press);
        var shipment = Parcel.seal(java.util.List.of(new ItemStack(SHAFT, 5)), "Foundry");
        test.later(6 * delay, () -> {
            stance(motion, false);
            test.place(at.x, at.y, at.z, press, Direction.NORTH);
        });
        var original = new int[1];
        test.later(7 * delay, () -> {
            original[0] = Blocks.rotation(world, at.x, at.y, at.z).index();
            var port = ItemLookup.find(world, at.x, at.y, at.z, null);
            var station = Freight.at(world, at.x, at.y, at.z);
            test.expect(port != null && port.insert(shipment, false) == 1
                && !station.collectPress(() -> false, s -> test.expect(false, "failed pickup must not pay"))
                && station.contents().equals(java.util.List.of(shipment)), "failed wrench pickup restores the sealed load");
            click(visitor, at, true, "turn a loaded shipping press");
        });
        test.later(8 * delay, () -> {
            var station = Freight.at(world, at.x, at.y, at.z);
            test.expect(station != null && original[0] != Blocks.rotation(world, at.x, at.y, at.z).index()
                && station.contents().equals(java.util.List.of(shipment)), "turning a press keeps its sealed cargo");
            stance(motion, true);
            click(visitor, at, true, "collect a shipping press with its parcel");
        });
        test.later(9 * delay, () -> {
            test.expect(Blocks.isClear(Blocks.type(world, at.x, at.y, at.z)) && count(bag, press) == presses + 1
                && Containers.stacks(bag).stream().filter(shipment::equals).count() == 1,
                "wrench pickup pays the press and shipment once");
            if (!Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))) test.place(at.x, at.y, at.z, "air", Direction.UP);
        });
        String[] empty = {"Kinetic_Extension_Pole", "Kinetic_Cladding_Block", "Kinetic_Cladding_Panel",
            "Kinetic_Cladding_Step", "Kinetic_Cladding_Bars", "Kinetic_Masonry_Slate_Brick_Half", crafter, "Kinetic_Millstone", "Kinetic_Mixer", "Kinetic_Depot", "Kinetic_Basin",
            "Kinetic_Chute", "Kinetic_Hose_Pulley", "Kinetic_Spout", "Kinetic_Mechanical_Pump", "Kinetic_Fluid_Pipe",
            "Kinetic_Item_Vault", "Kinetic_Packager", "Kinetic_Stock_Link", "Kinetic_Factory_Gauge", "Kinetic_Postbox",
            "Kinetic_Timer", "Kinetic_Display_Board", "Kinetic_Mobile_Chest", "Kinetic_Mobile_Tank", "Kinetic_Toolbox_Red",
            "Kinetic_Crafting_Plan", "Kinetic_Drafting_Table", "Kinetic_Item_Placard", "Kinetic_Outfit_Stand",
            "Kinetic_Workshop_Sign", "Kinetic_Control_Stand", "Kinetic_Fan_Nozzle", "Kinetic_Honey_Block", "Kinetic_Melon",
            "Kinetic_Elevator_Pulley", "Kinetic_Elevator_Controls", "Kinetic_Elevator_Contact", "Kinetic_Elevator_Gate",
            "Kinetic_Elevator_Indicator", "Kinetic_Elevator_Platform",
            "Kinetic_Rail", "Kinetic_Powered_Rail", "Kinetic_Standard_Switch_Rail", "Kinetic_Wide_Curved_Rail",
            "Kinetic_Controller_Rail", "Kinetic_Rail_Stop", "Kinetic_Cart_Assembler",
            "Kinetic_Signal_Post", "Kinetic_Station_Post", "Kinetic_Detector_Post",
            "Signals_Lamp", "Signals_Lever", "Signals_AND", "Signals_Wire", "Signals_Insulated_Lime", "Signals_Repeater",
            "Signals_Wire_Post", "Signals_Wire_Relay", "Signals_Tripwire_Hook", "Signals_Hopper", "Signals_Dropper",
            "Signals_Item_Tube", "Signals_Item_Tube_Brown", "Signals_Filter_Tube", "Signals_Loading_Tube",
            "Signals_Distributor", "Signals_Utility_Dispenser", "Signals_Automatic_Gate", "Signals_Piston", "Signals_Sticky_Piston"};
        int[] counts = new int[empty.length];
        int[] finishes = new int[empty.length];
        for (int i = 0; i < empty.length; i++) {
            String id = empty[i];
            int index = i;
            int start = (10 + i * 2) * delay;
            var tagged = switch (id) {
                case "Kinetic_Mobile_Chest", "Kinetic_Item_Vault", "Kinetic_Depot", "Kinetic_Basin", "Kinetic_Chute",
                     "Signals_Hopper", "Signals_Dropper", "Signals_Utility_Dispenser", "Signals_Item_Tube_Brown" ->
                    new ItemStack(SHAFT).withMetadata("WrenchTest", Codec.STRING, id);
                default -> null;
            };
            test.later(start, () -> {
                counts[index] = count(bag, id);
                if ("Kinetic_Rail".equals(id)) test.place(at.x, at.y - 1, at.z, STONE, Direction.UP);
                if ("Signals_Lamp".equals(id)) test.place(at.x, at.y - 1, at.z, "air", Direction.UP);
                if ("Signals_Item_Tube_Brown".equals(id)) {
                    test.place(at.x + 1, at.y, at.z, "Signals_Hopper", Direction.WEST);
                }
                test.place(at.x, at.y, at.z, id, Direction.UP);
                if (id.endsWith("_Half")) Blocks.setState(world, at.x, at.y, at.z, "Block");
                if (id.startsWith(Toolbox.PREFIX)) {
                    var toolbox = Toolbox.at(world, at.x, at.y, at.z);
                    test.expect(toolbox != null && toolbox.insert(new ItemStack(SHAFT, 7), false) == 7,
                        "stock the toolbox before packing it with the wrench");
                }
            });
            test.later(start + delay, () -> {
                if (tagged != null) {
                    var port = ItemLookup.find(world, at.x, at.y, at.z, id.startsWith("Signals_") ? null : Direction.UP);
                    test.expect(port != null && port.insert(tagged, false) == 1, "stock before wrench pickup of " + id);
                }
                if ("Kinetic_Mobile_Tank".equals(id)) {
                    var hold = com.hytaleinfinite.kinetic.mobile.MobileHold.at(world, at.x, at.y, at.z);
                    test.expect(hold != null && hold.fluidPort(null).insert("Water", 425, false) == 425,
                        "part-fill a sealable tank before pickup");
                }
                if (Cladding.frame(id)) {
                    finishes[index] = count(bag, "Rock_Basalt");
                    fitFrame(at, id);
                }
                click(visitor, at, true, "request pickup of " + id);
            });
            test.later(start + 2 * delay - 1, () -> {
                int returned = id.endsWith("_Half") ? 2 : 1;
                test.expect(Blocks.isClear(Blocks.type(world, at.x, at.y, at.z)) && count(bag, id) == counts[index] + returned,
                    "collect exactly " + returned + " " + id);
                if (Cladding.frame(id)) test.expect(count(bag, "Rock_Basalt") == finishes[index] + 1,
                    "collect the fitted block exactly once along with " + id);
                if (tagged != null) test.expect(Containers.stacks(bag).stream().filter(tagged::equals).count() == 1,
                    "one tagged shaft recovered from " + id);
                if ("Kinetic_Mobile_Tank".equals(id)) {
                    test.expect(Containers.stacks(bag).stream().map(com.hytaleinfinite.kinetic.mobile.MobileHold::stored)
                        .filter(s -> s != null && s.amount() == 425 && "Water".equals(s.fluid())).count() == 1,
                        "one sealed mobile tank carries its exact liquid back to the inventory");
                }
                if (id.startsWith(Toolbox.PREFIX)) {
                    test.expect(Containers.stacks(bag).stream().filter(s -> id.equals(s.getItemId())).map(Toolbox::packed)
                        .filter(b -> b != null && b.count(0) == 7).count() == 1,
                        "one wrench pickup returns a single toolbox holding all seven shafts");
                }
                if ("Signals_Item_Tube_Brown".equals(id)) test.place(at.x + 1, at.y, at.z, "air", Direction.UP);
                // Free each newly recovered shell so the rest of the parts fit in the test backpack.
                if (counts[index] == 0) {
                    for (short s = 0; s < bag.getCapacity(); ++s) {
                        var stack = bag.getItemStack(s);
                        if (!ItemStack.isEmpty(stack) && id.equals(stack.getItemId())) slot(bag, s, null);
                    }
                }
                if (!Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))) test.place(at.x, at.y, at.z, "air", Direction.UP);
            });
        }
        int extend = (11 + 2 * empty.length) * delay;
        test.later(extend, () -> {
            test.place(at.x, at.y, at.z, "Signals_Piston", Direction.UP);
            test.place(at.x + 1, at.y, at.z, "Signals_Constant", Direction.UP);
        });
        test.later(extend + 3 * delay, () -> {
            test.expect("Extended".equals(Blocks.state(world, at.x, at.y, at.z)), "power and extend a signal piston");
            click(visitor, at, true, "try to pick up an extended piston");
        });
        test.later(extend + 4 * delay, () -> {
            test.expect("Extended".equals(Blocks.state(world, at.x, at.y, at.z))
                    && "Signals_Piston_Head".equals(Blocks.withoutState(Blocks.type(world, at.x, at.y + 1, at.z)).getId()),
                "a live piston and its head stay together");
            test.place(at.x + 1, at.y, at.z, "air", Direction.UP);
        });
        test.later(extend + 7 * delay, () -> test.place(at.x, at.y, at.z, "air", Direction.UP));
        int end = extend + 8 * delay;
        test.later(end, () -> {
            stance(motion, false);
            test.place(at.x, at.y, at.z, "Signals_Repeater", Direction.SOUTH);
        });
        test.later(end + delay, () -> click(visitor, at, true, "wrench a wall-mounted repeater around its normal"));
        test.later(end + 2 * delay, () -> {
            var after = Blocks.rotation(world, at.x, at.y, at.z);
            test.expect(Blocks.rotationFacing(Direction.SOUTH) != after.index()
                    && Direction.of(Blocks.rotate(after, 0, 1, 0)) == Direction.SOUTH,
                "signal plate keeps its mounting face");
            test.place(at.x, at.y, at.z, "air", Direction.UP);
            mountedPickup(visitor, at, motion, bag, delay, restore);
        });
    }

    private void mountedPickup(PretendPlayer visitor, Vector3i at, MovementStatesComponent motion,
                               ItemContainer bag, int delay, Runnable restore) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var bar = hotbar.getInventory();
        short active = hotbar.getActiveSlot();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var tank = Headgear.charged(new ItemStack(Backtank.COPPER), 712);
        var board = new ItemStack(WorkshopKit.CLIPBOARD);
        test.place(at.x, at.y, at.z - 1, STONE, Direction.UP);
        int pause = Math.max(delay, world.getTps());
        for (int i = 0; i < 2; i++) {
            boolean posted = i != 0;
            var original = (posted ? board : tank).withMetadata("MountMark", Codec.INTEGER, 750 + i);
            String display = posted ? "Kinetic_Posted_Clipboard" : Backtank.mounted(Backtank.COPPER);
            int step = (1 + 3 * i) * pause;
            test.later(step, () -> {
                stance(motion, posted);
                visitor.stand(at.x + .5, at.y + .5 - (BlockHit.eye(store, ref).y
                    - store.getComponent(ref, TransformComponent.getComponentType()).getPosition().y), at.z + 4.5);
                head.setRotation(Rotation3f.lookAt(.001, 0, -1));
                slot(bar, active, original);
                test.expect(WorkshopUse.activate(world, visitor.ref()) && ItemStack.isEmpty(bar.getItemStack(active))
                        && display.equals(Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z)).getId()),
                    "mount a marked item for wrench pickup " + display);
            });
            test.later(step + pause, () -> {
                stance(motion, true);
                slot(bar, active, new ItemStack(WrenchInteraction.ID));
                click(visitor, at, true, "lift " + display);
            });
            test.later(step + 2 * pause, () -> {
                test.expect(Blocks.isClear(Blocks.type(world, at.x, at.y, at.z)) && count(bag, display) == 0
                        && Containers.stacks(bag).stream().filter(original::equals).count() == 1,
                    "return one marked item and no stand " + display);
                if (!Blocks.isClear(Blocks.type(world, at.x, at.y, at.z))) test.place(at.x, at.y, at.z, "air", Direction.UP);
            });
        }
        test.later(7 * pause, () -> {
            test.place(at.x, at.y, at.z - 1, "air", Direction.UP);
            restore.run();
        });
    }
}
