package com.hytaleinfinite.kinetic.tutorial;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen.View;
import com.hytaleinfinite.kinetic.freight.CraftOrder;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.journal.MilestoneTracker;
import com.hytaleinfinite.kinetic.journal.Milestones.Action;
import com.hytaleinfinite.kinetic.tutorial.BookRecipe.Group;
import com.hytaleinfinite.kinetic.tutorial.BookRecipe.Match;
import com.hytaleinfinite.kinetic.tutorial.BookRecipe.Part;
import com.hytaleinfinite.kinetic.ui.LinkedSearch;
import com.hytaleinfinite.kinetic.ui.StockSearch;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Per-reader navigation over an immutable catalogue. Buttons are indices into the last acknowledged view. */
final class RecipeBrowser {
    static final List<String> BUTTONS = List.of("Recipes", "Lessons", "ProcessPrev", "ProcessNext",
        "RecipesPrev", "RecipesNext", "SearchSync", "MatchMode", "AllProcesses", "History", "RecipePrev", "RecipeNext",
        "RecipeList", "ThisMachine", "Unfocus", "TakeNext", "GiveNext", "Take0Trace", "Take1Trace", "Take2Trace",
        "Give0Trace", "Give1Trace", "Give2Trace", "ResultPick0", "ResultPick1", "ResultPick2",
        "ResultPick3", "ResultPick4", "ResultPick5");
    private static final int ROWS = 6, PARTS = 3;
    private static final String[] NO_WORDS = new String[0];
    private record Place(Group group, Match mode, String target, String name, int index, int inputs, int outputs) {}

    private final String language;
    private final LinkedSearch query;
    private RecipeIndex book;
    private final List<BookRecipe> results = new ArrayList<>();
    private final ArrayDeque<Place> trail = new ArrayDeque<>();
    private String[] words = NO_WORDS;
    private StockSearch search;
    private final Map<String, Boolean> selectorCache = new HashMap<>();
    private Group group = Group.ALL;
    private Match mode = Match.ANY;
    private String target = "", name = "";
    private int index, inputs, outputs;
    private String hint = "";

    RecipeBrowser(PlayerRef reader, String initial) {
        language = reader.getLanguage();
        query = new LinkedSearch(reader, LinkedSearch.Page.RECIPES);
        readWords();
        book = RecipeIndex.read(language);
        if (!initial.isEmpty()) {
            if (book.entries().stream().anyMatch(row -> row.station().equals(initial))) {
                target = initial;
            } else if (book.entries().stream().anyMatch(row -> row.outputs().stream().anyMatch(p -> p.key().equals(initial)))) {
                mode = Match.PRODUCT;
                target = initial;
            }
            if (target.isEmpty() && initial.startsWith("Kinetic_Zinc_Ore_")) {
                mode = Match.USE;
                target = initial;
            }
            name = describe(target);
        }
        filter();
    }

    private String describe(String id) {
        var asset = id.isEmpty() ? null : Item.getAssetMap().getAsset(id);
        return asset == null ? id.replace('_', ' ') : Format.name(asset, language);
    }

    void search(String value) {
        if (!target.isEmpty()) return;
        query.input(value);
        readWords();
        trail.clear();
        filter();
    }

    private void readWords() {
        selectorCache.clear();
        search = new StockSearch(query.text());
        String normalized = BookRecipe.normalize(search.terms());
        words = normalized.isEmpty() ? NO_WORDS : normalized.split(" ");
    }

    private boolean selected(String id) {
        return !id.isEmpty() && selectorCache.computeIfAbsent(id, search::accepts);
    }

    private boolean matchesSelectors(BookRecipe entry) {
        if (!search.hasSelectors() || !target.isEmpty()) return true;
        if (mode == Match.ANY && selected(entry.station())) return true;
        if (mode != Match.PRODUCT) {
            for (Part input : entry.inputs()) if (selected(input.icon())) return true;
        }
        if (mode != Match.USE) {
            for (Part output : entry.outputs()) if (selected(output.icon())) return true;
        }
        return false;
    }

    private void filter() {
        hint = "";
        results.clear();
        for (var entry : book.entries()) {
            if ((group == Group.ALL || group == entry.group())
                    && book.matches(entry, mode, target, target.isEmpty() ? words : NO_WORDS)
                    && matchesSelectors(entry)) results.add(entry);
        }
        select(0);
    }

    private int pages() { return Math.max(1, Math.ceilDiv(results.size(), ROWS)); }

    private void select(int row) {
        index = results.isEmpty() ? 0 : Math.floorMod(row, results.size());
        inputs = outputs = 0;
    }

    private void focus(Match match, String key, String label) {
        if (key.isEmpty()) return;
        if (trail.size() >= 32) trail.removeFirst();
        trail.addLast(new Place(group, mode, target, name, index, inputs, outputs));
        target = key;
        name = label;
        mode = match;
        group = Group.ALL;
        filter();
    }

    void product(String item) {
        refresh();
        focus(Match.PRODUCT, item, describe(item));
    }

    private void clear() {
        trail.clear();
        group = Group.ALL;
        mode = Match.ANY;
        target = name = "";
        filter();
    }

    private void back() {
        if (trail.isEmpty()) {
            clear();
            return;
        }
        var saved = trail.removeLast();
        group = saved.group;
        mode = saved.mode;
        target = saved.target;
        name = saved.name;
        filter();
        select(saved.index);
        inputs = saved.inputs;
        outputs = saved.outputs;
    }

    boolean refresh() {
        if (book.current()) return false;
        book = RecipeIndex.read(language);
        selectorCache.clear();
        clear();
        return true;
    }

    void write(ItemContainer bar, short slot, PlayerRef reader) {
        if (results.isEmpty()) return;
        var entry = results.get(index);
        if (entry.group() == Group.MINE) return;
        short next = (short) ((slot + 1) % bar.getCapacity());
        var held = bar.getItemStack(next);
        var lines = ShoppingListUse.read(held);
        if (lines == null || !lines.isEmpty()) {
            hint = "Put a blank Shopping List in the hotbar slot after this guide. A written list is never overwritten.";
            return;
        }
        var craft = CraftOrder.draft(entry, bar);
        if (craft == null) {
            hint = entry.inputs().stream().anyMatch(Part::needsSample)
                ? "This canister label cannot be ordered. Supply the named sample at the workbench."
                : "Choose a recipe with one to nine shippable ingredients. A hotbar sample can select the material.";
            return;
        }
        var written = craft.write(held, false);
        if (written == null) hint = "Use a recipe with up to nine shippable ingredients.";
        else if (!bar.replaceItemStackInSlot(next, held, written).succeeded()) hint = "The shopping list changed.";
        else {
            hint = (craft.fitsParcel() ? "Listed one craft. Load at a Stock Link to order whole crafts."
                : "Listed the ingredients in bulk. One craft exceeds a parcel.")
                + (entry.inputs().stream().anyMatch(Part::liquid) ? " Supply fluids separately." : "");
            MilestoneTracker.action(reader, Action.LIST);
        }
    }

    void click(String button) {
        hint = "";
        if (!BUTTONS.contains(button)) return;
        var entry = results.isEmpty() ? null : results.get(index);
        switch (button) {
            case "ProcessPrev", "ProcessNext" -> {
                var options = book.groups();
                int delta = "ProcessNext".equals(button) ? 1 : -1;
                group = options.get(Math.floorMod(options.indexOf(group) + delta, options.size()));
                filter();
            }
            case "RecipesPrev", "RecipesNext" -> {
                int delta = "RecipesNext".equals(button) ? 1 : -1;
                select(ROWS * Math.floorMod(index / ROWS + delta, pages()));
            }
            case "RecipePrev" -> select(index - 1);
            case "RecipeNext" -> select(index + 1);
            case "SearchSync" -> {
                if (target.isEmpty()) query.cycle();
            }
            case "MatchMode" -> {
                mode = switch (mode) {
                    case ANY -> Match.PRODUCT;
                    case PRODUCT -> Match.USE;
                    case USE -> target.isEmpty() ? Match.ANY : Match.PRODUCT;
                };
                filter();
            }
            case "Unfocus", "AllProcesses" -> clear();
            case "History" -> back();
            case "ThisMachine" -> {
                if (entry != null) focus(Match.ANY, entry.station(), describe(entry.station()));
            }
            case "TakeNext" -> {
                if (entry != null) inputs = next(inputs, entry.inputs());
            }
            case "GiveNext" -> {
                if (entry != null) outputs = next(outputs, entry.outputs());
            }
            default -> {
                if (entry == null) return;
                if (button.startsWith("ResultPick")) {
                    int row = index / ROWS * ROWS + button.charAt(10) - '0';
                    if (row < results.size()) select(row);
                } else if (button.endsWith("Trace")) {
                    boolean ingredient = button.startsWith("Take");
                    var parts = ingredient ? entry.inputs() : entry.outputs();
                    int at = (ingredient ? inputs : outputs) + button.charAt(4) - '0';
                    if (at >= parts.size()) return;
                    var part = parts.get(at);
                    boolean mined = part.key().startsWith("Kinetic_Zinc_Ore_");
                    focus(ingredient && !mined ? Match.PRODUCT : Match.USE, part.key(), part.name());
                }
            }
        }
    }

    private static int next(int first, List<Part> parts) { return first + PARTS < parts.size() ? first + PARTS : 0; }

    void show(View view) {
        view.text("#Process", group.title);
        view.text("#MatchLabel", mode.label);
        view.visible("#RecipeQuery", target.isEmpty());
        if (target.isEmpty()) query.show(view);
        view.visible("#RecipeFocus", !target.isEmpty());
        view.text("#FocusName", fit((mode == Match.ANY ? "Station" : mode.label) + " · " + name, 40));
        view.text("#RecipePage", (index / ROWS + 1) + " / " + pages() + "    ·    " + results.size() + " recipes");
        view.visible("#NoRecipes", results.isEmpty());
        for (int i = 0; i < ROWS; i++) {
            int row = index / ROWS * ROWS + i;
            view.visible("#Result" + i, row < results.size());
            if (row >= results.size()) continue;
            var result = results.get(row);
            var made = result.outputs().getFirst();
            view.visible("#Chosen" + i, index == row);
            icon(view, "#ResultIcon" + i, made.icon());
            view.text("#Product" + i, fit(made.name(), 37));
            view.text("#Process" + i, result.group().title + "    ·    " + made.amount());
        }
        var entry = results.isEmpty() ? null : results.get(index);
        view.visible("#RecipeList", entry != null && entry.group() != Group.MINE);
        view.visible("#ProcessDiagram", entry != null && entry.layout().isEmpty());
        view.visible("#Pattern", entry != null && !entry.layout().isEmpty());
        parts(view, "Take", "Ingredients", entry == null ? List.of() : entry.inputs(), inputs);
        parts(view, "Give", "Products", entry == null ? List.of() : entry.outputs(), outputs);
        if (entry == null) {
            view.text("#RecipeGroup", "RECIPE INDEX");
            view.text("#RecipeTitle", "No matches");
            note(view, "Return to the last recipe or change the process. Clear a focused item with the × beside its name.");
            return;
        }
        var output = entry.outputs().getFirst();
        view.text("#RecipeGroup", fit(entry.group().title + "   /   " + (index + 1) + " of " + results.size(), 34));
        view.text("#RecipeTitle", fit(output.name(), 23));
        if (!entry.layout().isEmpty()) {
            grid(view, entry.layout());
            icon(view, "#PatternResult", output.icon());
            view.text("#PatternAmount", output.amount());
        } else {
            var stock = entry.inputs().isEmpty() ? Part.EMPTY : entry.inputs().getFirst();
            icon(view, "#Reagent", stock.icon());
            icon(view, "#Machine", entry.station());
            icon(view, "#Made", output.icon());
            view.text("#ReagentQty", stock == Part.EMPTY ? "" : stock.amount());
            view.text("#MadeQty", output.amount());
            view.text("#MachineName", fit(describe(entry.station()), 35));
            view.text("#Variety", "Select an input for sources or a product for uses");
        }
        note(view, hint.isEmpty() ? entry.note() : hint);
    }

    private static void parts(View view, String key, String label, List<Part> parts, int start) {
        int pages = Math.ceilDiv(parts.size(), PARTS);
        view.text("#" + key + "Heading", pages <= 1 ? label : label + "    " + (start / PARTS + 1) + "/" + pages + "  ›");
        for (int i = 0; i < PARTS; i++) {
            String field = "#" + key + i;
            view.visible(field, start + i < parts.size());
            if (start + i >= parts.size()) continue;
            var part = parts.get(start + i);
            icon(view, field + "Icon", part.icon());
            view.text(field + "Name", fit(part.name(), 19));
            view.text(field + "Qty", part.amount());
        }
    }

    private static void grid(View view, List<List<Part>> layout) {
        int h = layout.size(), w = layout.getFirst().size();
        view.text("#Dimensions", w + " × " + h + " crafters");
        boolean large = w > 5 || h > 5;
        int size = large ? 9 : 5;
        String cell = large ? "#WideCell" : "#Cell";
        view.visible("#SmallCells", !large);
        view.visible("#LargeCells", large);
        for (int i = 0; i < size * size; i++) {
            int x = i % size - (size - w) / 2;
            int y = i / size - (size - h) / 2;
            boolean inside = x >= 0 && x < w && y >= 0 && y < h;
            view.visible(cell + i, inside);
            if (inside) icon(view, cell + "Icon" + i, layout.get(y).get(x).icon());
        }
    }

    private static void note(View view, String text) {
        List<String> lines = GuideBook.lines(text);
        for (int i = 0; i < 3; i++) view.text("#RecipeNote" + i, i < lines.size() ? lines.get(i) : "");
    }

    private static String fit(String label, int length) {
        return label.codePointCount(0, label.length()) <= length ? label
            : label.substring(0, label.offsetByCodePoints(0, length - 1)).stripTrailing() + "…";
    }

    private static void icon(View view, String field, String id) {
        view.slots(field, List.of(id.isEmpty() ? ItemStack.EMPTY : new ItemStack(id)));
    }
}
