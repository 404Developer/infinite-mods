package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.kinetic.blueprint.RecipeBoard;
import com.hytaleinfinite.kinetic.crafting.WallCrafts;
import com.hytaleinfinite.kinetic.freight.CraftOrder;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.mixing.Basin;
import com.hytaleinfinite.kinetic.mixing.Mixer;
import com.hytaleinfinite.kinetic.mixing.Mixes;
import com.hytaleinfinite.kinetic.tutorial.BookRecipe;
import com.hytaleinfinite.kinetic.tutorial.BookRecipe.Match;
import com.hytaleinfinite.kinetic.tutorial.RecipeIndex;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Finish;
import com.hytaleinfinite.stowage.Packed;
import com.hytaleinfinite.stowage.StoreKind;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.bson.BsonDocument;

import static com.hytaleinfinite.api.recipe.MachineRecipes.Heat.NONE;

/** Cross-check the shipped costs, the registered recipes, Kinetic's immutable catalogue and the actual guide packets. */
final class StowageRecipeBook {
    static final String WOOD = Finish.Timber.Lightwood.plank();
    private static final String[] NO_WORDS = {};
    private final BiConsumer<Boolean, String> check;
    private final Map<String, CraftingRecipe> recipes = new HashMap<>();
    private final Map<String, Mixes.Mix> mixes = new HashMap<>();
    private final Map<String, BookRecipe> entries = new HashMap<>();
    private final List<Runnable> pages = new ArrayList<>();
    private ItemContainer bar;
    private int workbench, press;

    StowageRecipeBook(BiConsumer<Boolean, String> check) { this.check = check; }

    private void test(boolean ok, String detail) { check.accept(ok, "Kinetic recipes / " + detail); }

    private static String file(Class<?> source, String name) {
        try (var stream = source.getResourceAsStream(name)) {
            if (stream == null) throw new AssertionError("Missing " + name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) { throw new AssertionError(ex); }
    }

    private static boolean stowage(String id) { return id != null && id.startsWith("Stowage_"); }
    private static String key(MaterialQuantity part) {
        return part.getItemId() == null ? "#" + part.getResourceTypeId() : part.getItemId();
    }

    private static Set<String> excluded() {
        var items = new HashSet<>(List.of("Stowage_Creative_Supply", "Stowage_Infinite_Supply", "Stowage_Column_Case"));
        for (var tier : StoreKind.TIERS) {
            if (!tier.equals("Field")) items.add("Stowage_" + tier + "_Pack");
            for (var colour : List.of("Red", "Blue", "Green", "Orange", "Violet", "Yellow"))
                items.add("Stowage_" + tier + "_" + colour + "_Pack");
        }
        return items;
    }

    private static List<BookRecipe> bench(RecipeIndex index) {
        return index.entries().stream().filter(e -> e.group() == BookRecipe.Group.BENCH
            && e.outputs().stream().anyMatch(p -> stowage(p.key()))).toList();
    }

    static int ingredientPages() {
        return MachineRecipes.crafted("Workbench").stream().filter(recipe -> recipe.getPrimaryOutput() != null
            && stowage(recipe.getPrimaryOutput().getItemId())).mapToInt(r -> Math.ceilDiv(r.getInput().length, 3)).sum();
    }

    void index(PretendPlayer reader, ItemContainer hotbar) {
        var expected = file(getClass(), "/stowage-workbench.txt").lines().collect(Collectors.toSet());
        var all = Item.getAssetMap().getAssetMap().keySet().stream().filter(StowageRecipeBook::stowage)
            .collect(Collectors.toSet());
        all.removeAll(expected);
        test(expected.size() >= 172 && all.equals(excluded()), "Direct vs issued, coloured and upgraded items / " + all);
        for (var recipe : MachineRecipes.crafted("Workbench")) {
            if (recipe.getOutputs() == null) continue;
            for (var output : recipe.getOutputs()) if (stowage(output.getItemId())) {
                test(recipes.put(output.getItemId(), recipe) == null, "One registered bill per product " + recipe.getId());
            }
        }
        test(recipes.keySet().equals(expected), "Workbench outputs differ from shipped set");
        var english = RecipeIndex.read("en-US");
        var rows = bench(english);
        for (var entry : rows) {
            var id = entry.outputs().getFirst().key();
            test(entries.put(id, entry) == null, "Duplicate guide row " + id);
        }
        test(entries.keySet().equals(expected), "Workbench guide coverage");
        var other = RecipeIndex.read("fr-FR");
        var translated = bench(other);
        test(other != english && translated.size() == rows.size()
            && translated.stream().map(e -> e.outputs().getFirst().key()).collect(Collectors.toSet()).equals(expected),
            "Second reader's catalogue");
        for (var item : all) {
            test(RecipeBoard.find(item) == null && english.entries().stream().noneMatch(e -> e.outputs().stream()
                .anyMatch(p -> item.equals(p.key()))), "No issued or upgrade-only output " + item);
        }
        Stream.concat(Mixes.of(new Mixer()).stream(), Mixes.compacting().stream()).forEach(mix -> {
            var output = mix.recipe().getPrimaryOutput();
            if (output != null && stowage(output.getItemId()))
                test(mixes.put(output.getItemId(), mix) == null, "One automatic mix or press bill " + output.getItemId());
        });
        test(mixes.keySet().equals(expected), "All automatic jobs / " + mixes.size());
        press = (int) Mixes.compacting().stream().filter(mixes::containsValue).count();
        test(press == 8, "Eight bundle, crate, bale and felt bills");
        bar = hotbar;
        for (int i = 0; i < rows.size(); i++) {
            var entry = rows.get(i);
            int row = i;
            for (int first = 0; first < entry.inputs().size(); first += 3) {
                int start = first;
                pages.add(() -> page(reader, entry, row, start));
            }
        }
        workbench = rows.size();
        test(workbench == expected.size() && pages.size() == ingredientPages() && pages.size() >= workbench + 24,
            "All ingredient pages");
    }

    String summary() {
        return workbench + " Workbench bills, " + pages.size() + " guide views, " + (workbench - press)
            + " mixer and " + press + " press jobs, " + excluded().size() + " exclusions";
    }

    int viewCount() { return pages.size(); }

    void walk(int i) { if (i < pages.size()) pages.get(i).run(); }

    private void page(PretendPlayer reader, BookRecipe entry, int row, int start) {
        var product = entry.outputs().getFirst();
        String id = product.key();
        if (start == 0) bill(id, entry);
        test(reader.text("Process").equals("Workbench") && reader.text("MatchLabel").equals("Makes")
            && reader.text("RecipeGroup").endsWith((row + 1) + " of " + workbench)
            && reader.slots("Made").equals(List.of("1 " + id)) && reader.slots("Give0Icon").equals(reader.slots("Made"))
            && reader.text("MadeQty").equals(product.quantity() + "×") && reader.text("Give0Qty").equals(reader.text("MadeQty"))
            && !reader.seen().contains("#Give1"), "Guide " + id + " / " + reader.text("RecipeGroup") + " "
            + reader.slots("Made") + " " + reader.text("MadeQty") + " " + reader.text("MatchLabel"));
        for (int i = 0; i < 3; i++) {
            String field = "Take" + i;
            boolean used = start + i < entry.inputs().size();
            test(reader.seen().contains("#" + field) == used, "Visibility " + id + " " + field);
            if (!used) continue;
            var input = entry.inputs().get(start + i);
            test(reader.text(field + "Qty").equals(input.quantity() + "×")
                && reader.slots(field + "Icon").equals(List.of("1 " + input.icon())),
                "Ingredient on " + id + " / " + (start + i) + " " + reader.slots(field + "Icon"));
        }
        if (start + 3 < entry.inputs().size()) reader.click("TakeNext");
        else if (row + 1 < workbench) reader.click("RecipeNext");
    }

    private void bill(String id, BookRecipe entry) {
        var registered = recipes.get(id);
        var raw = BsonDocument.parse(file(Cabinet.class, "/Server/Item/Items/Infinite/" + id + ".json")).getDocument("Recipe");
        var input = raw.getArray("Input");
        var output = new ItemStack(id, raw.getNumber("OutputQuantity").intValue());
        var product = entry.outputs().getFirst();
        var index = RecipeIndex.read("en-US");
        test(registered.getId().equals(entry.id()) && entry.inputs().size() == input.size()
            && registered.getInput().length == input.size() && entry.station().equals("Bench_WorkBench"),
            "Identity and ingredient count " + id);
        test(registered.getPrimaryOutput().getQuantity() == output.getQuantity()
            && CraftingManager.getOutputItemStacks(registered).equals(List.of(output))
            && output.getQuantity() == (Packed.STRONG.equals(id) ? 4 : 1)
            && entry.outputs().size() == 1 && product.quantity() == output.getQuantity() && product.chance() == 1
            && !product.liquid() && product.key().equals(product.icon()) && !product.name().isBlank()
            && product.name().equals(Format.name(output.getItem(), "en-US")), "Count and product " + id);
        test(index.matches(entry, Match.PRODUCT, id, id.toLowerCase(Locale.ROOT).split("_"))
            && !index.matches(entry, Match.USE, id, NO_WORDS), "Product search independent of uses " + id);
        var costs = new ArrayList<ItemStack>();
        for (int i = 0; i < input.size(); i++) {
            var part = input.get(i).asDocument();
            var cost = registered.getInput()[i];
            var book = entry.inputs().get(i);
            String material = part.containsKey("ItemId") ? part.getString("ItemId").getValue()
                : "#" + part.getString("ResourceTypeId").getValue();
            int count = part.getNumber("Quantity").intValue();
            String sample = material.equals("#Wood_Planks") ? WOOD : material;
            test(material.equals(key(cost)) && material.equals(book.key()) && cost.getQuantity() == count
                && book.quantity() == count && !book.liquid() && book.chance() == 1 && book.sampleFluid() == null
                && book.accepts(sample) && book.accepts(book.icon()) && index.matches(entry, Match.USE, sample, NO_WORDS)
                && !index.matches(entry, Match.PRODUCT, sample, NO_WORDS), "Use and cost " + id + " / " + material);
            costs.add(new ItemStack(sample, count));
        }
        var board = RecipeBoard.find(id);
        test(board != null && board.product().equals(output) && board.size() == input.size(), "Recipe Board " + id);
        var draft = CraftOrder.draft(entry, bar);
        test(draft != null && draft.unit().equals(costs) && draft.product().equals(id), "Clean one-craft template " + id);
        var written = draft.times(2).write(new ItemStack(ShoppingListUse.ITEM), false);
        var restored = ItemStack.CODEC.decode(ItemStack.CODEC.encode(written, new ExtraInfo()), new ExtraInfo());
        var order = CraftOrder.read(restored);
        test(draft.fitsParcel() && order != null && order.count() == 2 && order.unit().equals(costs)
            && order.lines().equals(costs.stream().map(i -> i.withQuantity(2 * i.getQuantity())).toList())
            && order.lines().equals(ShoppingListUse.read(restored)), "Reload two complete crafts of " + id);
        var mix = mixes.get(id);
        var basin = new Basin();
        var cells = new ArrayList<ItemStack>();
        for (var item : costs) {
            test(basin.insert(item, false) == item.getQuantity(), "Clean basin input " + item);
            cells.addAll(Collections.nCopies(item.getQuantity(), item.withQuantity(1)));
        }
        test(output.equals(WallCrafts.find(cells, id)) && WallCrafts.find(cells.subList(1, cells.size()), id) == null,
            "Wall payment " + id);
        test(mix.automatic() && mix.recipe() == registered && Mixes.find(List.of(mix), basin, NONE) == mix
            && Mixes.make(mix, basin, NONE) && !Mixes.make(mix, basin, NONE)
            && basin.contents().equals(List.of(output)), "One basin batch " + id + " / " + basin.contents());
        for (int i = 0; i < costs.size(); i++) {
            var part = costs.get(i);
            var marked = part.withQuantity(1).withMetadata("Origin", Codec.STRING, "Private");
            occupied(id, costs, i, marked);
        }
    }

    CraftOrder order(String id) { return CraftOrder.draft(entries.get(id), bar); }

    void occupied(String id, ItemStack item) {
        var costs = order(id).unit();
        occupied(id, costs, costs.stream().map(ItemStack::getItemId).toList().indexOf(item.getItemId()), item);
    }

    /** Replace exactly one unit, retaining sufficient plain stock for every other ingredient. */
    private void occupied(String id, List<ItemStack> costs, int at, ItemStack item) {
        var plain = costs.get(at).withQuantity(1);
        var cells = new ArrayList<ItemStack>();
        var basin = new Basin();
        for (int i = 0; i < costs.size(); i++) {
            var line = costs.get(i);
            int remaining = line.getQuantity();
            if (i == at) {
                cells.add(item);
                test(basin.insert(item, false) == 1, "Place labelled sample " + id);
                remaining--;
            }
            if (remaining > 0) {
                cells.addAll(Collections.nCopies(remaining, line.withQuantity(1)));
                test(basin.insert(line.withQuantity(remaining), false) == remaining, "Supply for " + id);
            }
        }
        var mix = mixes.get(id);
        var before = basin.contents();
        test(WallCrafts.find(cells, id) == null && Mixes.find(List.of(mix), basin, NONE) == null
            && !Mixes.make(mix, basin, NONE) && basin.contents().equals(before),
            "A plain bill cannot spend " + item.getItemId() + " data for " + id);
        test(basin.insert(plain, false) == 1 && Mixes.make(mix, basin, NONE) && basin.contents().size() == 2
            && basin.contents().contains(item) && basin.contents().contains(RecipeBoard.find(id).product()),
            "A plain replacement leaves the paid item intact / " + id + " " + item.getItemId());
    }
}
