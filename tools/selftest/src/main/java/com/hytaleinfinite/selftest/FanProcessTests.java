package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.fan.FanNozzles;
import com.hytaleinfinite.kinetic.fan.Fans;
import com.hytaleinfinite.kinetic.logistics.Depot;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.machine.Millstones;
import com.hytaleinfinite.kinetic.mixing.Basins;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;
import org.joml.Vector3d;

/** Parallel treatment lines and a separate, walled nozzle fixture. */
final class FanProcessTests {
    private static final String MIST = "Kinetic_Mist_Screen";
    private static final String EMBER = "Kinetic_Ember_Screen";
    private static final String KILN = "Kinetic_Kiln_Screen";
    private static final String VEIL = "Kinetic_Veil_Brazier";
    private static final String STONE = "Rock_Stone";
    private static final String FAN = "Kinetic_Fan";
    private static final String MOTOR = "Kinetic_Creative_Motor";
    private static final String KERNELS = "Kinetic_Corn_Kernels";
    private static final String DOUGH = "Ingredient_Dough";
    private static final String CRUSHED = "Kinetic_Crushed_Iron";
    private static final String STUD = "Ingredient_Stud_Iron";
    private static final String BREAD = "Food_Bread";
    private static final String ASH = "Soil_Ash";
    private static final int CORN_LANE = 2;
    private static final int APPLE = 6;
    private static final int PUMPKIN = 7;
    private static final int MEAT = 8;
    private static final int TOP_UP = 13;

    private record Line(String screen, String input, int take, String output, int give) {}

    private static final List<Line> LINES = List.of(
        new Line(VEIL, STONE, 3, "Rock_Stone_Mossy", 3),
        new Line(VEIL, "Soil_Sand", 1, ASH, 1),
        new Line(MIST, "Kinetic_Cornmeal", 1, "Kinetic_Pie_Crust", 1),
        new Line(MIST, CRUSHED, 16, "Ingredient_Bar_Iron", 16),
        new Line(EMBER, KERNELS, 5, "Food_Popcorn", 2),
        new Line(EMBER, DOUGH, 4, BREAD, 4),
        new Line(EMBER, "Kinetic_Raw_Apple_Pie", 1, "Food_Pie_Apple", 1),
        new Line(EMBER, "Kinetic_Raw_Pumpkin_Pie", 1, "Food_Pie_Pumpkin", 1),
        new Line(EMBER, "Kinetic_Raw_Meat_Pie", 1, "Food_Pie_Meat", 1),
        new Line(KILN, "Wood_Oak_Trunk", 3, "Ingredient_Charcoal", 3),
        new Line(KILN, "Soil_Clay_Red", 1, "Soil_Clay_Smooth_Red", 1),
        new Line(MIST, "Kinetic_Rice_Flour", 4, DOUGH, 4),
        new Line(MIST, "Kinetic_Potato_Starch", 17, DOUGH, 17),
        new Line(EMBER, KERNELS, 1, "Food_Popcorn", 1));

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private Ref<EntityStore> east, west;

    FanProcessTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(1, this::clear);
        test.step(6, this::build);
        test.step(10, this::start);
        test.step(25, this::active);
        test.step(35, this::washMeal);
        test.step(70, this::reverse);
        test.step(130, this::intake);
        test.step(135, this::bakePies);
        test.step(155, this::idle);
        test.step(175, this::detached);
        test.step(270, this::products);
        test.step(565, this::finish);
        return 566;
    }

    private void clear() {
        for (int dx : new int[] {3, 7, 11, 15}) {
            for (int dy = 0; dy <= 3; dy++) {
                Blocks.place(world, x + dx, y + dy, z + 10, "air", Direction.UP);
            }
            Blocks.place(world, x + dx, y - 1, z + 10, STONE, Direction.UP);
        }
        for (int dx = 0; dx <= 27; dx++) {
            for (int dz = 0; dz <= 26; dz++) {
                if (dz > 6 && (dx < 6 || dx > 20 || dz < 13)) {
                    continue;
                }
                for (int dy = 0; dy <= 2; dy++) {
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                }
                Blocks.place(world, x + dx, y - 1, z + dz, STONE, Direction.UP);
            }
        }
    }

    private void cleanFloor() {
        DroppedItems.collect(world, new Vector3d(x + 6, y - 1, z + 13), new Vector3d(x + 21, y + 3, z + 27),
            new ItemPort() {
                @Override public int insert(ItemStack stack, boolean simulate) { return stack.getQuantity(); }
                @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) { return null; }
            });
    }

    private int lane(int i) {
        return x + 1 + 2 * i;
    }

    private int mixer(int pie) {
        return x + 7 + (pie - APPLE) * 4;
    }

    private void build() {
        cleanFloor();
        data();
        for (int i = 0; i < LINES.size(); i++) {
            int at = lane(i);
            test.place(at, y, z + 1, MOTOR, Direction.SOUTH);
            test.place(at, y, z + 2, FAN, Direction.SOUTH);
            test.place(at, y, z + 3, LINES.get(i).screen, Direction.UP);
            test.place(at, y, z + 4, "Kinetic_Depot", Direction.UP);
            test.place(at, y, z + 6, STONE, Direction.UP);
        }
        test.place(x + 3, y, z + 10, MOTOR, Direction.UP);
        test.place(x + 3, y + 1, z + 10, "Kinetic_Millstone", Direction.UP);
        for (int i = APPLE; i <= MEAT; i++) {
            test.place(mixer(i), y, z + 10, "Kinetic_Basin", Direction.UP);
            test.place(mixer(i), y + 2, z + 10, "Kinetic_Mixer", Direction.UP);
            test.place(mixer(i), y + 3, z + 10, MOTOR, Direction.DOWN);
        }
        test.place(x + 13, y, z + 18, MOTOR, Direction.SOUTH);
        test.place(x + 13, y, z + 19, FAN, Direction.SOUTH);
        test.place(x + 13, y, z + 20, FanNozzles.BLOCK, Direction.UP);
        test.place(x + 12, y, z + 20, STONE, Direction.UP);
        test.place(x + 17, y, z + 20, STONE, Direction.UP);
    }

    private void data() {
        for (String bench : List.of("Kinetic_Haunting", "Kinetic_Smoking", "Kinetic_Blasting",
                "Kinetic_Washing", "Kinetic_Crushing")) {
            List<String> broken = new ArrayList<>();
            var recipes = MachineRecipes.of(bench);
            for (var recipe : recipes) {
                if (recipe.getInput().length != 1 || recipe.getOutputs().length == 0
                        || Item.getAssetMap().getAsset(recipe.getInput()[0].getItemId()) == null) {
                    broken.add(recipe.getId());
                }
                for (var made : recipe.getOutputs()) {
                    if (Item.getAssetMap().getAsset(made.getItemId()) == null || made.getQuantity() <= 0) {
                        broken.add(recipe.getId());
                    }
                }
            }
            test.expect(!recipes.isEmpty() && broken.isEmpty(), bench + " has valid recipes " + recipes.size() + " " + broken);
        }
        var grain = MachineRecipes.find("Kinetic_Millstone", new ItemStack("Plant_Crop_Corn_Item", 4));
        test.expect(grain != null && grain.getInput()[0].getQuantity() == 4 && grain.getOutputs().length == 2
            && KERNELS.equals(grain.getOutputs()[1].getItemId()), "the mill separates cornmeal and kernels");
        var ore = MachineRecipes.find("Kinetic_Washing", new ItemStack(CRUSHED, 1));
        test.expect(ore != null && ore.getOutputs().length == 2 && MachineRecipes.chance(ore.getOutputs()[1]) == .75f,
            "washing crushed iron rolls its second product separately");
        var crystal = MachineRecipes.find("Kinetic_Crushing", new ItemStack("Rock_Crystal_Void_Block", 1));
        var random = new Random(715);
        boolean valid = crystal != null;
        for (int i = 0; i < 64 && valid; i++) {
            var output = MachineRecipes.made(crystal, random);
            int count = output.stream().mapToInt(ItemStack::getQuantity).sum();
            valid = count >= 4 && count <= 5 && output.stream().allMatch(s -> s.getItemId().equals("Ingredient_Crystal_Void"));
        }
        test.expect(valid, "crushing a void formation can recover at most the five crystals used to build it");
    }

    private void start() {
        for (int i = 0; i < LINES.size(); i++) {
            KineticSource.set(world, lane(i), y, z + 1, 64);
            if (i == CORN_LANE || i >= APPLE && i <= MEAT) {
                continue; // feed these depots from the running millstone and mixers below
            }
            var line = LINES.get(i);
            int n = Depots.use(world, lane(i), y, z + 4, new ItemStack(line.input, line.take), new ArrayList<>());
            test.expect(n == line.take, "loaded " + line.input + " for " + line.screen);
        }
        KineticSource.set(world, x + 3, y, z + 10, 256);
        test.expect(Millstones.use(world, x + 3, y + 1, z + 10, new ItemStack("Plant_Crop_Corn_Item", 4),
            new ArrayList<>()) == 4, "four ears of corn go into a running millstone");
        for (int i = APPLE; i <= MEAT; i++) {
            KineticSource.set(world, mixer(i), y + 3, z + 10, 128);
            add(i, "Kinetic_Pie_Crust", 1);
            add(i, "Ingredient_Spices", 1);
        }
        add(APPLE, "Plant_Fruit_Apple", 3);
        add(PUMPKIN, "Plant_Crop_Pumpkin_Item", 1);
        add(MEAT, "Food_Wildmeat_Raw", 1);
        add(MEAT, "Ingredient_Salt", 1);
        KineticSource.set(world, x + 13, y, z + 18, 128);
        east = DroppedItems.spawn(world, new Vector3d(x + 15.5, y + .2, z + 20.5), new Vector3d(), new ItemStack(ASH, 1));
        west = DroppedItems.spawn(world, new Vector3d(x + 11.5, y + .2, z + 20.5), new Vector3d(), new ItemStack(STONE, 1));
    }

    private void add(int i, String item, int count) {
        int placed = Basins.use(world, mixer(i), y, z + 10, new ItemStack(item, count), new ArrayList<>());
        test.expect(placed == count, "the pie basin accepts " + count + " " + item);
    }

    private void washMeal() {
        List<ItemStack> output = new ArrayList<>();
        Millstones.use(world, x + 3, y + 1, z + 10, null, output);
        KineticSource.set(world, x + 3, y, z + 10, 0);
        ItemStack meal = output.stream().filter(s -> "Kinetic_Cornmeal".equals(s.getItemId())).findFirst().orElse(null);
        int kernels = output.stream().filter(s -> KERNELS.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
        if (test.expect(meal != null && meal.getQuantity() == 1 && kernels == 2 && output.size() == 2,
                "the mill produces a meal and two kernels " + output)) {
            test.expect(Depots.use(world, lane(CORN_LANE), y, z + 4, meal, new ArrayList<>()) == 1,
                "freshly milled cornmeal goes straight into the mist");
        }
    }

    private void bakePies() {
        for (int i = APPLE; i <= MEAT; i++) {
            List<ItemStack> output = new ArrayList<>();
            Basins.use(world, mixer(i), y, z + 10, null, output);
            KineticSource.set(world, mixer(i), y + 3, z + 10, 0);
            String item = LINES.get(i).input;
            if (test.expect(output.size() == 1 && item.equals(output.getFirst().getItemId())
                    && output.getFirst().getQuantity() == 1, "an unheated mixer prepares " + item + " " + output)) {
                test.expect(Depots.use(world, lane(i), y, z + 4, output.getFirst(), new ArrayList<>()) == 1,
                    "fresh " + item + " goes into smoky air");
            }
        }
    }

    private List<String> probe(int at, int row) {
        List<String> result = new ArrayList<>();
        Fans.inspect(world, at, y, z + row, result);
        return result;
    }

    private void active() {
        List<String> words = probe(x + 13, 19);
        test.expect("Blow".equals(state()) && words.stream().anyMatch(s -> s.contains("blowing outward")),
            "a nozzle replaces the fan's straight stream " + words);
        var open = ItemLookup.open(world, lane(0), y, z + 4);
        test.expect(open != null && !open.lying().isEmpty()
            && "Kinetic_Haunting".equals(open.lying().getFirst().treated().by()),
            "a blue flame gives a depot the haunting treatment");
        var partial = ItemLookup.open(world, lane(TOP_UP), y, z + 4);
        test.expect(partial != null && !partial.lying().isEmpty() && !partial.lying().getFirst().treated().isUnderway(),
            "one corn kernel waits for a second before the treatment timer starts");
        var depot = Depots.at(world, lane(0), y, z + 4);
        if (test.expect(depot != null, "the stone depot exists")) {
            var saved = Depot.CODEC.encode(depot, new ExtraInfo());
            var loaded = Depot.CODEC.decode(saved, new ExtraInfo());
            test.expect(loaded != null && saved.equals(Depot.CODEC.encode(loaded, new ExtraInfo())),
                "the haunting treatment survives saving");
        }
    }

    private String state() {
        return Blocks.state(world, x + 13, y, z + 20);
    }

    private double offset(Ref<EntityStore> ref) {
        if (ref == null || !ref.isValid()) {
            return Double.NaN;
        }
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return transform == null ? Double.NaN : transform.getPosition().x - x - 13.5;
    }

    private void reverse() {
        double moved = offset(east), blocked = offset(west);
        test.expect(moved > 2.6 && moved < 3.6, "the nozzle blows sideways up to a wall " + moved);
        test.expect(Math.abs(blocked + 2) < .15, "the nozzle cannot push through a wall " + blocked);
        KineticSource.set(world, x + 13, y, z + 18, -128);
    }

    private void intake() {
        double moved = offset(east);
        test.expect("Draw".equals(state()), "reversing the fan changes the louvers to intake");
        test.expect(moved > .55 && moved <= 1.65, "suction stops outside the nozzle " + moved);
        test.expect(Math.abs(offset(west) + 2) < .15, "intake also respects the wall");
        KineticSource.set(world, x + 13, y, z + 18, 0);
    }

    private void idle() {
        test.expect(Blocks.DEFAULT_STATE.equals(state()), "turning off the fan stops its nozzle");
        cleanFloor();
        Blocks.place(world, x + 13, y, z + 20, "air", Direction.UP);
        KineticSource.set(world, x + 13, y, z + 18, 64);
    }

    private void detached() {
        var words = probe(x + 13, 19);
        test.expect(words.stream().anyMatch(s -> s.contains("blows air")), "removing the nozzle restores a normal stream " + words);
        KineticSource.set(world, x + 13, y, z + 18, 0);
    }

    private int amount(int index, String item) {
        var depot = Depots.at(world, lane(index), y, z + 4);
        return depot == null ? -1 : depot.contents().stream()
            .filter(s -> item.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private void products() {
        for (int i = 0; i < 12; i++) {
            if (i < APPLE || i > MEAT) {
                checkProduct(i);
            }
        }
        int studs = amount(3, STUD);
        test.expect(studs >= 0 && studs <= 16, "per-piece washing never returns more than one stud per bar " + studs);
        test.expect(amount(12, DOUGH) == 0, "seventeen portions take two treatment intervals");
        ItemPort port = ItemLookup.find(world, lane(TOP_UP), y, z + 4, Direction.UP);
        test.expect(amount(TOP_UP, KERNELS) == 1 && port != null && port.insert(new ItemStack(KERNELS, 1), false) == 1,
            "a second kernel arrives after a whole interval has elapsed");
        // Changing a source after treatment should allow a second operation on the same depot.
        Blocks.place(world, lane(0), y, z + 3, MIST, Direction.UP);
        Blocks.place(world, lane(11), y, z + 3, EMBER, Direction.UP);
    }

    private void checkProduct(int i) {
        var line = LINES.get(i);
        int count = amount(i, line.output);
        test.expect(count == line.give && amount(i, line.input) == (KERNELS.equals(line.input) ? 1 : 0),
            line.screen + " treats " + line.input + " into " + line.output + " with the exact remainder " + count);
    }

    private void finish() {
        for (int i = APPLE; i <= MEAT; i++) {
            checkProduct(i);
        }
        test.expect(amount(0, STONE) == 3, "mist cleans the stone weathered by the flame");
        test.expect(amount(11, BREAD) == 4, "the second fan treatment bakes the washed rice dough");
        test.expect(amount(12, DOUGH) == 17, "a double-length batch uses the whole stack once");
        test.expect(amount(TOP_UP, "Food_Popcorn") == 1 && amount(TOP_UP, KERNELS) == 0,
            "a partial batch starts when the missing ingredient arrives");
        test.expect(amount(4, KERNELS) == 1 && amount(4, "Food_Popcorn") == 2, "no second pass consumes the leftover kernel");
        for (int i = 0; i < LINES.size(); i++) {
            KineticSource.set(world, lane(i), y, z + 1, 0);
        }
        test.log("checked fan nozzles, screens, haunting, mixed products and bakery recipes");
    }
}
