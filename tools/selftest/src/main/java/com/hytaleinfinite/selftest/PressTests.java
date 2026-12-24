package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.InteractionManager;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.assembly.DeployerInteraction;
import com.hytaleinfinite.kinetic.logistics.Depot;
import com.hytaleinfinite.kinetic.logistics.DepotInteraction;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.machine.MillstoneInteraction;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Presses and the depots they work over. Each rig stands on its own, south of {@link MachineTests}'
 * in the same section of the world.
 */
final class PressTests {
    private static final String PRESS = "Kinetic_Press";
    private static final String DEPOT = "Kinetic_Depot";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String STONE = "Rock_Stone";
    private static final String STICK = "Ingredient_Stick";
    private static final String WHEAT = "Plant_Crop_Wheat_Item";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String COPPER = "Ingredient_Bar_Copper";
    private static final String IRON_PLATE = "Kinetic_Plate_Iron";
    private static final String COPPER_PLATE = "Kinetic_Plate_Copper";
    /** Ticks a stroke takes at 64 RPM. */
    private static final int STROKE = 45;

    private final SelfTest test;
    private final World world;
    private final int ox;
    private final int oy;
    private final int oz;

    // Where each rig is: x and z. Depots stand at oy, and the presses over them two higher.
    private final int[] timed;
    private final int[] line;
    private final int[] floor;
    private final int[] tight;
    private final int[] full;
    private final int[] still;
    private final int[] turned;
    private final int[] used;
    private final int[] bare;
    private final int[] piled;

    private long sends;

    PressTests(SelfTest test, World world, int ox, int oy, int oz) {
        this.test = test;
        this.world = world;
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
        timed = at(1, 1);
        line = at(5, 1);
        floor = at(9, 1);
        tight = at(13, 1);
        full = at(1, 5);
        still = at(5, 5);
        turned = at(9, 5);
        used = at(13, 5);
        bare = at(16, 5);
        piled = at(16, 1);
    }

    private int[] at(int dx, int dz) {
        return new int[] {ox + dx, oz + dz};
    }

    /** When each step runs, from the tick {@code from} on. Returns the tick after the last. */
    int schedule(int from) {
        return schedule(from, from + 6);
    }

    int schedule(int from, int began) {
        test.step(0, this::clear);
        test.step(from, this::build);
        test.step(from + 2, this::speedUp);
        test.step(began, this::fill);
        // Strokes take as long as they take however slowly the test runs, so what comes of them is waited for.
        KineticNetworks networks = KineticNetworks.of(world);
        test.step(began + 1, () -> test.when(() -> networks.stroke(timed[0], oy + 2, timed[1]) > 0.1, 2 * STROKE, () -> {
            checkFalling();
            test.when(() -> is(middle(timed), IRON_PLATE), 2 * STROKE, () -> {
                checkPressed();
                test.when(() -> is(middle(timed), IRON), 2 * STROKE, this::checkAgain);
            });
        }));
        test.step(began + 60, this::checkDropped);
        test.step(began + 61, () -> test.when(() -> inChest(line, COPPER_PLATE) == 4 && lying(floor, COPPER_PLATE) == 3, 3 * STROKE, this::checkLine));
        test.step(began + 104, this::breakThem);
        test.step(began + 110, this::checkBroken);
        test.step(began + 4 * STROKE, () -> test.when(
            () -> total(contents(timed), IRON_PLATE) == 3 && networks.stroke(timed[0], oy + 2, timed[1]) < 0 && inChest(line, STICK) == 5, 3 * STROKE, this::checkDone));
        return began + 7 * STROKE + 5;
    }

    /** Takes away everything the last run left: the world is kept. */
    private void clear() {
        for (int x = ox - 1; x <= ox + 18; x++) {
            for (int y = oy - 4; y <= oy + 4; y++) {
                for (int z = oz - 1; z <= oz + 8; z++) {
                    Blocks.place(world, x, y, z, "air", Direction.UP);
                    Fluids.set(world, x, y, z, null, 0);
                }
            }
        }
    }

    private void build() {
        DroppedItems.collect(world, new Vector3d(ox - 2, oy - 40, oz - 2), new Vector3d(ox + 20, oy + 8, oz + 10), new Count(true));
        checkData();
        checkStrokes();
        checkSaving();
        checkPlacement();

        pressOver(timed, oy + 2);
        // Into a chest of what comes off the depot.
        place(line[0], oy - 3, line[1], STONE);
        place(line[0], oy - 2, line[1], CHEST);
        place(line[0], oy - 1, line[1], "Kinetic_Chute");
        pressOver(line, oy + 2);
        // Over the ground, and right on top of a depot, with no room for its ram.
        place(floor[0], oy, floor[1], STONE);
        place(floor[0], oy + 2, floor[1], PRESS);
        motorBeside(floor, oy + 2);
        place(tight[0], oy, tight[1], DEPOT);
        place(tight[0], oy + 1, tight[1], PRESS);
        motorBeside(tight, oy + 1);
        pressOver(full, oy + 2);
        // One that nothing turns.
        place(still[0], oy, still[1], DEPOT);
        place(still[0], oy + 2, still[1], PRESS);
        // One turned a quarter round, with its shaft north to south.
        place(turned[0], oy, turned[1], DEPOT);
        place(turned[0], oy + 2, turned[1], PRESS, Rotation.Ninety);
        test.place(turned[0], oy + 2, turned[1] + 1, "Kinetic_Shaft", Direction.SOUTH);
        test.place(turned[0], oy + 2, turned[1] + 2, MOTOR, Direction.NORTH);
        place(used[0], oy, used[1], DEPOT);
        place(piled[0], oy, piled[1], DEPOT);
        test.log("built the presses");
    }

    /** A depot, and a press over it with a motor beside that. */
    private void pressOver(int[] rig, int y) {
        place(rig[0], oy, rig[1], DEPOT);
        place(rig[0], y, rig[1], PRESS);
        motorBeside(rig, y);
    }

    private void motorBeside(int[] rig, int y) {
        test.place(rig[0] + 1, y, rig[1], MOTOR, Direction.WEST);
    }

    private void speedUp() {
        KineticSource.set(world, timed[0] + 1, oy + 2, timed[1], 64);
        KineticSource.set(world, line[0] + 1, oy + 2, line[1], 256);
        KineticSource.set(world, floor[0] + 1, oy + 2, floor[1], 256);
        KineticSource.set(world, tight[0] + 1, oy + 1, tight[1], 256);
        KineticSource.set(world, full[0] + 1, oy + 2, full[1], 256);
        KineticSource.set(world, turned[0], oy + 2, turned[1] + 2, -128);
    }

    // --- what doesn't need the machines -----------------------------------------------------------

    private void checkData() {
        List<CraftingRecipe> recipes = MachineRecipes.of(PRESS);
        List<String> missing = new ArrayList<>();
        for (CraftingRecipe recipe : recipes) {
            for (MaterialQuantity[] things : new MaterialQuantity[][] {recipe.getInput(), recipe.getOutputs()}) {
                for (MaterialQuantity thing : things) {
                    if (thing.getItemId() == null || Item.getAssetMap().getAsset(thing.getItemId()) == null) {
                        missing.add(recipe.getId() + ": " + thing.getItemId());
                    }
                }
            }
        }
        long plates = recipes.stream().filter(r -> r.getId().startsWith("Kinetic_Pressing_Plate_")).count();
        long assembly = recipes.stream().filter(r -> r.getId().startsWith("Kinetic_Assembly_")).count();
        test.expect(plates == 4 && assembly == 7 && recipes.stream().anyMatch(r -> r.getId().equals("Kinetic_Assembly_Train_Casing_03"))
            && missing.isEmpty(),
            "the four plate recipes and seven assembly steps have all their items " + missing);

        List<CraftingRecipe> tinkering = CraftingPlugin.getBenchRecipes(BenchType.Crafting, "Workbench", "Workbench_Tinkering");
        for (String made : new String[] {"Chute", "Dynamo", "Large_Cogwheel"}) {
            List<CraftingRecipe> ways = tinkering.stream().filter(r -> r.getPrimaryOutput() != null && ("Kinetic_" + made).equals(r.getPrimaryOutput().getItemId())).toList();
            boolean fromPlates = ways.stream().anyMatch(r -> r.getId().equals("Kinetic_Crafting_" + made + "_Plates"));
            test.expect(ways.size() == 2 && fromPlates, "the Workbench makes a " + made + " two ways, one of them from plates "
                + ways.stream().map(CraftingRecipe::getId).toList());
        }
        for (String made : new String[] {PRESS, DEPOT}) {
            test.expect(tinkering.stream().anyMatch(r -> r.getPrimaryOutput() != null && made.equals(r.getPrimaryOutput().getItemId())), "and a " + made);
        }
        test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Press", -1) >= 0, "a press has its sound");
        test.expect(ParticleSystem.getAssetMap().getAsset("Kinetic_Press") != null, "and its sparks");

        KineticBlock press = KineticBlock.of(BlockType.getAssetMap().getAsset(PRESS));
        if (test.expect(press != null, "a press is kinetic")) {
            test.expect(press.overhead() && press.stroke() == 1.6f, "it works from above, and a stroke takes 1.6 turns (" + press.stroke() + ")");
            test.expect(press.front(RotationTuple.NONE) == Direction.EAST && press.front(yaw(Rotation.Ninety)).axis() == 2,
                "its shaft runs east to west, or turned a quarter round, north to south (" + press.front(yaw(Rotation.Ninety)) + ")");
        }
    }

    /** A stroke can begin wherever the shaft has got to, and it keeps turning evenly through it. */
    private void checkStrokes() {
        int from = KineticAnimation.STROKE_IDLE_TURNS * KineticAnimation.ANIMATION_RPM_FRAMES;
        int to = from + KineticAnimation.ANIMATION_RPM_FRAMES * KineticAnimation.STROKE_SPAN_FRAMES;
        String wrong = null;
        for (float spin = 0; spin < 60; spin += 0.7f) {
            for (double turns = 0; turns < 1.6; turns += 0.031) {
                float frame = KineticAnimation.strokeFrame(spin, turns);
                double turned = Math.abs(Math.IEEEremainder(frame - spin, KineticAnimation.ANIMATION_RPM_FRAMES));
                double into = (frame - from) % KineticAnimation.STROKE_SPAN_FRAMES;
                double off = Math.abs(Math.IEEEremainder(into - turns * 60, KineticAnimation.STROKE_SPAN_FRAMES));
                // Half a frame before its stretch is the end of the one before: the arm's at rest there too.
                if (frame < from - 0.51 || frame >= to || turned > 0.01 || off > 0.51) {
                    wrong = "at " + spin + " of its turn and " + turns + " into its stroke: " + frame;
                }
            }
        }
        test.expect(wrong == null, "a stroke shows its shaft where that has got to, and its arm within half a frame (" + wrong + ")");
    }

    /** What's on a depot outlives its chunk being saved and loaded again. */
    private void checkSaving() {
        Depot depot = new Depot();
        test.expect(depot.port(null).insert(new ItemStack(IRON, 12), false) == 12 && depot.port(null).insert(new ItemStack(STICK, 1), false) == 0,
            "a depot holds a stack of one thing, and nothing besides");
        test.expect(depot.make(1, List.of(new ItemStack(IRON_PLATE, 1)), false) && depot.held() != null && depot.held().getQuantity() == 11,
            "what's made on it is kept apart from it");
        Depot loaded = Depot.CODEC.decode(Depot.CODEC.encode(depot, new ExtraInfo()), new ExtraInfo());
        test.expect(loaded != null && total(loaded.contents(), IRON) == 11 && total(loaded.contents(), IRON_PLATE) == 1, "a depot saved and loaded keeps all that's on it");
        test.expect(total(((Depot) depot.clone()).contents(), IRON) == 11, "and so does a copy of it");
        test.expect(!depot.make(12, List.of(new ItemStack(IRON_PLATE, 1)), false) && depot.held().getQuantity() == 11, "more than there is can't be pressed");

        ItemStack plate = depot.port(Direction.DOWN).extract(64, s -> true, true);
        ItemStack bars = depot.port(Direction.DOWN).extract(64, s -> s.getItemId().equals(IRON), true);
        test.expect(plate != null && plate.getItemId().equals(IRON_PLATE) && bars != null, "what's made comes off it first, and then what's on it");
        depot.claim(false);
        test.expect(depot.port(Direction.DOWN).extract(64, s -> s.getItemId().equals(IRON), true) == null
                && depot.port(Direction.DOWN).extract(64, s -> true, true) != null,
            "but while a machine has something to do with that, only what's made does");
    }

    /** Where a press goes: one block over a depot's top, lined up with the shaft beside it. */
    private void checkPlacement() {
        int x = bare[0];
        int z = bare[1];
        place(x, oy, z, DEPOT);
        Vector3i on = new Vector3i(x, oy + 1, z);
        KineticPlacement.Placement placed = decide(on, RotationTuple.NONE, false);
        test.expect(placed.refusal() == null && new Vector3i(x, oy + 2, z).equals(placed.target()), "a press put on a depot goes a block higher, to work over it (" + placed + ")");
        placed = decide(on, RotationTuple.NONE, true);
        test.expect(placed.refusal() == null && placed.target() == null, "but not if the player's crouching (" + placed + ")");
        place(x, oy + 2, z, STONE);
        placed = decide(on, RotationTuple.NONE, false);
        test.expect(KineticPlacement.NO_ROOM_ABOVE.equals(placed.refusal()), "nor does it go anywhere when something's in the way there (" + placed + ")");
        place(x, oy + 2, z, "air");

        test.place(x, oy + 2, z + 1, "Kinetic_Shaft", Direction.SOUTH);
        placed = decide(on, RotationTuple.NONE, false);
        KineticBlock press = KineticBlock.of(BlockType.getAssetMap().getAsset(PRESS));
        Direction front = placed.rotation() == null || press == null ? null : press.front(placed.rotation());
        test.expect(placed.refusal() == null && front != null && front.axis() == 2, "it turns to line up with a shaft that ends beside it (" + front + ")");
        placed = decide(on, yaw(Rotation.Ninety), false);
        test.expect(placed.refusal() == null && placed.rotation() == null, "and stays as it's put if it does already (" + placed + ")");
        placed = decide(on, RotationTuple.NONE, true);
        test.expect(placed.refusal() == null && placed.rotation() == null, "or if the player's crouching (" + placed + ")");
        place(x, oy + 2, z + 1, "air");
        placed = decide(new Vector3i(x + 1, oy, z), RotationTuple.NONE, false);
        test.expect(placed.refusal() == null && placed.target() == null && placed.rotation() == null, "beside a depot it goes where it's put (" + placed + ")");
    }

    private KineticPlacement.Placement decide(Vector3i target, RotationTuple rotation, boolean crouching) {
        return KineticPlacement.decide(world, Objects.requireNonNull(BlockType.getAssetMap().getAsset(PRESS)), target, rotation,
            new Vector3d(target.x + 0.5, target.y + 2, target.z + 3), new Vector3d(0, -0.6, -0.8), crouching);
    }

    // --- the machines -------------------------------------------------------------------------

    private void fill() {
        KineticNetworks networks = KineticNetworks.of(world);
        test.expect(Math.abs(networks.speed(timed[0], oy + 2, timed[1])) == 64, "a motor at the end of its shaft turns a press (" + networks.speed(timed[0], oy + 2, timed[1]) + ")");
        test.expect(Math.abs(networks.speed(turned[0], oy + 2, turned[1])) == 128, "and one that's turned round, through a shaft (" + networks.speed(turned[0], oy + 2, turned[1]) + ")");
        KineticNetworks.Node node = networks.node(timed[0], oy + 2, timed[1]);
        test.expect(node != null && Math.abs(node.network().stress() - 8 * 64) < 0.1, "it takes 8 SU per RPM to turn (" + (node == null ? "none" : node.network().stress()) + ")");
        test.expect(networks.stroke(timed[0], oy + 2, timed[1]) < 0, "it doesn't strike with nothing under it to press");
        test.expect(posts(timed) && posts(line) && posts(still) && posts(turned), "posts go up from a depot to the press over it");
        test.expect(!posts(tight) && !posts(used), "but not to one that's too close, nor with none");

        sends = networks.angleSendCount();
        insert(timed, IRON, 3);
        insert(line, COPPER, 4);
        insert(tight, IRON, 2);
        insert(still, IRON, 2);
        insert(turned, IRON, 1);
        insert(full, IRON, 5);
        Depot depot = Depots.at(world, full[0], oy, full[1]);
        if (test.expect(depot != null, "the depot is there")) {
            int made = 0;
            for (String junk : new String[] {STICK, WHEAT, "Ingredient_Flour", "Ingredient_Salt", "Rock_Salt"}) {
                made += depot.make(1, List.of(new ItemStack(junk, 1)), false) ? 1 : 0;
            }
            test.expect(made == 4 && depot.held() != null && depot.held().getQuantity() == 1, "there's room on a depot for four kinds of things made on it (" + made + ")");
        }
        insert(piled, IRON, 8);
        for (int i = 0; i < 2; i++) {
            Depots.at(world, piled[0], oy, piled[1]).make(1, List.of(new ItemStack(IRON_PLATE, 1)), false);
        }
        DroppedItems.drop(world, floor[0] + 0.5, oy + 1.2, floor[1] + 0.5, new ItemStack(COPPER, 3));
        DroppedItems.drop(world, floor[0] + 0.2, oy + 1.2, floor[1] + 0.5, new ItemStack(STICK, 1));
        DroppedItems.drop(world, bare[0] + 0.5, oy + 1.1, bare[1] + 0.5, new ItemStack(WHEAT, 4));

        // Used by hand.
        List<ItemStack> taken = new ArrayList<>();
        int x = used[0];
        int z = used[1];
        test.expect(Depots.use(world, x, oy, z, new ItemStack(IRON, 5), taken) == 5 && taken.isEmpty(), "what's used on a depot goes on it");
        test.expect(Depots.use(world, x, oy, z, new ItemStack(STICK, 2), taken) == 2 && total(taken, IRON) == 5, "something else goes there instead of it " + taken);
        taken.clear();
        test.expect(Depots.use(world, x, oy, z, null, taken) == 0 && total(taken, STICK) == 2 && contents(used).isEmpty(), "and an empty hand takes it all " + taken);
        taken.clear();
        test.expect(Depots.use(world, x, oy, z, null, taken) == 0 && taken.isEmpty(), "until there's nothing to take");
        Depots.use(world, x, oy, z, new ItemStack(IRON, 20), taken);
    }

    private void checkFalling() {
        KineticNetworks networks = KineticNetworks.of(world);
        float stroke = networks.stroke(timed[0], oy + 2, timed[1]);
        test.expect(stroke > 0.05 && stroke < 0.45, "a press starts its stroke when there's something to press (" + stroke + ")");
        test.expect(networks.angleSendCount() > sends, "and players' games are sent it");
        test.expect(total(contents(timed), IRON) == 3 && total(contents(timed), IRON_PLATE) == 0, "its ram's still on its way down " + contents(timed));
        test.expect(is(middle(timed), IRON), "and the bar's there to be seen (" + middle(timed) + ")");
        List<ItemStack> seen = Depots.shown(world, timed[0], oy, timed[1]);
        test.expect(seen.stream().filter(Objects::nonNull).count() == 1, "just one, however many there are, under a press (" + seen + ")");
        test.expect(Depots.shown(world, used[0], oy, used[1]).stream().filter(s -> is(s, IRON)).count() == 3,
            "where a depot with nothing over it shows twenty in a pile of three");
        checkStill(used, 3);
        checkPile(piled, 2, "two things made on a depot are both there to be seen");
        for (int i = 0; i < 2; i++) {
            Depots.at(world, piled[0], oy, piled[1]).make(1, List.of(new ItemStack(IRON_PLATE, 1)), false);
        }

        test.expect(networks.stroke(tight[0], oy + 1, tight[1]) < 0 && lines(tight[0], oy + 1, tight[1]).contains("Blocked: the block under it has to be clear"),
            "a press right on top of a depot doesn't strike, and the probe says why " + lines(tight[0], oy + 1, tight[1]));
        test.expect(networks.stroke(full[0], oy + 2, full[1]) < 0 && lines(full[0], oy + 2, full[1]).stream().anyMatch(s -> s.startsWith("No room on the depot")),
            "nor does one with no room for what it would make " + lines(full[0], oy + 2, full[1]));
        test.expect(networks.stroke(still[0], oy + 2, still[1]) < 0 && lines(still[0], oy + 2, still[1]).stream().anyMatch(s -> s.startsWith("To press: 2 ")),
            "nor one that nothing turns " + lines(still[0], oy + 2, still[1]));
        test.expect(lines(timed[0], oy + 2, timed[1]).stream().anyMatch(s -> s.startsWith("Pressing: 3 ")), "the probe says what one's pressing " + lines(timed[0], oy + 2, timed[1]));
    }

    /** Expects so many plates to be seen on a depot: one where it was made, the rest in a pile to the south. */
    private void checkPile(int[] rig, int count, String what) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        int made = 0;
        List<Double> heights = new ArrayList<>();
        List<Float> turns = new ArrayList<>();
        for (Ref<EntityStore> ref : stills(rig)) {
            ItemStack stack = store.getComponent(ref, ItemComponent.getComponentType()).getItemStack();
            TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
            Vector3d at = transform.getPosition();
            if (!is(stack, IRON_PLATE)) {
                test.fail(stack + " among the plates");
            } else if (Math.abs(at.z - rig[1] - 0.5) < 0.1) {
                made++;
            } else if (Math.abs(at.z - rig[1] - 0.5 - 10 / 32.0) < 0.05 && Math.abs(at.x - rig[0] - 0.5) < 0.05) {
                heights.add(at.y);
                turns.add(transform.getRotation().y());
            }
        }
        test.expect(made == 1 && heights.size() == count - 1 && heights.stream().distinct().count() == count - 1 && turns.stream().distinct().count() == count - 1,
            what + " (" + made + ", " + heights + ", " + turns + ")");
    }

    private void checkPressed() {
        checkPile(piled, 4, "four of them too, the three that are done with staggered in a pile");
        for (int i = 0; i < 3; i++) {
            Depots.at(world, piled[0], oy, piled[1]).make(1, List.of(new ItemStack(IRON_PLATE, 1)), false);
        }
        float stroke = KineticNetworks.of(world).stroke(timed[0], oy + 2, timed[1]);
        test.expect(stroke >= 0.5 && total(contents(timed), IRON) == 2 && total(contents(timed), IRON_PLATE) == 1,
            "halfway through its stroke, the press has made a plate (" + stroke + ") " + contents(timed));
        test.expect(is(middle(timed), IRON_PLATE), "which lies where it was pressed (" + middle(timed) + ")");
        test.expect(total(contents(turned), IRON_PLATE) == 1 && total(contents(turned), IRON) == 0, "the press that's turned round has made its own " + contents(turned));
    }

    private void checkAgain() {
        checkPile(piled, 4, "but no more than that");
        test.expect(is(middle(timed), IRON), "as its next stroke begins, the next bar's there (" + middle(timed) + ")");
        test.expect(Depots.shown(world, timed[0], oy, timed[1]).stream().anyMatch(s -> is(s, IRON_PLATE)), "and the plate has been put aside");
    }

    private void checkDropped() {
        test.expect(total(contents(bare), WHEAT) == 4, "wheat dropped on a depot lies on it " + contents(bare));
        ItemStack bars = chest(line) == null ? null : new ItemStack(COPPER, 1);
        test.expect(bars != null && inChest(line, COPPER) == 0, "a chute under a depot takes no bars while there's a press to press them");
    }

    private void checkLine() {
        test.expect(inChest(line, COPPER_PLATE) == 4 && inChest(line, COPPER) == 0 && contents(line).isEmpty(),
            "but carries off the plates it makes (" + inChest(line, COPPER_PLATE) + ") " + contents(line));
        test.expect(middle(line) == null, "which leaves nothing on the depot to be seen (" + middle(line) + ")");
        int plates = lying(floor, COPPER_PLATE);
        test.expect(plates == 3 && lying(floor, COPPER) == 0, "a press over the ground presses the bars that lie there (" + plates + " plates, " + lying(floor, COPPER) + " bars)");
        test.expect(lying(floor, STICK) == 1, "and leaves what it can't press (" + lying(floor, STICK) + ")");
        test.expect(total(contents(tight), IRON) == 2 && total(contents(still), IRON) == 2, "the presses that couldn't strike have pressed nothing");
        insert(line, STICK, 5);
    }

    private void breakThem() {
        place(bare[0], oy, bare[1], "air");
        place(used[0], oy, used[1], "air");
        place(still[0], oy + 2, still[1], "air");
    }

    private void checkBroken() {
        test.expect(lying(bare, WHEAT) == 4 && lying(used, IRON) == 20, "a broken depot drops what was on it (" + lying(bare, WHEAT) + " wheat, " + lying(used, IRON) + " iron)");
        test.expect(stills(used).isEmpty() && stills(bare).isEmpty(), "and what was shown on it is gone");
        test.expect(!posts(still), "a depot's posts come down with the press over it");
    }

    private void checkDone() {
        test.expect(total(contents(timed), IRON_PLATE) == 3 && total(contents(timed), IRON) == 0, "three bars are three plates, three strokes later " + contents(timed));
        test.expect(KineticNetworks.of(world).stroke(timed[0], oy + 2, timed[1]) < 0, "and the press is at rest again");
        test.expect(test.animationRate(timed[0], oy + 2, timed[1]) > 1, "though its shaft turns on");
        test.expect(inChest(line, STICK) == 5, "a chute takes whatever a press can't use (" + inChest(line, STICK) + ")");
    }

    // --- by hand ------------------------------------------------------------------------------

    /** Have the same player try a depot, a millstone and a Deployer in sequence. */
    void use(PretendPlayer player, int x, int y, int z, Runnable then) {
        Ref<EntityStore> entity = player.ref().getReference();
        Store<EntityStore> store = entity.getStore();
        InventoryComponent.Hotbar hotbar = store.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
        ItemContainer hand = hotbar.getInventory();
        ItemContainer storage = store.getComponent(entity, InventoryComponent.Storage.getComponentType()).getInventory();
        hotbar.setActiveSlot((byte) 0, entity, store);
        hand.clear();
        storage.clear();
        place(x, y, z, DEPOT);
        test.later(5, () -> {
            test.expect(player.stills(x + 0.5, z + 0.5).isEmpty(), "a player sees nothing on an empty depot");
            hand.setItemStackForSlot((short) 0, new ItemStack(IRON, 5));
            test.expect(use(player, new Vector3i(x, y, z), DepotInteraction::use) && hand.isEmpty(), "used with bars in hand, they're put on it (" + hand.getItemStack((short) 0) + ")");
        });
        test.later(12, () -> {
            Map<Double, String> seen = player.stills(x + 0.5, z + 0.5);
            test.expect(seen.size() == 3 && seen.values().stream().allMatch(IRON::equals) && seen.keySet().stream().allMatch(h -> h > y + 0.78 && h < y + 1.05),
                "where they see three of them lie " + seen);
            hand.setItemStackForSlot((short) 0, new ItemStack(STICK, 3));
            test.expect(use(player, new Vector3i(x, y, z), DepotInteraction::use) && carried(hand, storage, IRON) == 5 && carried(hand, storage, STICK) == 0,
                "used with something else, it's put there and they have the bars back (" + carried(hand, storage, IRON) + ")");
        });
        test.later(19, () -> {
            test.expect(Set.copyOf(player.stills(x + 0.5, z + 0.5).values()).equals(Set.of(STICK)), "and see that instead " + player.stills(x + 0.5, z + 0.5));
            hand.clear();
            storage.clear();
            test.expect(use(player, new Vector3i(x, y, z), DepotInteraction::use) && carried(hand, storage, STICK) == 3, "used with an empty hand, it gives them what's there");
            hand.clear();
            storage.clear();
            test.expect(!use(player, new Vector3i(x, y, z), DepotInteraction::use), "until there's nothing");
        });
        test.later(26, () -> {
            test.expect(player.stills(x + 0.5, z + 0.5).isEmpty(), "and they see nothing there any more " + player.stills(x + 0.5, z + 0.5));
            place(x, y, z, "Kinetic_Millstone");
        });
        test.later(30, () -> {
            hand.clear();
            storage.clear();
            hand.setItemStackForSlot((short) 0, new ItemStack(WHEAT, 5));
            test.expect(use(player, new Vector3i(x, y, z), MillstoneInteraction::use) && hand.isEmpty(), "wheat used on a millstone goes in it");
            test.expect(use(player, new Vector3i(x, y, z), MillstoneInteraction::use) && carried(hand, storage, WHEAT) == 5, "and out again, with an empty hand");
            hand.clear();
            storage.clear();
            place(x, y, z, Deployer.BLOCK);
        });
        test.later(34, () -> {
            var at = new Vector3i(x, y, z);
            hand.setItemStackForSlot((short) 0, new ItemStack(IRON, 5));
            test.expect(use(player, at, DeployerInteraction::use) && hand.isEmpty()
                && Deployer.at(world, x, y, z).hand().getQuantity() == 5, "F loads a stack into the Deployer once");
            hand.setItemStackForSlot((short) 0, new ItemStack("Kinetic_Shaft", 1));
            test.expect(!use(player, at, DeployerInteraction::use) && carried(hand, storage, "Kinetic_Shaft") == 1,
                "another ingredient cannot replace the loaded stack");
            hand.clear();
            test.expect(use(player, at, DeployerInteraction::use) && carried(hand, storage, IRON) == 5
                && Deployer.at(world, x, y, z).hand() == null, "empty-hand F returns exactly the loaded stack");
            hand.clear();
            storage.clear();
            test.expect(!use(player, at, DeployerInteraction::use), "a second empty-hand use cannot duplicate it");
            place(x, y, z, "air");
            test.deployerProtection(player, then);
        });
    }

    /** What a block's interaction does. */
    private interface Use {
        boolean use(World world, CommandBuffer<EntityStore> commandBuffer, InteractionContext context, ItemStack held, Vector3i block);
    }

    /** Has a player use a block, as with the key for that. Returns whether anything came of it. */
    private boolean use(PretendPlayer player, Vector3i block, Use use) {
        Ref<EntityStore> entity = player.ref().getReference();
        boolean[] did = new boolean[1];
        entity.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (chunk.getReferenceTo(i).equals(entity)) {
                    InteractionManager manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                    InteractionContext context = InteractionContext.forInteraction(manager, entity, InteractionType.Use, buffer);
                    did[0] = use.use(world, buffer, context, context.getHeldItem(), block);
                }
            }
        });
        return did[0];
    }

    private static int carried(ItemContainer hand, ItemContainer storage, String item) {
        return total(Containers.stacks(hand), item) + total(Containers.stacks(storage), item);
    }

    // --- helpers ------------------------------------------------------------------------------

    private void place(int x, int y, int z, String id) {
        test.place(x, y, z, id, Direction.UP);
    }

    private void place(int x, int y, int z, String id, Rotation yaw) {
        BlockType type = Objects.requireNonNull(BlockType.getAssetMap().getAsset(id));
        BlockOperations.setBlock(world.getChunkStore(), Blocks.sectionRef(world, x, y, z), x, y, z, BlockType.getAssetMap().getIndex(id), type,
            yaw(yaw).index(), FillerBlockUtil.NO_FILLER, 0);
    }

    private static RotationTuple yaw(Rotation yaw) {
        return RotationTuple.of(yaw, Rotation.None, Rotation.None);
    }

    private boolean posts(int[] rig) {
        return Depots.POSTS.equals(Blocks.state(world, rig[0], oy, rig[1]));
    }

    private List<ItemStack> contents(int[] rig) {
        Depot depot = Depots.at(world, rig[0], oy, rig[1]);
        return depot == null ? List.of() : depot.contents();
    }

    /** What's shown in the middle of a depot. */
    @Nullable
    private ItemStack middle(int[] rig) {
        List<ItemStack> seen = Depots.shown(world, rig[0], oy, rig[1]);
        return seen.isEmpty() ? null : seen.getFirst();
    }

    private static boolean is(@Nullable ItemStack stack, String item) {
        return !ItemStack.isEmpty(stack) && stack.getItemId().equals(item);
    }

    private List<String> lines(int x, int y, int z) {
        return Inspector.inspect(world, x, y, z);
    }

    private void insert(int[] rig, String item, int count) {
        ItemPort port = ItemLookup.find(world, rig[0], oy, rig[1], Direction.UP);
        if (port == null || port.insert(new ItemStack(item, count), false) != count) {
            test.fail("no room for " + count + " " + item + " at " + rig[0] + " " + rig[1]);
        }
    }

    /** The items that are only there to be seen, over a depot. */
    private List<Ref<EntityStore>> stills(int[] rig) {
        List<Ref<EntityStore>> found = new ArrayList<>();
        Query<EntityStore> stills = Query.and(ItemComponent.getComponentType(), PreventPickup.getComponentType(), TransformComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(stills, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                Vector3d at = chunk.getComponent(i, TransformComponent.getComponentType()).getPosition();
                if (Math.abs(at.x - rig[0] - 0.5) < 1 && Math.abs(at.z - rig[1] - 0.5) < 1 && Math.abs(at.y - oy) < 20) {
                    found.add(chunk.getReferenceTo(i));
                }
            }
        });
        return found;
    }

    /** They lie still where they're put, and players' games are told of them. */
    private void checkStill(int[] rig, int count) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Ref<EntityStore>> found = stills(rig);
        boolean right = found.size() == count;
        List<String> where = new ArrayList<>();
        for (Ref<EntityStore> ref : found) {
            TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
            ItemComponent item = store.getComponent(ref, ItemComponent.getComponentType());
            if (transform == null || item == null) {
                right = false;
                continue;
            }
            Vector3d at = transform.getPosition();
            boolean told = store.getComponent(ref, NetworkId.getComponentType()) != null;
            right &= told && Math.abs(at.x - rig[0] - 0.5) < 0.05 && Math.abs(at.z - rig[1] - 0.5) < 0.01 && at.y > oy + 0.78 && at.y < oy + 1.05;
            where.add(String.format("%.2f %.2f %.2f%s", at.x - rig[0], at.y - oy, at.z - rig[1], told ? "" : " untold"));
        }
        test.expect(right, "what's shown on a depot lies on its top, where players see it " + where);
    }

    @Nullable
    private ItemContainer chest(int[] rig) {
        ItemContainerBlock chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, rig[0], oy - 2, rig[1]);
        return chest == null ? null : chest.getItemContainer();
    }

    private int inChest(int[] rig, String item) {
        ItemContainer chest = chest(rig);
        if (chest == null) {
            return -1;
        }
        int total = 0;
        for (short slot = 0; slot < chest.getCapacity(); slot++) {
            ItemStack stack = chest.getItemStack(slot);
            total += is(stack, item) ? stack.getQuantity() : 0;
        }
        return total;
    }

    /** How many of an item lie loose round a rig, or under it. */
    private int lying(int[] rig, String item) {
        Count count = new Count(false);
        DroppedItems.collect(world, new Vector3d(rig[0] - 1, oy - 40, rig[1] - 1), new Vector3d(rig[0] + 2, oy + 3, rig[1] + 2), count);
        return total(count.seen, item);
    }

    private static int total(List<ItemStack> stacks, String item) {
        return stacks.stream().filter(s -> s.getItemId().equals(item)).mapToInt(ItemStack::getQuantity).sum();
    }

    /** Sees every stack it's offered; keeps them, or leaves them lying. */
    private static final class Count implements ItemPort {
        private final List<ItemStack> seen = new ArrayList<>();
        private final boolean keep;

        private Count(boolean keep) {
            this.keep = keep;
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            seen.add(stack);
            return keep ? stack.getQuantity() : 0;
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return null;
        }
    }
}
