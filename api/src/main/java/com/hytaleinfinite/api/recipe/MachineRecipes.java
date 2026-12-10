package com.hytaleinfinite.api.recipe;

import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.event.RemovedAssetsEvent;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * What machines make. A machine's recipes are ordinary Hytale recipes whose bench is the machine's
 * own name, so any mod or pack can add some, change them or take them away with no code:
 *
 * <pre>{@code
 * {
 *   "Input": [{ "ItemId": "Plant_Crop_Wheat_Item", "Quantity": 5 }],
 *   "PrimaryOutput": { "ItemId": "Ingredient_Flour" },
 *   "Output": [{ "ItemId": "Ingredient_Flour" }],
 *   "BenchRequirement": [{ "Type": "Processing", "Id": "Kinetic_Millstone" }],
 *   "TimeSeconds": 5
 * }
 * }</pre>
 */
public final class MachineRecipes {
    /** Each machine's recipes, worked out when first asked for. */
    private static final Map<String, Machine> MACHINES = new ConcurrentHashMap<>();

    private MachineRecipes() {}

    /** From the API plugin's setup: looks again at every machine's recipes when recipes change. */
    public static void setup(@Nonnull JavaPlugin plugin) {
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, CraftingRecipe.class, MachineRecipes::recipesLoaded);
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, CraftingRecipe.class, MachineRecipes::recipesRemoved);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, Item.class, MachineRecipes::itemsLoaded);
    }

    /** The recipes of the machine of this name, in order of their ids. */
    @Nonnull
    public static List<CraftingRecipe> of(@Nonnull String machine) {
        return machine(machine).recipes;
    }

    /**
     * What the machine of this name makes of an item on its own: its recipe with that as its one
     * ingredient, however many of it the recipe needs. Null if it makes nothing of it.
     */
    @Nullable
    public static CraftingRecipe find(@Nonnull String machine, @Nullable ItemStack item) {
        return ItemStack.isEmpty(item) ? null : machine(machine).find(item);
    }

    private static Machine machine(String name) {
        return MACHINES.computeIfAbsent(name, Machine::new);
    }

    private static void recipesLoaded(LoadedAssetsEvent<String, CraftingRecipe, DefaultAssetMap<String, CraftingRecipe>> event) {
        MACHINES.clear();
    }

    private static void recipesRemoved(RemovedAssetsEvent<String, CraftingRecipe, DefaultAssetMap<String, CraftingRecipe>> event) {
        MACHINES.clear();
    }

    private static void itemsLoaded(LoadedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> event) {
        MACHINES.clear();
    }

    private static final class Machine {
        private final List<CraftingRecipe> recipes;
        /** The recipe for each item looked up so far, by its id. */
        private final Map<String, Optional<CraftingRecipe>> found = new ConcurrentHashMap<>();

        private Machine(String name) {
            List<CraftingRecipe> recipes = new ArrayList<>();
            for (CraftingRecipe recipe : CraftingRecipe.getAssetMap().getAssetMap().values()) {
                if (isFor(recipe, name)) {
                    recipes.add(recipe);
                }
            }
            recipes.sort(Comparator.comparing(CraftingRecipe::getId));
            this.recipes = List.copyOf(recipes);
        }

        private static boolean isFor(CraftingRecipe recipe, String machine) {
            BenchRequirement[] benches = recipe.getBenchRequirement();
            if (benches == null) {
                return false;
            }
            for (BenchRequirement bench : benches) {
                if (bench.type == BenchType.Processing && machine.equals(bench.id)) {
                    return true;
                }
            }
            return false;
        }

        @Nullable
        private CraftingRecipe find(ItemStack item) {
            return found.computeIfAbsent(item.getItemId(), id -> {
                for (CraftingRecipe recipe : recipes) {
                    if (recipe.getInput().length == 1 && CraftingManager.matches(recipe.getInput()[0], item)) {
                        return Optional.of(recipe);
                    }
                }
                return Optional.empty();
            }).orElse(null);
        }
    }
}
