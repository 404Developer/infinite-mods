package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A portable 3 by 3 bill of materials. Empty strings denote empty cells, never cargo. */
public final class CraftingGrid {
    private CraftingGrid() {}

    /** Derive the same layout even when several packagers sent ingredients in a different order. */
    public static List<String> pattern(String product, List<ItemStack> goods) {
        if (product.isEmpty() || goods.isEmpty()) return List.of();
        Map<String, Integer> counts = new TreeMap<>();
        int total = 0;
        for (var item : goods) {
            if (ItemStack.isEmpty(item) || item.getQuantity() > 9 - total) return List.of();
            counts.merge(item.getItemId(), item.getQuantity(), Integer::sum);
            total += item.getQuantity();
        }
        String[] grid = new String[9];
        var units = new ArrayList<ItemStack>(total);
        counts.forEach((id, n) -> {
            for (int i = 0; i < n; i++) units.add(new ItemStack(id));
        });
        var layout = WallCrafts.stamp(units, product);
        if (!layout.isEmpty()) return layout;
        for (int h = 1; h <= 3; h++) for (int w = 1; w <= 3; w++) {
            if (h * w < total) continue;
            boolean[] open = new boolean[w * h];
            Arrays.fill(open, true);
            var cells = WallCrafts.arrange(units, product, w, open);
            if (cells == null) continue;
            Arrays.fill(grid, "");
            for (int i = 0; i < cells.length; i++) {
                if (cells[i] != null) grid[3 * (i / w) + i % w] = cells[i].getItemId();
            }
            return List.of(grid);
        }
        return List.of();
    }
}
