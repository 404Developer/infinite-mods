package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.List;
import javax.annotation.Nullable;

/** Optional Wall_AB_B0 category on a processing recipe. A is the first input, B the second, 0 a blank. */
public final class WallLayout {
    private static final String PREFIX = "Wall_";

    private WallLayout() {}

    static boolean standard(CraftingRecipe recipe) {
        return tagged(recipe, "Kinetic_Default");
    }

    public static boolean mirrors(CraftingRecipe recipe) {
        return !tagged(recipe, "NoMirror");
    }

    private static boolean tagged(CraftingRecipe recipe, String tag) {
        if (recipe.getBenchRequirement() != null) for (var bench : recipe.getBenchRequirement()) {
            if (bench.type != BenchType.Processing || !MechanicalCrafters.BLOCK.equals(bench.id) || bench.categories == null) continue;
            for (String category : bench.categories) if (tag.equals(category)) return true;
        }
        return false;
    }

    /** Empty means any arrangement. Invalid layouts are rejected instead of quietly becoming unordered. */
    @Nullable
    public static List<String> rows(CraftingRecipe recipe) {
        List<String> rows = List.of();
        if (recipe.getBenchRequirement() == null) return rows;
        for (var bench : recipe.getBenchRequirement()) {
            if (bench.type != BenchType.Processing || !MechanicalCrafters.BLOCK.equals(bench.id) || bench.categories == null) continue;
            for (String category : bench.categories) {
                if (category == null || !category.startsWith(PREFIX)) continue;
                if (!rows.isEmpty()) return null;
                rows = List.of(category.substring(PREFIX.length()).split("_", -1));
                if (!valid(rows, MachineRecipes.ingredients(recipe))) return null;
            }
        }
        return rows;
    }

    private static boolean valid(List<String> rows, List<MaterialQuantity> inputs) {
        int width = rows.getFirst().length();
        if (rows.size() > 9 || width < 1 || width > 9 || inputs.size() > 26) return false;
        int[] counts = new int[inputs.size()];
        int sides = 0;
        for (int y = 0; y < rows.size(); y++) {
            String row = rows.get(y);
            if (row.length() != width) return false;
            for (int x = 0; x < width; x++) {
                char slot = row.charAt(x);
                if (slot == '0') continue;
                int index = slot - 'A';
                if (index < 0 || index >= counts.length) return false;
                counts[index]++;
                if (x == 0) sides |= 1;
                if (x == width - 1) sides |= 2;
                if (y == 0) sides |= 4;
                if (y == rows.size() - 1) sides |= 8;
            }
        }
        for (int i = 0; i < counts.length; i++) if (counts[i] != inputs.get(i).getQuantity()) return false;
        return sides == 15;
    }

    static boolean matches(List<String> rows, List<MaterialQuantity> units, List<ItemStack> cells, int width, boolean mirrors) {
        if (width != rows.getFirst().length() || rows.size() * width != cells.size()) return false;
        orientations: for (boolean mirror : new boolean[]{false, true}) {
            if (mirror && !mirrors) break;
            for (int i = 0; i < cells.size(); i++) {
                int x = i % width;
                char slot = rows.get(i / width).charAt(mirror ? width - 1 - x : x);
                var stack = cells.get(i);
                if (slot == '0' ? !ItemStack.isEmpty(stack)
                    : ItemStack.isEmpty(stack) || !CraftingManager.matches(units.get(slot - 'A'), stack)) continue orientations;
            }
            return true;
        }
        return false;
    }
}
