package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** An allocation against a single read of the bag. A tagged or loaded item cannot be spent as plain material. */
final class BoardSupplies {
    private final ItemStack[] before;
    private final int[] spare;
    private final boolean[][] accepts;
    private final int[][] reserved;
    private final int[] assigned;
    private final boolean[] rows, slots;
    private final List<RecipeBoard.Input> cost;

    BoardSupplies(List<RecipeBoard.Input> cost, ItemContainer items, RecipeBoard.Site site) {
        this.cost = cost;
        int n = items == null ? 0 : items.getCapacity();
        before = new ItemStack[n];
        slots = new boolean[n];
        spare = new int[n];
        rows = new boolean[cost.size()];
        assigned = new int[cost.size()];
        accepts = new boolean[cost.size()][n];
        reserved = new int[cost.size()][n];
        for (short i = 0; i < n; i++) {
            var stack = items.getItemStack(i);
            if (ItemStack.isEmpty(stack) || !stack.isValid() || stack.getQuantity() > stack.getItem().getMaxStack()
                    || !stack.equals(new ItemStack(stack.getItemId(), stack.getQuantity()))) continue;
            before[i] = stack;
            spare[i] = stack.getQuantity();
            for (int row = 0; row < cost.size(); row++) {
                MaterialQuantity one = cost.get(row).one();
                accepts[row][i] = CraftingManager.matches(one, stack) && (site == null || site.allowsInput(row, stack));
            }
        }
    }

    /** Give named items first choice. Reroute a previous reservation when two material groups overlap. */
    boolean reserve(int crafts) {
        for (int i = 0; i < spare.length; i++) spare[i] = before[i] == null ? 0 : before[i].getQuantity();
        boolean enough = true;
        for (int i = 0; i < cost.size(); i++) Arrays.fill(reserved[i], 0);
        for (int row = 0; row < cost.size(); row++) {
            int need = cost.get(row).amount() * crafts;
            assigned[row] = 0;
            while (assigned[row] < need) {
                Arrays.fill(rows, false);
                Arrays.fill(slots, false);
                int moved = route(row, need - assigned[row]);
                if (moved == 0) break;
                assigned[row] += moved;
            }
            if (assigned[row] < need) enough = false;
        }
        return enough;
    }

    private int route(int row, int amount) {
        if (rows[row]) return 0;
        rows[row] = true;
        for (int i = 0; i < spare.length; i++) {
            if (!accepts[row][i] || slots[i] || spare[i] == 0) continue;
            int take = Math.min(spare[i], amount);
            reserved[row][i] += take;
            spare[i] -= take;
            return take;
        }
        for (int i = 0; i < spare.length; i++) {
            if (!accepts[row][i] || slots[i]) continue;
            slots[i] = true;
            for (int old = 0; old < cost.size(); old++) {
                if (reserved[old][i] == 0 || rows[old]) continue;
                int moved = route(old, Math.min(reserved[old][i], amount));
                if (moved == 0) continue;
                reserved[old][i] -= moved;
                reserved[row][i] += moved;
                return moved;
            }
        }
        return 0;
    }

    List<BlueprintStation.Material> report() {
        var result = new ArrayList<BlueprintStation.Material>();
        for (int row = 0; row < cost.size(); row++) {
            String sample = cost.get(row).example();
            int available = assigned[row];
            for (int i = 0; i < before.length; i++) {
                if (!accepts[row][i]) continue;
                available += spare[i];
                if (reserved[row][i] > 0) sample = before[i].getItemId();
            }
            result.add(new BlueprintStation.Material(sample, cost.get(row).amount(), available));
        }
        return result;
    }

    boolean spend(ItemContainer items, List<ItemStack> paid) {
        if (items.getCapacity() != before.length) return false;
        for (short i = 0; i < before.length; i++) {
            var stack = before[i];
            int take = stack == null ? 0 : stack.getQuantity() - spare[i];
            if (take <= 0) continue;
            if (!stack.equals(items.getItemStack(i))
                    || !items.removeItemStackFromSlot(i, stack, take, true, true).succeeded()) return false;
            paid.add(stack.withQuantity(take));
        }
        return true;
    }
}
