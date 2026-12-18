package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.assembly.AssemblySteps;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/** The primary product selects the recipe. A chance byproduct never qualifies a cut. */
public final class SawCuts {
    private SawCuts() {}

    @Nullable
    static MaterialQuantity product(CraftingRecipe recipe) {
        MaterialQuantity primary = recipe.getPrimaryOutput();
        MaterialQuantity[] outputs = recipe.getOutputs();
        if (outputs != null && outputs.length != 0) {
            // The quantities actually made come from the output list. The primary names the result.
            String id = primary == null ? null : primary.getItemId();
            primary = null;
            for (MaterialQuantity output : outputs) {
                if (id == null || id.equals(output.getItemId())) {
                    primary = output;
                    break;
                }
            }
        }
        return primary == null || primary.getItemId() == null || primary.getQuantity() < 1 ? null : primary;
    }

    private record Cuts(long revision, boolean automatic, List<CraftingRecipe> recipes,
                        int dedicated, Map<String, CraftingRecipe> byId) {}
    private static volatile Cuts cache;

    private static Cuts cuts() {
        long revision = MachineRecipes.revision();
        boolean automatic = KineticSettings.current().automaticSawRecipes();
        var current = cache;
        if (current != null && current.revision == revision && current.automatic == automatic) return current;
        var recipes = new LinkedHashMap<String, CraftingRecipe>();
        for (var recipe : MachineRecipes.of(Saw.RECIPES)) {
            if (valid(recipe)) recipes.put(recipe.getId(), recipe);
        }
        int dedicated = recipes.size();
        if (automatic) {
            for (var recipe : MachineRecipes.automatic(BenchType.StructuralCrafting)) {
                if (valid(recipe)) recipes.putIfAbsent(recipe.getId(), recipe);
            }
        }
        cache = current = new Cuts(revision, automatic, List.copyOf(recipes.values()), dedicated, Map.copyOf(recipes));
        return current;
    }

    private static boolean valid(CraftingRecipe recipe) {
        var input = recipe.getInput();
        if (input == null || input.length != 1 || input[0].getQuantity() < 1 || product(recipe) == null) return false;
        var output = MachineRecipes.product(product(recipe));
        return output != null && output.isValid() && output.getItem() != null;
    }

    static int needed(CraftingRecipe recipe) {
        return recipe.getInput()[0].getQuantity();
    }

    private static boolean accepts(CraftingRecipe recipe, ItemStack stock) {
        return needed(recipe) <= stock.getQuantity() && AssemblySteps.ready(recipe, stock)
            && CraftingManager.matches(recipe.getInput()[0], stock);
    }

    /** Also used by the Probe to suggest stock for a sample, even on an empty table. */
    static List<CraftingRecipe> making(String item) {
        return matching(null, item);
    }

    /** Use the recipe list's stable order, including cuts added by packs. */
    public static List<CraftingRecipe> matching(@Nullable ItemStack stack, String filter) {
        return matching(stack, filter, null);
    }

    static List<CraftingRecipe> matching(@Nullable ItemStack stack, String filter, @Nullable HandlingFilter rule) {
        if (stack != null && (ItemStack.isEmpty(stack) || stack.getItem() == null)) return List.of();
        var offered = stack == null ? null : stack.withQuantity(stack.getItem().getMaxStack());
        var cuts = cuts();
        List<CraftingRecipe> choices = new ArrayList<>();
        var seen = new HashSet<String>();
        for (int i = 0; i < cuts.recipes.size(); i++) {
            // Keep an established production line stable. A sample or card also searches the building bench.
            if (i == cuts.dedicated && stack != null && rule == null && filter.isEmpty()) break;
            CraftingRecipe recipe = cuts.recipes.get(i);
            MaterialQuantity output = product(recipe);
            if (!filter.isEmpty() && !filter.equals(output.getItemId())) continue;
            if (offered != null && !accepts(recipe, offered)) continue;
            if (rule != null && !rule.accepts(MachineRecipes.product(output))) continue;
            if (stack != null && !seen.add(output.getItemId())) continue;
            choices.add(recipe);
        }
        return choices;
    }

    /** Recheck the saved job against the current pack. A removed cut lets the input through. */
    @Nullable
    static CraftingRecipe resume(@Nullable ItemStack stack, @Nullable String id, int jobs) {
        if (ItemStack.isEmpty(stack) || "".equals(id)) {
            return null;
        }
        if (id == null) {
            // Tables saved before filters had at most one cut. Don't recut a passing stone.
            List<CraftingRecipe> choices = matching(stack, "");
            return choices.size() == 1 && needed(choices.getFirst()) == stack.getQuantity() ? choices.getFirst() : null;
        }
        CraftingRecipe recipe = cuts().byId.get(id);
        return recipe != null && (long) needed(recipe) * jobs == stack.getQuantity() && accepts(recipe, stack) ? recipe : null;
    }
}
