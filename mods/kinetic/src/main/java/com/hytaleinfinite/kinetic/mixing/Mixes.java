package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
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

/** What mixers make: their own recipes, and those they borrow from the game's benches. */
public final class Mixes {
    /** As long as mixing takes, at its quickest, at 1 for a recipe that doesn't say how long it takes. */
    static final float TIME_BASE = 15;

    /**
     * A recipe as a mixer makes it.
     *
     * @param ingredients what it takes, but no fuel
     * @param heat how hot the basin has to be
     * @param pace how long it takes, against a recipe that doesn't say
     * @param size how many things it takes in all: the more, the sooner it's tried
     */
    public record Mix(@Nonnull CraftingRecipe recipe, @Nonnull List<MaterialQuantity> ingredients, @Nonnull MachineRecipes.Heat heat, float pace, int size) {
        /** What it makes. */
        @Nonnull
        public List<ItemStack> made() {
            return CraftingManager.getOutputItemStacks(recipe);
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
    static Mix find(@Nonnull List<Mix> mixes, @Nonnull Basin basin, @Nonnull MachineRecipes.Heat heat) {
        if (!basin.hasInputs()) {
            return null;
        }
        List<ItemStack> inputs = basin.inputs();
        for (Mix mix : mixes) {
            if (matches(mix, basin, inputs, heat)) {
                return mix;
            }
        }
        return null;
    }

    /** Whether a basin holds enough for a mix, as hot as it is, with room for what it makes. */
    static boolean matches(@Nonnull Mix mix, @Nonnull Basin basin, @Nonnull MachineRecipes.Heat heat) {
        return matches(mix, basin, basin.inputs(), heat);
    }

    private static boolean matches(Mix mix, Basin basin, List<ItemStack> inputs, MachineRecipes.Heat heat) {
        return heat.suffices(mix.heat()) && MachineRecipes.take(mix.ingredients(), inputs) != null && basin.hasRoomFor(mix.made());
    }

    /** Makes a mix in a basin, once, if it holds enough and has room. Returns whether it did. */
    static boolean make(@Nonnull Mix mix, @Nonnull Basin basin) {
        int[] taken = MachineRecipes.take(mix.ingredients(), basin.inputs());
        List<ItemStack> made = mix.made();
        if (taken == null || !basin.hasRoomFor(made)) {
            return false;
        }
        basin.use(taken);
        basin.made(made);
        return true;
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
