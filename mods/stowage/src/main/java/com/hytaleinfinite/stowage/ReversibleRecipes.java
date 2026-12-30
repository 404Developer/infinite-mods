package com.hytaleinfinite.stowage;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Read a recipe pair as a price only when neither direction spends anything else. */
final class ReversibleRecipes {
    private ReversibleRecipes() {}

    record Row(String from, int cost, String to, int output, String bench) {}
    private record Pair(String lower, String upper) {}
    private static final class Direction {
        final Set<String> pack = new HashSet<>(), unpack = new HashSet<>();
        final Set<Integer> prices = new HashSet<>();
    }

    static Map<String, Compaction.Recipe> read(Map<String, Compaction.Recipe> explicit) {
        var rows = new ArrayList<Row>();
        for (var recipe : CraftingRecipe.getAssetMap().getAssetMap().values()) collect(recipe, rows);
        return resolve(rows, explicit);
    }

    static void collect(CraftingRecipe recipe, List<Row> rows) {
        if (recipe == null || recipe.getInput() == null || recipe.getInput().length != 1
                || recipe.getOutputs() == null || recipe.getOutputs().length != 1
                || recipe.getTimeSeconds() != 0 || recipe.isKnowledgeRequired() || recipe.getRequiredMemoriesLevel() > 1
                || MachineRecipes.burnsFuel(recipe) || MachineRecipes.heat(recipe) != MachineRecipes.Heat.NONE) return;
        var in = recipe.getInput()[0];
        var out = recipe.getOutputs()[0];
        var primary = recipe.getPrimaryOutput();
        // Embedded recipes may use a recipe-only item as the primary display
        // (Life Essence x100). Only getOutputs() pays actual crafting products.
        if (!simple(in) || !simple(out) || !simple(primary) || primary.getQuantity() != out.getQuantity()) return;
        var benches = recipe.getBenchRequirement();
        if (benches == null || benches.length == 0) {
            rows.add(new Row(in.getItemId(), in.getQuantity(), out.getItemId(), out.getQuantity(), ""));
            return;
        }
        for (var bench : benches) {
            if (bench != null && bench.type == BenchType.Crafting && bench.id != null && !bench.id.isBlank()
                    && bench.requiredTierLevel <= 1
                    && (bench.requiredAugmentTags == null || bench.requiredAugmentTags.length == 0))
                rows.add(new Row(in.getItemId(), in.getQuantity(), out.getItemId(), out.getQuantity(), bench.id));
        }
    }

    private static boolean simple(MaterialQuantity quantity) {
        return quantity != null && quantity.getItemId() != null && quantity.getQuantity() > 0
            && quantity.getResourceTypeId() == null && quantity.getTagIndex() == Integer.MIN_VALUE
            && (quantity.getMetadata() == null || quantity.getMetadata().isEmpty())
            && (quantity.getExcludedItemIds() == null || quantity.getExcludedItemIds().isEmpty());
    }

    static Map<String, Compaction.Recipe> resolve(List<Row> rows, Map<String, Compaction.Recipe> explicit) {
        var prices = new HashMap<Pair, Direction>();
        for (var row : rows) {
            if (row.cost < 1 || row.output < 1 || row.cost == row.output || row.from.equals(row.to)
                    || Math.min(row.cost, row.output) != 1) continue;
            boolean pack = row.cost > 1;
            var pair = pack ? new Pair(row.from, row.to) : new Pair(row.to, row.from);
            var d = prices.computeIfAbsent(pair, ignored -> new Direction());
            d.prices.add(Math.max(row.cost, row.output));
            (pack ? d.pack : d.unpack).add(row.bench);
        }
        var forward = new HashMap<String, Set<String>>();
        var backward = new HashMap<String, Set<String>>();
        prices.forEach((pair, d) -> {
            if (d.pack.stream().noneMatch(d.unpack::contains)) return;
            forward.computeIfAbsent(pair.lower, ignored -> new HashSet<>()).add(pair.upper);
            backward.computeIfAbsent(pair.upper, ignored -> new HashSet<>()).add(pair.lower);
        });

        var result = new HashMap<String, Compaction.Recipe>();
        Set<String> registered = new HashSet<>();
        explicit.values().forEach(recipe -> registered.add(recipe.id()));
        // Start only at an unambiguous base. Reject the entire component on
        // a fork, merge, cycle, fourth form, conflicting price or explicit claim.
        chains: for (var base : forward.keySet()) {
            if (backward.containsKey(base) || explicit.containsKey(base)) continue;
            var items = new ArrayList<String>();
            var ratios = new ArrayList<Integer>();
            items.add(base);
            var lower = base;
            while (forward.containsKey(lower)) {
                var successors = forward.get(lower);
                if (items.size() >= 3 || successors.size() != 1) continue chains;
                var upper = successors.iterator().next();
                var options = prices.get(new Pair(lower, upper)).prices;
                if (backward.get(upper).size() != 1 || options.size() != 1 || explicit.containsKey(upper)) continue chains;
                items.add(upper);
                ratios.add(options.iterator().next());
                lower = upper;
            }
            String key = String.join("/", items) + "/" + ratios;
            String id = "Stowage:Craft_" + UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
            if (registered.contains(id)) continue;
            try {
                var recipe = new Compaction.Recipe(id, items, ratios);
                items.forEach(item -> result.put(item, recipe));
            } catch (IllegalArgumentException unsupported) {
                // Other assets need not meet the size and identifier limits of our save format.
            }
        }
        return Map.copyOf(result);
    }
}
