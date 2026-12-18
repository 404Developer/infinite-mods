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
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.random.RandomGenerator;
import org.bson.BsonDocument;
import org.bson.BsonValue;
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
 *
 * <p>A machine that makes things of several ingredients at once, as a mixer does, finds which of
 * what it holds a recipe takes with {@link #take}. A recipe made over a fire says so in its bench
 * requirement's categories ({@link #heat}); and such a machine may make the game's own recipes of
 * a bench too ({@link #crafted}), as the game makes them, all but the fuel they burn
 * ({@link #ingredients}).
 *
 * <p>An output can come only some of the time: give it {@code "Metadata": { "Chance": 0.75 }}, and
 * {@link #made} makes it three times in four. New in 0.5.
 */
public final class MachineRecipes {
    /** The key, in an output's metadata, of how often it comes: from 0 to 1. New in 0.5. */
    public static final String CHANCE = "Chance";

    /** The category of a recipe made over a fire: see {@link Heat}. */
    public static final String HEATED = "Heated";
    /** The category of a recipe made over a fire made fiercer still. */
    public static final String SUPERHEATED = "Superheated";
    /** The resource type of what burns, which a bench of the game's burns as it bakes, say. */
    public static final String FUEL = "Fuel";

    /** Each machine's recipes, and each bench's, worked out when first asked for. */
    private static final Map<String, Machine> MACHINES = new ConcurrentHashMap<>();
    private static final AtomicLong REVISION = new AtomicLong();

    /** Changes on item or recipe reload. A guide can discard its search index without polling every bench. */
    public static long revision() { return REVISION.get(); }

    /** How hot what a recipe's made in has to be. New in 0.4. */
    public enum Heat {
        /** Not at all. */
        NONE,
        /** Over a fire: the category {@value MachineRecipes#HEATED}. */
        HEATED,
        /** Over a fire made fiercer still: the category {@value MachineRecipes#SUPERHEATED}. */
        SUPERHEATED;

        /** Whether this much heat does for a recipe that needs {@code needed}. */
        public boolean suffices(@Nonnull Heat needed) {
            return compareTo(needed) >= 0;
        }
    }

    private MachineRecipes() {}

    /** From the API plugin's setup: looks again at every machine's recipes when recipes change. */
    public static void setup(@Nonnull JavaPlugin plugin) {
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, CraftingRecipe.class, MachineRecipes::recipesLoaded);
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, CraftingRecipe.class, MachineRecipes::recipesRemoved);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, Item.class, MachineRecipes::itemsLoaded);
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, Item.class, MachineRecipes::itemsRemoved);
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

    /**
     * What a recipe makes, once: its outputs, as many of each as it says, each with a
     * {@value #CHANCE} only so often. New in 0.5.
     */
    @Nonnull
    public static List<ItemStack> made(@Nonnull CraftingRecipe recipe, @Nonnull RandomGenerator random) {
        return outputs(recipe, random);
    }

    /** Reserve enough space for every possible product without advancing a random generator. */
    @Nonnull
    public static List<ItemStack> possible(@Nonnull CraftingRecipe recipe) {
        return outputs(recipe, null);
    }

    private static List<ItemStack> outputs(CraftingRecipe recipe, @Nullable RandomGenerator random) {
        MaterialQuantity[] outputs = recipe.getOutputs();
        if (outputs == null || outputs.length == 0) {
            return CraftingManager.getOutputItemStacks(recipe);
        }
        List<ItemStack> made = new ArrayList<>(outputs.length);
        for (MaterialQuantity output : outputs) {
            float chance = chance(output);
            if (output.getItemId() == null || output.getQuantity() <= 0 || chance <= 0
                    || random != null && chance < 1 && random.nextFloat() >= chance) {
                continue;
            }
            made.add(product(output));
        }
        return made;
    }

    /** Strip only the probability instruction. Keep the rest of the product's metadata intact. */
    @Nonnull
    public static ItemStack product(@Nonnull MaterialQuantity output) {
        BsonDocument metadata = output.getMetadata();
        if (metadata != null && metadata.containsKey(CHANCE)) {
            metadata = metadata.clone();
            metadata.remove(CHANCE);
        }
        return new ItemStack(output.getItemId(), output.getQuantity(), metadata == null || metadata.isEmpty() ? null : metadata);
    }

    /** How often an output comes, from 0 to 1: its {@value #CHANCE}, or always. New in 0.5. */
    public static float chance(@Nonnull MaterialQuantity output) {
        BsonDocument metadata = output.getMetadata();
        BsonValue chance = metadata == null ? null : metadata.get(CHANCE);
        if (chance == null || !chance.isNumber()) return 1f;
        double value = chance.asNumber().doubleValue();
        return Double.isNaN(value) ? 0 : (float) Math.clamp(value, 0, 1);
    }

    private static Machine machine(String name) {
        return MACHINES.computeIfAbsent(name, n -> new Machine(n, BenchType.Processing));
    }

    /**
     * The recipes the game (or a mod) makes at the bench of this id, which a player crafts at: those
     * whose bench requirement is of type Crafting, with that id. In order of their ids. New in 0.4.
     */
    @Nonnull
    public static List<CraftingRecipe> crafted(@Nonnull String bench) {
        return MACHINES.computeIfAbsent(BenchType.Crafting + ":" + bench, n -> new Machine(bench, BenchType.Crafting)).recipes;
    }

    /** Structural cuts offered at a named builder's bench, including recipes supplied by packs. */
    @Nonnull
    public static List<CraftingRecipe> structural(@Nonnull String bench) {
        return MACHINES.computeIfAbsent(BenchType.StructuralCrafting + ":" + bench,
            n -> new Machine(bench, BenchType.StructuralCrafting)).recipes;
    }

    /** Automatic bench recipes cannot rely on a player's unlocks or an installed upgrade. */
    @Nonnull
    public static List<CraftingRecipe> automatic(@Nonnull BenchType type) {
        return MACHINES.computeIfAbsent("automatic:" + type, n -> new Machine(null, type)).recipes;
    }

    /**
     * How hot what a recipe's made in has to be, as the categories of its bench requirement say:
     * {@value #SUPERHEATED}, {@value #HEATED}, or neither. New in 0.4.
     */
    @Nonnull
    public static Heat heat(@Nonnull CraftingRecipe recipe) {
        Heat heat = Heat.NONE;
        BenchRequirement[] benches = recipe.getBenchRequirement();
        for (BenchRequirement bench : benches == null ? new BenchRequirement[0] : benches) {
            for (String category : bench.categories == null ? new String[0] : bench.categories) {
                if (SUPERHEATED.equals(category)) {
                    heat = Heat.SUPERHEATED;
                } else if (HEATED.equals(category) && heat == Heat.NONE) {
                    heat = Heat.HEATED;
                }
            }
        }
        return heat;
    }

    /** Whether a recipe burns fuel, as the game's baking does: whether it takes some of resource type {@value #FUEL}. New in 0.4. */
    public static boolean burnsFuel(@Nonnull CraftingRecipe recipe) {
        return Arrays.stream(inputs(recipe)).anyMatch(MachineRecipes::isFuel);
    }

    /** What a recipe takes, besides any fuel it burns ({@link #burnsFuel}). New in 0.4. */
    @Nonnull
    public static List<MaterialQuantity> ingredients(@Nonnull CraftingRecipe recipe) {
        return Arrays.stream(inputs(recipe)).filter(input -> !isFuel(input)).toList();
    }

    private static MaterialQuantity[] inputs(CraftingRecipe recipe) {
        MaterialQuantity[] inputs = recipe.getInput();
        return inputs == null ? new MaterialQuantity[0] : inputs;
    }

    private static boolean isFuel(MaterialQuantity input) {
        return input.getItemId() == null && FUEL.equals(input.getResourceTypeId());
    }

    /**
     * Which of the things on hand make up these ingredients, once: how many to take of each, in
     * their order; or null if they're too few. Ingredients that name an item come first, then
     * those that name a kind of thing, so that a kind takes what no item needs. New in 0.4.
     */
    @Nullable
    public static int[] take(@Nonnull List<MaterialQuantity> ingredients, @Nonnull List<ItemStack> onHand) {
        int[] taken = new int[onHand.size()];
        List<MaterialQuantity> ordered = new ArrayList<>(ingredients);
        ordered.sort(Comparator.comparing(input -> input.getItemId() == null));
        for (MaterialQuantity input : ordered) {
            int needed = Math.max(1, input.getQuantity());
            MaterialQuantity one = input.clone(1);
            for (int i = 0; i < onHand.size() && needed > 0; i++) {
                ItemStack stack = onHand.get(i);
                int left = ItemStack.isEmpty(stack) ? 0 : stack.getQuantity() - taken[i];
                if (left > 0 && CraftingManager.matches(one, stack)) {
                    int take = Math.min(left, needed);
                    taken[i] += take;
                    needed -= take;
                }
            }
            if (needed > 0) {
                return null;
            }
        }
        return taken;
    }

    private static void recipesLoaded(LoadedAssetsEvent<String, CraftingRecipe, DefaultAssetMap<String, CraftingRecipe>> event) {
        MACHINES.clear();
        REVISION.incrementAndGet();
    }

    private static void recipesRemoved(RemovedAssetsEvent<String, CraftingRecipe, DefaultAssetMap<String, CraftingRecipe>> event) {
        MACHINES.clear();
        REVISION.incrementAndGet();
    }

    private static void itemsLoaded(LoadedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> event) {
        MACHINES.clear();
        REVISION.incrementAndGet();
    }

    private static void itemsRemoved(RemovedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> event) {
        MACHINES.clear();
        REVISION.incrementAndGet();
    }

    private static final class Machine {
        private final List<CraftingRecipe> recipes;
        /** The recipe for each item looked up so far, by its id. */
        private final Map<String, Optional<CraftingRecipe>> found = new ConcurrentHashMap<>();

        private Machine(@Nullable String name, BenchType type) {
            List<CraftingRecipe> recipes = new ArrayList<>();
            for (CraftingRecipe recipe : CraftingRecipe.getAssetMap().getAssetMap().values()) {
                if (isFor(recipe, name, type)) {
                    recipes.add(recipe);
                }
            }
            recipes.sort(Comparator.comparing(CraftingRecipe::getId));
            this.recipes = List.copyOf(recipes);
        }

        private static boolean isFor(CraftingRecipe recipe, @Nullable String machine, BenchType type) {
            BenchRequirement[] benches = recipe.getBenchRequirement();
            if (benches == null) {
                return false;
            }
            for (BenchRequirement bench : benches) {
                if (bench.type != type) continue;
                if (machine != null) {
                    if (machine.equals(bench.id)) return true;
                    continue;
                }
                if (!recipe.isKnowledgeRequired() && recipe.getRequiredMemoriesLevel() <= 1
                    && (bench.requiredAugmentTags == null || bench.requiredAugmentTags.length == 0)
                    && !recipe.isRestrictedByBenchTierLevel(bench.id, 1)) return true;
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
