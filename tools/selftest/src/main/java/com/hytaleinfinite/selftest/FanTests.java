package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.entity.Pushing;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.OpenItems;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.fan.Fans;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.logistics.Depot;
import com.hytaleinfinite.kinetic.logistics.Depots;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Fans: how far their air reaches, what stops it and what it gets past; what it does to dropped
 * items, and to players; and what air blown through water, fire, a lit campfire or lava does to
 * things dropped in it or lying out on a depot or a belt. Two rows of rigs, each a motor driving a
 * fan that blows south down a lane of its own, in a section of the world of their own.
 */
final class FanTests {
    private static final String FAN = "Kinetic_Fan";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String STONE = "Rock_Stone";
    private static final String SLAB = "Rock_Stone_Cobble_Half";
    private static final String DEPOT = "Kinetic_Depot";
    private static final String CAMPFIRE = "Bench_Campfire";
    private static final String BRAZIER = "Furniture_Crude_Brazier";
    private static final String BRAZIER_OUT = "Furniture_Village_Brazier";
    private static final String FIRE_BLOCK = "Deco_Fire";
    private static final String STICK = "Ingredient_Stick";
    private static final String FLOUR = "Ingredient_Flour";
    private static final String DOUGH = "Ingredient_Dough";
    private static final String RED_WOOL = "Cloth_Block_Wool_Red";
    private static final String WHITE_WOOL = "Cloth_Block_Wool_White";
    private static final String ORE = "Ore_Copper";
    private static final String BAR = "Ingredient_Bar_Copper";
    private static final String FISH = "Food_Fish_Raw";
    private static final String GRILLED = "Food_Fish_Grilled";
    private static final String MEAT = "Food_Wildmeat_Raw";
    private static final String COOKED = "Food_Wildmeat_Cooked";
    private static final String CHARCOAL = "Ingredient_Charcoal";
    private static final String WASHING = "Kinetic_Washing";
    /** Thirty-one base recipes, plus produce, minerals and clays. */
    private static final int WASHING_RECIPES = 69;
    /** How long it takes to treat up to sixteen of a thing, in ticks, and a tick more. */
    private static final int TREATED = 226;

    private final SelfTest test;
    private final World world;
    private final int ox;
    private final int y;
    private final int oz;
    /** Where the first row's fans are, in z; the second's. */
    private final int z0;
    private final int z1;
    // The first row's lanes, in x.
    private final int reach;
    private final int blocked;
    private final int overSlab;
    private final int ontoSlab;
    private final int pushed;
    private final int drawn;
    private final int washed;
    private final int onDepot;
    private final int smelted;
    private final int onBelt;
    // The second row's.
    private final int campfire;
    private final int played;
    private final int unlit;
    private final int fire;
    private final int brazier;
    private final int brazierOut;
    private final int fireBlock;
    private final int lavaUnder;
    private final int waterUnder;
    private final int waterLater;

    FanTests(SelfTest test, World world, int ox, int y, int oz) {
        this.test = test;
        this.world = world;
        this.ox = ox;
        this.y = y;
        this.oz = oz;
        z0 = oz + 2;
        z1 = oz + 18;
        reach = ox + 1;
        blocked = ox + 4;
        overSlab = ox + 7;
        ontoSlab = ox + 10;
        pushed = ox + 13;
        drawn = ox + 16;
        washed = ox + 19;
        onDepot = ox + 22;
        smelted = ox + 25;
        onBelt = ox + 28;
        campfire = ox + 1;
        played = ox + 4;
        unlit = ox + 7;
        fire = ox + 10;
        // Not at ox + 16: the air drawn in to the fan there comes from this row.
        brazier = ox + 13;
        brazierOut = ox + 19;
        fireBlock = ox + 22;
        lavaUnder = ox + 25;
        waterUnder = ox + 28;
        waterLater = ox + 31;
    }

    /** When each step runs, from the tick {@code from} on. Returns the tick after the last. */
    int schedule(int from) {
        test.step(0, this::clear);
        test.step(from, this::build);
        test.step(from + 1, this::start);
        test.step(from + 3, this::drop);
        test.step(from + 8, this::checkStreams);
        test.step(from + 60, this::checkCampfire);

        test.step(from + 80, this::checkBlown);
        test.step(from + 120, this::checkUnderway);
        test.step(from + TREATED + 35, () -> {
            test.expect(Depots.shown(world, reach, y + 4, z0 + 2).contains(new ItemStack(COOKED)),
                "unfuelled burner cooks meat on the following depot");
            test.expect(Depots.shown(world, blocked, y + 4, z0 + 2).contains(new ItemStack(BAR)),
                "fuelled burner smelts ore on the following depot");
        });
        test.step(from + 4, () -> {
            test.when(() -> count(washed, z0, DOUGH) == 3, 400, () -> test.expect(count(washed, z0, DOUGH) == 3 && count(washed, z0, FLOUR) == 0,
                "flour blown on by air that's come through water is washed into dough " + dropped(washed, z0)));
            test.when(() -> onDepot(WHITE_WOOL) == 2, 400, () -> test.expect(onDepot(WHITE_WOOL) == 2,
                "wool on a depot in the stream is washed white " + Depots.shown(world, onDepot, y, z0 + 2)));
            test.when(() -> count(smelted, z0, BAR) == 2 && count(smelted, z0, STICK) == 0, 400, () -> {
                test.expect(count(smelted, z0, BAR) == 2 && count(smelted, z0, ORE) == 0, "ore blown on by air that's come through lava is smelted into bars " + dropped(smelted, z0));
                test.expect(count(smelted, z0, STICK) == 0, "and what won't smelt burns away");
            });
            test.when(() -> onBelt(COOKED) == 2, 400, () -> test.expect(onBelt(COOKED) == 2,
                "meat on a still belt under the stream is cooked by air that's come through fire " + onBelt()));
            test.when(() -> count(campfire, z1, GRILLED) == 1, 400, () -> test.expect(count(campfire, z1, GRILLED) == 1,
                "and a fish, by air that's come through a lit campfire " + dropped(campfire, z1)));
            test.when(() -> false, TREATED + 60, () -> test.expect(count(fire, z1, STICK) == 1,
                "air through fire cooks only what can be cooked: a stick stays a stick " + dropped(fire, z1)));
            test.when(() -> count(brazier, z1, COOKED) == 1, 400, () -> test.expect(count(brazier, z1, COOKED) == 1,
                "meat is cooked by air that's come through a burning brazier " + dropped(brazier, z1)));
            test.when(() -> count(lavaUnder, z1, BAR) == 1, 400, () -> test.expect(count(lavaUnder, z1, BAR) == 1 && count(lavaUnder, z1, ORE) == 0,
                "and ore smelted by air blown over lava in a hole under it " + dropped(lavaUnder, z1)));
        });
        return from + TREATED + 70;
    }

    /** Takes away everything the last run left, the world being kept; and lays a floor. */
    private void clear() {
        for (int x = ox; x <= ox + 31; x++) {
            for (int z = oz; z <= oz + 31; z++) {
                for (int dy = 0; dy <= 6; dy++) {
                    Blocks.place(world, x, y + dy, z, "air", Direction.UP);
                    Fluids.set(world, x, y + dy, z, null, 0);
                }
                Blocks.place(world, x, y - 1, z, STONE, Direction.UP);
            }
        }
    }

    private void build() {
        DroppedItems.collect(world, new Vector3d(ox - 2, y - 4, oz - 2), new Vector3d(ox + 34, y + 10, oz + 34), new Bin());
        checkData();
        // The first row, each blowing south: with nothing in its way; a block in its way; a slab in
        // its way, which it blows over; down onto a slab; at full speed, onto a wall; drawing air in.
        for (int x : new int[]{reach, blocked, overSlab}) {
            fan(x, y + 4, z0, Direction.SOUTH);
            test.place(x, y + 4, z0 + 1, x == overSlab ? "Kinetic_Veil_Brazier" : "Kinetic_Burner", Direction.UP);
            if (x != overSlab) test.place(x, y + 4, z0 + 2, DEPOT, Direction.UP);
            test.place(x, y + 4, z0 + 5, STONE, Direction.UP);
        }
        fan(reach, y, z0, Direction.SOUTH);
        fan(blocked, y, z0, Direction.SOUTH);
        test.place(blocked, y, z0 + 3, STONE, Direction.UP);
        fan(overSlab, y, z0, Direction.SOUTH);
        test.place(overSlab, y, z0 + 2, SLAB, Direction.UP);
        fan(ontoSlab, y + 3, z0, Direction.DOWN);
        test.place(ontoSlab, y, z0, SLAB, Direction.UP);
        fan(pushed, y, z0, Direction.SOUTH);
        test.place(pushed, y, z0 + 9, STONE, Direction.UP);
        fan(drawn, y, z0, Direction.SOUTH);
        // Through water onto what's dropped, held at a wall; onto a depot; through lava; and level
        // over a belt, through fire.
        fan(washed, y, z0, Direction.SOUTH);
        test.place(washed, y, z0 + 5, STONE, Direction.UP);
        fan(onDepot, y, z0, Direction.SOUTH);
        test.place(onDepot, y, z0 + 2, DEPOT, Direction.UP);
        fan(smelted, y, z0, Direction.SOUTH);
        test.place(smelted, y, z0 + 5, STONE, Direction.UP);
        fan(onBelt, y + 1, z0, Direction.SOUTH);
        test.place(onBelt, y, z0 + 2, SHAFT, Direction.EAST);
        test.place(onBelt, y, z0 + 6, SHAFT, Direction.EAST);
        BeltBuilder.Plan plan = BeltBuilder.plan(world, new Vector3i(onBelt, y, z0 + 2), new Vector3i(onBelt, y, z0 + 6));
        if (test.expect(plan.refusal() == null, "a belt goes under a fan's stream (" + plan.refusal() + ")")) {
            BeltBuilder.build(world, plan);
        }
        // The second row: through a lit campfire; for a player to stand in; through a campfire
        // that isn't lit; through fire onto what can't be cooked.
        fan(campfire, y, z1, Direction.SOUTH);
        test.place(campfire, y, z1 + 1, CAMPFIRE, Direction.NORTH);
        test.place(campfire, y, z1 + 5, STONE, Direction.UP);
        fan(played, y, z1, Direction.SOUTH);
        fan(unlit, y, z1, Direction.SOUTH);
        test.place(unlit, y, z1 + 1, CAMPFIRE, Direction.NORTH);
        fan(fire, y, z1, Direction.SOUTH);
        test.place(fire, y, z1 + 5, STONE, Direction.UP);
        // Through a burning brazier, onto meat held at a wall; through one that's out; through fire
        // put down as a block; level over lava, and water, in a hole under the air; and over water
        // further out, the air only wet past it.
        fan(brazier, y, z1, Direction.SOUTH);
        test.place(brazier, y, z1 + 1, BRAZIER, Direction.NORTH);
        test.place(brazier, y, z1 + 5, STONE, Direction.UP);
        fan(brazierOut, y, z1, Direction.SOUTH);
        test.place(brazierOut, y, z1 + 1, BRAZIER_OUT, Direction.NORTH);
        test.expect(Blocks.setState(world, brazierOut, y, z1 + 1, "Off"), "a brazier can be put out");
        fan(fireBlock, y, z1, Direction.SOUTH);
        test.place(fireBlock, y, z1 + 1, FIRE_BLOCK, Direction.NORTH);
        test.place(fireBlock, y, z1 + 5, STONE, Direction.UP);
        for (int x : new int[] {lavaUnder, waterUnder}) {
            fan(x, y, z1, Direction.SOUTH);
            Blocks.place(world, x, y - 1, z1 + 1, "air", Direction.UP);
            test.place(x, y, z1 + 5, STONE, Direction.UP);
        }
        fan(waterLater, y, z1, Direction.SOUTH);
        Blocks.place(world, waterLater, y - 1, z1 + 3, "air", Direction.UP);
        test.log("built the fans");
    }

    /** A fan facing a way, and a motor behind it. */
    private void fan(int x, int fy, int z, Direction facing) {
        test.place(x - facing.dx, fy - facing.dy, z - facing.dz, MOTOR, facing);
        test.place(x, fy, z, FAN, facing);
    }

    private void motor(int x, int fy, int z, Direction facing, float rpm) {
        KineticSource.set(world, x - facing.dx, fy - facing.dy, z - facing.dz, rpm);
    }

    /** Sets them going, and only then the water, lava and fire: nothing's changed beside them after. */
    private void start() {
        for (int x : new int[] {reach, blocked, overSlab, washed, onDepot, smelted}) {
            motor(x, y, z0, Direction.SOUTH, 64);
        }
        var furnace = Burners.at(world, blocked, y + 4, z0 + 1);
        test.expect(furnace != null && furnace.feed(new ItemStack("Ingredient_Charcoal"), false),
            "fuel just the second burner in the upper fan lanes");
        for (int x : new int[]{reach, blocked, overSlab}) motor(x, y + 4, z0, Direction.SOUTH, 64);
        motor(ontoSlab, y + 3, z0, Direction.DOWN, 64);
        motor(pushed, y, z0, Direction.SOUTH, 256);
        motor(drawn, y, z0, Direction.SOUTH, -256);
        motor(onBelt, y + 1, z0, Direction.SOUTH, 64);
        for (int x : new int[] {campfire, played, unlit, fire, brazier, brazierOut, fireBlock, lavaUnder, waterUnder, waterLater}) {
            motor(x, y, z1, Direction.SOUTH, 64);
        }
        light(campfire, y, z1 + 1);
        List<ItemStack> taken = new ArrayList<>();
        test.expect(Depots.use(world, reach, y + 4, z0 + 2, new ItemStack(MEAT), taken) == 1
            && Depots.use(world, blocked, y + 4, z0 + 2, new ItemStack(ORE), taken) == 1, "stock both burner tests");
        test.expect(Depots.use(world, onDepot, y, z0 + 2, new ItemStack(RED_WOOL, 2), taken) == 2, "wool goes on the depot");
        test.expect(Belts.use(world, onBelt, y, z0 + 4, new ItemStack(MEAT, 2), taken) == 2, "meat goes on the belt");
        water(washed, y, z0 + 1, "Water_Source");
        water(onDepot, y, z0 + 1, "Water_Source");
        water(smelted, y, z0 + 1, "Lava_Source");
        water(onBelt, y + 1, z0 + 1, "Fire");
        water(fire, y, z1 + 1, "Fire");
        water(lavaUnder, y - 1, z1 + 1, "Lava_Source");
        water(waterUnder, y - 1, z1 + 1, "Water_Source");
        water(waterLater, y - 1, z1 + 3, "Water_Source");
    }

    /** Lights a campfire as a player does: with fuel in it, switched on. */
    private void light(int x, int fy, int z) {
        ProcessingBenchBlock bench = BlockModule.getComponent(ProcessingBenchBlock.getComponentType(), world, x, fy, z);
        BenchBlock block = BlockModule.getComponent(BenchBlock.getComponentType(), world, x, fy, z);
        BlockModule.BlockStateInfo info = BlockModule.getComponent(BlockModule.BlockStateInfo.getComponentType(), world, x, fy, z);
        boolean lit = bench != null && block != null && info != null && bench.getFuelContainer() != null
            && ItemStack.isEmpty(bench.getFuelContainer().addItemStack(new ItemStack(CHARCOAL, 20)).getRemainder())
            && bench.setActive(true, block, info);
        test.expect(lit, "a campfire with charcoal in it can be lit");
    }

    private void water(int x, int wy, int z, String fluid) {
        if (!Fluids.set(world, x, wy, z, fluid, 1)) {
            test.fail("could not set " + fluid + " at " + x + " " + wy + " " + z);
        }
    }

    private void drop() {
        DroppedItems.drop(world, pushed + 0.5, y + 0.2, z0 + 2.5, new ItemStack(STICK, 1));
        DroppedItems.drop(world, drawn + 0.5, y + 0.2, z0 + 10.5, new ItemStack(STICK, 1));
        DroppedItems.drop(world, washed + 0.5, y + 0.2, z0 + 3.5, new ItemStack(FLOUR, 3));
        DroppedItems.drop(world, smelted + 0.5, y + 0.2, z0 + 3.5, new ItemStack(ORE, 2));
        DroppedItems.drop(world, smelted + 0.5, y + 0.2, z0 + 2.5, new ItemStack(STICK, 1));
        DroppedItems.drop(world, campfire + 0.5, y + 0.2, z1 + 3.5, new ItemStack(FISH, 1));
        DroppedItems.drop(world, fire + 0.5, y + 0.2, z1 + 3.5, new ItemStack(STICK, 1));
        DroppedItems.drop(world, brazier + 0.5, y + 0.2, z1 + 3.5, new ItemStack(MEAT, 1));
        DroppedItems.drop(world, lavaUnder + 0.5, y + 0.2, z1 + 3.5, new ItemStack(ORE, 1));

    }

    // --- what doesn't need them to go -----------------------------------------------------------

    private void checkData() {
        test.expect(Item.getAssetMap().getAsset(FAN) != null, "there's a fan");
        List<CraftingRecipe> made = CraftingPlugin.getBenchRecipes(BenchType.Crafting, "Workbench", "Workbench_Tinkering").stream()
            .filter(r -> r.getPrimaryOutput() != null && FAN.equals(r.getPrimaryOutput().getItemId())).toList();
        List<String> takes = new ArrayList<>();
        for (CraftingRecipe recipe : made) {
            for (MaterialQuantity thing : recipe.getInput()) {
                takes.add(thing.getQuantity() + " " + thing.getItemId());
            }
        }
        test.expect(made.size() == 1 && takes.contains("1 " + SHAFT) && takes.contains("2 Kinetic_Plate_Iron") && takes.contains("2 Ingredient_Bar_Iron"),
            "a fan is made at a workbench, of a shaft, iron plates and bars " + takes);
        CraftingRecipe flour = MachineRecipes.find(WASHING, new ItemStack(FLOUR, 1));
        test.expect(MachineRecipes.of(WASHING).size() == WASHING_RECIPES && flour != null && DOUGH.equals(flour.getPrimaryOutput().getItemId()),
            "there are " + WASHING_RECIPES + " washing recipes, one of them flour into dough (" + MachineRecipes.of(WASHING).size() + ")");
        test.expect(MachineRecipes.find("Campfire", new ItemStack(MEAT, 1)) != null && MachineRecipes.find("Furnace", new ItemStack(ORE, 1)) != null,
            "the campfire's recipes are found by what a thing is, and the furnace's");
    }

    // --- going ----------------------------------------------------------------------------------

    private void checkStreams() {
        expectProbe(reach, y + 4, z0, "an unfuelled burner cooks up to the depot",
            "Fan: blows air " + Format.number(1.1f) + " blocks out", "Cooking: blocks 1 to 2 out");
        expectProbe(blocked, y + 4, z0, "a burning heater smelts up to the depot",
            "Fan: blows air " + Format.number(1.1f) + " blocks out", "Smelting: blocks 1 to 2 out");
        expectProbe(overSlab, y + 4, z0, "a veil brazier haunts", "Fan: blows air 4 blocks out", "Haunting: blocks 1 to 4 out");
        test.expectSpeed(reach, y, z0, 64, "a motor turns the fan in front of it");
        expectProbe(reach, y, z0, "at 64 RPM a fan blows a quarter of the way from 3 blocks to 20", "Fan: blows air " + Format.number(7.25f) + " blocks out");
        expectProbe(blocked, y, z0, "a block in the way stops its air", "Fan: blows air 2 blocks out");
        expectProbe(overSlab, y, z0, "a slab doesn't, as there's a gap over it", "Fan: blows air " + Format.number(7.25f) + " blocks out");
        expectProbe(ontoSlab, y + 3, z0, "blowing down onto a slab, air goes as far as its top", "Fan: blows air " + Format.number(2.5f + 1 / 32f) + " blocks out");
        expectProbe(drawn, y, z0, "turned the other way, a fan draws air in from as far as it would blow it", "Fan: draws air in from 20 blocks out");
        expectProbe(washed, y, z0, "air blown through water washes, from there on", "Fan: blows air 4 blocks out", "Washing: blocks 1 to 4 out");
        expectProbe(smelted, y, z0, "through lava, smelts", "Fan: blows air 4 blocks out", "Smelting: blocks 1 to 4 out");
        expectProbe(unlit, y, z1, "one that isn't lit doesn't", "Fan: blows air " + Format.number(7.25f) + " blocks out");
        expectProbe(onBelt, y + 1, z0, "and fire does too", "Fan: blows air " + Format.number(7.25f) + " blocks out", "Cooking: blocks 1 to 8 out");
        expectProbe(brazier, y, z1, "a burning brazier lets air through, and cooks", "Fan: blows air 4 blocks out", "Cooking: blocks 1 to 4 out");
        expectProbe(brazierOut, y, z1, "one that's out lets air through, and doesn't", "Fan: blows air " + Format.number(7.25f) + " blocks out");
        expectProbe(fireBlock, y, z1, "fire put down as a block cooks", "Fan: blows air 4 blocks out", "Cooking: blocks 1 to 4 out");
        expectProbe(lavaUnder, y, z1, "air blown level over lava in a hole under it smelts", "Fan: blows air 4 blocks out", "Smelting: blocks 1 to 4 out");
        expectProbe(waterUnder, y, z1, "and over water, washes", "Fan: blows air 4 blocks out", "Washing: blocks 1 to 4 out");
        expectProbe(waterLater, y, z1, "from where the water is on", "Fan: blows air " + Format.number(7.25f) + " blocks out", "Washing: blocks 3 to 8 out");
        List<String> lines = new ArrayList<>();
        Fans.inspect(world, reach - 1, y, z0, lines);
        test.expect(lines.isEmpty(), "the probe says nothing of a fan where there's none " + lines);
    }

    private void checkCampfire() {
        expectProbe(campfire, y, z1, "a campfire lets air through, and lit it cooks (" + Blocks.state(world, campfire, y, z1 + 1) + ")",
            "Fan: blows air 4 blocks out", "Cooking: blocks 1 to 4 out");
    }

    private void expectProbe(int x, int fy, int z, String what, String... expected) {
        List<String> lines = new ArrayList<>();
        Fans.inspect(world, x, fy, z, lines);
        test.expect(lines.equals(List.of(expected)), what + " " + lines);
    }

    private void checkBlown() {
        // Only the two sticks are part of this check. Other fixtures can drop ore into these lanes.
        List<Seen> out = dropped(pushed, z0).stream().filter(s -> STICK.equals(s.id)).toList();
        test.expect(out.size() == 1 && out.getFirst().count == 1 && out.getFirst().at.z > z0 + 6 && Math.abs(out.getFirst().at.x - pushed - 0.5) < 0.3,
            "a dropped stick is blown along the stream, straight, as far as the wall " + out);
        List<Seen> in = dropped(drawn, z0).stream().filter(s -> STICK.equals(s.id)).toList();
        test.expect(in.size() == 1 && in.getFirst().count == 1 && in.getFirst().at.z < z0 + 4, "and one is drawn in to a fan that draws air in " + in);
        Depot depot = Depots.at(world, onDepot, y, z0 + 2);
        OpenItems open = ItemLookup.open(world, onDepot, y, z0 + 2);
        test.expect(depot != null && open != null && open.lying().size() == 1 && open.lying().getFirst().treated().isUnderway(),
            "what's on a depot in the stream is being washed");
    }

    /** What's being treated is saved as far as it's got. */
    private void checkUnderway() {
        Depot depot = Depots.at(world, onDepot, y, z0 + 2);
        if (!test.expect(depot != null, "the depot in the stream is there")) {
            return;
        }
        BsonValue saved = Depot.CODEC.encode(depot, new ExtraInfo());
        BsonDocument treated = saved.isDocument() && saved.asDocument().isDocument("Treated") ? saved.asDocument().getDocument("Treated") : null;
        int left = treated != null && treated.isInt32("Left") ? treated.getInt32("Left").getValue() : -1;
        test.expect(treated != null && treated.isString("By") && WASHING.equals(treated.getString("By").getValue()) && left > 0 && left < TREATED,
            "a depot saves how far washing what's on it has got " + treated);
        Depot loaded = Depot.CODEC.decode(saved, new ExtraInfo());
        BsonValue again = loaded == null ? null : Depot.CODEC.encode(loaded, new ExtraInfo());
        test.expect(saved.equals(again), "and loads it as it was");
    }

    // --- in use ---------------------------------------------------------------------------------

    /** Has a player stand in fans' streams: blown along, less so crouching, not at all flying; set burning, and put out. */
    void use(PretendPlayer player, Runnable then) {
        Ref<EntityStore> entity = player.ref().getReference();
        Store<EntityStore> store = entity.getStore();
        Player body = store.getComponent(entity, Player.getComponentType());
        boolean creative = body != null && body.getGameMode() == GameMode.Creative;
        double[] standing = new double[1];
        player.stand(played + 0.5, y, z1 + 3.5);
        body.setCurrentFallDistance(23);
        player.forgetParticles();
        // Things for the air to treat while they watch, each puffing as it's treated.
        DroppedItems.drop(world, brazier + 0.5, y + 0.2, z1 + 3.5, new ItemStack(FISH, 1));
        DroppedItems.drop(world, lavaUnder + 0.5, y + 0.2, z1 + 3.5, new ItemStack(MEAT, 1));
        DroppedItems.drop(world, waterUnder + 0.5, y + 0.2, z1 + 3.5, new ItemStack(FLOUR, 1));
        test.later(2, player::forgetPushes);
        test.later(10, () -> {
            Vector3d last = player.pushes().isEmpty() ? null : player.pushes().getLast();
            test.expect(last != null && last.z > 0.1 && Math.abs(last.x) < 0.01 && Math.abs(last.y) < 0.01,
                "a player in a fan's stream is blown along it " + last);
            test.expect(body.getCurrentFallDistance() == 0, "an active air stream clears a player's accumulated fall distance");
            var fall = new Damage(Damage.NULL_SOURCE, DamageCause.getAssetMap().getAsset("Fall"), 12);
            DamageSystems.executeDamage(entity, store, fall);
            test.expect(fall.isCancelled(), "landing in a fan's stream cancels a fall hit");
            standing[0] = last == null ? 0 : last.z;
            MovementStates states = Pushing.states(store, entity);
            if (states != null) {
                states.crouching = true;
            }
        });
        test.later(12, player::forgetPushes);
        test.later(22, () -> {
            Vector3d last = player.pushes().isEmpty() ? null : player.pushes().getLast();
            test.expect(last == null || last.z < standing[0] / 2, "less so while they crouch " + last + " (" + standing[0] + " standing)");
            MovementStates states = Pushing.states(store, entity);
            if (states != null) {
                states.crouching = false;
                states.flying = true;
            }
        });
        test.later(24, player::forgetPushes);
        test.later(30, () -> {
            test.expect(player.pushes().isEmpty(), "and not at all while they fly " + player.pushes());
            test.expect(player.particles().stream().anyMatch(p -> p.startsWith("Kinetic_Fan_Air_South")), "they see the air going south, a wisp here and there");
            MovementStates states = Pushing.states(store, entity);
            if (states != null) {
                states.flying = false;
            }
            player.stand(fire + 0.5, y, z1 + 2.5);
        });
        test.later(44, () -> {
            boolean burning = burning(store, entity);
            test.expect(burning != creative, creative ? "a player in Creative isn't set burning by air that's come through fire"
                : "a player in air that's come through fire is set burning");
            player.stand(washed + 0.5, y, z0 + 2.5);
        });
        test.later(58, () -> {
            test.expect(!burning(store, entity), "and air that's come through water puts them out");
            List<String> seen = player.particles();
            for (String[] kind : new String[][] {{"Washing", "wet"}, {"Cooking", "smoky"}, {"Smelting", "glowing"}}) {
                test.expect(seen.stream().anyMatch(p -> p.startsWith("Kinetic_Fan_" + kind[0] + "_South_")),
                    "air that's come through " + (kind[0].equals("Washing") ? "water" : kind[0].equals("Cooking") ? "fire" : "lava") + " looks " + kind[1]);
            }
            List<double[]> later = seen.stream().map(p -> p.split(" ")).filter(w -> w.length == 4 && w[0].startsWith("Kinetic_Fan_"))
                .map(w -> new double[] {w[0].startsWith("Kinetic_Fan_Washing_") ? 1 : 0, Double.parseDouble(w[1]), Double.parseDouble(w[3])})
                .filter(w -> w[1] > waterLater && w[1] < waterLater + 1).toList();
            test.expect(!later.isEmpty() && later.stream().allMatch(w -> (w[0] == 1) == (w[2] >= z1 + 3)),
                "and only past it: before water further out, air looks as it did " + later.size() + " wisps");
            test.expect(seen.stream().anyMatch(p -> p.startsWith("Kinetic_Fan_Air_South_Fast "))
                    && seen.stream().anyMatch(p -> p.startsWith("Kinetic_Fan_Air_South_Slow ")),
                "air is fast out of a fan, and slow where it gives out");
            List<String> beforeWater = seen.stream().filter(p -> p.startsWith("Kinetic_Fan_Air_South_")).filter(p -> {
                String[] w = p.split(" ");
                double x = Double.parseDouble(w[1]);
                return x > waterLater && x < waterLater + 1;
            }).toList();
            test.expect(!beforeWater.isEmpty() && beforeWater.stream().noneMatch(p -> p.startsWith("Kinetic_Fan_Air_South_Fast ")),
                "and no wisp goes on so far that it's past where the air changes " + beforeWater.size() + " before water");
            for (Object[] puff : new Object[][] {{brazier, "Kinetic_Fan_Smoke", 0.2, "white smoke"}, {lavaUnder, "Kinetic_Fan_Blast", 0.2, "dark smoke"},
                {waterUnder, "Kinetic_Fan_Wash", 0.45, "a splash"}}) {
                int lane = (int) puff[0];
                List<double[]> puffs = seen.stream().map(p -> p.split(" ")).filter(w -> w.length == 4 && w[0].equals(puff[1]))
                    .map(w -> new double[] {Double.parseDouble(w[1]), Double.parseDouble(w[2])})
                    .filter(w -> w[0] > lane - 0.5 && w[0] < lane + 1.5).toList();
                test.expect(!puffs.isEmpty() && puffs.stream().allMatch(w -> w[1] >= y + (double) puff[2]),
                    "what's being treated puffs " + puff[3] + " over it, not in the floor " + puffs.stream().map(w -> Format.number((float) (w[1] - y))).toList());
            }
            then.run();
        });
    }

    /** Strike different points in both the seven-tick spatial scan and ten-tick effect cycle. */
    void crossings(PretendPlayer player, Runnable then) {
        var entity = player.ref().getReference();
        var store = entity.getStore();
        var body = store.getComponent(entity, Player.getComponentType());
        boolean creative = body != null && body.getGameMode() == GameMode.Creative;
        int time = 1;
        for (int i = 0; i < 16; i++) {
            int n = i + 1;
            test.later(time, () -> player.stand(fire + .5, y, z1 + 2.5));
            time += 9 + i % 3;
            test.later(time, () -> {
                test.expect(burning(store, entity) != creative, "first hot contact during crossing " + n);
                player.stand(washed + .5, y, z0 + 2.5);
            });
            time += 9;
            test.later(time, () -> test.expect(!burning(store, entity), "first wet contact during crossing " + n));
            time++;
        }
        test.later(time, () -> player.stand(overSlab + .5, y + 4, z0 + 2.5));
        test.later(time + 12, () -> {
            var effects = store.getComponent(entity, EffectControllerComponent.getComponentType());
            int effect = EntityEffect.getAssetMap().getIndex("Kinetic_Haunt");
            test.expect(effect != Integer.MIN_VALUE && effects != null && effects.hasEffect(effect) != creative,
                "haunting air applies the short movement and vision effect outside Creative");
            player.stand(overSlab + 4.5, y + 4, z0 + 2.5);
            creatures(then);
        });
    }

    private void creatures(Runnable then) {
        var store = world.getEntityStore().getStore();
        for (int dz = 2; dz < 5; dz++) test.place(overSlab, y + 3, z0 + dz, STONE, Direction.UP);
        var lane = new Vector3d(overSlab + .5, y + 4.01, z0 + 2.5);
        var horse = NPCPlugin.get().spawnNPC(store, "Horse", null, new Vector3d(lane), new Rotation3f());
        var spirit = NPCPlugin.get().spawnNPC(store, "Spirit_Ember", null, new Vector3d(washed + .5, y + .08, z0 + 2.5), new Rotation3f());
        if (!test.expect(horse != null && spirit != null, "place a wild horse and an ember spirit in two active air streams")) {
            then.run();
            return;
        }
        var original = store.getComponent(horse.first(), UUIDComponent.getComponentType()).getUuid();
        var health = store.getComponent(spirit.first(), EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
        float before = health.get();
        test.later(16, () -> {
            // A native role change may replace the ECS reference. Look up the persistent identity.
            var changed = world.getEntityStore().getRefFromUUID(original);
            var npc = changed != null && changed.isValid() ? store.getComponent(changed, NPCComponent.getComponentType()) : null;
            test.expect(npc != null && "Horse_Skeleton".equals(npc.getRoleName()),
                "haunting changes the wild horse and keeps its identity · " + (npc == null ? "gone" : npc.getRoleName()));
            test.expect(spirit.first().isValid() && health.get() < before,
                "washing hurts an ember spirit · " + before + " to " + health.get());
            if (changed != null && changed.isValid()) store.removeEntity(changed, RemoveReason.REMOVE);
            if (spirit.first().isValid()) store.removeEntity(spirit.first(), RemoveReason.REMOVE);
            var tame = NPCPlugin.get().spawnNPC(store, "Tamed_Horse", null, lane, new Rotation3f());
            test.later(16, () -> {
                var pet = tame != null && tame.first().isValid() ? store.getComponent(tame.first(), NPCComponent.getComponentType()) : null;
                test.expect(pet != null && "Tamed_Horse".equals(pet.getRoleName()), "the same haunting lane leaves a tamed horse intact");
                if (tame != null && tame.first().isValid()) store.removeEntity(tame.first(), RemoveReason.REMOVE);
                for (int dz = 2; dz < 5; dz++) test.place(overSlab, y + 3, z0 + dz, "air", Direction.UP);
                then.run();
            });
        });
    }

    private static boolean burning(Store<EntityStore> store, Ref<EntityStore> entity) {
        EffectControllerComponent effects = store.getComponent(entity, EffectControllerComponent.getComponentType());
        int burn = EntityEffect.getAssetMap().getIndex("Burn");
        return effects != null && burn != Integer.MIN_VALUE && effects.getActiveEffects().containsKey(burn);
    }

    // --- helpers --------------------------------------------------------------------------------

    private record Seen(String id, int count, Vector3d at) {
        @Override
        public String toString() {
            return count + " " + id + " at " + Format.number((float) at.x) + " " + Format.number((float) at.y) + " " + Format.number((float) at.z);
        }
    }

    /** What's dropped in a lane, its fan at {@code z}. */
    private List<Seen> dropped(int x, int z) {
        Store<EntityStore> store = world.getEntityStore().getStore();
        List<Seen> seen = new ArrayList<>();
        for (Ref<EntityStore> ref : DroppedItems.within(world, new Vector3d(x - 0.5, y - 1, z), new Vector3d(x + 1.5, y + 4, z + 14))) {
            ItemComponent item = store.getComponent(ref, ItemComponent.getComponentType());
            TransformComponent where = store.getComponent(ref, TransformComponent.getComponentType());
            if (item != null && where != null && !ItemStack.isEmpty(item.getItemStack())) {
                seen.add(new Seen(item.getItemStack().getItemId(), item.getItemStack().getQuantity(), new Vector3d(where.getPosition())));
            }
        }
        return seen;
    }

    private int count(int x, int z, String id) {
        return dropped(x, z).stream().filter(s -> s.id.equals(id)).mapToInt(Seen::count).sum();
    }

    private int onDepot(String id) {
        return Depots.shown(world, onDepot, y, z0 + 2).stream().filter(Objects::nonNull).filter(s -> s.getItemId().equals(id)).mapToInt(ItemStack::getQuantity).sum();
    }

    private List<String> onBelt() {
        OpenItems open = ItemLookup.open(world, onBelt, y, z0 + 4);
        return open == null ? List.of() : open.lying().stream().map(l -> l.stack().getQuantity() + " " + l.stack().getItemId()).toList();
    }

    private int onBelt(String id) {
        OpenItems open = ItemLookup.open(world, onBelt, y, z0 + 4);
        return open == null ? 0 : open.lying().stream().filter(l -> l.stack().getItemId().equals(id)).mapToInt(l -> l.stack().getQuantity()).sum();
    }

    /** Takes in whatever it's given. */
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
