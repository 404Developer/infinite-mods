package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Edit either stencil in its original slot and preview another hotbar item without consuming it. */
public final class AttributePage extends HeldItemPage {
    private static final List<String> ROWS = List.of("Rule0", "Rule1", "Rule2", "Rule3", "Rule4", "Rule5");
    private static final List<String> BUTTONS = List.of("Rule0", "Rule1", "Rule2", "Rule3", "Rule4", "Rule5",
        "Earlier", "Later", "Sample", "Reset", "Policy", "Logic", "Previous", "Next");

    private int pages() {
        return (HandlingFilter.PROPERTIES.size() + filter.tags().size() + ROWS.size() - 1) / ROWS.size();
    }

    private HandlingFilter filter;
    private short preview;
    private int page;
    private String notice = "";

    private AttributePage(PlayerRef reader, World world, ItemContainer bar, short slot) {
        super(reader, world, bar, slot, "Kinetic_Attribute_Filter");
        filter = HandlingFilter.read(held);
        preview = slot;
        select(1);
    }

    public static boolean open(PlayerRef reader, World world, @Nullable InteractionContext context) {
        return openItem(reader, world, context, Handling.ATTRIBUTE, AttributePage::new);
    }

    public static boolean openList(PlayerRef reader, World world, @Nullable InteractionContext context) {
        return openItem(reader, world, context, Handling.FILTER, AttributePage::new);
    }

    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }

    private void select(int delta) {
        for (int i = 0; i < bar.getCapacity(); i++) {
            preview = (short) Math.floorMod(preview + delta, bar.getCapacity());
            if (preview != slot && !ItemStack.isEmpty(bar.getItemStack(preview))) return;
        }
        preview = slot;
    }

    @Override protected void click(@Nonnull String button) {
        if (!isThere()) return;
        notice = "";
        if (!filter.attribute()) {
            editList(button);
            return;
        }
        HandlingFilter next;
        switch (button) {
            case "Earlier", "Later" -> { select("Earlier".equals(button) ? -1 : 1); return; }
            case "Previous", "Next" -> {
                page = Math.floorMod(page + ("Next".equals(button) ? 1 : -1), pages());
                return;
            }
            case "Sample" -> next = preview == slot ? filter.clear() : filter.sample(bar.getItemStack(preview));
            case "Reset" -> next = filter.resetProperties();
            case "Policy" -> next = filter.change(true);
            case "Logic" -> next = filter.toggleAll();
            default -> {
                int row = ROWS.indexOf(button);
                int index = page * ROWS.size() + row;
                if (row < 0) return;
                if (index < HandlingFilter.PROPERTIES.size()) next = filter.cycle(HandlingFilter.PROPERTIES.get(index));
                else {
                    var tags = filter.tags();
                    int choice = index - HandlingFilter.PROPERTIES.size();
                    if (choice >= tags.size()) return;
                    next = filter.cycleTag(tags.get(choice));
                }
            }
        }
        save(next);
    }

    private void editList(String button) {
        int pages = (HandlingFilter.LIMIT + ROWS.size() - 1) / ROWS.size();
        switch (button) {
            case "Earlier", "Later" -> select("Earlier".equals(button) ? -1 : 1);
            case "Previous", "Next" -> page = Math.floorMod(page + ("Next".equals(button) ? 1 : -1), pages);
            case "Sample" -> {
                var sample = preview == slot ? null : bar.getItemStack(preview);
                var next = filter.sample(sample);
                if (next == filter) {
                    notice = ItemStack.isEmpty(sample) ? "Choose a hotbar item"
                        : filter.examples().size() >= HandlingFilter.LIMIT ? "Card full"
                        : !filter.canSample(sample) ? "Already listed" : "Invalid or too deeply nested";
                } else if (save(next)) {
                    page = (filter.examples().size() - 1) / ROWS.size();
                }
            }
            case "Reset" -> { if (save(filter.clear())) page = 0; }
            case "Policy" -> save(filter.change(true));
            case "Logic" -> save(filter.matchData(!filter.matchData()));
            default -> {
                int row = ROWS.indexOf(button);
                if (row < 0) return;
                var next = filter.remove(page * ROWS.size() + row);
                if (next != filter) save(next);
            }
        }
    }

    private boolean save(HandlingFilter next) {
        ItemStack written = RoutingTools.write(held, next);
        if (update(written)) {
            filter = next;
            return true;
        }
        return false;
    }

    private void showList(View view, @Nullable ItemStack example) {
        view.text("#CardTitle", "Item Filter");
        view.text("#LeftColumn", "Sample");
        view.text("#MiddleColumn", "Kind");
        view.text("#RightColumn", "Edit");
        view.text("#LogicText", filter.matchData() ? "Exact data" : "Type only");
        view.text("#Page", (page + 1) + " / " + (HandlingFilter.LIMIT / ROWS.size()));
        var samples = filter.examples();
        for (int row = 0; row < ROWS.size(); row++) {
            int index = page * ROWS.size() + row;
            var saved = index < samples.size() ? samples.get(index) : null;
            boolean present = !ItemStack.isEmpty(saved);
            var name = !present ? "–" : saved.getItem() == null ? saved.getItemId()
                : Format.name(saved.getItem(), playerRef.getLanguage());
            view.text("#Property" + row, (index + 1) + " · " + shortName(name));
            view.text("#Test" + row, !present ? "" : RoutingTools.card(saved) ? "Card"
                : LiquidMeasure.drain(saved) != null ? "Liquid" : "Item");
            view.text("#State" + row, present ? "Remove" : "");
            view.visible("#Active" + row, present);
            view.visible("#Rule" + row, present);
        }
        String result = !notice.isBlank() ? notice : !filter.ready() ? "Select a sample above"
            : ItemStack.isEmpty(example) ? "Ready" : filter.accepts(example) ? "Passes" : "Blocked";
        view.text("#Status", result + " · " + samples.size() + " / " + HandlingFilter.LIMIT + " samples");
    }

    private static String shortName(String name) {
        return name.length() > 20 ? name.substring(0, 19) + "…" : name;
    }

    @Override protected void show(@Nonnull View view) {
        ItemStack example = preview == slot ? null : bar.getItemStack(preview);
        boolean empty = ItemStack.isEmpty(example);
        String name = empty ? "Add hotbar items" : shortName(Format.name(example.getItem(), playerRef.getLanguage()));
        view.text("#Preview", empty ? name : (preview + 1) + " · " + name);
        view.text("#PolicyText", filter.denies() ? "Deny" : "Allow");
        if (!filter.attribute()) {
            showList(view, example);
            return;
        }
        view.text("#LogicText", filter.all() ? "Match all" : "Match any");
        int pages = pages();
        page = Math.min(page, pages - 1);
        view.text("#Page", (page + 1) + " / " + pages);
        var tags = filter.tags();
        for (int row = 0; row < ROWS.size(); row++) {
            int index = page * ROWS.size() + row;
            boolean present = index < HandlingFilter.PROPERTIES.size() + tags.size();
            view.visible("#Property" + row, present);
            view.visible("#Rule" + row, present);
            view.visible("#Test" + row, present);
            if (!present) {
                view.visible("#Active" + row, false);
                continue;
            }
            int choice = index - HandlingFilter.PROPERTIES.size();
            String tag = choice < 0 ? "" : tags.get(choice);
            var property = choice < 0 ? HandlingFilter.PROPERTIES.get(index) : HandlingFilter.Trait.TAG;
            boolean active = filter.selected(property)
                && (property != HandlingFilter.Trait.TAG || tag.equals(filter.tagChoice()));
            boolean passes = !empty && (choice < 0 ? filter.test(property, example) : filter.testTag(tag, example));
            view.text("#Property" + row, choice < 0 ? property.label() : shortName(tag.replace("=", " · ")));
            view.text("#Test" + row, empty ? "–" : passes ? "Yes" : "No");
            view.text("#State" + row, !active ? "Ignore" : filter.inverted(property) ? "Exclude" : "Require");
            view.visible("#Active" + row, active);
        }
        var sample = filter.examples().isEmpty() ? null : filter.examples().getFirst();
        String saved = ItemStack.isEmpty(sample) || sample.getItem() == null ? "none"
            : shortName(Format.name(sample.getItem(), playerRef.getLanguage()));
        String result = !filter.ready() ? filter.count() == 0 ? "Choose properties" : "Pick a valid sample"
            : empty ? "Ready" : filter.accepts(example) ? "Passes" : "Blocked";
        view.text("#Status", result + " · " + filter.count() + " selected · "
            + (filter.tagChoice().isEmpty() ? "Sample " + saved : filter.tagChoice().replace("=", " · ")));
    }
}
