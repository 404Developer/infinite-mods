package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Recipes for a mixer or a press over a basin, including those borrowed from the game's benches. */
public final class Mixes {
    public static final String LIQUID_MIXING = "Kinetic_Liquid_Mixing";
    public static final String COMPACTING = "Kinetic_Compacting";
    private static final String VOLUME = "Millibuckets";

    /** As long as mixing takes, at its quickest, at 1 for a recipe that doesn't say how long it takes. */
    static final float TIME_BASE = 15;

    public record Liquid(String id, int amount) {
        String describe() {
            return amount + " mB " + FluidContainers.name(id);
        }
    }

    /** Item quantities are separate from the loose liquids that feed or leave the basin. */
    public record Mix(CraftingRecipe recipe, List<MaterialQuantity> ingredients, MachineRecipes.Heat heat,
                      float pace, int size, List<Liquid> take, List<Liquid> give, List<ItemStack> made) {
        public Mix(CraftingRecipe recipe, List<MaterialQuantity> ingredients, MachineRecipes.Heat heat, float pace, int size) {
            this(recipe, ingredients, heat, pace, size, List.of(), List.of(), List.copyOf(CraftingManager.getOutputItemStacks(recipe)));
        }

        boolean selected(String filter) {
            if (filter.isEmpty()) {
                return true;
            }
            for (ItemStack stack : made) {
                if (filter.equals(stack.getItemId())) {
                    return true;
                }
            }
            for (Liquid liquid : give) {
                if (filter.equals(FluidContainers.EMPTY + "_" + liquid.id())) {
                    return true;
                }
            }
            return false;
        }

        public String describe() {
            List<String> products = new ArrayList<>();
            made.forEach(stack -> products.add(Format.items(stack)));
            give.forEach(liquid -> products.add(liquid.describe()));
            return String.join(", ", products);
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
        Known known = KNOWN.get(COMPACTING);
        if (known == null || known.from().getFirst() != recipes) {
            List<Mix> mixes = new ArrayList<>();
            addBatches(mixes, recipes);
            mixes.sort(Comparator.comparingInt(Mix::size).reversed());
            known = new Known(List.of(recipes), List.copyOf(mixes));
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
                MachineRecipes.Heat heat = brewed || MachineRecipes.burnsFuel(recipe) ? MachineRecipes.Heat.HEATED : MachineRecipes.Heat.NONE;
                mixes.add(new Mix(recipe, ingredients, heat, 1, size(ingredients)));
            }
        }
        mixes.sort(Comparator.comparingInt(Mix::size).reversed());
        return List.copyOf(mixes);
    }

    /**
     * A canister bearing a Millibuckets value stands for loose liquid. An ordinary canister is
     * still an item. Never turn an invalid measure into a free ingredient or a spare container.
     */
    private static void addBatches(List<Mix> mixes, List<CraftingRecipe> recipes) {
        for (CraftingRecipe recipe : recipes) {
            List<MaterialQuantity> items = new ArrayList<>(), products = new ArrayList<>();
            List<Liquid> take = new ArrayList<>(), give = new ArrayList<>();
            if (!split(recipe.getInput(), items, take) || !split(recipe.getOutputs(), products, give)
                    || products.stream().anyMatch(product -> product.getItemId() == null)) {
                continue;
            }
            float time = recipe.getTimeSeconds();
            mixes.add(new Mix(recipe, List.copyOf(items), MachineRecipes.heat(recipe), time > 0 ? time / 5 : 1,
                size(items) + take.size(), List.copyOf(take), List.copyOf(give),
                products.stream().map(MaterialQuantity::toItemStack).toList()));
        }
    }

    private static boolean split(MaterialQuantity[] amounts, List<MaterialQuantity> items, List<Liquid> liquids) {
        if (amounts == null || amounts.length == 0) {
            return false;
        }
        for (MaterialQuantity amount : amounts) {
            var metadata = amount.getMetadata();
            if (metadata == null || !metadata.containsKey(VOLUME)) {
                items.add(amount);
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
            liquids.add(new Liquid(id, (int) mb));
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
        List<ItemStack> inputs = basin.inputs();
        for (Mix mix : mixes) {
            if (heat.suffices(mix.heat()) && plan(mix, basin, inputs) != null) {
                return mix;
            }
        }
        return null;
    }

    /** Whether a basin holds enough for a mix, as hot as it is, with room for what it makes. */
    static boolean matches(@Nonnull Mix mix, @Nonnull Basin basin, @Nonnull MachineRecipes.Heat heat) {
        return heat.suffices(mix.heat()) && ready(mix, basin);
    }

    /** A mixer can wait with its head down for heat if the same batch is still here. */
    static boolean ready(Mix mix, Basin basin) {
        return plan(mix, basin, basin.inputs()) != null;
    }

    /** One preflight for recipe selection, progress, and the final transaction. */
    @Nullable
    private static int[] plan(Mix mix, Basin basin, List<ItemStack> inputs) {
        if (!basin.isPoured() || !mix.selected(basin.filter()) || !basin.fluids.has(mix.take())
                || !basin.fluids.fits(mix.take(), mix.give())) {
            return null;
        }
        int[] taken = MachineRecipes.take(mix.ingredients(), inputs);
        return taken != null && basin.hasRoomFor(mix.made()) ? taken : null;
    }

    /** Recheck the entire batch at the instant of impact or completion. */
    public static boolean make(@Nonnull Mix mix, @Nonnull Basin basin, @Nonnull MachineRecipes.Heat heat) {
        int[] taken = heat.suffices(mix.heat()) ? plan(mix, basin, basin.inputs()) : null;
        if (taken == null) {
            return false;
        }
        basin.use(taken);
        basin.fluids.process(mix.take(), mix.give());
        basin.made(mix.made());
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
        List<ItemStack> inputs = basin.inputs();
        String missing = null;
        for (Mix mix : recipes) {
            if (!mix.selected(basin.filter()) || MachineRecipes.take(mix.ingredients(), inputs) == null) {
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
