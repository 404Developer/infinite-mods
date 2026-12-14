package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.bench.CraftingBench;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Native crafting, separate tabs and bulk yields, including the original recipes. */
final class SolderingTests {
    private static final String ITEM = "Signals_Soldering_Bench";
    private static final String BENCH = "Signals_Soldering";
    private static final String CYCLE = "Blocks/Infinite/Signals/Soldering_Bench.blockyanim";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;

    SolderingTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(300, () -> {
            Blocks.place(world, x, y, z, "air", Direction.UP);
            test.place(x, y, z, ITEM, Direction.UP);
            checkRecipes();
        });
        test.step(307, this::checkBench);
        test.step(310, () -> Blocks.place(world, x, y, z, "air", Direction.UP));
        return 311;
    }

    private void checkBench() {
        Item item = Item.getAssetMap().getAsset(ITEM);
        BlockType rest = Blocks.type(world, x, y, z);
        var block = BlockModule.getComponent(BenchBlock.getComponentType(), world, x, y, z);
        test.expect(item != null && "Items/Infinite/Signals/Soldering_Bench_Held.blockymodel".equals(item.getModel())
                && "Items/Infinite/Signals/Soldering_Bench_Held.png".equals(item.getTexture())
                && ITEM.equals(new ItemStack(ITEM, 1).getBlockKey()),
            "held soldering station uses its own static model, texture and placement key");
        if (!test.expect(block != null && rest != null && rest.getBench() instanceof CraftingBench bench
                && BENCH.equals(bench.getId()) && bench.getType() == BenchType.Crafting && bench.getCategories().length == 3
                && bench.getRootInteraction() != null, "soldering station opens the native three-tab crafting bench")) {
            return;
        }
        BlockType running = rest.getBlockForState("CraftCompleted");
        BlockType once = rest.getBlockForState("CraftCompletedInstant");
        test.expect(rest.getCustomModelAnimation() == null && running != null && once != null
                && running.isLooping() && CYCLE.equals(running.getCustomModelAnimation())
                && !once.isLooping() && CYCLE.equals(once.getCustomModelAnimation()),
            "soldering station moves its iron only for the two native crafting states");
    }

    private void checkRecipes() {
        Map<String, CraftingRecipe> standard = new HashMap<>();
        for (CraftingRecipe recipe : CraftingPlugin.getBenchRecipes(BenchType.Crafting, "Workbench", "Workbench_Tinkering")) {
            if (recipe.getPrimaryOutput() != null && recipe.getPrimaryOutput().getItemId() != null) {
                standard.put(recipe.getPrimaryOutput().getItemId(), recipe);
            }
        }
        test.expect(standard.containsKey(ITEM), "the standard workbench makes a soldering bench");
        Set<String> seen = new HashSet<>();
        for (var tab : Map.of("Signals_Cables", 22, "Signals_Logic", 18, "Signals_Controls", 14).entrySet()) {
            var recipes = CraftingPlugin.getBenchRecipes(BenchType.Crafting, BENCH, tab.getKey());
            test.expect(recipes.size() == tab.getValue(), tab.getKey() + " recipes expected " + tab.getValue() + " got " + recipes.size());
            for (var bulk : recipes) {
                var product = bulk.getPrimaryOutput();
                String id = product.getItemId();
                var original = standard.get(id);
                test.expect(seen.add(id) && !ITEM.equals(id) && bulk.getTimeSeconds() == 1 && original != null
                        && sameIngredients(original, bulk) && bulk.getOutputs().length == 1
                        && bulk.getOutputs()[0].getQuantity() == product.getQuantity(),
                    tab.getKey() + " has a separate bulk recipe for " + id + " with 50% more per input");
            }
        }
        test.expect(seen.containsAll(Set.of("Signals_Channel_Tap", "Signals_Torch", "Signals_Bundled_Gate",
            "Signals_Insulated_Black", "Signals_Bundled_Wire", "Signals_Wire")), "bulk cabling and logic recipes are available");
    }

    private static boolean sameIngredients(CraftingRecipe original, CraftingRecipe bulk) {
        int standardCount = original.getPrimaryOutput().getQuantity();
        int bulkCount = bulk.getPrimaryOutput().getQuantity();
        if (bulkCount <= standardCount || original.getInput().length != bulk.getInput().length) {
            return false;
        }
        var ingredients = new HashMap<String, Integer>();
        for (var input : original.getInput()) {
            ingredients.put(input.getItemId(), input.getQuantity() * bulkCount * 2);
        }
        for (var input : bulk.getInput()) {
            if (!ingredients.remove(input.getItemId(), input.getQuantity() * standardCount * 3)) {
                return false;
            }
        }
        return ingredients.isEmpty();
    }
}
