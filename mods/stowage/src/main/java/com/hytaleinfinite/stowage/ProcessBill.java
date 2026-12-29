package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** All costs, products and fuel residues for one completion. No reservation or off-inventory escrow. */
final class ProcessBill {
    final ProcessRecipe recipe;
    final List<ItemStack> grid = new ArrayList<>(Collections.nCopies(9, ItemStack.EMPTY));
    final List<ItemStack> outputs;
    final Map<String, Integer> list = new LinkedHashMap<>();
    private final Map<Short, ItemStack> pocket = new LinkedHashMap<>();
    private final Map<Short, Integer> take = new LinkedHashMap<>();
    private final FittingRule rule;
    private final ServiceHost host;
    private final boolean assist;
    String signature, error = "", missing = "";
    boolean unusable;
    int fuel, heat, ash;

    ProcessBill(ProcessRecipe recipe, FittingRule rule, ServiceHost host, boolean assist) {
        this.recipe = recipe;
        this.rule = rule;
        this.host = host;
        this.assist = assist;
        outputs = new ArrayList<>(recipe.products());
        signature = recipe.key();
        var order = rule.work;
        if (recipe.fire() != null && !burn(order)) {
            unusable = true;
            error = "Choose a valid fuel or another recipe.";
            return;
        }
        // Exact and pinned ingredients have priority over open resource groups.
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < recipe.needs().size(); i++) {
                var cost = recipe.needs().get(i);
                String pin = order.recipe.equals(recipe.id()) ? order.grid[i] : "";
                boolean flexible = pin.isEmpty() && cost.getItemId() == null;
                if (flexible != (pass == 1)) continue;
                allocate(i, cost, pin, cost.getQuantity());
            }
        }
        if (!missing.isEmpty()) error = missing;
        else if (!assist) {
            take.forEach(host::debit);
            for (var stack : outputs) if (!host.offer(stack)) {
                error = "No safe room for " + label(stack.getItemId()) + ".";
                break;
            }
        }
    }

    private boolean burn(WorkOrder order) {
        var sample = ProcessRecipe.sample(order.fuel);
        int quality = ProcessRecipe.fuel(sample);
        if (quality == 0) return false;
        fuel = Math.ceilDiv(Math.max(0, recipe.time() - order.heat), quality);
        heat = order.heat + fuel * quality - recipe.time();
        ash = order.ash;
        signature += "/" + order.fuel + "/" + quality;
        var extra = recipe.fire().getExtraOutput();
        if (extra != null && !extra.isIgnoredFuelSource(sample.getItem())) {
            int interval = extra.getPerFuelItemsConsumed();
            if (interval <= 0 || interval > 10000 || ash >= interval || extra.getOutputs() == null) return false;
            int copies = (ash + fuel) / interval;
            ash = (ash + fuel) % interval;
            signature += "/" + interval;
            for (var out : extra.getOutputs()) {
                if (out.getItemId() == null || out.getQuantity() < 1 || MachineRecipes.chance(out) != 1) return false;
                signature += "/" + MaterialQuantity.CODEC.encode(out, new com.hypixel.hytale.codec.ExtraInfo());
                var stack = MachineRecipes.product(out);
                if (!Cargo.allowed(stack) || (long) copies * stack.getQuantity() > stack.getItem().getMaxStack()) return false;
                if (copies > 0) outputs.add(stack.withQuantity(copies * stack.getQuantity()));
            }
        }
        if (outputs.size() > 10) return false;
        if (fuel > 0) allocate(-1, null, order.fuel, fuel);
        return true;
    }

    private boolean matches(MaterialQuantity cost, String pin, ItemStack stack) {
        return ProcessRecipe.plain(stack) && (cost == null ? pin.equals(stack.getItemId())
            : ProcessRecipe.matches(cost, pin, stack) && rule.matches(stack, host.stock));
    }

    private void allocate(int index, MaterialQuantity cost, String pin, int amount) {
        String id = !pin.isEmpty() ? pin : cost.getItemId();
        var shown = ProcessRecipe.sample(id);
        int left = amount;
        for (short i = 0; left > 0 && i < host.stock.getCapacity(); i++) {
            var stack = host.usable(i);
            if (!matches(cost, pin, stack)) continue;
            int n = Math.min(left, host.units(i) - take.getOrDefault(i, 0));
            if (n <= 0) continue;
            take.merge(i, n, Integer::sum);
            list.merge(stack.getItemId(), n, Integer::sum);
            if (shown == null) shown = stack;
            left -= n;
        }
        if (assist) {
            var pockets = host.carry.pockets();
            for (short i = 0; left > 0 && i < pockets.getCapacity(); i++) {
                var stack = pockets.getItemStack(i);
                if (!matches(cost, pin, stack)) continue;
                int used = pocket.containsKey(i) ? pocket.get(i).getQuantity() : 0;
                int n = Math.min(left, stack.getQuantity() - used);
                if (n <= 0) continue;
                pocket.put(i, stack.withQuantity(n + used));
                list.merge(stack.getItemId(), n, Integer::sum);
                if (shown == null) shown = stack;
                left -= n;
            }
            if (shown == null && id == null) {
                var possible = ProcessRecipe.example(cost);
                if (matches(cost, pin, possible)) shown = possible;
            }
        }
        if (left > 0) {
            if (missing.isEmpty()) missing = "Need " + left + " " + label(id == null ? ProcessRecipe.material(cost) : id) + ".";
            if (shown != null) list.merge(shown.getItemId(), left, Integer::sum);
            else list.put("", 0);
        }
        if (index >= 0 && shown != null) grid.set(index, shown.withQuantity(amount));
    }

    String packList() {
        if (host.bag == null || list.isEmpty() || list.containsKey("")) return "Choose a sample for each material first.";
        for (var part : list.entrySet()) {
            var sample = ProcessRecipe.sample(part.getKey());
            if (sample == null || !host.bag.target(sample, Math.max(part.getValue(), Cargo.count(host.bag.targets(), sample))))
                return "Check list space, amounts and samples.";
        }
        return host.save() ? "Packing targets saved for one batch." : "Pack changed. Try again.";
    }

    int toPack() { return pocket.values().stream().mapToInt(ItemStack::getQuantity).sum(); }
    Map<Short, ItemStack> quote() { return Map.copyOf(pocket); }

    String pack() {
        if (!missing.isEmpty() || !error.isEmpty() || pocket.isEmpty()) return "Check your storage for the missing ingredients.";
        var pockets = host.carry.pockets();
        for (var entry : pocket.entrySet()) {
            if (!host.offer(entry.getValue())) return "The whole delivery must fit in this host.";
        }
        var paid = new ArrayList<ItemStack>();
        try {
            for (var entry : pocket.entrySet()) {
                var item = entry.getValue();
                if (!host.live() || !withdraw(pockets, entry.getKey(), item)) return "Storage changed. Check again.";
                paid.add(item);
            }
            if (!host.save()) return "Host changed. Check again.";
            paid.clear();
            return "Packed " + toPack() + " from storage.";
        } finally {
            for (var item : paid) host.carry.recover(item);
        }
    }

    private static boolean withdraw(ItemContainer from, short index, ItemStack item) {
        return Cargo.same(from.getItemStack(index), item)
            && from.removeItemStackFromSlot(index, item, item.getQuantity(), true, true).succeeded();
    }

    static String label(String id) {
        return id.replaceFirst("^(Ingredient_|Stowage_|Food_)", "").replace('_', ' ');
    }
}
