package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.crafting.BenchInputs;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Recipes for a mixer or a press over a basin, including those borrowed from the game's benches. */
public final class Mixes {
    public static final String LIQUID_MIXING = "Kinetic_Liquid_Mixing";
    public static final String COMPACTING = "Kinetic_Compacting";
    private static final String VOLUME = "Millibuckets";

    /** As long as mixing takes, at its quickest, at 1 for a recipe that doesn't say how long it takes. */
    static final float TIME_BASE = 15;

    public record Liquid(String id, int amount, float chance) {
        public Liquid(String id, int amount) { this(id, amount, 1); }

        String describe() {
            return amount + " mB " + FluidContainers.name(id);
        }
    }

    /** Item quantities are separate from the loose liquids that feed or leave the basin. */
    public record Mix(CraftingRecipe recipe, List<MaterialQuantity> ingredients, MachineRecipes.Heat heat,
                      float pace, int size, List<Liquid> take, List<Liquid> give, List<ItemStack> made,
                      boolean automatic, List<Float> chances) {
        public Mix {
            chances = List.copyOf(chances);
            if (!chances.isEmpty() && chances.size() != made.size()) throw new IllegalArgumentException("Mismatched basin yields");
        }

        public Mix(CraftingRecipe recipe, List<MaterialQuantity> ingredients, MachineRecipes.Heat heat,
                   float pace, int size, List<Liquid> take, List<Liquid> give, List<ItemStack> made, boolean automatic) {
            this(recipe, ingredients, heat, pace, size, take, give, made, automatic, List.of());
        }

        public Mix(CraftingRecipe recipe, List<MaterialQuantity> ingredients, MachineRecipes.Heat heat,
                   float pace, int size, List<Liquid> take, List<Liquid> give, List<ItemStack> made) {
            this(recipe, ingredients, heat, pace, size, take, give, made, false);
        }

        public Mix(CraftingRecipe recipe, List<MaterialQuantity> ingredients, MachineRecipes.Heat heat, float pace, int size) {
            this(recipe, ingredients, heat, pace, size, List.of(), List.of(), List.copyOf(MachineRecipes.possible(recipe)),
                false, itemChances(recipe.getOutputs()));
        }

        private static List<Float> itemChances(MaterialQuantity[] outputs) {
            if (outputs == null) return List.of();
            var chances = new ArrayList<Float>();
            boolean variable = false;
            for (var output : outputs) {
                float chance = MachineRecipes.chance(output);
                if (chance <= 0 || output.getItemId() == null || output.getQuantity() <= 0) continue;
                chances.add(chance);
                if (chance < 1) variable = true;
            }
            return variable ? chances : List.of();
        }

        public float itemChance(int index) { return chances.isEmpty() ? 1 : chances.get(index); }

        private List<ItemStack> roll(RandomGenerator random) {
            if (chances.isEmpty()) return made;
            var results = new ArrayList<ItemStack>(made.size());
            for (int i = 0; i < made.size(); i++) {
                float chance = chances.get(i);
                if (chance >= 1 || random.nextFloat() < chance) results.add(made.get(i));
            }
            return results;
        }

        public boolean brewing() {
            return made.isEmpty() && give.size() == 1 && LiquidMeasure.potion(give.getFirst().id());
        }

        public String describe() {
            List<String> products = new ArrayList<>();
            for (int i = 0; i < made.size(); i++) products.add(Format.items(made.get(i)) + odds(itemChance(i)));
            for (var liquid : give) if (liquid.chance() > 0) products.add(liquid.describe() + odds(liquid.chance()));
            return String.join(", ", products);
        }

        private static String odds(float chance) {
            return chance >= 1 ? "" : " (" + Format.number(100 * chance) + "%)";
        }
    }

    /** What each kind of mixer makes, with the lists it was worked out from. */
    private record Known(List<Object> from, List<Mix> mixes) {}

    private static final Map<String, Known> KNOWN = new ConcurrentHashMap<>();

    private Mixes() {}

    /** All a mixer makes, the recipes that take the most things first. */
    @Nonnull
    public static List<Mix> of(@Nonnull Mixer mixer) {
        List<Object> from = new ArrayList<>();
        from.add(MachineRecipes.of(mixer.recipes()));
        from.add(MachineRecipes.of(LIQUID_MIXING));
        for (String bench : mixer.borrows()) {
            from.add(MachineRecipes.crafted(bench));
        }
        from.add(KineticSettings.current().automaticMixing() ? MachineRecipes.automatic(BenchType.Crafting) : List.of());
        from.add(KineticSettings.current().automaticBrewing());
        String key = mixer.recipes() + "|" + mixer.borrows() + "|" + mixer.brews();
        Known known = KNOWN.get(key);
        if (known == null || !sameLists(known.from(), from)) {
            known = new Known(from, work(mixer));
            KNOWN.put(key, known);
        }
        return known.mixes();
    }

    /** Kept separate from the press's one-stack recipes on belts and depots. */
    public static List<Mix> compacting() {
        List<CraftingRecipe> recipes = MachineRecipes.of(COMPACTING);
        List<CraftingRecipe> crafting = KineticSettings.current().automaticPacking()
            ? MachineRecipes.automatic(BenchType.Crafting) : List.of();
        Known known = KNOWN.get(COMPACTING);
        if (known == null || known.from().getFirst() != recipes || known.from().getLast() != crafting) {
            List<Mix> mixes = new ArrayList<>();
            addBatches(mixes, recipes);
            mixes.sort(Comparator.comparingInt(Mix::size).reversed());
            addCrafts(mixes, crafting, true);
            known = new Known(List.of(recipes, crafting), List.copyOf(mixes));
            KNOWN.put(COMPACTING, known);
        }
        return known.mixes();
    }

    private static boolean sameLists(List<Object> a, List<Object> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i) != b.get(i)) {
                return false;
            }
        }
        return true;
    }

    private static List<Mix> work(Mixer mixer) {
        List<Mix> mixes = new ArrayList<>();
        addBatches(mixes, MachineRecipes.of(LIQUID_MIXING));
        for (CraftingRecipe recipe : MachineRecipes.of(mixer.recipes())) {
            List<MaterialQuantity> ingredients = MachineRecipes.ingredients(recipe);
            if (ingredients.isEmpty()) {
                continue;
            }
            float time = recipe.getTimeSeconds();
            // A recipe's time of 5 seconds is as long as one that doesn't say.
            mixes.add(new Mix(recipe, ingredients, MachineRecipes.heat(recipe), time > 0 ? time / 5 : 1, size(ingredients)));
        }
        for (String bench : mixer.borrows()) {
            boolean brewed = mixer.brews().contains(bench);
            for (CraftingRecipe recipe : MachineRecipes.crafted(bench)) {
                List<MaterialQuantity> ingredients = MachineRecipes.ingredients(recipe);
                if (kinds(ingredients) < 2) {
                    continue; // one kind of thing, pressed together: not mixing
                }
                if (labelled(ingredients)) continue;
                MachineRecipes.Heat heat = brewed || MachineRecipes.burnsFuel(recipe) ? MachineRecipes.Heat.HEATED : MachineRecipes.Heat.NONE;
                var item = new Mix(recipe, ingredients, heat, 1, size(ingredients));
                mixes.add(item);
                if (brewed && KineticSettings.current().automaticBrewing()) brew(mixes, item);
            }
        }
        mixes.sort(Comparator.comparingInt(Mix::size).reversed());
        if (KineticSettings.current().automaticMixing()) addCrafts(mixes, MachineRecipes.automatic(BenchType.Crafting), false);
        return List.copyOf(mixes);
    }

    /** Dedicated recipes and existing cooking and alchemy jobs take precedence over generic bench crafts. */
    private static void addCrafts(List<Mix> mixes, List<CraftingRecipe> recipes, boolean press) {
        if (recipes.isEmpty()) return;
        var included = new HashSet<String>();
        var dedicated = new HashSet<String>();
        for (var mix : mixes) {
            included.add(mix.recipe().getId());
            // Bench shortcuts for the same product must not bypass heat, liquids or a staged recipe.
            for (var product : mix.made()) dedicated.add(product.getItemId());
        }
        var automatic = new ArrayList<Mix>();
        for (var recipe : recipes) {
            if (included.contains(recipe.getId()) || MachineRecipes.burnsFuel(recipe)) continue;
            var input = MachineRecipes.ingredients(recipe);
            if (input.isEmpty() || labelled(input)
                || input.stream().anyMatch(p -> p.getQuantity() <= 0 || p.getQuantity() > 999)) continue;
            int cost = size(input), distinct = kinds(input);
            if (cost < 2 || distinct > Basin.SLOTS || press != (distinct == 1 && (cost == 4 || cost == 9))) continue;
            var output = recipe.getOutputs();
            if (output == null || output.length == 0 || output.length > Basin.SLOTS
                || java.util.Arrays.stream(output).anyMatch(p -> p.getItemId() == null || p.getQuantity() <= 0
                    || MachineRecipes.chance(p) != 1)) continue;
            var mix = new Mix(recipe, input, MachineRecipes.heat(recipe), 1, cost, List.of(), List.of(),
                List.copyOf(CraftingManager.getOutputItemStacks(recipe)), true);
            if (mix.made().isEmpty() || mix.made().stream().anyMatch(stack -> ItemStack.isEmpty(stack)
                || dedicated.contains(stack.getItemId())
                || !stack.isValid() || stack.getItem() == null || stack.getQuantity() > stack.getItem().getMaxStack())) continue;
            automatic.add(mix);
        }
        automatic.sort(Comparator.comparingInt(Mix::size).reversed());
        mixes.addAll(automatic);
    }

    private static boolean labelled(List<MaterialQuantity> input) {
        return input.stream().anyMatch(p -> p.getMetadata() != null && !p.getMetadata().isEmpty());
    }

    /** Replace the bottle with one bucket of water or base potion. Preserve the original bottled job. */
    private static void brew(List<Mix> mixes, Mix original) {
        if (original.made().size() != 1 || original.made().getFirst().getQuantity() != 1) return;
        var product = original.made().getFirst();
        var outputs = original.recipe().getOutputs();
        if (!LiquidMeasure.potion(product.getItemId()) || outputs == null || outputs.length != 1
                || outputs[0].getMetadata() != null || MachineRecipes.chance(outputs[0]) != 1) return;
        String base = null;
        var solids = new ArrayList<MaterialQuantity>();
        for (var part : original.ingredients()) {
            String id = part.getItemId();
            if (id == null || !LiquidMeasure.potion(id) && !id.equals("Potion_Empty")
                    && !id.equals("Potion_Empty_Small") && !id.equals("Potion_Empty_Large")) {
                solids.add(part);
                continue;
            }
            if (base != null || part.getQuantity() != 1 || part.getMetadata() != null) return;
            base = LiquidMeasure.potion(id) ? id : "Water";
        }
        if (base == null || solids.isEmpty()) return;
        mixes.add(new Mix(original.recipe(), List.copyOf(solids), MachineRecipes.Heat.HEATED, 1, size(solids) + 1,
            List.of(new Liquid(base, FluidContainers.VOLUME)),
            List.of(new Liquid(product.getItemId(), FluidContainers.VOLUME)), List.of()));
    }

    /**
     * A canister bearing a Millibuckets value stands for loose liquid. An ordinary canister is
     * still an item. Never turn an invalid measure into a free ingredient or a spare container.
     */
    private static void addBatches(List<Mix> mixes, List<CraftingRecipe> recipes) {
        for (CraftingRecipe recipe : recipes) {
            List<MaterialQuantity> items = new ArrayList<>(), products = new ArrayList<>();
            List<Liquid> take = new ArrayList<>(), give = new ArrayList<>();
            if (!split(recipe.getInput(), items, take, false) || !split(recipe.getOutputs(), products, give, true)
                    || products.stream().anyMatch(product -> product.getItemId() == null || product.getQuantity() <= 0)) {
                continue;
            }
            float time = recipe.getTimeSeconds();
            mixes.add(new Mix(recipe, List.copyOf(items), MachineRecipes.heat(recipe), time > 0 ? time / 5 : 1,
                size(items) + take.size(), List.copyOf(take), List.copyOf(give),
                products.stream().map(MachineRecipes::product).toList(), false,
                Mix.itemChances(products.toArray(MaterialQuantity[]::new))));
        }
    }

    private static boolean split(MaterialQuantity[] amounts, List<MaterialQuantity> items, List<Liquid> liquids, boolean output) {
        if (amounts == null || amounts.length == 0) {
            return false;
        }
        for (MaterialQuantity amount : amounts) {
            var metadata = amount.getMetadata();
            if (metadata == null || !metadata.containsKey(VOLUME)) {
                if (!output || MachineRecipes.chance(amount) > 0) items.add(amount);
                continue;
            }
            var value = metadata.get(VOLUME);
            if (!value.isNumber() || amount.getQuantity() != 1 || amount.getItemId() == null || liquids.size() >= 2) {
                return false;
            }
            double mb = value.asNumber().doubleValue();
            String id = FluidContainers.fluid(amount.toItemStack());
            if (id.isEmpty() || mb != Math.rint(mb) || mb <= 0 || mb > FluidContainers.VOLUME
                    || !liquids.isEmpty() && id.equals(liquids.getFirst().id())) {
                return false;
            }
            liquids.add(new Liquid(id, (int) mb, output ? MachineRecipes.chance(amount) : 1));
        }
        return true;
    }

    private static int size(List<MaterialQuantity> ingredients) {
        return ingredients.stream().mapToInt(input -> Math.max(1, input.getQuantity())).sum();
    }

    private static int kinds(List<MaterialQuantity> ingredients) {
        Set<String> kinds = new HashSet<>();
        for (MaterialQuantity input : ingredients) {
            kinds.add(Objects.requireNonNullElse(input.getItemId(), "") + "|" + input.getResourceTypeId() + "|" + input.getTagIndex());
        }
        return kinds.size();
    }

    /** The first of these a basin holds enough for, as hot as it is, with room for what it makes; or null. */
    @Nullable
    public static Mix find(@Nonnull List<Mix> mixes, @Nonnull Basin basin, @Nonnull MachineRecipes.Heat heat) {
        if (!basin.hasInputs() || !basin.isPoured()) {
            return null;
        }
        List<ItemStack> inputs = basin.batch();
        for (Mix mix : mixes) {
            if (heat.suffices(mix.heat()) && plan(mix, basin, inputs) != null) {
                if (mix.automatic() && reserved(mixes, basin, inputs, heat)) return null;
                return mix;
            }
        }
        return null;
    }

    /** Keep a generic bench craft from taking a batch at its working heat while liquid or output space catches up. */
    private static boolean reserved(List<Mix> mixes, Basin basin, List<ItemStack> inputs, MachineRecipes.Heat heat) {
        for (Mix mix : mixes) {
            if (mix.automatic()) break;
            if (!heat.suffices(mix.heat()) || !basin.selects(mix) || mix.ingredients().isEmpty()) continue;
            if (!mix.take().isEmpty() && mix.take().stream().noneMatch(l -> basin.fluids.available(l.id()) > 0)) continue;
            if (take(mix, inputs) != null) return true;
        }
        return false;
    }

    /** Whether a basin holds enough for a mix, as hot as it is, with room for what it makes. */
    static boolean matches(@Nonnull Mix mix, @Nonnull Basin basin, @Nonnull MachineRecipes.Heat heat) {
        return heat.suffices(mix.heat()) && ready(mix, basin);
    }

    /** A mixer can wait with its head down for heat if the same batch is still here. */
    static boolean ready(Mix mix, Basin basin) {
        return plan(mix, basin, basin.batch()) != null;
    }

    /** Reassign a bench bill if the first matching stack carries data. Keep the basin's slot indices. */
    @Nullable
    private static int[] take(Mix mix, List<ItemStack> inputs) {
        var selected = MachineRecipes.take(mix.ingredients(), inputs);
        if (selected == null || !BenchInputs.crafting(mix.recipe())) return selected;
        for (int i = 0; i < selected.length; i++) {
            if (selected[i] == 0 || BenchInputs.plain(inputs.get(i))) continue;
            var plain = new ArrayList<>(inputs);
            plain.replaceAll(stack -> BenchInputs.plain(stack) ? stack : ItemStack.EMPTY);
            return MachineRecipes.take(mix.ingredients(), plain);
        }
        return selected;
    }

    /** One preflight for recipe selection, progress, and the final transaction. */
    @Nullable
    private static int[] plan(Mix mix, Basin basin, List<ItemStack> inputs) {
        if (!basin.isPoured() || !basin.selects(mix) || !basin.fluids.has(mix.take())
                || !basin.fluids.fits(mix.take(), mix.give())) {
            return null;
        }
        // Do not allocate a multi-slot withdrawal plan for every bench recipe on a nearly empty basin.
        for (var ingredient : mix.ingredients()) {
            String item = ingredient.getItemId();
            if (item == null) continue;
            int needed = ingredient.getQuantity();
            for (var stack : inputs) {
                if (!ItemStack.isEmpty(stack) && item.equals(stack.getItemId())) needed -= stack.getQuantity();
                if (needed <= 0) break;
            }
            if (needed > 0) return null;
        }
        int[] taken = take(mix, inputs);
        return taken != null && basin.hasRoomFor(mix.made(), taken) ? taken : null;
    }

    /** Recheck the entire batch at the instant of impact or completion. */
    public static boolean make(@Nonnull Mix mix, @Nonnull Basin basin, @Nonnull MachineRecipes.Heat heat) {
        return make(mix, basin, heat, ThreadLocalRandom.current());
    }

    /** A caller may supply a seeded generator. No roll is made until the whole batch fits. */
    public static boolean make(@Nonnull Mix mix, @Nonnull Basin basin, @Nonnull MachineRecipes.Heat heat,
                               @Nonnull RandomGenerator random) {
        int[] taken = heat.suffices(mix.heat()) ? plan(mix, basin, basin.batch()) : null;
        if (taken == null) {
            return false;
        }
        var products = mix.roll(random);
        basin.use(taken);
        basin.fluids.process(mix.take(), mix.give(), random);
        basin.made(products);
        return true;
    }

    /** Show a complete match first. A missing liquid is useful only if the matching solids are here. */
    public static String status(List<Mix> recipes, Basin basin, MachineRecipes.Heat heat, boolean press) {
        if (!basin.isPoured()) {
            return "Waiting for room to pour out what it made";
        }
        Mix ready = find(recipes, basin, heat);
        if (ready != null) {
            return (press ? "To compact: " : "To mix: ") + ready.describe();
        }
        List<ItemStack> inputs = basin.batch();
        String missing = null;
        for (Mix mix : recipes) {
            if (mix.automatic() && missing != null) break;
            if (!basin.selects(mix) || take(mix, inputs) == null) {
                continue;
            }
            if (!basin.fluids.has(mix.take())) {
                if (missing == null && (!mix.ingredients().isEmpty()
                        || mix.take().stream().anyMatch(liquid -> basin.fluids.available(liquid.id()) > 0))) {
                    for (Liquid liquid : mix.take()) {
                        int shortBy = liquid.amount() - basin.fluids.available(liquid.id());
                        if (shortBy > 0) {
                            missing = "Needs " + new Liquid(liquid.id(), shortBy).describe() + " for " + mix.describe();
                            break;
                        }
                    }
                }
                continue;
            }
            if (!heat.suffices(mix.heat())) {
                String how = mix.heat() == MachineRecipes.Heat.SUPERHEATED ? "heating fiercely" : "heating";
                return "The basin needs " + how + ", to " + (press ? "compact" : "mix") + " what's in it";
            }
            return basin.fluids.fits(mix.take(), mix.give()) ? "Make room for items · " + mix.describe()
                : "Pump out liquid products · " + mix.describe();
        }
        if (missing != null) {
            return missing;
        }
        if (!basin.filter().isEmpty()) {
            return "Waiting for ingredients matching the product filter";
        }
        return press ? "Nothing to compact" : "Nothing to mix";
    }

    /**
     * How long a mixer turning at {@code rpm} takes to mix, once its head is down, in seconds: a
     * little longer for each halving of its speed from 256 RPM.
     */
    public static float seconds(float rpm, @Nonnull Mix mix) {
        int over = Math.max(1, (int) (512 / Math.max(1, Math.abs(rpm))));
        int halvings = 31 - Integer.numberOfLeadingZeros(over);
        int ticks = Math.clamp(halvings * (int) Math.ceil(mix.pace() * TIME_BASE) + 1, 1, 512);
        return ticks / 20f;
    }
}
