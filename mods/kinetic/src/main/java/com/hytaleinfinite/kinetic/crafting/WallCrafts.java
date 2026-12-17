package com.hytaleinfinite.kinetic.crafting;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/** Unordered bench recipes. One real ingredient per face and exactly one finished stack at the outlet. */
public final class WallCrafts {
    private record Job(List<MaterialQuantity> costs, ItemStack made) {}

    private record Index(long revision, boolean automatic, Map<Integer, List<Job>> bySize, List<CraftingRecipe> recipes) {}
    private static volatile Index known;

    private WallCrafts() {}

    public static List<CraftingRecipe> recipes() {
        return index().recipes();
    }

    private static Index index() {
        long revision = MachineRecipes.revision();
        boolean automatic = KineticSettings.current().automaticWallRecipes();
        Index current = known;
        if (current != null && current.revision == revision && current.automatic == automatic) return current;
        var bySize = new HashMap<Integer, List<Job>>();
        var recipes = new ArrayList<CraftingRecipe>();
        if (automatic) {
            for (var recipe : MachineRecipes.automatic(BenchType.Crafting)) {
                var job = prepare(recipe);
                if (job == null) continue;
                bySize.computeIfAbsent(job.costs().size(), k -> new ArrayList<>()).add(job);
                recipes.add(recipe);
            }
        }
        known = current = new Index(revision, automatic, bySize, List.copyOf(recipes));
        return current;
    }

    @Nullable
    private static Job prepare(CraftingRecipe recipe) {
        var outputs = recipe.getOutputs();
        if (MachineRecipes.burnsFuel(recipe) || MachineRecipes.heat(recipe) != MachineRecipes.Heat.NONE
            || outputs == null || outputs.length != 1 || outputs[0].getItemId() == null || outputs[0].getQuantity() <= 0
            || MachineRecipes.chance(outputs[0]) != 1) return null;
        var made = outputs[0].toItemStack();
        if (ItemStack.isEmpty(made) || !made.isValid() || made.getItem() == null
            || made.getQuantity() > made.getItem().getMaxStack()) return null;
        List<MaterialQuantity> costs = new ArrayList<>();
        for (var amount : MachineRecipes.ingredients(recipe)) {
            int n = amount.getQuantity();
            if (n <= 0 || n > 81 - costs.size() || amount.getMetadata() != null && !amount.getMetadata().isEmpty()) return null;
            var one = amount.clone(1);
            for (int i = 0; i < n; i++) costs.add(one);
        }
        return costs.isEmpty() ? null : new Job(List.copyOf(costs), made);
    }

    /** Rematch an earlier resource if an overlapping or more specific requirement needs its slot. */
    private static boolean assign(List<MaterialQuantity> costs, int index, List<ItemStack> goods, int[] slots, int[] seen, int pass) {
        var cost = costs.get(index);
        for (int i = 0; i < goods.size(); i++) {
            if (seen[i] == pass || !CraftingManager.matches(cost, goods.get(i))) continue;
            seen[i] = pass;
            if (slots[i] < 0 || assign(costs, slots[i], goods, slots, seen, pass)) {
                slots[i] = index;
                return true;
            }
        }
        return false;
    }

    @Nullable
    public static ItemStack find(List<ItemStack> goods, String product) {
        if (goods.isEmpty() || goods.size() > 81) return null;
        for (var stack : goods) if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1 || !stack.isValid()) return null;
        int[] slots = new int[goods.size()], seen = new int[goods.size()];
        jobs: for (var job : index().bySize.getOrDefault(goods.size(), List.of())) {
            if (!product.isEmpty() && !job.made().getItemId().equals(product)) continue;
            Arrays.fill(slots, -1);
            Arrays.fill(seen, 0);
            for (int i = 0; i < goods.size(); i++) {
                if (!assign(job.costs(), i, goods, slots, seen, 1 + i)) continue jobs;
            }
            return job.made();
        }
        return null;
    }

    /** A busy or unmatched wall can see the same complete set of slots for many world ticks. */
    record Match(long revision, String product, List<ItemStack> goods, @Nullable ItemStack made) {}

    @Nullable
    static ItemStack resolve(MechanicalCrafter outlet, List<ItemStack> goods) {
        var old = outlet.match;
        long revision = MachineRecipes.revision();
        if (old == null || old.revision != revision || !outlet.product.equals(old.product) || !old.goods.equals(goods)) {
            outlet.match = new Match(revision, outlet.product, List.copyOf(goods), find(goods, outlet.product));
        }
        return outlet.match.made;
    }
}
