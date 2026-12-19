package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hytaleinfinite.api.recipe.MachineRecipes;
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
import com.hytaleinfinite.kinetic.KineticText;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Bookmarks refer to validated, live recipes. The client supplies neither the bill nor the yield. */
public final class RecipeBoard {
    record Input(MaterialQuantity one, String example, String family, int amount) {}
    private record Index(long revision, List<RecipeBoard> entries, Map<String, RecipeBoard> byId) {}
    private static volatile Index cache;
    private final String id;
    private final ItemStack product;
    private final List<Input> inputs;
    private final CraftingRecipe source;

    private RecipeBoard(String id, ItemStack product, List<Input> inputs, CraftingRecipe source) {
        this.id = id;
        this.product = product;
        this.inputs = inputs;
        this.source = source;
    }

    public String id() { return id; }
    public ItemStack product() { return product; }
    public List<ItemStack> cost() {
        return inputs.stream().map(i -> new ItemStack(i.example, i.amount)).toList();
    }
    public String family(int index) { return inputs.get(index).family; }
    public int size() { return inputs.size(); }

    @Nullable
    private static RecipeBoard read(CraftingRecipe recipe, Map<String, String> examples, Map<String, RecipeBoard> known) {
        var outputs = recipe.getOutputs();
        if (recipe.getPrimaryOutput() == null || recipe.getInput() == null || recipe.getInput().length == 0
                || outputs == null || outputs.length != 1 || MachineRecipes.chance(outputs[0]) != 1
                || MachineRecipes.burnsFuel(recipe) || MachineRecipes.heat(recipe) != MachineRecipes.Heat.NONE
                || !Float.isFinite(recipe.getTimeSeconds()) || recipe.getTimeSeconds() < 0 || recipe.getTimeSeconds() > 30)
            return null;
        var primary = recipe.getPrimaryOutput();
        String result = primary.getItemId();
        if (result == null || result.isBlank() || result.length() > 192 || !result.equals(outputs[0].getItemId())
                || primary.getQuantity() < 1 || primary.getQuantity() != outputs[0].getQuantity()
                || primary.getMetadata() != null && !primary.getMetadata().isEmpty()
                || outputs[0].getMetadata() != null && !outputs[0].getMetadata().isEmpty()) return null;
        var product = new ItemStack(result, primary.getQuantity());
        if (!product.isValid() || product.getQuantity() > product.getItem().getMaxStack()) return null;
        var costs = new LinkedHashMap<String, Input>();
        for (var part : recipe.getInput()) {
            if (part == null || part.getQuantity() <= 0 || part.getQuantity() > 999
                    || part.getMetadata() != null && !part.getMetadata().isEmpty()) return null;
            String item = part.getItemId();
            String family = item != null ? "" : part.getResourceTypeId() == null ? "Tag_" + part.getTagIndex() : part.getResourceTypeId();
            String key = item == null ? "#" + family : item;
            var old = costs.get(key);
            int total = part.getQuantity() + (old == null ? 0 : old.amount);
            if (total > 999) return null;
            var one = part.clone(1);
            if (item == null) item = examples.computeIfAbsent(key, unused -> example(one));
            if (item.isEmpty() || Item.getAssetMap().getAsset(item) == null) return null;
            costs.put(key, new Input(one, item, family, total));
            if (costs.size() > 9) return null;
        }
        var inputs = costs.values().stream().sorted(Comparator.comparing(i -> !i.family.isEmpty())).toList();
        // Preserve earlier output-id bookmarks. Expose alternative bills separately.
        String id = known.containsKey(result) ? result + "@" + recipe.getId() : result;
        if (id.length() > 192 || known.containsKey(id)) return null;
        return new RecipeBoard(id, product, inputs, recipe);
    }

    private static String example(MaterialQuantity one) {
        for (var key : Item.getAssetMap().getAssetMap().keySet()) {
            if (key == null || key.isBlank() || key.startsWith("*")) continue;
            var stack = new ItemStack(key);
            if (stack.isValid() && CraftingManager.matches(one, stack)) return key;
        }
        return "";
    }

    private static synchronized Index index() {
        var current = cache;
        long revision = MachineRecipes.revision();
        if (current != null && current.revision == revision) return current;
        var examples = new java.util.HashMap<String, String>();
        var entries = new ArrayList<RecipeBoard>();
        var byId = new java.util.HashMap<String, RecipeBoard>();
        for (var recipe : MachineRecipes.automatic(BenchType.Crafting)) {
            var entry = read(recipe, examples, byId);
            if (entry != null) {
                entries.add(entry);
                byId.put(entry.id, entry);
            }
        }
        entries.sort(Comparator.comparing((RecipeBoard b) -> !b.product.getItemId().equals("Kinetic_Riveted_Stairs"))
            .thenComparing(b -> b.product.getItemId()).thenComparing(RecipeBoard::id));
        cache = current = new Index(revision, List.copyOf(entries), Map.copyOf(byId));
        return current;
    }

    @Nullable private CraftingRecipe resolve() {
        return find(id) == this ? source : null;
    }

    @Nullable public static RecipeBoard find(String id) { return index().byId.get(id); }
    public static List<RecipeBoard> catalog() { return index().entries; }

    @Nullable
    private static ItemContainer bag(World world, Vector3i at, PlayerRef player) {
        var ref = BlueprintPreview.nearby(world, player, at.x, at.y, at.z, 12);
        return ref == null ? null : InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
    }

    public List<BlueprintStation.Material> materials(World world, Vector3i at, PlayerRef player, @Nullable Site site) {
        var bill = new BoardSupplies(inputs, bag(world, at, player), site);
        bill.reserve(1);
        return bill.report();
    }

    public List<BlueprintStation.Material> materials(World world, Vector3i at, PlayerRef player) {
        return materials(world, at, player, null);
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
                if (ItemStack.isEmpty(stack) || !row.item().equals(stack.getItemId()) || !station.material(stack)) continue;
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

    public static List<RecipeBoard> search(String text, String language) {
        String query = normal(text);
        if (query.isEmpty()) return catalog();
        var words = query.split("\\s+");
        return catalog().stream().filter(entry -> {
            String name = normal(entry.id + " " + com.hytaleinfinite.api.Format.name(entry.product.getItem(), language));
            for (var word : words) if (!name.contains(word)) return false;
            return true;
        }).toList();
    }

    private static String normal(String text) {
        return text.strip().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
    }

    public interface Site {
        default boolean allowsInput(int row, ItemStack item) { return true; }
        default int revision() { return 0; }
        boolean selected(World world, Vector3i at, int slot, String id);
        long nextCraft();
        void nextCraft(long tick);
    }

    public String craft(World world, Vector3i at, BlueprintStation station, PlayerRef player, int slot) {
        return craft(world, at, station, player, slot, false);
    }

    public String craft(World world, Vector3i at, Site station, PlayerRef player, int slot, boolean bulk) {
        var labels = new KineticText(player);
        if (!world.isInThread() || !station.selected(world, at, slot, id)) return labels.ui("plan.beforeCraft");
        var recipe = resolve();
        if (recipe == null) return labels.ui("plan.reopen");
        var ref = BlueprintPreview.nearby(world, player, at.x, at.y, at.z, 12);
        if (ref == null || world.getTick() < station.nextCraft()) return labels.ui("plan.wait");
        var pocket = bag(world, at, player);
        if (pocket == null) return labels.ui("plan.refused");
        int revision = station.revision();
        var available = new BoardSupplies(inputs, pocket, station);
        if (!available.reserve(1)) return labels.ui("plan.missing");
        int per = product.getQuantity();
        int batches = 1;
        if (bulk) {
            int room = ContainerPort.of(pocket).insert(product.withQuantity(product.getItem().getMaxStack()), true);
            int high = room / per;
            while (batches < high) {
                int test = batches + (high - batches + 1) / 2;
                if (available.reserve(test)) batches = test;
                else high = test - 1;
            }
        }
        var delivery = product.withQuantity(batches * per);
        var event = new CraftRecipeEvent.Pre(recipe, batches);
        ref.getStore().invoke(ref, event);
        if (event.isCancelled() || revision != station.revision() || !station.selected(world, at, slot, id)
                || world.getTick() < station.nextCraft()
                || !ref.equals(BlueprintPreview.nearby(world, player, at.x, at.y, at.z, 12))
                || resolve() == null) return labels.ui("plan.refused");
        pocket = bag(world, at, player);
        if (pocket == null) return labels.ui("plan.refused");
        var bill = new BoardSupplies(inputs, pocket, station);
        if (!bill.reserve(batches)) return labels.ui("plan.inventory");
        var port = ContainerPort.of(pocket);
        if (port.insert(delivery, true) < delivery.getQuantity()) return labels.ui("plan.room");
        station.nextCraft(world.getTick() + Math.max(4, Math.round(world.getTps() * recipe.getTimeSeconds())));
        var paid = new ArrayList<ItemStack>();
        boolean complete = false;
        try {
            if (!bill.spend(pocket, paid)) return labels.ui("plan.inventory");
            if (revision != station.revision() || !station.selected(world, at, slot, id)
                    || !ref.equals(BlueprintPreview.nearby(world, player, at.x, at.y, at.z, 12))
                    || !pocket.addItemStack(delivery, true, false, true).succeeded()) return labels.ui("plan.interrupted");
            complete = true;
        } finally {
            if (!complete) {
                for (var stack : paid) {
                    int left = stack.getQuantity() - port.insert(stack, false);
                    if (left > 0) DroppedItems.scatter(world, at.x, at.y, at.z, List.of(stack.withQuantity(left)));
                }
            }
        }
        ref.getStore().invoke(ref, new CraftRecipeEvent.Post(recipe, batches));
        BlueprintPlacement.sound(world, at.x, at.y, at.z);
        return labels.ui("plan.delivered", delivery.getQuantity());
    }
}
