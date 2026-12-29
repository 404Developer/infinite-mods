package com.hytaleinfinite.stowage;

import com.hypixel.hytale.builtin.adventure.memories.MemoriesPlugin;
import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.bench.ProcessingBench;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Server-owned recipe book. One field or ordinary bench, no borrowed augments or client prices. */
record ProcessRecipe(CraftingRecipe source, String bench, int time, List<MaterialQuantity> needs,
                     List<ItemStack> products, ProcessingBench fire, String key, String search) {
    private static final Map<Fitting, List<ProcessRecipe>> BOOKS = new EnumMap<>(Fitting.class);
    private static final Map<MaterialQuantity, ItemStack> EXAMPLES = new java.util.HashMap<>();
    private static long revision = Long.MIN_VALUE;

    static synchronized List<ProcessRecipe> book(Fitting kind) {
        if (revision != MachineRecipes.revision()) {
            BOOKS.clear();
            EXAMPLES.clear();
            revision = MachineRecipes.revision();
        }
        return BOOKS.computeIfAbsent(kind, ProcessRecipe::collect);
    }

    private static List<ProcessRecipe> collect(Fitting kind) {
        var recipes = new TreeMap<String, ProcessRecipe>();
        switch (kind) {
            case GRID -> {
                add(recipes, kind, "Fieldcraft", BenchType.Crafting, MachineRecipes.crafted("Fieldcraft"), null);
                add(recipes, kind, "Workbench", BenchType.Crafting, MachineRecipes.crafted("Workbench"), null);
            }
            case CUTTER -> {
                add(recipes, kind, "Builders", BenchType.StructuralCrafting, MachineRecipes.structural("Builders"), null);
                add(recipes, kind, "Builders", BenchType.Crafting, MachineRecipes.crafted("Builders"), null);
            }
            case FURNACE, SMOKER, BLAST -> {
                String bench = kind == Fitting.SMOKER ? "Campfire" : "Furnace";
                var block = BlockType.getAssetMap().getAsset("Bench_" + bench);
                if (block != null && block.getBench() instanceof ProcessingBench fire && bench.equals(fire.getId()))
                    add(recipes, kind, bench, BenchType.Processing, MachineRecipes.of(bench), fire);
            }
            default -> {}
        }
        return List.copyOf(recipes.values());
    }

    private static void add(Map<String, ProcessRecipe> book, Fitting kind, String bench, BenchType type,
                            List<CraftingRecipe> recipes, ProcessingBench fire) {
        int tier = kind == Fitting.BLAST ? 2 : 1;
        var level = fire == null ? null : fire.getTierLevel(tier);
        if (tier > 1 && level == null) return;
        float speed = level == null ? 1 : 1 - level.getCraftingTimeReductionModifier();
        for (var recipe : recipes) {
            if (recipe.getId() == null || recipe.getInput() == null || recipe.getInput().length == 0
                    || recipe.getInput().length > 9 || recipe.getPrimaryOutput() == null
                    || recipe.getOutputs() == null || recipe.getOutputs().length == 0 || recipe.getOutputs().length > 6
                    || recipe.isRestrictedByBenchTierLevel(bench, tier) || MachineRecipes.burnsFuel(recipe)
                    || MachineRecipes.heat(recipe) != MachineRecipes.Heat.NONE) continue;
            boolean eligible = false;
            for (var req : recipe.getBenchRequirement()) {
                if (req.type == type && bench.equals(req.id) && req.requiredTierLevel <= tier
                        && (req.requiredAugmentTags == null || req.requiredAugmentTags.length == 0)) eligible = true;
            }
            String result = recipe.getPrimaryOutput().getItemId();
            if (!eligible || result == null || kind == Fitting.CUTTER && !result.startsWith("Rock_")
                    || kind == Fitting.BLAST && (!result.startsWith("Ingredient_Bar_")
                    || recipe.getInput().length != 1 || !String.valueOf(recipe.getInput()[0].getItemId()).startsWith("Ore_"))) continue;
            float seconds = recipe.getTimeSeconds() * speed;
            if (!Float.isFinite(seconds) || seconds < 0 || seconds > 600 || fire != null && seconds <= 0) continue;
            int time = Math.round(seconds * 1000);
            var needs = new ArrayList<MaterialQuantity>();
            var search = new StringBuilder(result);
            var key = new StringBuilder(bench).append(tier).append('/').append(time);
            for (var in : recipe.getInput()) {
                if (in.getQuantity() < 1 || in.getQuantity() > 9999 || in.getMetadata() != null && !in.getMetadata().isEmpty()) break;
                needs.add(in);
                search.append(' ').append(material(in));
                key.append('/').append(MaterialQuantity.CODEC.encode(in, new com.hypixel.hytale.codec.ExtraInfo()));
            }
            if (needs.size() != recipe.getInput().length) continue;
            var products = new ArrayList<ItemStack>();
            for (var out : recipe.getOutputs()) {
                if (out.getItemId() == null || out.getQuantity() <= 0 || MachineRecipes.chance(out) != 1) break;
                var stack = MachineRecipes.product(out);
                if (!Cargo.allowed(stack)) break;
                products.add(stack);
                key.append('>').append(MaterialQuantity.CODEC.encode(out, new com.hypixel.hytale.codec.ExtraInfo()));
            }
            if (products.size() != recipe.getOutputs().length || !products.getFirst().getItemId().equals(result)) continue;
            book.putIfAbsent(recipe.getId(), new ProcessRecipe(recipe, bench, time, List.copyOf(needs),
                List.copyOf(products), fire, key.toString(), normal(search.toString())));
        }
    }

    String id() { return source.getId(); }
    String result() { return products.getFirst().getItemId(); }

    boolean eligible(Carry carry) {
        if (!source.isKnowledgeRequired() && source.getRequiredMemoriesLevel() <= 1) return true;
        if (carry == null) return false;
        var ref = carry.player().getReference();
        if (ref == null || !ref.isValid()) return false;
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        return player != null && (!source.isKnowledgeRequired() || player.getPlayerConfigData().getKnownRecipes().contains(id()))
            && (source.getRequiredMemoriesLevel() <= 1 || MemoriesPlugin.get() != null
            && MemoriesPlugin.get().getMemoriesLevel(carry.world().getGameplayConfig()) >= source.getRequiredMemoriesLevel());
    }

    static String normal(String text) {
        return text.toLowerCase(Locale.ROOT).replace('_', ' ').strip();
    }

    static String material(MaterialQuantity cost) {
        if (cost.getItemId() != null) return cost.getItemId();
        return cost.getResourceTypeId() != null ? cost.getResourceTypeId() : "Tag " + cost.getTagIndex();
    }

    static boolean matches(MaterialQuantity cost, String pin, ItemStack item) {
        return !ItemStack.isEmpty(item) && (pin.isEmpty() || pin.equals(item.getItemId()))
            && !cost.isItemExcluded(item.getItemId()) && CraftingManager.matches(cost.clone(1), item);
    }

    static boolean plain(ItemStack item) {
        return Cargo.automatic(item) && Cargo.same(item, new ItemStack(item.getItemId()));
    }

    static int fuel(ItemStack sample) {
        if (!plain(sample)) return 0;
        var item = sample.getItem();
        if (item.getResourceTypes() != null) for (var type : item.getResourceTypes()) {
            if ("Fuel".equals(type.id)) {
                double ms = item.getFuelQuality() * 1000.0;
                return ms >= 1 && ms <= 600000 ? (int) ms : 0;
            }
        }
        return 0;
    }

    static synchronized ItemStack example(MaterialQuantity cost) {
        return EXAMPLES.computeIfAbsent(cost, need -> {
            for (var candidate : Item.getAssetMap().getAssetMap().keySet()) {
                var item = new ItemStack(candidate);
                if (matches(need, "", item) && plain(item)) return item.withQuantity(need.getQuantity());
            }
            return ItemStack.EMPTY;
        });
    }

    static ItemStack sample(String id) {
        return id == null || id.isBlank() || Item.getAssetMap().getAsset(id) == null ? null : new ItemStack(id);
    }
}
