package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Bound each load by the input stack and by the slots needed even if every byproduct succeeds. */
final class ProcessingBatch {
    private ProcessingBatch() {}

    static int jobs(CraftingRecipe recipe, ItemStack feed, int cost, int slots) {
        int most = Math.min(999, Math.min(feed.getQuantity(), feed.getItem().getMaxStack()) / cost);
        if (most <= 1) return most;
        List<ItemStack> output = CraftingManager.getOutputItemStacks(recipe);
        if (output.isEmpty() || output.size() > slots) return 1;
        int low = 1, high = most;
        while (low < high) {
            int n = (low + high + 1) / 2;
            long used = 0;
            for (var item : output) {
                if (ItemStack.isEmpty(item) || item.getItem() == null || item.getQuantity() > Integer.MAX_VALUE / n) return 1;
                used += Math.ceilDiv((long) item.getQuantity() * n, Math.max(1, item.getItem().getMaxStack()));
            }
            if (used > slots) high = n - 1;
            else low = n;
        }
        return low;
    }

    static List<ItemStack> pressed(List<ItemStack> output, int jobs) {
        if (jobs == 1) return output;
        var stacks = new ArrayList<ItemStack>();
        for (var item : output) {
            int limit = Math.max(1, item.getItem().getMaxStack());
            for (long left = (long) item.getQuantity() * jobs; left > 0; left -= limit)
                stacks.add(item.withQuantity((int) Math.min(left, limit)));
        }
        return stacks;
    }

    static List<ItemStack> cut(CraftingRecipe recipe, int jobs) {
        // Roll the yields independently. The saw merges stackable results into its real exit slots.
        var random = ThreadLocalRandom.current();
        if (jobs == 1) return MachineRecipes.made(recipe, random);
        var stacks = new ArrayList<ItemStack>();
        for (int i = 0; i < jobs; i++) stacks.addAll(MachineRecipes.made(recipe, random));
        return stacks;
    }
}
