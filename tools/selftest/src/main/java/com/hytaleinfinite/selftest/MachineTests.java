package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import com.hytaleinfinite.kinetic.machine.Millstone;
import com.hytaleinfinite.kinetic.machine.Millstones;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/**
 * Millstones and chutes, with the game's own chests and furnaces at either end of them. Each rig
 * stands on its own, east of {@link SelfTest}'s rows, in the same section of the world.
 */
final class MachineTests {
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String WHEAT = "Plant_Crop_Wheat_Item";
    private static final String FLOUR = "Ingredient_Flour";
    private static final String STICK = "Ingredient_Stick";
    private static final String SALT_ROCK = "Rock_Salt";
    private static final String SALT = "Ingredient_Salt";
    private static final String STONE_BRICK = "Rock_Stone_Brick";
    private static final String CHARCOAL = "Ingredient_Charcoal";
    private static final String MILL = "Kinetic_Millstone";

    private final SelfTest test;
    private final World world;
    // The rigs' corner, and the level their machines stand on.
    private final int ox;
    private final int oy;
    private final int oz;

    // Where each rig's main block is: x and z.
    private final int[] column;
    private final int[] timed;
    private final int[] slow;
    private final int[] full;
    private final int[] topped;
    private final int[] open;
    private final int[] blocked;
    private final int[] furnace;
    private final int[] crammed;
    private final int[] large;
    private final int[] broken;
    private final int[] brokenMill;
    private final int[] used;
    private final int[] dropped;

    /** Something quick to smelt, whatever that is in this version of the game, and what it makes. */
    private String raw = "";
    private String smelted = "";
    private int rawNeeded;

    private int fillerX;
    private boolean hasFiller;

    MachineTests(SelfTest test, World world, int ox, int oy, int oz) {
        this.test = test;
        this.world = world;
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
        column = at(2, 1);
        timed = at(5, 1);
        slow = at(7, 1);
        full = at(9, 1);
        topped = at(11, 1);
        open = at(1, 6);
        blocked = at(4, 6);
        furnace = at(7, 6);
        crammed = at(13, 11);
        large = at(11, 6);
        broken = at(1, 11);
        brokenMill = at(4, 11);
        used = at(7, 11);
        dropped = at(10, 11);
    }

    private int[] at(int dx, int dz) {
        return new int[] {ox + dx, oz + dz};
    }

    /** When each step runs, from the tick {@code from} on. Returns the tick after the last. */
    int schedule(int from) {
        test.step(0, this::clear);
        test.step(from, this::build);
        test.step(from + 2, this::speedUp);
        test.step(from + 5, this::fill);
        int filled = from + 5;
        test.step(filled + 10, this::checkWorking);
        test.step(filled + 36, this::checkNotYet);
        test.step(filled + 40, this::checkDone);
        test.step(filled + 46, this::checkQuiet);
        test.step(filled + 60, this::breakThem);
        test.step(filled + 63, this::checkScattered);
        test.step(filled + 110, this::checkCarried);
        test.step(filled + 160, this::checkMilled);
        test.step(filled + 235, this::checkFull);
        test.step(filled + 300, this::checkFurnace);
        return filled + 301;
    }

    /** Takes away everything the last run left: the world is kept. */
    private void clear() {
        for (int x = ox - 1; x <= ox + 15; x++) {
            for (int y = oy - 4; y <= oy + 4; y++) {
                for (int z = oz - 1; z <= oz + 16; z++) {
                    Blocks.place(world, x, y, z, "air", Direction.UP);
                    Fluids.set(world, x, y, z, null, 0);
                }
            }
        }
    }

    private void build() {
        int swept = DroppedItems.collect(world, new Vector3d(ox - 4, oy - 40, oz - 4), new Vector3d(ox + 20, oy + 8, oz + 20), new Count(true));
        test.log("swept up " + swept + " items the last run left");

        checkRecipes();
        checkSaving();
        findSmelting();

        // A chest of wheat, a chute, a millstone with a cogwheel turning it from the side, a chute
        // and a chest for the flour; and another millstone against its other side, meshed with it.
        // The cogwheel stands on a gearbox, as it must for a water wheel, whose axle lies flat.
        chestColumn(column, oy - 3, oy + 2);
        place(column[0], oy, column[1], MILL);
        place(column[0] - 1, oy, column[1], MILL);
        place(column[0] + 1, oy, column[1], "Kinetic_Cogwheel");
        test.place(column[0] + 1, oy - 1, column[1], "Kinetic_Gearbox", Direction.EAST);
        test.place(column[0] + 1, oy - 1, column[1] + 1, "Kinetic_Creative_Motor", Direction.NORTH);

        // Millstones on motors.
        for (int[] rig : new int[][] {timed, slow, full}) {
            place(rig[0], oy, rig[1], MILL);
            place(rig[0], oy - 1, rig[1], "Kinetic_Creative_Motor");
        }
        // One with the motor on top, where it has no axle.
        place(topped[0], oy, topped[1], MILL);
        test.place(topped[0], oy + 1, topped[1], "Kinetic_Creative_Motor", Direction.DOWN);

        // A chute over open air, and one under it to catch what falls.
        place(open[0], oy - 3, open[1], "Rock_Stone");
        place(open[0], oy - 2, open[1], CHEST);
        place(open[0], oy - 1, open[1], "Kinetic_Chute");
        place(open[0], oy + 2, open[1], "Kinetic_Chute");
        place(open[0], oy + 3, open[1], CHEST);

        // A chute over solid rock.
        place(blocked[0], oy, blocked[1], "Rock_Stone");
        place(blocked[0], oy + 1, blocked[1], "Kinetic_Chute");
        place(blocked[0], oy + 2, blocked[1], CHEST);

        // A furnace, fed from above and emptied below.
        place(furnace[0], oy - 3, furnace[1], "Rock_Stone");
        place(furnace[0], oy - 2, furnace[1], CHEST);
        place(furnace[0], oy - 1, furnace[1], "Kinetic_Chute");
        place(furnace[0], oy, furnace[1], "Bench_Furnace");
        place(furnace[0], oy + 2, furnace[1], "Kinetic_Chute");
        place(furnace[0], oy + 3, furnace[1], CHEST);

        // And one with its output full.
        place(crammed[0], oy, crammed[1], "Bench_Furnace");

        // A large chest, with a chute under the half that isn't where it keeps its items.
        place(large[0], oy + 1, large[1], "Furniture_Crude_Chest_Large");
        for (int dx = -1; dx <= 1; dx += 2) {
            if (Blocks.base(world, large[0] + dx, oy + 1, large[1]) == BlockPos.pack(large[0], oy + 1, large[1])) {
                fillerX = large[0] + dx;
                hasFiller = true;
            }
        }
        if (test.expect(hasFiller, "a large chest fills two block spaces, and the second leads to the first")) {
            place(fillerX, oy - 2, large[1], "Rock_Stone");
            place(fillerX, oy - 1, large[1], CHEST);
            place(fillerX, oy, large[1], "Kinetic_Chute");
        }

        // Ones to break, use, and drop things on.
        place(broken[0], oy - 1, broken[1], "Rock_Stone");
        place(broken[0], oy, broken[1], "Kinetic_Chute");
        place(brokenMill[0], oy, brokenMill[1], MILL);
        place(used[0], oy, used[1], MILL);
        place(dropped[0], oy, dropped[1], MILL);
        test.log("built the machines");
    }

    /** A chest at the bottom, a chute over it; and a chute with a chest over that at the top. */
    private void chestColumn(int[] rig, int rock, int top) {
        place(rig[0], rock, rig[1], "Rock_Stone");
        place(rig[0], rock + 1, rig[1], CHEST);
        place(rig[0], rock + 2, rig[1], "Kinetic_Chute");
        place(rig[0], top - 1, rig[1], "Kinetic_Chute");
        place(rig[0], top, rig[1], CHEST);
    }

    private void checkRecipes() {
        List<CraftingRecipe> recipes = MachineRecipes.of("Kinetic_Millstone");
        test.expect(recipes.size() == 103, "the millstone has its 103 recipes (" + recipes.size() + ")");
        List<String> missing = new ArrayList<>();
        for (CraftingRecipe recipe : recipes) {
            MaterialQuantity input = recipe.getInput()[0];
            if (recipe.getInput().length != 1 || input.getItemId() == null || Item.getAssetMap().getAsset(input.getItemId()) == null) {
                missing.add(recipe.getId() + " takes " + input.getItemId());
            }
            for (MaterialQuantity output : recipe.getOutputs()) {
                if (output.getItemId() == null || Item.getAssetMap().getAsset(output.getItemId()) == null) {
                    missing.add(recipe.getId() + " makes " + output.getItemId());
                }
            }
            if (recipe.getTimeSeconds() <= 0) {
                missing.add(recipe.getId() + " takes no time");
            }
        }
        test.expect(missing.isEmpty(), "and the game has every item they take and make " + missing);
        CraftingRecipe flour = MachineRecipes.find("Kinetic_Millstone", new ItemStack(WHEAT, 1));
        test.expect(flour != null && flour.getPrimaryOutput() != null && FLOUR.equals(flour.getPrimaryOutput().getItemId()),
            "one wheat is enough to find the recipe for flour, which takes five");
        test.expect(MachineRecipes.find("Kinetic_Millstone", new ItemStack(STICK, 1)) == null, "a stick has no recipe");
    }

    private void findSmelting() {
        CraftingRecipe quickest = MachineRecipes.of("Furnace").stream()
            .filter(r -> r.getInput().length == 1 && r.getInput()[0].getItemId() != null && r.getPrimaryOutput() != null)
            .filter(r -> r.getTimeSeconds() >= 1 && r.getPrimaryOutput().getQuantity() == 1)
            .min(Comparator.comparing(CraftingRecipe::getTimeSeconds)).orElse(null);
        if (test.expect(quickest != null, "the game's furnace has something to smelt")) {
            raw = quickest.getInput()[0].getItemId();
            rawNeeded = quickest.getInput()[0].getQuantity();
            smelted = quickest.getPrimaryOutput().getItemId();
            test.log("smelting " + rawNeeded + " " + raw + " into " + smelted + " in " + quickest.getTimeSeconds() + " s");
        }
    }

    /** What a machine holds outlives its chunk being saved and loaded again. */
    private void checkSaving() {
        Chute empty = Chute.CODEC.decode(Chute.CODEC.encode(new Chute(), new ExtraInfo()), new ExtraInfo());
        test.expect(empty != null && empty.isEmpty(), "an empty chute saved and loaded is empty");
        Chute chute = new Chute();
        var load = new ItemStack(STICK, 40);
        test.expect(chute.port(Direction.UP).insert(load, true) == 40 && chute.isEmpty()
            && chute.port(Direction.UP).insert(load, false) == 40 && chute.amount() == 16,
            "a basic chute accepts an offered stack and keeps its sixteen-item draw setting");
        Chute loaded = Chute.CODEC.decode(Chute.CODEC.encode(chute, new ExtraInfo()), new ExtraInfo());
        test.expect(loaded != null && total(loaded.contents(), STICK) == 40, "a chute saved and loaded still carries its items");
        test.expect(total(((Chute) chute.clone()).contents(), STICK) == 40, "and so does a copy of it");

        Millstone mill = new Millstone();
        int in = mill.port(null).insert(new ItemStack(WHEAT, 12), false);
        test.expect(in == 12 && mill.port(null).insert(new ItemStack(STICK, 1), false) == 0
                && mill.port(null).insert(new ItemStack(SALT_ROCK, 1), false) == 0,
            "a millstone takes wheat, then nothing but wheat, and never a stick (" + in + ")");
        test.expect(mill.port(null).extract(64, s -> true, false) == null, "and what it hasn't ground can't be pulled out of it");
        Millstone loadedMill = Millstone.CODEC.decode(Millstone.CODEC.encode(mill, new ExtraInfo()), new ExtraInfo());
        test.expect(loadedMill != null && total(loadedMill.contents(), WHEAT) == 12, "a millstone saved and loaded keeps its wheat");
        test.expect(loadedMill != null && loadedMill.port(null).insert(new ItemStack(STICK, 1), false) == 0, "and still takes no sticks");
        test.expect(total(((Millstone) mill.clone()).contents(), WHEAT) == 12, "and so does a copy of it");
    }

    private void speedUp() {
        KineticSource.set(world, column[0] + 1, oy - 1, column[1] + 1, 128);
        KineticSource.set(world, timed[0], oy - 1, timed[1], 64);
        KineticSource.set(world, full[0], oy - 1, full[1], 256);
    }

    private void fill() {
        test.expectSpeed(column[0] + 1, oy, column[1], 128, "a motor turns the cogwheel beside a millstone");
        test.expectSpeed(column[0], oy, column[1], -128, "which turns the millstone the other way");
        test.expectSpeed(column[0] - 1, oy, column[1], 128, "and that the millstone beside it");
        test.expectSpeed(timed[0], oy, timed[1], 64, "a shaft underneath turns a millstone");
        test.expectSpeed(topped[0], oy, topped[1], 0, "one on top doesn't");

        put(column[0], oy + 2, column[1], STICK, 6);
        put(column[0], oy + 2, column[1], WHEAT, 20);
        insert(timed[0], oy, timed[1], WHEAT, 5);
        insert(slow[0], oy, slow[1], WHEAT, 5);
        insert(full[0], oy, full[1], SALT_ROCK, 30);
        put(open[0], oy + 3, open[1], STICK, 10);
        put(blocked[0], oy + 2, blocked[1], STICK, 5);
        put(furnace[0], oy + 3, furnace[1], STONE_BRICK, 1);
        put(furnace[0], oy + 3, furnace[1], raw, 2 * rawNeeded);
        put(furnace[0], oy + 3, furnace[1], CHARCOAL, 3);
        ProcessingBenchBlock bench = bench(crammed);
        if (bench != null) {
            ItemContainer output = bench.getOutputContainer();
            for (short slot = 0; slot < output.getCapacity(); slot++) {
                output.setItemStackForSlot(slot, new ItemStack(STONE_BRICK, 1), false);
            }
            insert(crammed[0], oy, crammed[1], raw, 20 * rawNeeded);
            insert(crammed[0], oy, crammed[1], CHARCOAL, 9);
        }
        if (hasFiller) {
            insert(fillerX, oy + 1, large[1], STICK, 7);
            test.expect(inChest(large[0], oy + 1, large[1], STICK) == 7, "what goes into a large chest's second half is in the chest");
        }
        test.expect(insert(broken[0], oy, broken[1], STICK, 40) == 40, "a chute takes the whole offered stack");
        test.expect(insert(broken[0], oy, broken[1], STICK, 1) == 0, "and no more until those are gone");
        insert(brokenMill[0], oy, brokenMill[1], WHEAT, 7);
        DroppedItems.drop(world, dropped[0] + 0.5, oy + 1.1, dropped[1] + 0.5, new ItemStack(WHEAT, 4));

        // Used by hand.
        List<ItemStack> taken = new ArrayList<>();
        int x = used[0];
        int z = used[1];
        test.expect(Millstones.use(world, x, oy, z, new ItemStack(STICK, 3), taken) == 0 && taken.isEmpty(), "a stick used on a millstone does nothing");
        test.expect(Millstones.use(world, x, oy, z, new ItemStack(WHEAT, 12), taken) == 12 && taken.isEmpty(), "wheat used on it goes in");
        test.expect(Millstones.use(world, x, oy, z, new ItemStack(SALT_ROCK, 2), taken) == 0 && taken.isEmpty(),
            "something else to grind doesn't go in with it, nor bring the wheat out");
        test.expect(Millstones.use(world, x, oy, z, null, taken) == 0 && total(taken, WHEAT) == 12 && inMill(x, oy, z, WHEAT) == 0,
            "an empty hand takes the wheat back, nothing being ground yet " + taken);
    }

    private void checkWorking() {
        String sound = "SFX_Kinetic_Millstone_3";
        test.expect(test.heardAt(timed[0], oy, timed[1], sound) != null, "a millstone grinding at 64 RPM is heard");
        test.expect(inMill(dropped[0], oy, dropped[1], WHEAT) == 4, "wheat dropped on a millstone goes in");

        ProcessingBenchBlock bench = bench(crammed);
        test.expect(bench != null && !bench.isActive(), "a furnace with no room for what it would make isn't set to work");
        ItemStack out = ItemLookup.find(world, crammed[0], oy, crammed[1], Direction.DOWN).extract(1, s -> true, false);
        test.expect(out != null && bench != null && bench.isActive(), "until something's taken out of it");
    }

    private void checkNotYet() {
        int flour = inMill(timed[0], oy, timed[1], FLOUR);
        test.expect(flour == 0, "36 ticks in, a millstone at 64 RPM hasn't finished its 5 wheat (" + flour + " flour)");
    }

    private void checkDone() {
        int flour = inMill(timed[0], oy, timed[1], FLOUR);
        test.expect(flour == 1 && inMill(timed[0], oy, timed[1], WHEAT) == 0,
            "40 ticks in it has: a quarter of the recipe's five seconds (" + flour + " flour)");
        List<String> lines = new ArrayList<>();
        Millstones.inspect(world, slow[0], oy, slow[1], lines);
        test.expect(lines.size() == 1 && lines.getFirst().startsWith("Grinding: 5 ") && lines.getFirst().contains("27% through the next 5"),
            "one at 16 RPM is 27% of the way " + lines);
        test.expect(inMill(slow[0], oy, slow[1], WHEAT) == 5, "and still has its wheat");
    }

    private void checkQuiet() {
        test.expect(test.heardAt(timed[0], oy, timed[1], "SFX_Kinetic_Millstone_3") == null, "a millstone with nothing left to grind turns quietly");
        test.expect(test.heardAt(slow[0], oy, slow[1], "SFX_Kinetic_Millstone_1") != null, "while the slow one still grinds");
        List<ItemStack> taken = new ArrayList<>();
        test.expect(Millstones.use(world, timed[0], oy, timed[1], new ItemStack(STICK, 1), taken) == 0 && total(taken, FLOUR) == 1
                && inMill(timed[0], oy, timed[1], FLOUR) == 0,
            "using a millstone takes out what it has ground " + taken);
    }

    private void breakThem() {
        place(broken[0], oy, broken[1], "air");
        place(brokenMill[0], oy, brokenMill[1], "air");
    }

    private void checkScattered() {
        test.expect(lying(broken, oy - 3, STICK) == 40, "a broken chute drops what it carried (" + lying(broken, oy - 3, STICK) + ")");
        test.expect(lying(brokenMill, oy - 3, WHEAT) == 7, "and a broken millstone what it held (" + lying(brokenMill, oy - 3, WHEAT) + ")");
    }

    private void checkCarried() {
        int fell = inChest(open[0], oy - 2, open[1], STICK);
        test.expect(fell == 10 && inChest(open[0], oy + 3, open[1], STICK) == 0,
            "sticks fall from a chute, through open air, into the one below and so into its chest (" + fell + ")");
        if (fell != 10) {
            test.log("lying there: " + lying(open, oy - 3, STICK));
        }
        int left = inChest(blocked[0], oy + 2, blocked[1], STICK);
        test.expect(left == 5 && Chutes.at(world, blocked[0], oy + 1, blocked[1]).isEmpty(),
            "a chute over solid rock takes nothing from the chest above it (" + left + ")");
        if (hasFiller) {
            int got = inChest(fillerX, oy - 1, large[1], STICK);
            test.expect(got == 7, "a chute under a large chest's second half empties it (" + got + ")");
        }
    }

    /** The column: twenty wheat down to four flour, with the sticks left behind. */
    private void checkMilled() {
        int flour = inChest(column[0], oy - 2, column[1], FLOUR);
        test.expect(flour == 4, "twenty wheat in the top chest come out as four flour in the bottom one (" + flour + ")");
        test.expect(inChest(column[0], oy + 2, column[1], STICK) == 6 && inChest(column[0], oy + 2, column[1], WHEAT) == 0,
            "and the sticks, which don't grind, stay in the top chest");
        test.expect(inMill(column[0], oy, column[1], WHEAT) == 0 && Chutes.at(world, column[0], oy + 1, column[1]).isEmpty()
                && Chutes.at(world, column[0], oy - 1, column[1]).isEmpty(),
            "and nothing is stuck on the way");
        test.expect(isType(column[0], oy + 2, column[1], CHEST) && isType(column[0], oy - 1, column[1], "Kinetic_Chute"),
            "a chest stands on a chute, and a chute hangs under a millstone, for good");
    }

    /** Nine stacks of salt fill a millstone: twenty-two rocks' worth, ten salt a rock and 25 to a stack. */
    private void checkFull() {
        int salt = inMill(full[0], oy, full[1], SALT);
        int rocks = inMill(full[0], oy, full[1], SALT_ROCK);
        test.expect(salt == 220 && rocks == 8, "a full millstone stops, and loses nothing (" + salt + " salt, " + rocks + " rocks left)");
        test.expect(test.heardAt(full[0], oy, full[1], "SFX_Kinetic_Millstone_4") == null, "and falls quiet");
        List<String> lines = new ArrayList<>();
        Millstones.inspect(world, full[0], oy, full[1], lines);
        test.expect(!lines.isEmpty() && lines.getFirst().startsWith("Full, with more to grind: 8 "), "and the probe says why " + lines);
        ItemStack out = ItemLookup.find(world, full[0], oy, full[1], Direction.DOWN).extract(25, s -> true, false);
        test.expect(out != null && SALT.equals(out.getItemId()) && out.getQuantity() == 25, "salt comes out of its underside (" + out + ")");
    }

    /** The furnace: switched on by its chute, two bricks made and carried off, and off again. */
    private void checkFurnace() {
        int x = furnace[0];
        int z = furnace[1];
        ProcessingBenchBlock bench = bench(furnace);
        if (!test.expect(bench != null, "the furnace is there")) {
            return;
        }
        test.expect(inChest(x, oy + 3, z, STONE_BRICK) == 1 && inChest(x, oy + 3, z, raw) == 0 && inChest(x, oy + 3, z, CHARCOAL) == 0,
            "a chute feeds a furnace what it smelts and burns, and leaves the rest in the chest " + list(chest(x, oy + 3, z)));
        int made = inChest(x, oy - 2, z, smelted);
        test.expect(made == 2, "that sets the furnace to work, and the chute under it carries off what it makes (" + made + ")");
        test.expect(!bench.isActive() && total(bench.getFuelContainer(), CHARCOAL) == 2 && bench.getInputContainer().isEmpty(),
            "and with nothing left to smelt it stops, saving its fuel " + list(bench.getFuelContainer()));

        // This one's still at work when the server stops, so it's saved as it is.
        ProcessingBenchBlock busy = bench(crammed);
        made = busy == null ? -1 : total(busy.getOutputContainer(), smelted);
        test.expect(made > 2 && busy.isActive(), "one with more to smelt carries on (" + made + ")");
    }

    // --- helpers ------------------------------------------------------------------------------

    private void place(int x, int y, int z, String id) {
        test.place(x, y, z, id, Direction.UP);
    }

    private boolean isType(int x, int y, int z, String id) {
        BlockType type = Blocks.type(world, x, y, z);
        return type != null && type.getId().equals(id);
    }

    @Nullable
    private ProcessingBenchBlock bench(int[] rig) {
        return BlockModule.getComponent(ProcessingBenchBlock.getComponentType(), world, rig[0], oy, rig[1]);
    }

    @Nullable
    private ItemContainer chest(int x, int y, int z) {
        ItemContainerBlock chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, x, y, z);
        return chest == null ? null : chest.getItemContainer();
    }

    private void put(int x, int y, int z, String item, int count) {
        ItemContainer chest = chest(x, y, z);
        if (chest == null) {
            test.fail("no chest at " + x + " " + y + " " + z);
        } else {
            chest.addItemStack(new ItemStack(item, count));
        }
    }

    /** Puts items into a block from above, as a chute does; returns how many went in. */
    private int insert(int x, int y, int z, String item, int count) {
        ItemPort port = ItemLookup.find(world, x, y, z, Direction.UP);
        if (port == null) {
            test.fail("nothing to put items into at " + x + " " + y + " " + z);
            return 0;
        }
        return port.insert(new ItemStack(item, count), false);
    }

    private int inChest(int x, int y, int z, String item) {
        return total(chest(x, y, z), item);
    }

    private int inMill(int x, int y, int z, String item) {
        Millstone mill = Millstones.at(world, x, y, z);
        return mill == null ? -1 : total(mill.contents(), item);
    }

    /** How many of an item lie loose round a rig, from the height {@code bottom} up. */
    private int lying(int[] rig, int bottom, String item) {
        Count count = new Count(false);
        DroppedItems.collect(world, new Vector3d(rig[0] - 1, bottom - 30, rig[1] - 1), new Vector3d(rig[0] + 2, oy + 3, rig[1] + 2), count);
        return total(count.seen, item);
    }

    private static int total(@Nullable ItemContainer container, String item) {
        if (container == null) {
            return -1;
        }
        int total = 0;
        for (short slot = 0; slot < container.getCapacity(); slot++) {
            ItemStack stack = container.getItemStack(slot);
            total += !ItemStack.isEmpty(stack) && stack.getItemId().equals(item) ? stack.getQuantity() : 0;
        }
        return total;
    }

    private static int total(List<ItemStack> stacks, String item) {
        return stacks.stream().filter(s -> s.getItemId().equals(item)).mapToInt(ItemStack::getQuantity).sum();
    }

    private static String list(@Nullable ItemContainer container) {
        if (container == null) {
            return "none";
        }
        List<String> out = new ArrayList<>();
        for (short slot = 0; slot < container.getCapacity(); slot++) {
            ItemStack stack = container.getItemStack(slot);
            if (!ItemStack.isEmpty(stack)) {
                out.add(stack.getQuantity() + " " + stack.getItemId());
            }
        }
        return out.toString();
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
