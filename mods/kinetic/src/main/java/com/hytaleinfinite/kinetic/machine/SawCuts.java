package com.hytaleinfinite.kinetic.machine;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import java.util.ArrayList;
import java.util.List;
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

    private static boolean single(CraftingRecipe recipe) {
        var input = recipe.getInput();
        return input != null && input.length == 1 && input[0].getQuantity() == 1;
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
        List<CraftingRecipe> choices = new ArrayList<>();
        for (CraftingRecipe recipe : MachineRecipes.of(Saw.RECIPES)) {
            MaterialQuantity output = product(recipe);
            if (output == null || !filter.isEmpty() && !filter.equals(output.getItemId())) {
                continue;
            }
            if (single(recipe) && (stack == null || CraftingManager.matches(recipe.getInput()[0], stack))
                && (rule == null || rule.accepts(output.toItemStack()))) {
                choices.add(recipe);
            }
        }
        return choices;
    }

    /** Recheck the saved job against the current pack. A removed cut lets the input through. */
    @Nullable
    static CraftingRecipe resume(@Nullable ItemStack stack, @Nullable String id) {
        if (ItemStack.isEmpty(stack) || "".equals(id)) {
            return null;
        }
        if (id == null) {
            // Tables saved before filters had at most one cut. Don't recut a passing stone.
            List<CraftingRecipe> choices = matching(stack, "");
            return choices.size() == 1 ? choices.getFirst() : null;
        }
        for (CraftingRecipe recipe : MachineRecipes.of(Saw.RECIPES)) {
            if (id.equals(recipe.getId()) && single(recipe) && product(recipe) != null
                    && CraftingManager.matches(recipe.getInput()[0], stack)) {
                return recipe;
            }
        }
        return null;
    }
}
