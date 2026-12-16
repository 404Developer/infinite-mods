package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.event.events.ecs.CraftRecipeEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Four output ids select unique workshop recipes. The server supplies the costs and yield on every craft. */
public record RecipeBoard(String id, ItemStack product, List<ItemStack> cost) {
    private static final Set<String> TOOLS = Set.of("Kinetic_Blueprint", "Kinetic_Blueprint_Printer",
        "Kinetic_Symmetry_Mirror", "Kinetic_Extension_Grip", "Kinetic_Work_Clipboard", "Kinetic_Engineer_Goggles",
        "Kinetic_Polishing_Cloth", "Kinetic_Toolbox_Red", "Kinetic_Toolbox_Blue", "Kinetic_Toolbox_Green",
        "Kinetic_Toolbox_Brass", "Kinetic_Shaft", "Kinetic_Cogwheel", "Kinetic_Large_Cogwheel",
        "Kinetic_Gearbox", "Kinetic_Depot", "Kinetic_Belt", "Kinetic_Item_Vault", "Kinetic_Analog_Lever",
        "Kinetic_Timer", "Kinetic_Pulse_Repeater", "Kinetic_Pulse_Extender");

    /** Only ordinary workshop crafts with fixed ingredients. No tags, augments, unlocks or by-products. */
    @Nullable
    private static RecipeBoard read(@Nullable CraftingRecipe recipe) {
        if (recipe == null || recipe.getPrimaryOutput() == null || recipe.getInput() == null
                // Level one is the default for a plain Workbench recipe with no memories field.
                || recipe.isKnowledgeRequired() || recipe.getRequiredMemoriesLevel() > 1
                || !Float.isFinite(recipe.getTimeSeconds()) || recipe.getTimeSeconds() > 30) return null;
        var primary = recipe.getPrimaryOutput();
        var result = primary.getItemId();
        if (result == null || result.length() > 192 || !(result.startsWith("Kinetic_Riveted_") || TOOLS.contains(result))
                || primary.getQuantity() <= 0 || primary.getMetadata() != null && !primary.getMetadata().isEmpty()
                || recipe.isRestrictedByBenchTierLevel("Workbench", 1)) return null;
        var outputs = recipe.getOutputs();
        if (outputs != null && outputs.length > 0 && (outputs.length != 1 || !result.equals(outputs[0].getItemId())
                || outputs[0].getMetadata() != null && !outputs[0].getMetadata().isEmpty())) return null;
        var benches = recipe.getBenchRequirement();
        if (benches != null) {
            for (var bench : benches) {
                if ("Workbench".equals(bench.id) && bench.requiredAugmentTags != null && bench.requiredAugmentTags.length > 0) return null;
            }
        }
        var product = new ItemStack(result, primary.getQuantity());
        if (!product.isValid() || product.getQuantity() > product.getItem().getMaxStack()) return null;
        var costs = new LinkedHashMap<String, Integer>();
        for (var material : recipe.getInput()) {
            String item = material.getItemId();
            if (item == null || material.getQuantity() <= 0 || material.getQuantity() > 999
                    || material.getMetadata() != null && !material.getMetadata().isEmpty()
                    || costs.merge(item, material.getQuantity(), Integer::sum) > 999) return null;
        }
        if (costs.isEmpty() || costs.size() > 4) return null;
        var needed = costs.entrySet().stream().map(e -> new ItemStack(e.getKey(), e.getValue())).toList();
        return new RecipeBoard(result, product, needed);
    }

    private static List<CraftingRecipe> recipes() {
        return CraftingPlugin.getBenchRecipes(BenchType.Crafting, "Workbench", "Workbench_Tinkering");
    }

    @Nullable
    private CraftingRecipe resolve() {
        for (var recipe : recipes()) {
            if (recipe.getPrimaryOutput() != null && id.equals(recipe.getPrimaryOutput().getItemId())
                    && equals(read(recipe))) return recipe;
        }
        return null;
    }

    public static List<RecipeBoard> catalog() {
        var entries = new ArrayList<RecipeBoard>();
        for (var recipe : recipes()) {
            var entry = read(recipe);
            if (entry != null) entries.add(entry);
        }
        entries.sort(Comparator.comparing((RecipeBoard b) -> !b.product.getItemId().equals("Kinetic_Riveted_Stairs"))
            .thenComparing(b -> b.product.getItemId()).thenComparing(RecipeBoard::id));
        return List.copyOf(entries);
    }

    private static boolean exact(@Nullable ItemStack stack, ItemStack need) {
        return !ItemStack.isEmpty(stack) && need.getItemId().equals(stack.getItemId())
            && stack.isValid() && stack.getQuantity() <= stack.getItem().getMaxStack()
            && stack.equals(need.withQuantity(stack.getQuantity()));
    }

    @Nullable
    private static ItemContainer bag(World world, Vector3i at, PlayerRef player) {
        var ref = BlueprintPreview.nearby(world, player, at.x, at.y, at.z, 12);
        return ref == null ? null : InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
    }

    private List<BlueprintStation.Material> count(@Nullable ItemContainer items) {
        var rows = new ArrayList<BlueprintStation.Material>();
        for (var ingredient : cost) {
            int available = 0;
            for (short i = 0; items != null && i < items.getCapacity(); i++) {
                var stack = items.getItemStack(i);
                if (exact(stack, ingredient)) available += stack.getQuantity();
            }
            rows.add(new BlueprintStation.Material(ingredient.getItemId(), ingredient.getQuantity(), available));
        }
        return rows;
    }

    public List<BlueprintStation.Material> materials(World world, Vector3i at, PlayerRef player) {
        return count(bag(world, at, player));
    }

    static int stock(BlueprintStation station, World world, Vector3i at, PlayerRef player) {
        var source = bag(world, at, player);
        if (source == null) return 0;
        int moved = 0;
        // A player's inventory listeners can detach the station between simulation and delivery.
        var port = ItemLookup.find(world, at.x, at.y, at.z, null);
        if (port == null) return 0;
        var sheet = station.inventory().getItemStack((short) 0);
        for (var row : station.materials()) {
            int missing = row.needed() - row.available();
            for (short slot = 0; missing > 0 && slot < source.getCapacity(); slot++) {
                var stack = source.getItemStack(slot);
                if (ItemStack.isEmpty(stack) || !row.item().equals(stack.getItemId()) || !BlueprintStation.supply(stack)) continue;
                if (station != BlueprintStation.at(world, at.x, at.y, at.z)
                        || !sheet.equals(station.inventory().getItemStack((short) 0))) return moved;
                int sent = Containers.move(source, slot, port, missing);
                missing -= sent;
                moved += sent;
            }
        }
        return moved;
    }

    /** The expected id prevents one viewer from overwriting a bookmark another has just changed. */
    public boolean pin(World world, Vector3i at, BlueprintStation station, PlayerRef player, int slot, String expected) {
        if (!world.isInThread() || station != BlueprintStation.at(world, at.x, at.y, at.z)
                || slot < 0 || slot >= station.saved.length || !station.saved[slot].equals(expected)
                || BlueprintPreview.nearby(world, player, at.x, at.y, at.z, 12) == null
                || resolve() == null) return false;
        station.saved[slot] = id;
        BlockEntities.markChanged(world, at.x, at.y, at.z);
        return true;
    }

    public String craft(World world, Vector3i at, BlueprintStation station, PlayerRef player, int slot) {
        if (!world.isInThread() || station != BlueprintStation.at(world, at.x, at.y, at.z)
                || slot < 0 || slot >= station.saved.length || !id.equals(station.saved[slot])) return "Save this recipe before crafting";
        var recipe = resolve();
        if (recipe == null) return "Recipe changed · Open the board again";
        var ref = BlueprintPreview.nearby(world, player, at.x, at.y, at.z, 12);
        if (ref == null || world.getTick() < station.nextCraft) return "Wait for the bench";
        var pocket = bag(world, at, player);
        if (pocket == null || count(pocket).stream().anyMatch(row -> row.available() < row.needed())) {
            return "Missing ingredients · Check your bag";
        }
        var event = new CraftRecipeEvent.Pre(recipe, 1);
        ref.getStore().invoke(ref, event);
        if (event.isCancelled() || station != BlueprintStation.at(world, at.x, at.y, at.z)
                || !id.equals(station.saved[slot]) || world.getTick() < station.nextCraft
                || !ref.equals(BlueprintPreview.nearby(world, player, at.x, at.y, at.z, 12))
                || resolve() == null) return "Craft refused";
        pocket = bag(world, at, player);
        if (pocket == null) return "Craft refused";
        var port = ContainerPort.of(pocket);
        if (port.insert(product, true) < product.getQuantity()) return "Make room in your bag";
        station.nextCraft = world.getTick() + Math.max(4, Math.round(world.getTps() * recipe.getTimeSeconds()));
        var paid = new ArrayList<ItemStack>();
        boolean complete = false;
        try {
            for (var ingredient : cost) {
                int left = ingredient.getQuantity();
                for (short i = 0; left > 0 && i < pocket.getCapacity(); i++) {
                    var held = pocket.getItemStack(i);
                    if (!exact(held, ingredient)) continue;
                    int number = Math.min(held.getQuantity(), left);
                    if (!pocket.removeItemStackFromSlot(i, held, number, true, true).succeeded()) return "Inventory changed";
                    paid.add(held.withQuantity(number));
                    left -= number;
                }
                if (left != 0) return "Inventory changed";
            }
            if (station != BlueprintStation.at(world, at.x, at.y, at.z) || !id.equals(station.saved[slot])
                    || !pocket.addItemStack(product, true, false, true).succeeded()) return "Craft interrupted";
            complete = true;
        } finally {
            if (!complete) {
                for (var stack : paid) {
                    int left = stack.getQuantity() - port.insert(stack, false);
                    if (left > 0) DroppedItems.scatter(world, at.x, at.y, at.z, List.of(stack.withQuantity(left)));
                }
            }
        }
        ref.getStore().invoke(ref, new CraftRecipeEvent.Post(recipe, 1));
        BlueprintPlacement.sound(world, at.x, at.y, at.z);
        return "Crafted " + product.getQuantity() + " · Delivered to your bag";
    }
}
