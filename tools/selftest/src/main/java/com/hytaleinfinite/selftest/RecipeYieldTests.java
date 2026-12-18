package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.logistics.Depots;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** Real processing recipes carried by the test pack only. No test depends on a random outcome. */
record RecipeYieldTests(SelfTest test, World world, int x, int y, int z) {
    private static final String INPUT = "SelfTest_Thin_Cable";
    private static final String PLATE = "Kinetic_Plate_Iron";
    private static final String SALT = "Ingredient_Salt";

    private void capacity() {
        var buffer = new SimpleItemContainer((short) 2);
        var plate = new ItemStack(PLATE);
        int limit = plate.getItem().getMaxStack();
        var existing = plate.withQuantity(limit - 1);
        buffer.setItemStackForSlot((short) 0, existing);
        var salt = new ItemStack(SALT);
        test.expect(Containers.fits(buffer, List.of(plate, salt)) && Containers.fits(buffer, List.of(salt, plate)),
            "a partial stack and a spare slot accept both products in either order");
        test.expect(!Containers.fits(buffer, List.of(plate, salt, plate))
                && !Containers.fits(buffer, List.of(plate.withMetadata("Batch", Codec.INTEGER, 8), salt)),
            "repeated and independently marked stacks compete for the same remaining capacity");
        test.expect(Containers.stacks(buffer).equals(List.of(existing)) && Containers.fits(buffer, List.of()),
            "checking all yields and an empty outcome leaves the original inventory intact");
    }

    private void deploy(int lane, String work, boolean succeeds) {
        int at = x + lane;
        var supply = new ItemStack("Ingredient_Bar_Copper", 3);
        test.step(5, () -> {
            test.place(at, y, z, "Kinetic_Depot", UP);
            test.place(at, y + 2, z, Deployer.BLOCK, UP);
            test.place(at, y + 3, z, "Kinetic_Creative_Motor", DOWN);
        });
        test.step(12, () -> {
            var arm = ItemLookup.find(world, at, y + 2, z, UP);
            var top = Depots.at(world, at, y, z);
            KineticSource.set(world, at, y + 3, z, 128);
            test.expect(arm != null && arm.insert(supply, false) == 3
                    && top != null && top.port(null).insert(new ItemStack(work), false) == 1,
                "supply a two-part application to " + work);
        });
        test.step(132, () -> {
            var arm = Deployer.at(world, at, y + 2, z);
            var top = Depots.at(world, at, y, z);
            test.expect(arm != null && supply.withQuantity(1).equals(arm.hand()) && top != null && ItemStack.isEmpty(top.held()),
                "one deployer job consumes the work and two supplied parts exactly once · " + work);
            var marked = new ItemStack(PLATE).withMetadata("WorkshopLot", Codec.INTEGER, 71);
            test.expect(top != null && top.contents().equals(succeeds ? List.of(marked) : List.of()),
                "deployer output follows its recipe chance without losing the lot · " + work + " · "
                    + (top == null ? "missing" : top.contents()));
        });
    }

    int schedule() {
        deploy(10, INPUT, false);
        deploy(16, "SelfTest_Weak_Motor", true);
        test.step(1, this::capacity);
        test.step(5, () -> {
            test.place(x, y, z, "Kinetic_Depot", UP);
            test.place(x + 5, y, z, "Rock_Stone", UP);
            for (int at : new int[]{x, x + 5}) {
                test.place(at, y + 2, z, "Kinetic_Press", UP);
                test.place(at + 1, y + 2, z, "Kinetic_Creative_Motor", WEST);
            }
        });
        test.step(12, () -> {
            for (int at : new int[]{x, x + 5}) KineticSource.set(world, at + 1, y + 2, z, 256);
            var recipe = MachineRecipes.find("Kinetic_Press", new ItemStack(INPUT));
            if (!test.expect(recipe != null && recipe.getId().equals("SelfTest_Pressing"), "load the press yield recipe")) return;
            var stock = new ItemStack(INPUT, 6);
            var depot = Depots.at(world, x, y, z);
            if (!test.expect(depot != null && depot.port(null).insert(stock, false) == 6, "feed the press six parts")) return;
            for (String item : List.of("Rock_Stone", "Rock_Basalt", "Rock_Salt")) {
                test.expect(depot.make(1, List.of(new ItemStack(item)), false), "occupy one product slot with " + item);
            }
            var possible = MachineRecipes.possible(recipe);
            test.expect(possible.size() == 2 && products(possible, 1) && recipe.getOutputs()[0].getMetadata().containsKey("Chance"),
                "the room check reserves every possible item without leaking or changing the recipe's chance");
            DroppedItems.drop(world, x + 5.5, y + 1.2, z + .5, new ItemStack(INPUT, 3));
        });
        test.step(62, () -> {
            var depot = Depots.at(world, x, y, z);
            if (!test.expect(depot != null && new ItemStack(INPUT, 3).equals(depot.held()) && depot.contents().size() == 4,
                    "one free slot cannot reserve two possible products · " + (depot == null ? "missing" : depot.contents()))) return;
            test.expect(depot.port(null).extract(1, item -> item.getItemId().equals("Rock_Salt"), false) != null,
                "give the press just enough space for both possible products");
        });
        test.step(227, () -> {
            var depot = Depots.at(world, x, y, z);
            var stacks = depot.contents().stream().filter(s -> !s.getItemId().startsWith("Rock_")).toList();
            test.expect(ItemStack.isEmpty(depot.held()) && products(stacks, 3),
                "depot press spends all three parts, strips Chance and preserves the lot · " + stacks);
            var store = world.getEntityStore().getStore();
            var loose = DroppedItems.within(world, new Vector3d(x + 4, y - 2, z - 1), new Vector3d(x + 7, y + 3, z + 2))
                .stream().map(ref -> store.getComponent(ref, ItemComponent.getComponentType()).getItemStack()).toList();
            test.expect(products(loose, 3), "floor pressing uses the same yields without a depot · " + loose);
        });
        return 228;
    }

    private static boolean products(List<ItemStack> items, int count) {
        int plates = 0, salt = 0;
        for (var item : items) {
            if (item.getMetadata() != null && item.getMetadata().containsKey("Chance")) return false;
            if (item.getItemId().equals(PLATE) && Integer.valueOf(57).equals(item.getFromMetadataOrNull("WorkshopLot", Codec.INTEGER))) {
                plates += item.getQuantity();
            } else if (item.getItemId().equals(SALT)) salt += item.getQuantity();
            else return false;
        }
        return plates == count && salt <= count;
    }
}
