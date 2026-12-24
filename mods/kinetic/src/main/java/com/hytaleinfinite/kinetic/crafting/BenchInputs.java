package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import javax.annotation.Nullable;

/** Imported bench bills describe plain stock. An item ID alone does not rule out cargo, wear or stored power. */
public final class BenchInputs {
    private BenchInputs() {}

    public static boolean plain(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && stack.isValid() && stack.getQuantity() <= stack.getItem().getMaxStack()
            && stack.equals(new ItemStack(stack.getItemId(), stack.getQuantity()));
    }

    public static boolean crafting(CraftingRecipe recipe) {
        var requirements = recipe.getBenchRequirement();
        if (requirements != null) {
            for (var requirement : requirements) if (requirement.type == BenchType.Crafting) return true;
        }
        return false;
    }
}
