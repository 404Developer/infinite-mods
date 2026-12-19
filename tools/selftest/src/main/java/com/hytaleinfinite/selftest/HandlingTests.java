package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockFrames;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.handling.ArmPlacement;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.handling.HandlingUnit;
import com.hytaleinfinite.kinetic.handling.HandlingUse;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.handling.Handling.*;
import static com.hytaleinfinite.kinetic.handling.HandlingUnit.Stage.*;

/** Two arms, a loading window and a raised landing shared by real item ports. */
record HandlingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String DEPOT = "Kinetic_Depot";
    private static final String STICK = "Ingredient_Stick";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String POWER = "Signals_Constant";
    private static final String STAMP = "HandlingTestStamp";

    int schedule() {
        new EjectorProcessingTests(test, world, x + 20, y, z + 3).schedule();
        test.step(220, this::clear);
        test.step(224, this::build);
        test.step(232, this::setup);
        test.step(236, this::tools);
        test.step(240, this::hatch);
        test.step(245, this::lock);
        test.step(250, this::start);
        test.step(290, this::resume);
        test.step(320, this::releaseArm);
        test.step(375, this::releasePad);
        test.step(435, this::finish);
        test.step(450, this::clear);
        test.step(455, this::sweep);
        return 456;
    }

    private void clear() {
        for (int[] region : new int[][]{{2, 6, 2, 6, 2}, {2, 6, 13, 17, 2}, {10, 12, 3, 6, 1},
            {16, 18, 3, 9, 6}, {22, 24, 15, 17, 1}, {10, 16, 12, 20, 5}, {20, 24, 19, 23, 4}}) {
            for (int i = region[0]; i <= region[1]; i++) {
                for (int j = region[2]; j <= region[3]; j++) {
                    for (int dy = -1; dy <= region[4]; dy++) {
                        Blocks.place(world, x + i, y + dy, z + j, "air", UP);
                    }
                }
            }
        }
    }

    private void sweep() {
        DroppedItems.collect(world, new Vector3d(x, y - 1, z), new Vector3d(x + 27, y + 7, z + 25),
            ContainerPort.of(new SimpleItemContainer((short) 64)));
    }

    private void put(int i, int j, String id) { test.place(x + i, y, z + j, id, UP); }
    private HandlingUnit at(int i, int j) { return HandlingUnit.at(world, x + i, y, z + j); }
    private ItemPort port(int i, int j, Direction side) { return ItemLookup.find(world, x + i, y, z + j, side); }
    private ItemPort landing() { return ItemLookup.find(world, x + 17, y + 1, z + 9, UP); }
    private ItemStack stamped(int n) { return new ItemStack(IRON, n).withMetadata(STAMP, Codec.INTEGER, 17); }

    private static boolean tagged(ItemStack stack, int n) {
        return !ItemStack.isEmpty(stack) && IRON.equals(stack.getItemId()) && stack.getQuantity() == n
            && Integer.valueOf(17).equals(stack.getFromMetadataOrNull(STAMP, Codec.INTEGER));
    }

    private ItemStack read(int i, int j) { return port(i, j, UP).extract(64, a -> true, true); }

    private void use(int i, int j, ItemStack tool, boolean crouch) {
        HandlingUse.adjust(world, x + i, y, z + j, tool, crouch, false);
    }

    private void wrench(int i, int j, boolean crouch) {
        HandlingUse.adjust(world, x + i, y, z + j, null, crouch, true);
    }

    private ItemStack mark(int i, int dy, int j) {
        return RoutingTools.mark(world, new ItemStack(WAND, 1), BlockPos.pack(x + i, y + dy, z + j));
    }

    private HandlingUnit saved(HandlingUnit unit) {
        var encoded = HandlingUnit.CODEC.encode(unit, new ExtraInfo());
        var saved = HandlingUnit.CODEC.decode(encoded, new ExtraInfo());
        test.expect(encoded.equals(HandlingUnit.CODEC.encode(unit.clone(), new ExtraInfo()))
            && saved.stage() == unit.stage() && saved.progress() == unit.progress(),
            "copying or loading a handling station preserves its settings and exact motion");
        return saved;
    }

    private ItemPort port(int i, int dy, int j) {
        return ItemLookup.find(world, x + i, y + dy, z + j, UP);
    }

    private void buildExtended() {
        test.place(x + 12, y - 1, z + 16, MOTOR, UP);
        put(12, 16, "Kinetic_Cogwheel");
        put(13, 16, ARM);
        for (int n = 10; n <= 16; n++) {
            test.place(x + n, y + 1, z + 17, DEPOT, UP);
            test.place(x + n, y + 1, z + 18, DEPOT, UP);
        }
        test.place(x + 11, y + 3, z + 18, DEPOT, UP);
        test.place(x + 11, y + 4, z + 18, "Rock_Stone", UP);
        test.place(x + 15, y - 1, z + 12, DEPOT, UP);
        put(15, 12, "Rock_Stone");
        put(16, 20, DEPOT); // exactly five from the arm
        var mount = ArmPlacement.facing(-1, .1, true);
        test.place(x + 22, y + 1, z + 22, MOTOR, DOWN);
        test.expect(Blocks.rotate(mount, 0, 1, 0).equals(0, -1, 0) && Blocks.rotate(mount, 0, 0, 1).equals(1, 0, 0)
            && Blocks.place(world, x + 22, y, z + 22, ARM, mount), "hang an east-facing arm from the ceiling drive");
        test.place(x + 23, y - 1, z + 19, DEPOT, UP);
        test.place(x + 20, y + 3, z + 23, DEPOT, UP);
    }

    private void extended() {
        KineticSource.set(world, x + 12, y - 1, z + 16, 64);
        KineticSource.set(world, x + 22, y + 1, z + 22, 64);
        var wand = new ItemStack(WAND, 1);
        use(13, 16, wand, false);
        for (int n = 10; n <= 16; n++) {
            use(13, 16, mark(n, 1, 17), true);
            use(13, 16, mark(n, 1, 18), true);
        }
        use(13, 16, mark(16, 0, 20), false);
        var route = saved(at(13, 16));
        test.expect(route.deliveryCount() == 14 && route.pickupCount() == 0 && route.outputs() == 0,
            "fourteen raised targets save together and the five-block boundary stays outside reach · " + route.deliveryCount());
        use(13, 16, mark(10, 1, 17), false);
        test.expect(at(13, 16).pickupCount() == 1 && at(13, 16).deliveryCount() == 13,
            "a station changes roles without keeping both");
        use(13, 16, wand, false);
        use(13, 16, mark(11, 3, 18), false);
        use(13, 16, mark(15, -1, 12), true);
        use(22, 22, wand, false);
        use(22, 22, mark(23, -1, 19), false);
        use(22, 22, mark(20, 3, 23), true);
        test.expect(port(11, 3, 18).insert(stamped(24), false) == 24 && port(23, -1, 19).insert(stamped(19), false) == 19,
            "stock two diagonal, multi-level arm routes");
        test.when(() -> at(13, 16).cargo() != null, 45, () -> {
            var lifted = saved(at(13, 16));
            var pos = location(world, x + 13, y, z + 16);
            String state = Blocks.state(world, x + 13, y, z + 16);
            test.expect(tagged(lifted.cargo(), 24) && lifted.pickupCount() == 1 && lifted.deliveryCount() == 1
                && lifted.wholeStack() && lifted.stage() == PICKUP && state.startsWith("Reach") && pos != null
                && pos.distance(x + 11.5, y + 4, z + 18.5) < .001
                && BlockFrames.of(world).frame(x + 13, y, z + 16) % 32 == 30,
                "one lift reaches the covered depot and the arm keeps its exact route and full stack · " + state + " " + pos);
        });
        test.later(10, () -> {
            test.expectSpeed(x + 13, y, z + 16, -64, "the side cog drives the upright arm");
            test.expectSpeed(x + 22, y, z + 22, 64, "the ceiling arm takes drive from above");
        });
    }

    private void checkExtended() {
        test.expect(tagged(port(15, -1, 12).extract(64, a -> true, true), 24)
            && at(13, 16).delivered() == 24 && at(13, 16).cargo() == null && port(11, 3, 18).extract(1, a -> true, true) == null,
            "a cog-driven arm delivers one marked stack under cover from above the shoulder to below it");
        test.expect(tagged(port(20, 3, 23).extract(64, a -> true, true), 19)
            && at(22, 22).delivered() == 19 && at(22, 22).cargo() == null && port(23, -1, 19).extract(1, a -> true, true) == null,
            "the ceiling arm reverses the vertical and lateral axes and conserves its load");
    }

    private void build() {
        sweep();
        buildExtended();
        test.place(x + 4, y - 1, z + 4, MOTOR, UP);
        put(4, 4, ARM);
        put(3, 4, DEPOT);
        put(5, 4, DEPOT);
        put(4, 3, POWER);
        test.place(x + 4, y - 1, z + 15, MOTOR, UP);
        var east = ArmPlacement.facing(-1, .1);
        test.expect(Blocks.rotate(east, 0, 1, 0).equals(0, 1, 0) && Blocks.rotate(east, 0, 0, 1).equals(1, 0, 0)
            && Blocks.place(world, x + 4, y, z + 15, ARM, east), "turn the second arm toward the player with its shaft below");
        put(4, 13, DEPOT);
        put(4, 17, DEPOT);
        put(2, 15, DEPOT);
        put(11, 3, "Furniture_Crude_Chest_Small");
        put(11, 4, HATCH);
        test.place(x + 16, y, z + 4, MOTOR, EAST);
        put(17, 4, EJECTOR);
        test.place(x + 17, y + 1, z + 9, DEPOT, UP);
        test.place(x + 17, y + 3, z + 6, DEPOT, UP);
        port(17, 3, 6).insert(new ItemStack(STICK, 1), false);
        test.place(x + 23, y - 1, z + 16, "Rock_Stone", UP);
        put(23, 16, EJECTOR);
    }

    private void setup() {
        extended();
        KineticSource.set(world, x + 4, y - 1, z + 4, 64);
        KineticSource.set(world, x + 4, y - 1, z + 15, -128);
        KineticSource.set(world, x + 16, y, z + 4, 128);
        test.expect(at(4, 4).wholeStack() && at(4, 15).wholeStack(), "new arms move a whole stack by default");
        var blank = saved(at(4, 4));
        test.expect(blank.pickupCount() == 0 && blank.deliveryCount() == 0,
            "an arm placed without marks never claims adjacent containers");
        use(4, 4, mark(3, 0, 4), false);
        use(4, 4, mark(5, 0, 4), true);
        wrench(4, 15, false);
        wrench(4, 4, false);
        wrench(4, 4, false);
        test.expect(port(3, 4, UP).insert(stamped(7), false) == 7 && at(4, 4).batchSize() == 4,
            "a batch of four can be selected before the first lift");
        use(4, 15, new ItemStack(WAND, 1), false);
        use(4, 15, mark(4, 0, 13), false);
        use(4, 15, mark(4, 0, 17), true);
        use(4, 15, mark(2, 0, 15), true);
        var route = saved(at(4, 15));
        test.expect(Integer.bitCount(route.inputs()) == 1 && Integer.bitCount(route.outputs()) == 2
            && (route.inputs() & route.outputs()) == 0, "the wand sets three distinct long reaches on the rotated arm");
        use(4, 15, mark(11, 0, 3), true);
        test.expect(at(4, 15).outputs() == route.outputs(), "an out-of-reach mark cannot change a route");
        for (int i = 0; i < 3; i++) {
            use(4, 15, null, false);
        }
        test.expect(at(4, 15).order() == HandlingUnit.Order.ROUND_ROBIN, "the arm can return to taking turns");
        port(4, 13, UP).insert(new ItemStack(STICK, 4), false);

        for (int rise : new int[]{-32, 32}) {
            use(17, 4, mark(17, rise, 36), false);
            var pad = saved(at(17, 4));
            test.expect(pad.distance() == 32 && pad.rise() == rise, "the full landing range saves at height " + rise);
        }
        use(17, 4, mark(17, 0, 37), false);
        use(17, 4, mark(17, -33, 9), false);
        test.expect(at(17, 4).distance() == 32 && at(17, 4).rise() == 32, "out-of-range marks leave the last landing intact");
        use(17, 4, mark(17, 1, 9), false);
        use(17, 4, null, false);
        test.expect(at(17, 4).distance() == 6 && at(17, 4).rise() == 1, "adjusting range retains the marked landing height");
        use(17, 4, mark(17, 1, 9), false);
        use(17, 4, mark(4, 0, 13), false);
        test.expect(saved(at(17, 4)).launchSize() == 0 && port(17, 4, UP).insert(stamped(7), true) == 7,
            "a new spring takes any load by default");
        wrench(17, 4, false);
        test.expect(at(17, 4).launchSize() == 1, "a wrench can still select individual items");
        wrench(17, 4, false);
        test.expect(at(17, 4).distance() == 5 && at(17, 4).rise() == 1, "a sideways mark leaves the raised landing intact");
        test.expect(port(17, 4, SOUTH) == null && !port(17, 4, EAST).canInsert() && !port(17, 4, DOWN).canInsert()
            && port(4, 4, UP) == null, "the throwing face, axles, underside and claw are closed to insertion");
        var rear = port(17, 4, NORTH);
        test.expect(rear.insert(stamped(5), true) == 4 && at(17, 4).cargo() == null
            && rear.insert(stamped(2), false) == 2 && port(17, 4, UP).insert(stamped(3), false) == 2
            && tagged(rear.extract(1, a -> true, true), 1) && rear.extract(1, a -> false, false) == null, "rear and top fill one measured batch, previews leave it untouched");
    }

    private boolean bound(String id, InteractionType button, Class<?> action) {
        var item = Item.getAssetMap().getAsset(id);
        if (item == null || item.getMaxStack() != 1) {
            return false;
        }
        var root = RootInteraction.getAssetMap().getAsset(item.getInteractions().get(button));
        return root != null && root.toPacket().requireNewClick && root.getInteractionIds().length == 1
            && action.isInstance(Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]));
    }

    private void tools() {
        ListFilterTests.rules(test);
        test.expect(bound(WAND, InteractionType.Primary, RoutingTools.class)
            && bound(WAND, InteractionType.Secondary, RoutingTools.Clear.class), "the wand marks and clears once per click");
        for (String id : List.of(FILTER, ATTRIBUTE)) {
            test.expect(bound(id, InteractionType.Primary, RoutingTools.Sample.class)
                && bound(id, InteractionType.Secondary, RoutingTools.Mode.class), id + " samples and changes modes");
        }
        var card = new ItemStack(FILTER, 1);
        var rule = RoutingTools.sample(world, BlockPos.pack(x + 3, y, z + 4), HandlingFilter.read(card));
        var written = RoutingTools.write(card, rule);
        var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(written, new ExtraInfo()), new ExtraInfo());
        var loaded = HandlingFilter.read(saved);
        test.expect(loaded.accepts(new ItemStack(IRON, 1)) && !loaded.accepts(new ItemStack(STICK, 1))
            && tagged(read(3, 4), 7) && HandlingFilter.read(card).samples().isEmpty(),
            "a saved card recognises the sample type without taking the sample or changing other cards");
        var tag = Parcel.tune(new ItemStack(Parcel.TAG), "{Mill,Farm} ?");
        use(4, 4, tag, false);
        use(11, 4, tag, false);
        var mail = Parcel.seal(List.of(stamped(1)), "Farm 4");
        var depot = Parcel.seal(List.of(stamped(1)), "Farm 40");
        for (int i : new int[]{4, 11}) {
            var installed = at(i, 4).filter();
            test.expect(installed != null && installed.accepts(mail) && !installed.accepts(depot) && !installed.accepts(stamped(1)),
                "install a reusable address pattern on an arm or hatch at " + i);
        }
        var deny = HandlingFilter.read(card).sample(tag).change(true);
        test.expect(deny.accepts(depot) && !deny.accepts(mail) && deny.accepts(stamped(1)),
            "a tag nested inside a deny card rejects only matching packages");
        use(4, 4, saved, false);
        use(11, 4, saved, false);
        var denied = loaded.change(false);
        test.expect(denied.denies() && !denied.accepts(stamped(1)) && denied.accepts(new ItemStack(STICK, 1))
            && at(11, 4).filter().accepts(stamped(1)), "changing the card to deny leaves both installed copies alone");
        var attr = new ItemStack(ATTRIBUTE, 1);
        var stackable = HandlingFilter.read(attr);
        test.expect(stackable.test(HandlingFilter.Trait.FUEL, new ItemStack("Ingredient_Charcoal"))
            && !stackable.test(HandlingFilter.Trait.FUEL, new ItemStack("Ingredient_Bar_Copper")),
            "fuel requires both the native resource and a positive fuel quality");
        test.expect(stackable.accepts(stamped(1)) && !stackable.accepts(card)
            && stackable.change(true).accepts(card) && stackable.change(false).accepts(new ItemStack(DEPOT, 1)),
            "attribute filters distinguish stackable items, non-stackable cards and placeable blocks");
        use(23, 16, RoutingTools.write(attr, stackable), false);
        var pad = port(23, 16, UP);
        test.expect(pad.insert(card, false) == 0 && pad.insert(stamped(1), false) == 1,
            "a reusable attribute card restricts a second pad");
        var tap = port(23, 16, EAST);
        test.expect(tap != null && tap.canExtract() && tagged(tap.extract(1, s -> true, false), 1)
                && pad.extract(1, s -> true, false) == null && pad.insert(stamped(1), false) == 1, "tap a pad from the axle side exactly once");
        test.expect(port(23, 16, DOWN).canExtract(), "a port underneath can draw from a pad too");
    }

    private void hatch() {
        var hatch = port(11, 4, SOUTH);
        test.expect(port(11, 4, NORTH) == null && port(11, 4, UP) == null && hatch.insert(stamped(5), true) == 5
            && read(11, 3) == null, "only the front of the hatch accepts deposits and preview leaves the chest empty");
        var pack = new SimpleItemContainer((short) 3);
        pack.setItemStackForSlot((short) 0, stamped(6));
        pack.setItemStackForSlot((short) 1, new ItemStack(STICK, 3));
        var restore = new ArrayList<ItemStack>();
        wrench(11, 4, false);
        int one = HandlingUse.depositStorage(world, x + 11, y, z + 4, pack, restore);
        test.expect(one == 1 && tagged(pack.getItemStack((short) 0), 5) && tagged(read(11, 3), 1),
            "the hatch's single setting takes exactly one item from a matching slot");
        wrench(11, 4, false);
        int rest = HandlingUse.depositStorage(world, x + 11, y, z + 4, pack, restore);
        test.expect(rest == 5 && restore.isEmpty() && tagged(read(11, 3), 6) && ItemStack.isEmpty(pack.getItemStack((short) 0))
            && pack.getItemStack((short) 1).getQuantity() == 3 && saved(at(11, 4)).delivered() == 6,
            "the hatch sends the remaining matching stack, preserving metadata and rejected items");
    }

    private void lock() {
        test.expect("Open".equals(Blocks.state(world, x + 11, y, z + 4)), "the hatch flap opens on deposit");
        put(11, 5, POWER);
        var stale = port(23, 16, UP);
        put(23, 16, "air");
        test.expect(!stale.canInsert() && stale.insert(new ItemStack(STICK, 1), false) == 0,
            "a removed pad's cached inlet closes");
    }

    private void start() {
        test.expect(port(11, 4, SOUTH).insert(stamped(1), false) == 0 && tagged(read(11, 3), 6),
            "a signal locks the hatch");
        put(11, 5, "air");
        test.expect(tagged(read(3, 4), 7) && at(4, 4).stage() == IDLE && read(5, 4) == null,
            "a powered control wire stops the arm before pickup");
        put(4, 3, "air");
        test.when(() -> at(4, 4).cargo() != null, 32, this::grab);
        var drops = new SimpleItemContainer((short) 4);
        DroppedItems.collect(world, new Vector3d(x + 21, y - 1, z + 14), new Vector3d(x + 26, y + 4, z + 19),
            ContainerPort.of(drops));
        test.expect(tagged(ContainerPort.of(drops).extract(64, a -> IRON.equals(a.getItemId()), true), 1)
            && shown(world, x + 23, y, z + 16).isEmpty(), "breaking a loaded pad drops one real item and removes the display");
    }

    private void grab() {
        var arm = at(4, 4);
        test.expect(tagged(arm.cargo(), 4) && tagged(read(3, 4), 3) && shown(world, x + 4, y, z + 4).size() == 1
            && "West".equals(Blocks.state(world, x + 4, y, z + 4))
            && BlockFrames.of(world).frame(x + 4, y, z + 4) >= 30, "the actual claw reaches the pickup and carries one visible batch");
        var saved = saved(arm);
        test.expect(tagged(saved.cargo(), 4) && saved.filter().accepts(stamped(1)) && saved.contents().size() == 1,
            "saving a moving arm preserves its single load and filter");
        put(4, 3, POWER);
        port(5, 4, UP).insert(new ItemStack(STICK, 1), false);
    }

    private void resume() {
        var arm = at(4, 4);
        test.expect(tagged(arm.cargo(), 4) && arm.stage() == PICKUP && arm.status().contains("Paused"),
            "a signal holds the claw in mid-return without a second extraction");
        put(4, 3, "air");
        var pad = at(17, 4);
        test.expect(tagged(pad.cargo(), 4) && pad.stage() == CHARGING && pad.progress() == 1
            && "Loaded".equals(Blocks.state(world, x + 17, y, z + 4)), "a busy receiver in the arc holds a wound ejector");
        port(17, 3, 6).extract(1, s -> true, false);
        test.place(x + 17, y + 3, z + 6, "air", UP);
        test.when(() -> at(17, 4).stage() == FLIGHT && at(17, 4).progress() >= .18, 30, this::airborne);
    }

    private void airborne() {
        var pad = at(17, 4);
        var p = location(world, x + 17, y, z + 4);
        var saved = saved(pad);
        test.expect(p != null && p.y() > y + 1.5 && p.z() > z + 5 && p.z() < z + 9.5
            && shown(world, x + 17, y, z + 4).size() == 1 && tagged(saved.cargo(), 4)
            && saved.rise() == 1 && saved.distance() == 5, "the saved load follows the visible arc toward the raised target");
        test.expect("Launch".equals(Blocks.state(world, x + 17, y, z + 4))
            && SignalReadings.read(world, x + 17, y, z + 4, SignalReadings.Kind.ITEMS).amount() == 4,
            "the pad fires and its item meter counts the flying batch exactly once");
        test.expect(port(17, 4, UP).extract(1, s -> true, false) == null, "ports cannot recover cargo already in flight");
        landing().insert(new ItemStack(STICK, 1), false);
        put(17, 3, POWER);
        test.later(5, () -> {
            double stopped = pad.progress();
            test.later(5, () -> {
                test.expect(stopped == pad.progress() && pad.stage() == FLIGHT, "the flight pauses without advancing on signal");
                put(17, 3, "air");
            });
        });
    }

    private void releaseArm() {
        test.expect(tagged(read(3, 4), 3) && tagged(at(4, 4).cargo(), 4) && at(4, 4).delivered() == 0,
            "a depot filled during pickup leaves the original stack in the claw");
        port(5, 4, UP).extract(1, a -> STICK.equals(a.getItemId()), false);
        wrench(11, 4, true);
        test.expect(at(11, 4).filter() == null && port(11, 4, SOUTH).insert(new ItemStack(STICK, 1), false) == 1,
            "crouching with the wrench clears only the installed filter");
    }

    private void releasePad() {
        var pad = at(17, 4);
        test.expect(pad.stage() == FLIGHT && pad.progress() == 1 && pad.delivered() == 0 && tagged(pad.cargo(), 4)
            && landing().extract(64, a -> IRON.equals(a.getItemId()), true) == null,
            "a new obstruction at landing holds all four items for another try");
        test.expect(Inspector.inspect(world, x + 17, y, z + 4).stream().anyMatch(s -> s.contains("Landing blocked")),
            "the probe identifies a blocked landing");
        landing().extract(1, a -> STICK.equals(a.getItemId()), false);
    }

    private void finish() {
        checkExtended();
        test.expect(tagged(read(5, 4), 7) && read(3, 4) == null && at(4, 4).cargo() == null
            && at(4, 4).delivered() == 7 && shown(world, x + 4, y, z + 4).isEmpty(),
            "unblocking the arm delivers both batches once, including the short final one");
        var first = read(4, 17);
        var second = read(2, 15);
        test.expect(first != null && second != null && first.getQuantity() == 2 && second.getQuantity() == 2
            && at(4, 15).delivered() == 4 && read(4, 13) == null,
            "a reversed drive and rotated arm alternate two long delivery routes");
        test.expect(tagged(landing().extract(64, a -> true, true), 4) && at(17, 4).cargo() == null
            && at(17, 4).delivered() == 4 && shown(world, x + 17, y, z + 4).isEmpty(),
            "the raised depot receives every item once and the display clears");
    }
}
