package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitch;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.machine.Saws;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.Chassis;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.motion.MotionControl;
import com.hytaleinfinite.kinetic.motion.StopMode;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.power.SpeedController;
import com.hytaleinfinite.kinetic.power.ValveHandle;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import com.hytaleinfinite.kinetic.workshop.ControlNotes;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import com.hytaleinfinite.kinetic.workshop.DepotTools;
import com.hytaleinfinite.kinetic.workshop.Headgear;
import com.hytaleinfinite.kinetic.workshop.Toolbox;
import com.hytaleinfinite.kinetic.workshop.ToolboxUse;
import com.hytaleinfinite.kinetic.workshop.ToolboxLinks;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** One independent workshop floor, plus a visitor who equips and uses the actual field kit. */
record WorkshopKitTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String CYAN = "Ingredient_Crystal_Cyan";
    private static final double TRAY = 25 / 32.0;
    private static final String BOX = "Kinetic_Toolbox_";
    private static final String[] PAINT = {"Red", "Blue", "Green", "Brass"};
    private static final String[] CONTROLS = {"Kinetic_Analog_Lever", "Kinetic_Timer", "Kinetic_Pulse_Repeater",
        "Kinetic_Pulse_Extender", "Kinetic_Rotation_Speed_Controller", "Kinetic_Valve_Handle",
        "Kinetic_Threshold_Switch", "Kinetic_Sequenced_Gearshift", MOTOR};

    int schedule() {
        test.step(2, this::build);
        scheduleDepot(14, CYAN, WorkshopKit.LENS);
        scheduleDepot(17, "Rock_Stone_Brick", "Rock_Stone_Brick_Smooth");
        test.step(10, this::checkBoxes);
        test.step(15, this::checkNotes);
        test.step(20, this::checkInstruments);
        test.step(24, () -> {
            for (int i = 0; i < CONTROLS.length; i++) {
                clear(control(i, false));
                clear(control(i, true));
            }
            clear(new Vector3i(x + 20, y, z + 2));
            clear(new Vector3i(x + 21, y, z + 2));
        });
        return 30;
    }

    private Vector3i control(int i, boolean second) {
        return new Vector3i(x + 2 + 3 * i, y, z + (second ? 9 : 6));
    }

    private void clear(Vector3i at) {
        if (Blocks.type(world, at.x, at.y, at.z) != BlockType.EMPTY) {
            test.place(at.x, at.y, at.z, "air", Direction.UP);
        }
    }

    private void put(Vector3i at, String id) {
        clear(at);
        test.place(at.x, at.y, at.z, id, Direction.EAST);
    }

    private void build() {
        // The yard can start in terrain, and its section can also survive a previous run.
        for (int i = 3; i <= 12; i++) {
            empty(x + 21, y, z + i);
        }
        for (int h = 4; h <= 6; h++) {
            for (int d = -10; d <= 10; d++) {
                empty(x + 13, y + h, z + 16 + d);
                empty(x + 13 + d, y + h, z + 16);
            }
            empty(x + 3, y + h, z + 23);
        }
        for (int i = 0; i < PAINT.length; i++) {
            put(new Vector3i(x + 2 + 3 * i, y, z + 2), BOX + PAINT[i]);
        }
        for (int i = 0; i < CONTROLS.length; i++) {
            for (boolean second : List.of(false, true)) {
                var at = control(i, second);
                clear(at);
                test.place(at.x, at.y, at.z, CONTROLS[i], i == 4 ? Direction.UP : Direction.EAST);
            }
        }
        put(new Vector3i(x + 20, y, z + 2), MOTOR);
        put(new Vector3i(x + 21, y, z + 2), SHAFT);
        KineticSource.set(world, x + 20, y, z + 2, 64);
        put(new Vector3i(x + 11, y + 4, z + 16), BOX + "Red");
        put(new Vector3i(x + 13, y + 3, z + 16), "Rock_Stone");
        for (int level = 3; level <= 6; level++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (level == 3 || dx != 0 || dz != 0) {
                        put(new Vector3i(x + 3 + dx, y + level, z + 23 + dz), "Rock_Stone");
                    }
                }
            }
        }
    }

    private void empty(int bx, int by, int bz) {
        Blocks.place(world, bx, by, bz, "air", Direction.UP);
        Fluids.set(world, bx, by, bz, null, 0);
    }

    /** Start with a single workpiece, then put a full pile beside the finished piece. */
    private void scheduleDepot(int dx, String input, String product) {
        var at = new Vector3i(x + dx, y, z + 2);
        test.step(2, () -> {
            empty(at.x, y + 1, at.z);
            empty(at.x, y + 2, at.z);
            put(at, "Kinetic_Depot");
        });
        test.step(5, () -> {
            var port = ItemLookup.find(world, at.x, y, at.z, Direction.UP);
            test.expect(port != null && port.insert(new ItemStack(input), false) == 1, "set out one " + input);
        });
        test.step(9, () -> {
            var first = single(at, input);
            test.later(3, () -> {
                test.expect(first != null && first.equals(single(at, input)), input + " stays still on the same entity");
                var depot = Depots.at(world, at.x, y, at.z);
                test.expect(depot != null && product.equals(DepotTools.FINISHES.get(input))
                    && depot.make(1, List.of(new ItemStack(product)), false), "finish " + input);
            });
        });
        test.step(15, () -> {
            single(at, product);
            var depot = Depots.at(world, at.x, y, at.z);
            if (depot != null) {
                depot.claim(true);
                test.expect(depot.port(null).insert(new ItemStack(input, 3), false) == 3, "start another pile of " + input);
            }
        });
        test.step(20, () -> {
            var shown = displays(at);
            var pile = shown.stream().filter(p -> input.equals(p.id)).sorted(Comparator.comparingDouble(p -> p.at.y)).toList();
            var side = shown.stream().filter(p -> product.equals(p.id)).findFirst().orElse(null);
            if (test.expect(shown.size() == 4 && pile.size() == 3 && side != null, "one output beside three " + input)) {
                double rise = CYAN.equals(input) ? 0 : pile.getFirst().scale / 2;
                double gap = side.at.z - pile.getFirst().at.z;
                test.expect(pile.getFirst().at.y > TRAY && side.at.y > TRAY
                    && pile.get(1).at.y - pile.getFirst().at.y > rise && pile.getLast().at.y - pile.get(1).at.y > rise
                    && gap > .25 && (CYAN.equals(input) || gap > (side.scale + pile.getFirst().scale) / 4),
                    "separate layers and output on the steel tray " + shown);
            }
            var taken = new ArrayList<ItemStack>();
            Depots.use(world, at.x, y, at.z, null, taken);
            test.expect(taken.size() == 2 && taken.stream().anyMatch(s -> product.equals(s.getItemId()) && s.getQuantity() == 1)
                && taken.stream().anyMatch(s -> input.equals(s.getItemId()) && s.getQuantity() == 3),
                "take the finished piece and three " + input + " without any display copies");
        });
        test.step(24, () -> {
            test.expect(displays(at).isEmpty(), "no leftover displays after taking " + input);
            clear(at);
        });
    }

    private record Display(Ref<EntityStore> ref, String id, Vector3d at, float scale) {}

    /** Inspect the networked props directly, including any duplicate outside the depot's bookkeeping. */
    private List<Display> displays(Vector3i tray) {
        List<Display> found = new ArrayList<>();
        Query<EntityStore> props = Query.and(TransformComponent.getComponentType(), ItemComponent.getComponentType(),
            EntityScaleComponent.getComponentType(), PreventPickup.getComponentType(), NetworkId.getComponentType());
        world.getEntityStore().getStore().forEachChunk(props, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var at = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                if (Math.abs(at.x - tray.x - .5) < .5 && Math.abs(at.z - tray.z - .5) < .5 && at.y > tray.y && at.y < tray.y + 2) {
                    var item = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack();
                    var scale = chunk.getComponent(i, EntityScaleComponent.getComponentType()).getScale();
                    if (!test.expect(!ItemStack.isEmpty(item) && item.getOverrideDroppedItemAnimation() && item.getQuantity() == 1,
                            "the depot shows a stationary single item at " + at)) {
                        continue;
                    }
                    found.add(new Display(chunk.getReferenceTo(i), item.getItemId(),
                        new Vector3d(at).sub(tray.x + .5, tray.y, tray.z + .5), scale));
                }
            }
        });
        return found;
    }

    private Display single(Vector3i tray, String id) {
        var shown = displays(tray);
        if (!test.expect(shown.size() == 1, "one visible " + id + " on the depot " + shown)) {
            return null;
        }
        var item = shown.getFirst();
        test.expect(id.equals(item.id) && Math.abs(item.at.x) < .001 && Math.abs(item.at.z) < .001
            && item.at.y > TRAY + 1.0 / 128 && item.at.y < 1 && item.scale >= .75f && item.scale <= 1,
            "the centred " + id + " clears the steel face and stays readable " + item);
        return item;
    }

    private void checkBoxes() {
        for (int i = 0; i < PAINT.length; i++) {
            int bx = x + 2 + 3 * i;
            test.expect(Toolbox.at(world, bx, y, z + 2) != null && ItemLookup.find(world, bx, y, z + 2, Direction.DOWN) != null,
                PAINT[i] + " toolbox exposes automation");
        }
        var box = Toolbox.at(world, x + 2, y, z + 2);
        var in = ItemLookup.find(world, x + 2, y, z + 2, Direction.UP);
        var out = ItemLookup.find(world, x + 2, y, z + 2, Direction.WEST);
        if (box == null || in == null || out == null) {
            return;
        }
        var shaft = new ItemStack(SHAFT, 1);
        int max = shaft.getItem().getMaxStack();
        for (int n = 0; n < Toolbox.STACKS; n++) {
            test.expect(in.insert(shaft.withQuantity(max), true) == max && box.count(0) == n * max
                && in.insert(shaft.withQuantity(max), false) == max, "drawer simulates and stores stack " + n);
        }
        test.expect(in.insert(shaft, true) == 0 && in.insert(shaft, false) == 0 && box.count(0) == 4 * max,
            "a full drawer never spills into the next");
        for (int i = 1; i < Toolbox.DRAWERS; i++) {
            var marked = shaft.withMetadata("WorkshopSample", Codec.INTEGER, i);
            test.expect(in.insert(marked, false) == 1 && box.count(i) == 1, "drawer separates marked stack " + i);
        }
        test.expect(in.insert(new ItemStack(CYAN), false) == 0 && box.contents().size() == 11,
            "the ninth type stays in the source inventory");
        test.expect(Inspector.inspect(world, x + 2, y, z + 2).stream().anyMatch(s -> s.contains("Crouch + F")),
            "the Probe explains restocking");
        var before = out.extract(3, shaft::isStackableWith, true);
        var taken = out.extract(3, shaft::isStackableWith, false);
        test.expect(before != null && before.equals(taken) && box.count(0) == max * 4 - 3,
            "an extraction simulation is side effect free");
        var bar = new SimpleItemContainer((short) 2);
        bar.setItemStackForSlot((short) 1, new ItemStack(CYAN));
        test.expect(box.supply(0, bar, (short) 1, 4) == 0 && box.count(0) == max * 4 - 3,
            "a different item in the hotbar is never displaced");
        int half = Math.ceilDiv(max, 2);
        test.expect(box.supply(0, bar, (short) 0, half) == half && box.supply(0, bar, (short) 0, half) == 0
            && box.count(0) + bar.getItemStack((short) 0).getQuantity() == max * 4 - 3, "one top-up, no extra copies");
        test.expect(box.cycle() == SideMode.OFF && in.insert(shaft, false) == 0 && out.extract(1, s -> true, false) == null,
            "old ports respect automation off");
        var data = Toolbox.CODEC.encode(box, new ExtraInfo());
        var saved = Toolbox.CODEC.decode(data, new ExtraInfo());
        test.expect(saved.contents().equals(box.contents()) && saved.mode() == SideMode.OFF
            && Toolbox.CODEC.encode(box.clone(), new ExtraInfo()).equals(data), "save and clone retain drawer boundaries and mode");
        test.expect(box.cycle() == SideMode.IMPORT && in.insert(shaft, false) == 1 && !out.canExtract()
            && box.cycle() == SideMode.EXPORT && !in.canInsert() && out.canExtract() && box.cycle() == SideMode.BOTH,
            "all four automation modes take effect live");
        test.expect(saved.count(0) + 1 == box.count(0), "deserialized inventory is independent");
        var portable = new Toolbox();
        var helmet = Headgear.charged(new ItemStack(WorkshopKit.HELMET), 73);
        var emptyBar = new SimpleItemContainer((short) 1);
        test.expect(portable.insert(helmet, false) == 1 && portable.supply(0, emptyBar, (short) 0, 1) == 1
            && Headgear.air(emptyBar.getItemStack((short) 0)) == 73 && portable.contents().isEmpty(),
            "a unique tool keeps its air and description when transferred to the hotbar");
        var old = ItemLookup.find(world, x + 5, y, z + 2, Direction.UP);
        var at = new Vector3i(x + 5, y, z + 2);
        if (old != null) {
            test.expect(old.insert(new ItemStack(BOX + "Red"), false) == 0, "no nested toolboxes");
            put(at, BOX + "Green");
            test.expect(old.insert(shaft, false) == 0 && !old.canExtract(), "a replacement box invalidates old ports");
        }
    }

    private void routingPresets() {
        var at = new Vector3i(x + 8, y + 5, z + 19);
        var into = new Vector3i(x + 10, y + 5, z + 19);
        var blank = new ItemStack(WorkshopKit.CLIPBOARD);
        var stack = new ItemStack(SHAFT, 6);
        var card = RoutingTools.write(new ItemStack(Handling.FILTER), new HandlingFilter().sample(stack));
        put(at, "Kinetic_Filtered_Funnel");
        put(into, "Kinetic_Filtered_Funnel");
        var source = BeltGate.at(world, at.x, at.y, at.z);
        var dest = BeltGate.at(world, into.x, into.y, into.z);
        if (!test.expect(source != null && dest != null, "two filtered funnels to copy between")) return;
        source.sample(0, card);
        source.amount(12);
        source.flow(BeltGate.Flow.COLLECT);
        if (!source.exact()) source.toggleExact();
        var note = ControlNotes.copy(world, at, blank);
        if (!test.expect(note != null && ControlNotes.paste(world, into, saved(note)) && dest.amount() == 12
            && dest.exact() && dest.flow() == BeltGate.Flow.COLLECT
            && HandlingFilter.read(dest.samples().getItemStack((short) 0)).accepts(stack),
            "transfer a funnel filter, amount, flow and exact flag")) return;
        put(into, Handling.ARM);
        var arm = HandlingUnit.at(world, into.x, into.y, into.z);
        if (!test.expect(arm != null && ControlNotes.paste(world, into, note) && arm.filter() != null
            && arm.filter().accepts(stack) && !arm.filter().accepts(new ItemStack(CYAN)) && arm.cargo() == null,
            "paste a funnel card on a mechanical arm without creating cargo")) return;
        arm.order(HandlingUnit.Order.STRICT);
        note = ControlNotes.copy(world, into, blank);
        var armPlan = ControlNotes.drawing(world, into);
        arm.order(HandlingUnit.Order.PRIORITY);
        test.expect(note != null && ControlNotes.paste(world, into, saved(note)) && arm.order() == HandlingUnit.Order.STRICT
            && arm.cargo() == null && !ControlNotes.accepts("Kinetic_Deployer", armPlan),
            "arm order only travels to arms, never across drawing types");
        arm.order(HandlingUnit.Order.ROUND_ROBIN);
        test.expect(ControlNotes.restore(world, into, Handling.ARM, armPlan) && arm.order() == HandlingUnit.Order.STRICT,
            "a drawn arm keeps its port selection order");
        put(into, "Kinetic_Deployer");
        var deployer = Deployer.at(world, into.x, into.y, into.z);
        if (!test.expect(note != null && deployer != null && ControlNotes.paste(world, into, note)
            && deployer.supplyRule() != null && deployer.supplyRule().accepts(stack) && ItemStack.isEmpty(deployer.hand()),
            "copy the arm rule into an empty deployer without filling its hand")) return;
        test.expect(!deployer.punching() && deployer.configure(card, true), "cross-type filters leave use mode intact");
        var fromHand = ControlNotes.copy(world, into, blank);
        var handPlan = ControlNotes.drawing(world, into);
        test.expect(deployer.configure(null, false) && fromHand != null && ControlNotes.paste(world, into, saved(fromHand))
            && deployer.punching() && deployer.supplyRule() != null && ItemStack.isEmpty(deployer.hand()),
            "a clipboard restores strike mode and the supply rule without copying a hand");
        test.expect(deployer.configure(null, false) && ControlNotes.restore(world, into, "Kinetic_Deployer", handPlan)
            && deployer.punching() && !ControlNotes.accepts(Handling.ARM, handPlan),
            "a drawn hand restores its mode and rejects mismatched machine data");
        source.sample(0, null);
        test.expect(fromHand != null && ControlNotes.paste(world, at, fromHand)
            && source.amount() == 12 && source.exact()
            && HandlingFilter.read(source.samples().getItemStack((short) 0)).accepts(stack),
            "the shared filter leaves unrelated funnel settings intact");
        put(at, "Kinetic_Sorting_Tunnel");
        put(into, "Kinetic_Sorting_Tunnel");
        source = BeltGate.at(world, at.x, at.y, at.z);
        dest = BeltGate.at(world, into.x, into.y, into.z);
        if (!test.expect(source != null && dest != null, "two sorting tunnels for a side-by-side copy")) return;
        source.mode(BeltGate.Mode.FORCED_SPLIT);
        source.toggleWindow(Direction.NORTH);
        source.sample(0, card);
        source.sample(3, new ItemStack(CYAN, 3));
        dest.sample(1, stack);
        var both = ControlNotes.copy(world, at, note);
        var shared = both == null ? null : ClipboardBook.share(both, blank);
        test.expect(shared != null && ClipboardBook.profiles(shared).size() == 2
            && ControlNotes.paste(world, into, saved(shared)) && dest.mode() == source.mode()
            && dest.windows() == source.windows() && ItemStack.isEmpty(dest.samples().getItemStack((short) 1))
            && new ItemStack(CYAN).equals(dest.samples().getItemStack((short) 3))
            && HandlingFilter.read(dest.samples().getItemStack((short) 0)).accepts(stack),
            "copy four compass filters, windows and distribution mode through clipboard sharing");
        if (shared != null && ClipboardBook.profiles(shared).size() == 2) {
            var removed = ClipboardBook.profiles(shared).getLast().forget(shared);
            test.expect(ClipboardBook.profiles(removed).size() == 1 && !ControlNotes.paste(world, into, removed),
                "forget just the sorting tunnel preset");
        }
        clear(at);
        clear(into);
    }

    private void sawPresets() {
        String saw = "Kinetic_Mechanical_Saw";
        var a = new Vector3i(x + 8, y + 5, z + 19);
        var b = new Vector3i(x + 10, y + 5, z + 19);
        test.place(a.x, a.y, a.z, saw, Direction.UP);
        test.place(b.x, b.y, b.z, saw, Direction.UP);
        var blank = new ItemStack(WorkshopKit.CLIPBOARD);
        var dest = Saws.table(world, b.x, b.y, b.z);
        if (!test.expect(dest != null && Saws.filter(world, a, new ItemStack("Rock_Stone_Half")),
            "fit a product to an upward saw")) return;
        var product = ControlNotes.copy(world, a, blank);
        test.expect(product != null && ControlNotes.paste(world, b, saved(product)) && "Rock_Stone_Half".equals(dest.filter()),
            "a saved clipboard sets the second saw to the same product");
        var tag = Parcel.tune(new ItemStack(Parcel.TAG), "Yard [1-3]");
        var box = Parcel.seal(List.of(new ItemStack(SHAFT)), "Yard 3");
        test.expect(Saws.filter(world, a, tag) && ControlNotes.restore(world, b, saw, ControlNotes.drawing(world, a))
            && Parcel.TAG.equals(dest.filter()) && dest.rule() != null && dest.rule().accepts(box),
            "a saw address stencil remains a stencil across drawing serialization");
        test.expect(Saws.filter(world, a, null) && ControlNotes.paste(world, b, ControlNotes.copy(world, a, blank))
            && dest.filter().isEmpty() && dest.rule() == null, "a copied empty blade clears both sample and rule");
        clear(a);
        clear(b);
    }

    private void movementPresets() {
        var a = new Vector3i(x + 8, y + 5, z + 19);
        var b = new Vector3i(x + 10, y + 5, z + 19);
        var from = BlockPos.pack(a.x, a.y, a.z);
        var to = BlockPos.pack(b.x, b.y, b.z);
        var blank = new ItemStack(WorkshopKit.CLIPBOARD);
        for (var name : List.of(MobileWorkshop.ROLLER, MobileWorkshop.SAW, MobileWorkshop.PLOUGH, MobileWorkshop.DEPLOYER)) {
            put(a, name);
            put(b, name);
            MobileWorkshop.configure(world, a.x, a.y, a.z, null, false);
            if (name.equals(MobileWorkshop.ROLLER) || name.equals(MobileWorkshop.DEPLOYER))
                MobileWorkshop.configure(world, a.x, a.y, a.z, new ItemStack("Rock_Stone"), false);
            if (name.equals(MobileWorkshop.DEPLOYER)) MobileWorkshop.configure(world, a.x, a.y, a.z, null, true);
            var note = ControlNotes.copy(world, a, blank);
            var plan = ControlNotes.drawing(world, a);
            var target = MobileTool.at(world, to);
            test.expect(note != null && !plan.isEmpty() && target != null && ControlNotes.paste(world, b, saved(note))
                && plan.equals(ControlNotes.drawing(world, b)) && target.operator() == null
                && (name.equals(MobileWorkshop.DEPLOYER) == target.extended())
                && (!name.equals(MobileWorkshop.ROLLER) || target.sample().equals("Rock_Stone")),
                "copy a mobile mode, sample and reach without identity or cargo · " + name + " · " + plan);
            MobileWorkshop.configure(world, b.x, b.y, b.z, null, false);
            if (name.equals(MobileWorkshop.ROLLER)) {
                test.expect("LEVEL".equals(target.operation(name)) && "Rock_Stone".equals(target.sample())
                    && !ControlNotes.drawing(world, b).isEmpty(),
                    "changing roller modes keeps the locked paving block and a valid preset");
                MobileWorkshop.configure(world, b.x, b.y, b.z, new ItemStack("Rock_Stone"), false);
                test.expect(target.sample().isEmpty(), "repeat the paving sample to clear it after a mode change");
            } else if (name.equals(MobileWorkshop.DEPLOYER)) {
                test.expect("PLANT".equals(target.operation(name)) && target.sample().isEmpty(),
                    "a build sample cannot lock the planting mode to stone");
                for (int i = 0; i < 3; i++) MobileWorkshop.configure(world, b.x, b.y, b.z, null, false);
                MobileWorkshop.configure(world, b.x, b.y, b.z, new ItemStack(LiquidMeasure.BUCKET), false);
                MobileWorkshop.configure(world, b.x, b.y, b.z, null, false);
                test.expect("USE".equals(target.operation(name)) && LiquidMeasure.BUCKET.equals(target.sample())
                    && target.extended() && !ControlNotes.drawing(world, b).isEmpty(),
                    "compatible hand modes retain the bucket filter and reach without a new sample");
            }
            test.expect(ControlNotes.restore(world, b, name, plan) && plan.equals(ControlNotes.drawing(world, b))
                && !ControlNotes.accepts(name, "PRINT/1/Kinetic_Blueprint") && !ControlNotes.accepts(name, "PAVE/2/Rock_Stone"),
                "drawings validate each head's own settings · " + name);
            clear(a);
            clear(b);
        }
        test.place(a.x, a.y, a.z, CartWorks.ASSEMBLY_TRACK, Direction.EAST);
        test.place(b.x, b.y, b.z, "Kinetic_Wide_Cart_Assembler", Direction.EAST);
        test.expect(CartWorks.configure(world, from, CartWorks.Program.EXCHANGE, true), "configure an empty cart clamp");
        var clamp = ControlNotes.copy(world, a, blank);
        var receiver = Rail.at(world, b.x, b.y, b.z);
        test.expect(clamp != null && receiver != null && ControlNotes.paste(world, b, saved(clamp))
            && receiver.mode() && receiver.program() == CartWorks.Program.EXCHANGE && !receiver.occupied()
            && receiver.gauge() == Rail.WIDE && !ControlNotes.accepts(CartWorks.ASSEMBLY_TRACK, "32,0"),
            "copy only the program and through setting between track widths");
        test.expect(CartWorks.configure(world, to, CartWorks.Program.CLAMP, false)
            && ControlNotes.restore(world, b, "Kinetic_Wide_Cart_Assembler", ControlNotes.drawing(world, a))
            && receiver.program() == CartWorks.Program.EXCHANGE && receiver.mode(), "the saved track restores an empty clamp program");
        clear(a);
        clear(b);
        for (boolean radial : new boolean[]{false, true}) {
            String id = radial ? "Kinetic_Radial_Chassis" : LinearMotion.CHASSIS;
            put(a, id);
            put(b, id);
            var wanted = new Chassis.Setting(7, radial ? Chassis.Faces.FRONT : Chassis.Faces.BOTH, radial);
            test.expect(Chassis.configure(world, from, wanted), "set chassis reach on " + id);
            var copy = ControlNotes.copy(world, a, blank);
            test.expect(copy != null && ControlNotes.paste(world, b, saved(copy)) && Chassis.get(world, to, radial).equals(wanted)
                && ControlNotes.accepts(id, ControlNotes.drawing(world, a)) && !ControlNotes.accepts(id, "65,0")
                && !ControlNotes.accepts(id, radial ? "5,1" : "6,3"), "safe reach and face presets on " + id);
            clear(a);
            clear(b);
        }
        put(a, LinearMotion.PISTON);
        test.expect(MotionControl.configure(world, from, StopMode.HOME), "save a piston home setting");
        var board = ControlNotes.copy(world, a, blank);
        put(b, LinearMotion.PULLEY);
        test.expect(board != null && ControlNotes.paste(world, b, saved(board))
            && LinearDrive.at(world, b.x, b.y, b.z).stopMode() == StopMode.HOME,
            "a pulley takes a piston stop mode when it has no dedicated preset");
        MotionControl.configure(world, to, StopMode.PLACE);
        if (board == null) return;
        var both = ControlNotes.copy(world, b, board);
        test.expect(both != null && ControlNotes.paste(world, a, both)
            && LinearDrive.at(world, a.x, a.y, a.z).stopMode() == StopMode.HOME,
            "dedicated stop modes take priority over compatible presets");
        clear(a);
        put(a, LinearMotion.STICKY);
        test.expect(ControlNotes.restore(world, a, LinearMotion.STICKY, ControlNotes.drawing(world, b))
            && LinearDrive.at(world, a.x, a.y, a.z).stopMode() == StopMode.PLACE
            && !ControlNotes.restore(world, a, LinearMotion.STICKY, "3"), "only a valid stop mode can change a sticky piston");
        clear(a);
        put(a, LinearMotion.GANTRY);
        test.expect(ControlNotes.paste(world, a, saved(board)) && LinearDrive.at(world, a.x, a.y, a.z).stopMode() == StopMode.HOME,
            "a gantry accepts a compatible piston stop mode");
        var screw = ControlNotes.copy(world, a, blank);
        test.expect(screw != null && ControlNotes.paste(world, b, saved(screw)) && LinearDrive.at(world, b.x, b.y, b.z).stopMode() == StopMode.HOME
            && ControlNotes.accepts(LinearMotion.GANTRY, ControlNotes.drawing(world, a)), "gantry stop mode survives copying to a pulley and a drawing");
        clear(a);
        clear(b);
    }

    private void sensorPresets() {
        var at = new Vector3i(x + 8, y + 5, z + 19);
        var into = new Vector3i(x + 10, y + 5, z + 19);
        String id = "Kinetic_Threshold_Switch";
        var blank = new ItemStack(WorkshopKit.CLIPBOARD);
        put(at, id);
        put(into, id);
        var source = ThresholdSwitch.at(world, at.x, at.y, at.z);
        var dest = ThresholdSwitch.at(world, into.x, into.y, into.z);
        var shaft = new ItemStack(SHAFT);
        var card = new HandlingFilter().sample(shaft).card();
        if (!test.expect(source != null && dest != null && source.filter(card), "two threshold presets")) return;
        source.configure(500, 900, true, SignalReadings.Kind.ITEMS, ThresholdSwitch.Unit.ITEMS);
        var first = ControlNotes.copy(world, at, blank);
        if (!test.expect(first != null && ControlNotes.paste(world, into, saved(first)) && dest.high() == 900
            && dest.inverted() && dest.filtered() && HandlingFilter.read(dest.example()).accepts(shaft)
            && !HandlingFilter.read(dest.example()).accepts(new ItemStack(CYAN)),
            "the threshold rule travels with its absolute limits")) return;
        test.expect(ControlNotes.restore(world, into, id, "15,67,0,0") && dest.low() == 15 && dest.filtered(),
            "legacy threshold settings do not clear the current sample");
        source.filter(new ItemStack(com.hytaleinfinite.api.fluid.FluidContainers.WATER));
        source.configure(1, 2, false, SignalReadings.Kind.FLUID, ThresholdSwitch.Unit.BUCKETS);
        var plan = ControlNotes.drawing(world, at);
        test.expect(ControlNotes.restore(world, into, id, plan) && dest.unit() == ThresholdSwitch.Unit.BUCKETS
            && "Water".equals(com.hytaleinfinite.api.fluid.FluidContainers.fluid(dest.example())),
            "the threshold fluid sample survives a drawing");
        test.expect(!ControlNotes.restore(world, into, id, "1,3,0,0,0|/w==") && dest.high() == 2 && dest.filtered(),
            "a corrupt filter leaves the target limits and sample alone");
        source.filter(null);
        test.expect(ControlNotes.restore(world, into, id, ControlNotes.drawing(world, at)) && !dest.filtered(),
            "an empty sample explicitly clears an old filter");
        clear(at);
        clear(into);
        put(at, Instruments.OBSERVER);
        put(into, Instruments.OBSERVER);
        var observer = Instrument.at(world, at.x, at.y, at.z);
        var target = Instrument.at(world, into.x, into.y, into.z);
        if (!test.expect(observer != null && target != null && observer.observe(Instrument.Mode.ITEMS, card),
            "two observers for a filter transfer")) return;
        var both = ControlNotes.copy(world, at, first);
        var shared = both == null ? null : ClipboardBook.share(saved(both), blank);
        test.expect(shared != null && ClipboardBook.profiles(shared).size() == 2 && ControlNotes.paste(world, into, shared)
            && target.mode() == Instrument.Mode.ITEMS && target.rule() != null && target.rule().accepts(shaft)
            && !target.rule().accepts(new ItemStack(CYAN)), "the shared board has independent observer and threshold rules");
        observer.observe(Instrument.Mode.AUTO, shaft);
        var drawing = ControlNotes.drawing(world, at);
        test.expect(ControlNotes.restore(world, into, Instruments.OBSERVER, drawing)
            && target.rule() == null && target.filter().equals(SHAFT) && target.mode() == Instrument.Mode.AUTO
            && !ControlNotes.accepts(Instruments.OBSERVER, drawing + "AA"), "observer item samples and modes on a drawing");
        clear(at);
        clear(into);
    }

    private void bearingPresets() {
        var board = new ItemStack(WorkshopKit.CLIPBOARD);
        var from = new Vector3i(x + 8, y + 5, z + 19);
        var into = new Vector3i(x + 10, y + 5, z + 19);
        for (var id : List.of(Bearings.MECHANICAL, Bearings.CLOCKWORK, Bearings.TABLE)) {
            put(from, id);
            put(into, id);
            if (id.equals(Bearings.MECHANICAL)) Bearings.placement(world, from.x, from.y, from.z);
            if (!id.equals(Bearings.TABLE)) Bearings.clearance(world, from.x, from.y, from.z);
            Bearings.cycle(world, from.x, from.y, from.z);
            var source = Bearing.at(world, from.x, from.y, from.z);
            var target = Bearing.at(world, into.x, into.y, into.z);
            var copy = ControlNotes.copy(world, from, board);
            test.expect(copy != null && source != null && target != null && ControlNotes.paste(world, into, saved(copy))
                && java.util.Arrays.equals(source.settings(), target.settings()), "copy only editable bearing settings for " + id);
            String drawing = ControlNotes.drawing(world, from);
            test.expect(!drawing.isEmpty() && ControlNotes.accepts(id, drawing) && !ControlNotes.accepts(id, "99,-1,0")
                && !ControlNotes.restore(world, into, id, "0,1,5"), "bounded bearing programs on a drawing for " + id);
            if (copy != null) board = copy;
            clear(from);
            clear(into);
        }
    }

    private void checkNotes() {
        var board = new ItemStack(WorkshopKit.CLIPBOARD);
        int[] settings = {12, 156, 97, 128};
        for (int i = 0; i < settings.length; i++) {
            var source = control(i, false);
            Controls.configure(world, source.x, source.y, source.z, settings[i]);
        }
        var drive = control(4, false);
        var handle = control(5, false);
        var sensor = control(6, false);
        var gear = control(7, false);
        var motor = control(8, false);
        KineticSource.set(world, motor.x, y, motor.z, -48);
        SpeedController.set(world, drive.x, y, drive.z, -101);
        ValveHandle.configure(world, handle.x, y, handle.z, 135);
        ThresholdSwitch.at(world, sensor.x, y, sensor.z).configure(10, 88, true, SignalReadings.Kind.FLUID);
        var program = List.of(new Sequencer.Step(Sequencer.Mode.MOVE, 11, -2), new Sequencer.Step(Sequencer.Mode.WAIT),
            new Sequencer.Step(Sequencer.Mode.DELAY, 71, 0), new Sequencer.Step(Sequencer.Mode.TURN, 90, 1),
            new Sequencer.Step(Sequencer.Mode.END));
        for (int i = 0; i < program.size(); i++) {
            Sequencer.set(world, gear.x, y, gear.z, i, program.get(i));
        }
        for (int i = 0; i < CONTROLS.length; i++) {
            boolean shared = i == 2 || i == 3 || i == 8;
            test.expect(ControlNotes.paste(world, control(i, true), board) == shared,
                "only compatible timing and speed presets transfer to " + CONTROLS[i]);
            board = ControlNotes.copy(world, control(i, false), board);
            if (!test.expect(board != null, "record the settings of " + CONTROLS[i])) {
                return;
            }
        }
        board = saved(board);
        for (int i = 0; i < CONTROLS.length; i++) {
            var dest = control(i, true);
            test.expect(ControlNotes.paste(world, dest, board), "paste one saved note onto " + CONTROLS[i]);
            if (i < settings.length) {
                test.expect(Controls.setting(world, dest.x, y, dest.z) == settings[i], "exact control value copied " + i);
            }
        }
        int row = z + 9;
        test.expect(SpeedController.get(world, drive.x, y, row).target() == -101
                && ValveHandle.at(world, handle.x, y, row).angle() == 135, "direction and angle survive note transfer");
        var threshold = ThresholdSwitch.at(world, sensor.x, y, row);
        test.expect(Float.valueOf(-48).equals(KineticSource.get(world, motor.x, y, row)), "copied motor keeps signed speed");
        test.expect(threshold.low() == 10 && threshold.high() == 88 && threshold.inverted()
            && threshold.kind() == SignalReadings.Kind.FLUID, "copy both limits, measurement and polarity");
        var copy = Sequencer.get(world, gear.x, y, row);
        for (int i = 0; i < program.size(); i++) {
            test.expect(copy.step(i).equals(program.get(i)) && copy.playing() == -1, "copy program without playing step " + i);
        }
        bearingPresets();
        sensorPresets();
        movementPresets();
        sawPresets();
        routingPresets();
        var broken = board.withMetadata("WorkshopNote_Sequenced_Gearshift", Codec.INT_ARRAY, new int[]{42});
        test.expect(!ControlNotes.paste(world, control(7, true), broken) && copy.step(0).equals(program.getFirst()),
            "incomplete clipboard data never partly overwrites a program");
        var notes = List.of(new ClipboardBook.Line("Count drawers", true), new ClipboardBook.Line("Rebuild lift", false));
        var written = saved(ClipboardBook.write(board, false, notes));
        var full = new ArrayList<ClipboardBook.Line>();
        for (int i = 0; i < ClipboardBook.limit(true); i++) full.add(new ClipboardBook.Line("x".repeat(ClipboardBook.LENGTH), i % 2 == 0));
        var packed = saved(ClipboardBook.write(written, true, full));
        test.expect(ClipboardBook.lines(packed, true).equals(full) && ClipboardBook.lines(packed, false).equals(notes),
            "two clipboard lists remain independent with every supply row filled");
        full.add(notes.getFirst());
        test.expect(ClipboardBook.write(packed, true, full).equals(packed), "an extra row never truncates a full supply page");
        var other = ClipboardBook.share(written, new ItemStack(WorkshopKit.CLIPBOARD));
        test.expect(other != null && ClipboardBook.lines(saved(other), false).equals(notes)
                && ClipboardBook.profiles(other).size() == CONTROLS.length && ControlNotes.paste(world, control(1, true), other)
                && ClipboardBook.share(written, other) == null, "share validated notes and nine presets only with a blank clipboard");
        var pages = new ArrayList<ClipboardBook.Line>();
        for (int i = 0; i < 51 * 4; i++) pages.add(new ClipboardBook.Line("a".repeat(70) + "𐐀", i % 2 == 0));
        var journal = saved(ClipboardBook.write(packed, false, pages));
        test.expect(ClipboardBook.limit(true) == 256 && ClipboardBook.lines(journal, false).equals(pages)
            && ClipboardBook.lines(journal, true).equals(full.subList(0, 256)),
            "save 51 pages of long notes alongside all 256 supply lines");
        pages.add(notes.getFirst());
        test.expect(ClipboardBook.write(journal, false, pages).equals(journal)
            && ClipboardBook.write(journal, true, pages.subList(0, 1)).equals(journal),
            "refuse excess pages and keep the shorter supply limit");
        for (var invalid : List.of(" ", "<bad>", "bad\nline", "x".repeat(ClipboardBook.NOTE_LENGTH + 1))) {
            test.expect(written.equals(ClipboardBook.write(written, false, List.of(new ClipboardBook.Line(invalid, false)))),
                "invalid clipboard edits preserve the board");
        }
    }

    private void checkInstruments() {
        var shaft = new Vector3i(x + 21, y, z + 2);
        var reading = Headgear.read(world, shaft);
        test.expect(reading != null && Math.abs(reading.rpm()) == 64 && reading.size() == 2 && reading.capacity() > 0,
            "goggles read actual shaft speed, network size and stress budget");
        var eye = new Vector3d(x + 21.5, y + .5, z + 11.5);
        var look = new Vector3d(0, 0, -1);
        // Verify the lane after placement and settling. A retained terrain cell is itself a valid ray target.
        for (int dz = 11; dz >= 3; dz--) {
            var cell = Blocks.type(world, shaft.x, shaft.y, z + dz);
            test.expect(cell == BlockType.EMPTY, "grip lane clear at offset " + dz
                + " (found " + (cell == null ? "unloaded" : cell.getId()) + ")");
        }
        var longHit = WorkshopAim.trace(world, eye, look, 10);
        var shortHit = WorkshopAim.trace(world, eye, look, 6);
        test.expect(shaft.equals(longHit) && shortHit == null,
            "the grip reaches beyond ordinary tools (near " + shortHit + ", far " + longHit + ")");
        var wall = new Vector3i(x + 21, y, z + 8);
        put(wall, "Rock_Stone");
        var blocked = WorkshopAim.trace(world, eye, look, 10);
        test.expect(wall.equals(blocked)
            && wall.equals(WorkshopAim.trace(world, eye, look, 6))
            && WorkshopAim.trace(world, eye, new Vector3d(), 10) == null
            && WorkshopAim.trace(world, eye, new Vector3d(Double.NaN, 0, 0), 10) == null, "walls and invalid aim stop the grip (" + blocked + ")");
        clear(wall);
        test.expect(shaft.equals(WorkshopAim.trace(world, eye, look, 10)),
            "removing the wall restores the distant target on the same sight line");
        var helmet = new ItemStack(WorkshopKit.HELMET);
        test.expect(Headgear.air(helmet) == 0 && Headgear.air(saved(Headgear.charged(helmet, 1_000))) == 900
            && Headgear.air(Headgear.charged(helmet, -3)) == 0, "helmet air is bounded and saved on the item");
        for (var recipe : DepotTools.FINISHES.entrySet()) {
            test.expect(Item.getAssetMap().getAsset(recipe.getKey()) != null && Item.getAssetMap().getAsset(recipe.getValue()) != null,
                "polishing input and output are installed for " + recipe.getKey());
        }
    }

    private static ItemStack saved(ItemStack stack) {
        return ItemStack.CODEC.decode(ItemStack.CODEC.encode(stack, new ExtraInfo()), new ExtraInfo());
    }

    private static void restore(ItemContainer items, short slot, ItemStack before) {
        if (ItemStack.isEmpty(before)) {
            items.removeItemStackFromSlot(slot, false);
        } else {
            items.setItemStackForSlot(slot, before, false);
        }
    }

    /** Run actions on the visitor's live hotbar and then put every touched slot and component back. */
    void use(PretendPlayer visitor, Runnable then) {
        new ToolboxTests(test, world, new Vector3i(x + 8, y + 4, z + 16)).run(visitor, () -> exercise(visitor, then));
    }

    private void exercise(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var worn = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        int oxygen = DefaultEntityStatTypes.getOxygen();
        if (!test.expect(head != null && motion != null && hotbar != null && worn != null && stats != null
                && stats.get(oxygen) != null, "workshop visitor has a hotbar, armor slots and oxygen")) {
            then.run();
            return;
        }
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var oldRotation = new Rotation3f(head.getRotation());
        var oldMotion = motion.getMovementStates();
        var oldMode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        float oldOxygen = stats.get(oxygen).get();
        var bar = hotbar.getInventory();
        var armor = worn.getInventory();
        byte active = hotbar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        short next = (short) ((slot + 1) % bar.getCapacity());
        var oldHand = bar.getItemStack(slot);
        var oldNext = bar.getItemStack(next);
        var oldHat = armor.getItemStack(Headgear.HEAD);
        var standing = new MovementStates();
        standing.onGround = true;
        motion.setMovementStates(standing);
        if (oldMode != GameMode.Adventure) {
            Player.setGameMode(ref, GameMode.Adventure, store);
        }
        if (active < 0) {
            hotbar.setActiveSlot((byte) slot, ref, store);
        }
        head.setRotation(new Rotation3f());
        visitor.stand(x + 13.5, y + 4, z + 16.5);
        var boxAt = new Vector3i(x + 11, y + 4, z + 16);
        var box = Toolbox.at(world, boxAt.x, boxAt.y, boxAt.z);
        var water = new Vector3i(x + 3, y + 5, z + 23);
        var near = new Vector3i();
        var far = new Vector3i();
        Runnable restore = () -> {
            if (near.y != 0) {
                clear(near);
                clear(far);
            }
            Fluids.set(world, water.x, water.y, water.z, null, 0);
            restore(bar, slot, oldHand);
            restore(bar, next, oldNext);
            restore(armor, Headgear.HEAD, oldHat);
            if (active < 0) {
                hotbar.setActiveSlot(active, ref, store);
            }
            if (oldMode != GameMode.Adventure) {
                Player.setGameMode(ref, oldMode, store);
            }
            stats.setStatValue(oxygen, oldOxygen);
            motion.setMovementStates(oldMotion);
            head.setRotation(oldRotation);
            visitor.stand(before.x, before.y, before.z);
            then.run();
        };
        test.later(3, () -> {
            var eye = BlockHit.eye(store, ref);
            var aim = new Vector3d(head.getDirection()).normalize();
            if (!test.expect(box != null && eye != null && aim.isFinite() && Math.abs(aim.y) < .01,
                    "the visitor is looking across the workshop")) {
                restore.run();
                return;
            }
            var a = new Vector3d(eye).fma(3.5, aim);
            var b = new Vector3d(eye).fma(8.5, aim);
            if (!test.expect(b.x >= x + 2 && b.x < x + 26 && b.y >= y + 3 && b.y < y + 8 && b.z >= z + 1 && b.z < z + 27,
                    "the grip ray stays on its own floor")) {
                restore.run();
                return;
            }
            near.set((int) Math.floor(a.x), (int) Math.floor(a.y), (int) Math.floor(a.z));
            far.set((int) Math.floor(b.x), (int) Math.floor(b.y), (int) Math.floor(b.z));
            put(near, MOTOR);
            put(far, "Kinetic_Depot");
            KineticSource.set(world, near.x, near.y, near.z, 64);
            var towardBox = new Vector3d(boxAt.x + .5, boxAt.y + .5, boxAt.z + .5).sub(eye);
            var seenBox = WorkshopAim.trace(world, eye, towardBox, 6);
            var seenMotor = WorkshopAim.trace(world, eye, aim, 6);
            if (!test.expect(near.equals(seenMotor) && boxAt.equals(seenBox),
                    "clear visitor lanes to motor " + near + " and toolbox " + boxAt + " (got " + seenMotor + " and " + seenBox + ")")) {
                restore.run();
                return;
            }
            armor.setItemStackForSlot(Headgear.HEAD, new ItemStack(WorkshopKit.GOGGLES), false);
            bar.setItemStackForSlot(slot, new ItemStack(CYAN, 8), false);
            boolean deposited = ToolboxUse.use(world, visitor.ref(), boxAt, false) && box.count(0) == 8
                && ItemStack.isEmpty(bar.getItemStack(slot));
            test.expect(deposited, "F deposits exactly the selected stack");
            test.expect(ToolboxUse.use(world, visitor.ref(), boxAt, true), "link an empty slot to the chosen drawer");
            var links = store.getComponent(ref, ToolboxLinks.type());
            if (test.expect(links != null && links.size() == 1, "save the player's toolbox link")) {
                var data = ToolboxLinks.CODEC.encode(links.clone(), new ExtraInfo());
                var loaded = ToolboxLinks.CODEC.decode(data, new ExtraInfo());
                store.putComponent(ref, ToolboxLinks.type(), loaded);
                test.expect(loaded.size() == 1 && Toolbox.CODEC.encode(box.clone(), new ExtraInfo())
                    .equals(Toolbox.CODEC.encode(box, new ExtraInfo())), "the linked box and the player both retain their identities");
            }
            int maxCrystals = new ItemStack(CYAN).getItem().getMaxStack();
            int target = Math.ceilDiv(maxCrystals, 2);
            test.later(1, () -> {
                test.expect(new ItemStack(CYAN, 8).equals(bar.getItemStack(slot)) && box.count(0) == 0,
                    "the restored link refills in a single tick");
                bar.setItemStackForSlot(slot, new ItemStack(CYAN, maxCrystals), false);
            });
            test.later(2, () -> {
                test.expect(new ItemStack(CYAN, target).equals(bar.getItemStack(slot)) && box.count(0) == maxCrystals - target,
                    "return just the excess to an empty drawer during the next tick");
                bar.setItemStackForSlot(slot, new ItemStack(CYAN, target - 1), false);
            });
            test.later(3, () -> {
                test.expect(new ItemStack(CYAN, target).equals(bar.getItemStack(slot)) && box.count(0) == maxCrystals - target - 1,
                    "draw exactly the missing unit back from matching stock");
                CanisterTests.FORBID.set(new Vector3i(boxAt));
                bar.setItemStackForSlot(slot, new ItemStack(CYAN, target - 2), false);
            });
            test.later(5, () -> {
                CanisterTests.FORBID.remove();
                test.expect(new ItemStack(CYAN, target - 2).equals(bar.getItemStack(slot))
                    && box.count(0) == maxCrystals - target - 1, "a revoked link cannot take items from a drawer");
            });
            test.later(world.getTps() + 6, () -> {
                test.expect(new ItemStack(CYAN, target).equals(bar.getItemStack(slot))
                    && box.count(0) == maxCrystals - target - 3, "the link resumes after protection allows use again");
                CanisterTests.FORBID.set(new Vector3i(boxAt));
                bar.setItemStackForSlot(slot, new ItemStack(CYAN, target + 1), false);
            });
            test.later(world.getTps() + 8, () -> {
                CanisterTests.FORBID.remove();
                test.expect(new ItemStack(CYAN, target + 1).equals(bar.getItemStack(slot))
                    && box.count(0) == maxCrystals - target - 3, "a revoked link cannot deposit excess into a drawer");
            });
            test.later(2 * world.getTps() + 9, () -> {
                test.expect(new ItemStack(CYAN, target).equals(bar.getItemStack(slot))
                    && box.count(0) == maxCrystals - target - 2, "the next permitted deposit happens exactly once");
                box.extract(maxCrystals, s -> CYAN.equals(s.getItemId()), false);
                bar.setItemStackForSlot(slot, new ItemStack(CYAN, 8), false);
            });
            int second = Math.max(1, world.getTps());
            int refill = 2 * second + 14;
            int polish = refill + second + 5;
            int reach = polish + second + 3;
            test.later(refill, () -> {
                var stack = bar.getItemStack(slot);
                test.expect(deposited && !ItemStack.isEmpty(stack) && CYAN.equals(stack.getItemId())
                    && stack.getQuantity() + box.count(0) == 8 && box.count(0) == 0,
                    "the linked hotbar draws stock once with no loss");
                test.expect("Open".equals(Blocks.state(world, boxAt.x, boxAt.y, boxAt.z)), "restocking opens the lid");
                test.expect(ToolboxUse.use(world, visitor.ref(), boxAt, true), "repeat to stop the automatic supply");
                bar.setItemStackForSlot(slot, new ItemStack(WorkshopKit.HELMET), false);
                test.expect(WorkshopUse.activate(world, visitor.ref()) && Headgear.air(bar.getItemStack(slot)) == 256
                    && !WorkshopUse.activate(world, visitor.ref()), "a 64 RPM source fills the helmet once per second");
                armor.setItemStackForSlot(Headgear.HEAD, bar.getItemStack(slot), false);
                bar.removeItemStackFromSlot(slot, false);
                clear(near);
                put(near, "Kinetic_Depot");
                var port = ItemLookup.find(world, near.x, near.y, near.z, null);
                test.expect(port != null && port.insert(new ItemStack(CYAN, 2), false) == 2, "place two crystals for hand polishing");
                visitor.stand(water.x + .5, y + 4, water.z + .5);
                var submergedEye = BlockHit.eye(store, ref);
                if (submergedEye != null) {
                    water.y = Math.clamp((int) Math.floor(submergedEye.y), y + 4, y + 6);
                }
                test.expect(Fluids.set(world, water.x, water.y, water.z, "Water_Source", 1),
                    "water fills the visitor's eye cell");
                stats.setStatValue(oxygen, stats.get(oxygen).getMax() / 3);
            });
            test.later(polish, () -> {
                int left = Headgear.air(armor.getItemStack(Headgear.HEAD));
                test.expect(left > 0 && left < 256 && stats.get(oxygen).get() > stats.get(oxygen).getMax() / 2,
                    "the equipped helmet pays for native oxygen while submerged");
                Fluids.set(world, water.x, water.y, water.z, null, 0);
                visitor.stand(x + 13.5, y + 4, z + 16.5);
                head.setRotation(new Rotation3f());
                bar.setItemStackForSlot(slot, new ItemStack(WorkshopKit.CLOTH), false);
                var depot = Depots.at(world, near.x, near.y, near.z);
                test.expect(WorkshopUse.activate(world, visitor.ref()) && DepotTools.remaining(saved(bar.getItemStack(slot))) == 7
                    && depot != null && !ItemStack.isEmpty(depot.held()) && depot.held().getQuantity() == 1
                    && depot.contents().stream().anyMatch(s -> WorkshopKit.LENS.equals(s.getItemId()) && s.getQuantity() == 1),
                    "polish a single crystal, retain its neighbour and pay one use");
                if (depot != null) {
                    var bin = new SimpleItemContainer((short) 1);
                    var lens = DepotTools.collect(world, near, bin);
                    test.expect(lens != null && WorkshopKit.LENS.equals(lens.getItemId())
                        && DepotTools.collect(world, near, bin) == ItemStack.EMPTY
                        && !ItemStack.isEmpty(depot.held()) && depot.held().getQuantity() == 1,
                        "the grip takes finished work first and leaves the input if inventory is full");
                    bin.clear();
                    depot.claim(true);
                    test.expect(DepotTools.collect(world, near, bin) == null && bin.isEmpty(),
                        "a machine's claim prevents the grip stealing an unfinished part");
                    Depots.use(world, near.x, near.y, near.z, null, new ArrayList<>());
                }
                clear(near);
            });
            test.later(reach, () -> {
                var crouched = new MovementStates();
                crouched.crouching = true;
                motion.setMovementStates(crouched);
                bar.setItemStackForSlot(slot, new ItemStack(WorkshopKit.GRIP), false);
                bar.setItemStackForSlot(next, new ItemStack(CYAN, 4), false);
                var depot = Depots.at(world, far.x, far.y, far.z);
                var seen = WorkshopAim.trace(world, BlockHit.eye(store, ref), new Vector3d(head.getDirection()), WorkshopAim.REACH);
                test.expect(far.equals(seen) && WorkshopUse.activate(world, visitor.ref()) && ItemStack.isEmpty(bar.getItemStack(next))
                    && depot != null && !ItemStack.isEmpty(depot.held()) && depot.held().getQuantity() == 4,
                    "send the next hotbar slot to a visible depot beyond six blocks (saw " + seen + ")");
                if (depot != null) {
                    var bin = new SimpleItemContainer((short) 1);
                    int max = new ItemStack(CYAN).getItem().getMaxStack();
                    bin.setItemStackForSlot((short) 0, new ItemStack(CYAN, max - 2));
                    var part = DepotTools.collect(world, far, bin);
                    test.expect(part != null && part.getQuantity() == 2
                        && !ItemStack.isEmpty(depot.held()) && depot.held().getQuantity() == 2
                        && bin.getItemStack((short) 0).getQuantity() == max, "the grip only takes what fits");
                    depot.port(null).extract(4, s -> true, false);
                }
                test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, boxAt.x, boxAt.y, boxAt.z)),
                    "the lid returns to its idle pose");
                visitor.keepUp(true);
                motion.setMovementStates(standing);
                put(far, "Rock_Stone");
                var inside = new Vector3i(far).sub((int) Math.round(aim.x), 0, (int) Math.round(aim.z));
                int pause = second / 2 + 3;
                test.later(pause, () -> {
                    bar.setItemStackForSlot(next, new ItemStack("Wood_Hardwood_Planks", 3), false);
                    test.expect(WorkshopUse.activate(world, visitor.ref())
                            && "Wood_Hardwood_Planks".equals(Blocks.type(world, inside.x, inside.y, inside.z).getId())
                            && bar.getItemStack(next).getQuantity() == 2,
                        "the extension grip actually builds on a face beyond six blocks and spends one plank");
                    clear(inside);
                    put(far, MOTOR);
                });
                test.later(2 * pause, () -> {
                    test.expect(WorkshopUse.activate(world, visitor.ref()) && visitor.hasPage(),
                        "the grip opens a distant motor control through a clear lane");
                    put(near, "Rock_Stone");
                });
                test.later(3 * pause, () -> {
                    test.expect(!visitor.hasPage(), "an intervening wall closes a remote control");
                    if (visitor.hasPage()) visitor.dismiss();
                    clear(near);
                    clear(far);
                    put(near, "Kinetic_Timer");
                    Controls.configure(world, near.x, near.y, near.z, 413);
                    bar.setItemStackForSlot(slot, new ItemStack(WorkshopKit.CLIPBOARD), false);
                    test.expect(WorkshopUse.activate(world, visitor.ref()), "copy the timer under the crosshair with secondary");
                    put(near, "Kinetic_Pulse_Repeater");
                });
                test.later(4 * pause, () -> {
                    test.expect(WorkshopUse.primary(world, visitor.ref()) && Controls.setting(world, near.x, near.y, near.z) == 413,
                        "primary applies compatible timing to the repeater under the crosshair");
                    clear(near);
                });
                test.later(5 * pause, () -> {
                    bar.setItemStackForSlot(slot, new ItemStack(WorkshopKit.CLIPBOARD), false);
                    bar.setItemStackForSlot(next, new ItemStack(WorkshopKit.CLIPBOARD), false);
                    if (!test.expect(WorkshopUse.activate(world, visitor.ref()) && visitor.hasPage(),
                            "use the clipboard away from machinery to open the notes page")) {
                        restore.run();
                        return;
                    }
                    test.later(4, () -> visitor.click("Settings"));
                    test.later(8, () -> {
                        test.expect("Right-click a timer, motor or funnel to copy settings.".equals(visitor.text("Empty"))
                                && "Left-click a matching machine to paste".equals(visitor.text("Hint")),
                            "an empty clipboard explains how to copy and paste settings");
                        visitor.click("Notes");
                        edit(visitor, bar, slot, next, restore);
                    });
                });
            });
        });
    }

    private static void type(PretendPlayer visitor, String text) {
        var event = new BsonDocument("Button", new BsonString("Draft")).append("@Value", new BsonString(text));
        visitor.ref().getPacketHandler().handle(new CustomPageEvent(CustomPageEventType.Data, event.toJson()));
    }

    private void edit(PretendPlayer visitor, ItemContainer bar, short slot, short next, Runnable restore) {
        test.later(4, () -> {
            type(visitor, "Test the lift");
            visitor.click("Add");
        });
        test.later(8, () -> {
            test.expect("Test the lift".equals(visitor.text("Note0")), "the edited line appears on the clipboard");
            visitor.click("Check0");
            type(visitor, "Test the bridge");
        });
        test.later(12, () -> visitor.click("Write"));
        test.later(16, () -> {
            test.expect(visitor.seen().contains("#Checked0")
                && ClipboardBook.lines(saved(bar.getItemStack(slot)), false).equals(List.of(new ClipboardBook.Line("Test the bridge", true))),
                "editing a checked line preserves its tick on the held item");
            visitor.click("Share");
        });
        test.later(20, () -> {
            test.expect(ClipboardBook.lines(bar.getItemStack(next), false).equals(List.of(new ClipboardBook.Line("Test the bridge", true))),
                "share writes a second existing clipboard without consuming the first");
            bar.setItemStackForSlot(slot, new ItemStack(WorkshopKit.CLIPBOARD), false);
            visitor.click("Add");
        });
        test.later(24, () -> {
            test.expect(!visitor.hasPage() && ClipboardBook.lines(bar.getItemStack(slot), false).isEmpty(),
                "changing the held item rejects stale clicks and closes the notebook");
            restore.run();
        });
    }
}
