package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** A portable 3 by 3 bill of materials. Empty strings denote empty cells, never cargo. */
public final class CraftingGrid {
    private CraftingGrid() {}

    /** Derive the same layout even when several packagers sent ingredients in a different order. */
    public static List<String> pattern(String product, List<ItemStack> goods) {
        if (product.isEmpty() || goods.isEmpty()) return List.of();
        var units = new ArrayList<ItemStack>(9);
        for (var item : goods) {
            if (ItemStack.isEmpty(item) || item.getQuantity() > 9 - units.size()) return List.of();
            for (int i = 0; i < item.getQuantity(); i++) units.add(item.withQuantity(1));
        }
        // Preserve label, wear and charge while deriving a deterministic stamp.
        units.sort(Comparator.comparing(ItemStack::getItemId));
        String[] grid = new String[9];
        var layout = WallCrafts.stamp(units, product);
        if (!layout.isEmpty()) return layout;
        for (int h = 1; h <= 3; h++) for (int w = 1; w <= 3; w++) {
            if (h * w < units.size()) continue;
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
