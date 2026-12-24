package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticAnimation;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.kinetic.KineticShape;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.logistics.Depot;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.mixing.Basin;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.kinetic.mixing.Burner;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mixing.Mixer;
import com.hytaleinfinite.kinetic.mixing.Mixers;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Mixers, the basins they mix in, and the burners that heat those. The rigs stand in a row on a
 * floor of their own, under the fans' in the same section of the world: each a burner (or a
 * stone) with a basin on it, and a mixer two blocks over the basin, turned by a motor on its top.
 */
final class MixerTests {
    private static final String MIXER = "Kinetic_Mixer";
    private static final String BASIN = "Kinetic_Basin";
    private static final String BURNER = "Kinetic_Burner";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String COG = "Kinetic_Cogwheel";
    private static final String DEPOT = "Kinetic_Depot";
    private static final String STONE = "Rock_Stone";
    private static final String COPPER = "Ingredient_Bar_Copper";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String BRONZE = "Ingredient_Bar_Bronze";
    private static final String CHARCOAL = "Ingredient_Charcoal";
    private static final String FIRE = "Ingredient_Fire_Essence";
    private static final String DIRT = "Soil_Dirt";
    private static final String MUD = "Soil_Mud";
    private static final String WATER = "*Container_Bucket_State_Filled_Water";
    private static final String BUCKET = "Container_Bucket";
    private static final String FLOUR = "Ingredient_Flour";
    private static final String EGG = "Food_Egg";
    private static final String TANKARD = "*Deco_Tankard_State_Filled_Water";
    private static final String DOUGH = "Ingredient_Dough";
    private static final String STICK = "Ingredient_Stick";
    /** How fast the rigs that mix turn. */
    private static final float RPM = 128;

    private final SelfTest test;
    private final World world;
    private final int ox;
    private final int y;
    private final int oz;
    /** Where the rigs' basins and mixers are, up from the floor. */
    private final int by;
    private final int my;
    private final int z;
    // Where each rig is along x.
    private final int hot;
    private final int cold;
    private final int dough;
    private final int mud;
    private final int slow;
    private final int blocked;
    private final int meshed;
    private final int bare;

    MixerTests(SelfTest test, World world, int ox, int y, int oz) {
        this.test = test;
        this.world = world;
        this.ox = ox;
        this.y = y;
        this.oz = oz;
        by = y + 1;
        my = y + 3;
        z = oz + 2;
        hot = ox + 1;
        cold = ox + 5;
        dough = ox + 9;
        mud = ox + 13;
        slow = ox + 17;
        blocked = ox + 21;
        meshed = ox + 25;
        bare = ox + 29;
    }

    /** When each step runs, from the tick {@code from} on. Returns the tick after the last. */
    int schedule(int from) {
        test.step(0, this::clear);
        test.step(from, this::build);
        test.step(from + 2, this::start);
        test.step(from + 6, this::fill);
        int began = from + 6;
        KineticNetworks networks = KineticNetworks.of(world);
        // Mixing takes as long as it takes however slowly the test runs, so what comes of it is waited for.
        test.step(began + 1, () -> test.when(() -> networks.dip(hot, my, z) != KineticNetworks.Dip.UP, 15, () -> {
            checkLowering();
            test.when(() -> networks.dip(hot, my, z) == KineticNetworks.Dip.DOWN, 40, () -> {
                checkDown();
                test.when(() -> count(made(hot), BRONZE) > 0, 150, () -> {
                    checkMixed();
                    test.when(() -> networks.dip(hot, my, z) == KineticNetworks.Dip.UP, 40, this::checkRaised);
                });
            });
        }));
        test.step(began + 20, () -> {
            checkWaiting();
            test.when(() -> count(made(cold), BRONZE) > 0, 200, this::checkFierce);
        });
        test.step(began + 21, () -> test.when(() -> count(made(dough), DOUGH) > 0, 200, this::checkDough));
        test.step(began + 22, () -> test.when(() -> count(depot(), MUD) > 0, 200, () -> {
            checkPoured();
            test.when(() -> count(depot(), BUCKET) > 0, 30, this::checkBucket);
        }));
        return began + 240;
    }

    /** Takes away everything the last run left, the world being kept; and lays a floor. */
    private void clear() {
        for (int x = ox; x <= ox + 31; x++) {
            for (int zz = oz; zz <= oz + 5; zz++) {
                for (int dy = 0; dy <= 6; dy++) {
                    Blocks.place(world, x, y + dy, zz, "air", Direction.UP);
                    Fluids.set(world, x, y + dy, zz, null, 0);
                }
                Blocks.place(world, x, y - 1, zz, STONE, Direction.UP);
            }
        }
    }

    private void build() {
        DroppedItems.collect(world, new Vector3d(ox - 2, y - 4, oz - 2), new Vector3d(ox + 34, y + 10, oz + 8), new Bin());
        checkData();
        checkDips();
        checkBurner();
        checkBasin();

        rig(hot, true);
        rig(cold, true);
        rig(dough, false);
        rig(mud, false);
        // A basin with a spout pours onto a depot a block lower beside it.
        place(mud + 1, y, DEPOT);
        rig(slow, true);
        rig(blocked, true);
        place(blocked, by + 1, STONE);
        // One turned by a cogwheel beside it, which a motor on its top turns.
        place(meshed, y, STONE);
        place(meshed, by, BASIN);
        place(meshed, my, MIXER);
        place(meshed + 1, my, COG);
        test.place(meshed + 1, my + 1, z, MOTOR, Direction.DOWN);
        place(bare, by, BASIN);
        checkPlacement();
        test.log("built the mixers");
    }

    /** A burner, or a stone, with a basin on it, and a mixer over that, turned by a motor on top. */
    private void rig(int x, boolean burner) {
        place(x, y, burner ? BURNER : STONE);
        place(x, by, BASIN);
        place(x, my, MIXER);
        test.place(x, my + 1, z, MOTOR, Direction.DOWN);
    }

    private void start() {
        for (int x : new int[] {hot, cold, dough, mud, blocked}) {
            KineticSource.set(world, x, my + 1, z, RPM);
        }
        KineticSource.set(world, slow, my + 1, z, 16);
        KineticSource.set(world, meshed + 1, my + 1, z, 64);
    }

    // --- what doesn't need the machines -----------------------------------------------------------

    private void checkData() {
        WorkbenchStockTests.mixer(test);
        List<CraftingRecipe> recipes = MachineRecipes.of(MIXER);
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
        test.expect(recipes.size() == 6 && missing.isEmpty(), "a mixer has its 6 recipes, and the game has all they take and make (" + recipes.size() + ") " + missing);
        CraftingRecipe bronze = recipe(recipes, BRONZE);
        CraftingRecipe mud = recipe(recipes, MUD);
        test.expect(bronze != null && MachineRecipes.heat(bronze) == MachineRecipes.Heat.HEATED, "bronze needs heat");
        test.expect(mud != null && MachineRecipes.heat(mud) == MachineRecipes.Heat.NONE, "mud doesn't");

        List<CraftingRecipe> tinkering = CraftingPlugin.getBenchRecipes(BenchType.Crafting, "Workbench", "Workbench_Tinkering");
        for (String made : new String[] {MIXER, BASIN, BURNER, BRONZE}) {
            test.expect(tinkering.stream().anyMatch(r -> r.getPrimaryOutput() != null && made.equals(r.getPrimaryOutput().getItemId())),
                "the Workbench makes a " + made);
        }
        test.expect(SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Mixer", -1) >= 0, "a mixer has its sound");
        test.expect(ParticleSystem.getAssetMap().getAsset("Kinetic_Mixing") != null, "and the bits it throws up");
        for (String fire : new String[] {"Fire_Furnace_On", "Fire_Blue"}) {
            test.expect(ParticleSystem.getAssetMap().getAsset(fire) != null, "the game has the fire a burner burns with: " + fire);
        }

        KineticBlock mixer = KineticBlock.of(BlockType.getAssetMap().getAsset(MIXER));
        if (test.expect(mixer != null, "a mixer is kinetic")) {
            test.expect(mixer.shape() == KineticShape.FACE_COG && mixer.front(RotationTuple.NONE) == Direction.UP,
                "it hangs from what drives it: its axle comes out of its top only, with a gear round it (" + mixer.shape() + ", " + mixer.front(RotationTuple.NONE) + ")");
            test.expect(mixer.overhead() && mixer.dip() == 1f && mixer.teeth() == KineticAnimation.STANDARD_TEETH,
                "it works from above, its head takes a turn to go down, and its gear has the standard teeth (" + mixer.dip() + ")");
        }
    }

    @Nullable
    private static CraftingRecipe recipe(List<CraftingRecipe> recipes, String made) {
        return recipes.stream().filter(r -> r.getPrimaryOutput() != null && made.equals(r.getPrimaryOutput().getItemId())).findFirst().orElse(null);
    }

    /** A head goes down and up wherever the shaft has got to, and the shaft keeps turning evenly through it. */
    private void checkDips() {
        int turn = KineticAnimation.ANIMATION_RPM_FRAMES;
        int span = KineticAnimation.STROKE_SPAN_FRAMES;
        String wrong = null;
        for (float spin = 0; spin < 60; spin += 0.7f) {
            float up = KineticAnimation.dipFrame(spin, KineticNetworks.Dip.UP, 0, false);
            float down = KineticAnimation.dipFrame(spin, KineticNetworks.Dip.DOWN, 0, false);
            float upBack = KineticAnimation.dipFrame(spin, KineticNetworks.Dip.UP, 0, true);
            if (up != spin || down != KineticAnimation.DIP_HOLD_TURNS * turn + spin || upBack != (KineticAnimation.DIP_HOLD_TURNS - 1) * turn + spin) {
                wrong = "held at " + spin + ": " + up + ", " + down + ", " + upBack;
            }
            for (double turns = 0; turns < 1; turns += 0.031) {
                for (KineticNetworks.Dip dip : new KineticNetworks.Dip[] {KineticNetworks.Dip.LOWERING, KineticNetworks.Dip.RAISING}) {
                    int from = dip == KineticNetworks.Dip.LOWERING ? KineticAnimation.DIP_DOWN_FROM : KineticAnimation.DIP_UP_FROM;
                    float frame = KineticAnimation.dipFrame(spin, dip, turns, false);
                    float into = frame - from;
                    int stretch = (int) Math.floor((into + 0.51f) / span);
                    double shaft = Math.abs(Math.IEEEremainder(stretch + (into - stretch * span) - spin, turn));
                    double off = Math.abs((into - stretch * span) - turns * turn);
                    if (frame < from - 0.51 || frame >= from + turn * span || shaft > 0.01 || off > 0.51) {
                        wrong = dip + " at " + spin + " of its turn and " + turns + " of the way: " + frame;
                    }
                }
            }
        }
        test.expect(wrong == null, "a head's moves show its shaft where that's got to, and the head within half a frame (" + wrong + ")");
    }

    /** What a burner takes, and how long it burns. */
    private void checkBurner() {
        Burner burner = new Burner();
        ItemStack charcoal = new ItemStack(CHARCOAL, 1);
        ItemStack fire = new ItemStack(FIRE, 1);
        test.expect(burner.heat() == Burner.Heat.COLD && !burner.feed(new ItemStack(STONE, 1), false), "a burner starts out cold, and stone doesn't burn in it");
        test.expect(burner.feed(charcoal, false) && burner.heat() == Burner.Heat.LIT && burner.left() == 60,
            "charcoal, of fuel quality 6, burns in it for a minute (" + burner.left() + ")");
        test.expect(burner.feed(charcoal, false) && burner.left() == 120, "more tops it up (" + burner.left() + ")");
        for (int i = 0; i < 8; i++) {
            burner.feed(charcoal, false);
        }
        test.expect(burner.left() == 500 && !burner.feed(charcoal, true), "as far as 500 seconds, and no more (" + burner.left() + ")");
        burner.burn(494);
        test.expect(burner.heat() == Burner.Heat.FADING, "it burns low at the end (" + burner.heat() + ")");
        test.expect(burner.feed(fire, false) && burner.heat() == Burner.Heat.HOT && burner.left() == 160,
            "fire essence makes it burn fiercely, for 160 seconds (" + burner.left() + ")");
        test.expect(!burner.feed(charcoal, true), "fuel doesn't go in while it does");
        test.expect(!burner.feed(fire, true), "nor more fire essence while much is left of the last");
        burner.burn(140);
        test.expect(burner.feed(fire, false) && burner.left() == 180, "but it does once little's left (" + burner.left() + ")");
        burner.burn(180);
        test.expect(burner.heat() == Burner.Heat.LIT && burner.left() == 250, "then it burns on as usual, for a while (" + burner.heat() + ", " + burner.left() + ")");
        burner.burn(250);
        test.expect(burner.heat() == Burner.Heat.COLD, "and then it's out (" + burner.heat() + ")");
        test.expect(Burner.Heat.HOT.forRecipes().suffices(MachineRecipes.Heat.HEATED) && !Burner.Heat.LIT.forRecipes().suffices(MachineRecipes.Heat.SUPERHEATED)
                && Burner.Heat.FADING.forRecipes() == MachineRecipes.Heat.HEATED && Burner.Heat.COLD.forRecipes() == MachineRecipes.Heat.NONE,
            "burning fiercely heats as much as burning does, and more; burning low, as much; out, not at all");
    }

    /** What a basin holds, and that it outlives its chunk being saved and loaded. */
    private void checkBasin() {
        Basin basin = new Basin();
        test.expect(basin.insert(new ItemStack(COPPER, 10), false) == 10 && basin.insert(new ItemStack(COPPER, 5), false) == 5
                && count(basin.inputs(), COPPER) == 15 && basin.inputs().stream().filter(s -> !ItemStack.isEmpty(s)).count() == 1,
            "a basin keeps one stack of each kind of thing " + basin.inputs());
        int kinds = 1;
        for (String item : new String[] {IRON, STICK, FLOUR, DIRT, STONE, CHARCOAL, "Ingredient_Salt", "Rock_Salt"}) {
            kinds += basin.insert(new ItemStack(item, 2), false) == 2 ? 1 : 0;
        }
        test.expect(kinds == 9 && basin.insert(new ItemStack("Plant_Crop_Wheat_Item", 1), true) == 0, "nine kinds, and no more (" + kinds + ")");
        Basin loaded = Basin.CODEC.decode(Basin.CODEC.encode(basin, new ExtraInfo()), new ExtraInfo());
        test.expect(loaded != null && count(loaded.contents(), COPPER) == 15 && count(loaded.contents(), "Rock_Salt") == 2,
            "a basin saved and loaded keeps all it holds");
        test.expect(count(((Basin) basin.clone()).contents(), COPPER) == 15, "and so does a copy of it");

        List<CraftingRecipe> recipes = MachineRecipes.of(MIXER);
        CraftingRecipe bronze = recipe(recipes, BRONZE);
        if (bronze != null) {
            List<MaterialQuantity> needs = MachineRecipes.ingredients(bronze);
            int[] taken = MachineRecipes.take(needs, List.of(new ItemStack(IRON, 3), ItemStack.EMPTY, new ItemStack(COPPER, 2)));
            test.expect(taken != null && taken[0] == 1 && taken[1] == 0 && taken[2] == 1, "a mix takes one of each thing it needs");
            test.expect(MachineRecipes.take(needs, List.of(new ItemStack(IRON, 3))) == null, "and can't be made without them all");
        }
    }

    /** Where a mixer goes: one block over a basin's top, to work in it. */
    private void checkPlacement() {
        Vector3i on = new Vector3i(bare, by + 1, z);
        KineticPlacement.Placement placed = decide(on, false);
        test.expect(placed.refusal() == null && new Vector3i(bare, by + 2, z).equals(placed.target()),
            "a mixer put on a basin goes a block higher, to work in it (" + placed + ")");
        placed = decide(on, true);
        test.expect(placed.refusal() == null && placed.target() == null, "but not if the player's crouching (" + placed + ")");
    }

    private KineticPlacement.Placement decide(Vector3i target, boolean crouching) {
        return KineticPlacement.decide(world, Objects.requireNonNull(BlockType.getAssetMap().getAsset(MIXER)), target, RotationTuple.NONE,
            new Vector3d(target.x + 0.5, target.y + 2, target.z + 3), new Vector3d(0, -0.6, -0.8), crouching);
    }

    // --- the machines -------------------------------------------------------------------------

    private void fill() {
        KineticNetworks networks = KineticNetworks.of(world);
        test.expect(Math.abs(networks.speed(hot, my, z)) == RPM, "a motor on its top turns a mixer (" + networks.speed(hot, my, z) + ")");
        test.expect(networks.speed(meshed, my, z) == -networks.speed(meshed + 1, my, z) && networks.speed(meshed, my, z) != 0,
            "and so does a cogwheel beside it, meshed with its gear, the other way (" + networks.speed(meshed, my, z) + ")");
        KineticNetworks.Node node = networks.node(hot, my, z);
        test.expect(node != null && Math.abs(node.network().stress() - 4 * RPM) < 0.1, "it takes 4 SU per RPM to turn (" + (node == null ? "none" : node.network().stress()) + ")");
        test.expect(networks.dip(hot, my, z) == KineticNetworks.Dip.UP && networks.depth(hot, my, z) == 0, "its head is up, with nothing to mix");
        test.expect(lines(hot, my, z).contains("Nothing to mix"), "and the probe says so " + lines(hot, my, z));
        test.expect(Basins.POSTS.equals(Blocks.state(world, hot, by, z)), "posts go up from a basin to the mixer over it (" + Blocks.state(world, hot, by, z) + ")");
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, blocked, by, z)) && Blocks.DEFAULT_STATE.equals(Blocks.state(world, bare, by, z)),
            "but not to one with something between them, nor with none");
        test.expect((Basins.POSTS + "_" + Basins.SPOUT + "East").equals(Blocks.state(world, mud, by, z)),
            "a basin with a depot a block lower beside it has a spout that way (" + Blocks.state(world, mud, by, z) + ")");
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, hot, y, z)) && Burners.heat(world, hot, y, z) == Burner.Heat.COLD,
            "a burner starts out cold");

        heatSignal(hot, 0);
        var testFuel = Burners.at(world, hot, y, z);
        if (test.expect(testFuel != null && testFuel.feed(new ItemStack(CHARCOAL), false), "light a short test fire")) {
            testFuel.burn(testFuel.left() - 1);
            heatSignal(hot, 1);
            testFuel.burn(1);
        }

        // Fed by hand, one thing at a time.
        test.expect(Burners.use(world, hot, y, z, new ItemStack(CHARCOAL, 5)) == 1 && Burners.heat(world, hot, y, z) == Burner.Heat.LIT,
            "a burner takes one piece of charcoal at a time, and burns");
        heatSignal(hot, 2);
        test.expect(Burners.use(world, hot, y, z, new ItemStack(STICK, 1)) == 1, "and a stick, to burn longer");
        test.expect(Burners.use(world, hot, y, z, new ItemStack(STONE, 1)) == 0, "but not stone");
        Burners.use(world, slow, y, z, new ItemStack(CHARCOAL, 1));
        Burners.use(world, blocked, y, z, new ItemStack(CHARCOAL, 1));
        test.expect(lines(hot, y, z).stream().anyMatch(s -> s.startsWith("Burning: 1:4")), "the probe says how long it burns " + lines(hot, y, z));

        List<ItemStack> taken = new ArrayList<>();
        test.expect(Basins.use(world, hot, by, z, new ItemStack(COPPER, 1), taken) == 1 && Basins.use(world, hot, by, z, new ItemStack(IRON, 1), taken) == 1,
            "what's used on a basin goes in it");
        for (int x : new int[] {cold, slow, blocked}) {
            Basins.use(world, x, by, z, new ItemStack(COPPER, 1), taken);
            Basins.use(world, x, by, z, new ItemStack(IRON, 1), taken);
        }
        Basins.use(world, dough, by, z, new ItemStack(FLOUR, 1), taken);
        Basins.use(world, dough, by, z, new ItemStack(EGG, 2), taken);
        // Hand use pours water. An item inlet supplies the intact tankard for the kitchen recipe.
        test.expect(ItemLookup.find(world, dough, by, z, Direction.UP).insert(new ItemStack(TANKARD, 1), false) == 1,
            "insert the water tankard as a recipe ingredient");
        // Dropped in, as from a chute: what it can't use stays put too.
        ItemLookup.find(world, mud, by, z, Direction.UP).insert(new ItemStack(DIRT, 4), false);
        ItemLookup.find(world, mud, by, z, Direction.UP).insert(new ItemStack(WATER, 1), false);
        test.expect(taken.isEmpty(), "and nothing comes out " + taken);

        // Used with an empty hand, one with nothing over it gives up all it holds.
        Basins.use(world, bare, by, z, new ItemStack(STICK, 3), taken);
        test.expect(Basins.use(world, bare, by, z, null, taken) == 0 && count(taken, STICK) == 3 && contents(bare).isEmpty(), "and an empty hand takes it all " + taken);
    }

    private void checkLowering() {
        KineticNetworks networks = KineticNetworks.of(world);
        test.expect(networks.dip(hot, my, z) == KineticNetworks.Dip.LOWERING, "a mixer lowers its head into the basin when it holds what it mixes (" + networks.dip(hot, my, z) + ")");
        float depth = networks.depth(hot, my, z);
        test.expect(depth >= 0 && depth < 0.6, "and it's on its way down (" + depth + ")");
        test.expect(lines(hot, my, z).stream().anyMatch(s -> s.startsWith("Mixing: ")), "the probe says what it's mixing " + lines(hot, my, z));
        test.expect(count(contents(hot), COPPER) == 1 && count(contents(hot), IRON) == 1, "nothing's mixed yet " + contents(hot));
        test.expect(Basins.shown(world, hot, by, z).stream().filter(Objects::nonNull).count() == 2, "what's in a basin is there to be seen " + Basins.shown(world, hot, by, z));
    }

    private void checkDown() {
        KineticNetworks networks = KineticNetworks.of(world);
        test.expect(networks.depth(hot, my, z) == 1, "its head gets right down into the basin (" + networks.depth(hot, my, z) + ")");
        test.expect(count(contents(hot), COPPER) == 1 && count(made(hot), BRONZE) == 0, "and mixes for a while before anything's made " + contents(hot));
        Mixer mixer = Mixers.at(world, hot, my, z);
        Mixes.Mix bronze = mixer == null ? null : Mixes.of(mixer).stream().filter(m -> BRONZE.equals(m.recipe().getPrimaryOutput().getItemId())).findFirst().orElse(null);
        if (test.expect(bronze != null, "a mixer knows bronze")) {
            float at64 = Mixes.seconds(64, bronze);
            float at256 = Mixes.seconds(256, bronze);
            test.expect(at64 == 2.3f && at256 == 0.8f && Mixes.seconds(16, bronze) > at64, "it mixes in 2.3 s at 64 RPM, 0.8 s at 256, longer when slower (" + at64 + ", " + at256 + ")");
        }
    }

    private void checkMixed() {
        test.expect(count(made(hot), BRONZE) == 2 && count(inputs(hot), COPPER) == 0 && count(inputs(hot), IRON) == 0,
            "heated, a copper and an iron bar make two bronze bars " + contents(hot));
    }

    private void checkRaised() {
        KineticNetworks networks = KineticNetworks.of(world);
        test.expect(networks.dip(hot, my, z) == KineticNetworks.Dip.UP && networks.depth(hot, my, z) == 0, "with nothing left to mix, its head comes up again");
        test.expect(count(made(hot), BRONZE) == 2 && Basins.POSTS.equals(Blocks.state(world, hot, by, z)),
            "and what it made stays in the basin, with nowhere to pour it");
        List<ItemStack> taken = new ArrayList<>();
        Basins.use(world, hot, by, z, null, taken);
        test.expect(count(taken, BRONZE) == 2 && contents(hot).isEmpty(), "an empty hand takes it out " + taken);
    }

    private void checkWaiting() {
        KineticNetworks networks = KineticNetworks.of(world);
        test.expect(networks.dip(cold, my, z) == KineticNetworks.Dip.UP && count(inputs(cold), COPPER) == 1,
            "a mixer over a cold basin doesn't mix what needs heat " + contents(cold));
        test.expect(lines(cold, my, z).contains("The basin needs heating, to mix what's in it"), "and the probe says so " + lines(cold, my, z));
        test.expect(networks.dip(slow, my, z) == KineticNetworks.Dip.UP && lines(slow, my, z).contains("Too slow to mix: it needs 30 RPM"),
            "a mixer turning at 16 RPM is too slow to mix, and the probe says so " + lines(slow, my, z));
        test.expect(networks.dip(blocked, my, z) == KineticNetworks.Dip.UP && lines(blocked, my, z).contains("Blocked: the block under it has to be clear"),
            "one with a block between it and its basin doesn't mix, and the probe says why " + lines(blocked, my, z));
        test.expect(Burners.heat(world, slow, y, z) == Burner.Heat.LIT && Burners.LIT.equals(Blocks.state(world, slow, y, z)),
            "a burning burner shows its fire (" + Blocks.state(world, slow, y, z) + ")");
        test.expect(lines(slow, by, z).contains("Heated from below"), "and the probe says a basin over it is heated " + lines(slow, by, z));

        test.expect(Burners.use(world, cold, y, z, new ItemStack(FIRE, 1)) == 1 && Burners.heat(world, cold, y, z) == Burner.Heat.HOT,
            "fire essence makes a cold burner burn fiercely");
        heatSignal(cold, 3);
    }

    private void heatSignal(int at, int level) {
        var reading = SignalReadings.read(world, at, y, z, SignalReadings.Kind.AUTO);
        test.expect(reading != null && reading.level() == level && reading.amount() == level
            && reading.percent() == Math.round(100.0 * level / 3),
            "burner comparator stage " + level + " and independent heat percentage · " + reading);
    }

    private void checkFierce() {
        test.expect(count(made(cold), BRONZE) == 2, "and heated fiercely, a basin is hot enough for bronze " + contents(cold));
        test.expect(Burners.HOT.equals(Blocks.state(world, cold, y, z)), "a burner burning fiercely shows its blue fire (" + Blocks.state(world, cold, y, z) + ")");
        test.expect(lines(cold, by, z).contains("Heated fiercely from below"), "and the probe says so " + lines(cold, by, z));
    }

    private void checkDough() {
        test.expect(count(made(dough), DOUGH) == 1 && count(made(dough), "Deco_Tankard") == 1 && count(inputs(dough), FLOUR) == 0,
            "a mixer makes the cook's recipes, without heat: flour, two eggs and a tankard of water make dough, and leave the tankard " + contents(dough));
    }

    private void checkPoured() {
        test.expect(count(depot(), MUD) == 4 && count(inputs(mud), DIRT) == 0, "a bucket of water wets four dirt, and the mud pours out of the basin's spout onto the depot " + depot());
        Basin basin = Basins.at(world, mud, by, z);
        test.expect(basin != null && count(basin.contents(), BUCKET) == 1 && lines(mud, by, z).stream().anyMatch(s -> s.startsWith("Pouring out, when there's room: ")),
            "the bucket waits in the basin while there's no room for it there " + lines(mud, by, z));
        List<ItemStack> taken = new ArrayList<>();
        Depots.use(world, mud + 1, y, z, null, taken);
        test.expect(count(taken, MUD) == 4, "the mud is taken off the depot " + taken);
    }

    private void checkBucket() {
        test.expect(count(depot(), BUCKET) == 1 && contents(mud).isEmpty(), "and then the bucket pours out too " + depot() + " " + contents(mud));
    }

    // --- helpers ------------------------------------------------------------------------------

    private void place(int x, int yy, String id) {
        test.place(x, yy, z, id, Direction.UP);
    }

    private List<String> lines(int x, int yy, int zz) {
        return Inspector.inspect(world, x, yy, zz);
    }

    private List<ItemStack> contents(int x) {
        Basin basin = Basins.at(world, x, by, z);
        List<ItemStack> all = basin == null ? List.of() : new ArrayList<>(basin.contents());
        return all.stream().filter(s -> !ItemStack.isEmpty(s)).toList();
    }

    private List<ItemStack> inputs(int x) {
        Basin basin = Basins.at(world, x, by, z);
        return basin == null ? List.of() : basin.inputs();
    }

    /** What a basin holds of things it isn't to mix: what it made. */
    private List<ItemStack> made(int x) {
        List<String> mixing = inputs(x).stream().filter(s -> !ItemStack.isEmpty(s)).map(ItemStack::getItemId).toList();
        return contents(x).stream().filter(s -> !mixing.contains(s.getItemId())).toList();
    }

    private List<ItemStack> depot() {
        Depot depot = Depots.at(world, mud + 1, y, z);
        return depot == null ? List.of() : depot.contents();
    }

    private static int count(List<ItemStack> stacks, String item) {
        return stacks.stream().filter(s -> !ItemStack.isEmpty(s) && s.getItemId().equals(item)).mapToInt(ItemStack::getQuantity).sum();
    }

    /** Takes what was dropped here last run, and forgets it. */
    private static final class Bin implements ItemPort {
        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            return stack.getQuantity();
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return null;
        }
    }
}
