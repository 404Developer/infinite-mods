package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

final class PlanPage extends BlockScreen {
    private final KineticText labels = new KineticText(playerRef);
    private static final List<String> ROWS = List.of("Results0", "Results1", "Results2", "Results3", "Results4");
    private static final List<String> BUTTONS = List.of("Previous", "Next", "Clear", "Pin", "Craft", "Stack",
        "Rule0", "Rule1", "Rule2", "Rule3", "Rule4", "Rule5", "Rule6", "Rule7", "Rule8");
    private static final int WIDTH = 6, PAGE = WIDTH * ROWS.size();
    private final CraftingPlan sheet;
    private final Vector3i pos;
    private List<RecipeBoard> matches = RecipeBoard.catalog();
    private int revision;
    private int start;
    private RecipeBoard selected;
    private String status = labels.ui("plan.intro");

    PlanPage(World world, PlayerRef reader, Vector3i at, CraftingPlan sheet) {
        super(reader, world, at, "Pages/Infinite/Kinetic_Crafting_Plan.ui");
        this.sheet = sheet;
        pos = new Vector3i(at);
        revision = sheet.revision();
        selected = RecipeBoard.find(sheet.recipe());
        if (selected != null) start = matches.indexOf(selected) / PAGE * PAGE;
    }

    @Override protected boolean isThere() {
        var ref = WorkshopKit.live(world, playerRef);
        return ref != null && sheet == CraftingPlan.at(world, x, y, z) && WorkshopAim.visible(world, ref, pos);
    }

    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }
    @Override @Nonnull protected List<String> textFields() { return List.of("Search"); }
    @Override @Nonnull protected List<String> previewGrids() { return ROWS; }
    @Override protected boolean requiresCurrentView(@Nonnull String key) { return true; }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        if (value.length() > 48) return;
        matches = RecipeBoard.search(value, playerRef.getLanguage());
        start = 0;
        selected = null;
        status = matches.isEmpty() ? labels.ui("blueprint.noRecipes") : labels.ui("plan.inspect");
    }

    @Override protected void previewClick(@Nonnull String grid, int slot, boolean right) {
        int row = ROWS.indexOf(grid);
        int index = start + row * WIDTH + slot;
        if (row < 0 || slot < 0 || slot >= WIDTH || index >= matches.size()) return;
        selected = matches.get(index);
        status = labels.ui("plan.usage");
    }

    private boolean current() {
        if (sheet.revision() == revision) return true;
        revision = sheet.revision();
        selected = RecipeBoard.find(sheet.recipe());
        status = labels.ui("plan.edited");
        return false;
    }

    @Override protected void click(@Nonnull String key) {
        if (!current()) return;
        if (key.startsWith("Rule") && BUTTONS.contains(key)) {
            var ref = WorkshopKit.live(world, playerRef);
            if (ref == null) return;
            var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            int slot = bar == null ? -1 : bar.getActiveSlot();
            var held = slot < 0 || slot >= bar.getInventory().getCapacity() ? null
                : bar.getInventory().getItemStack((short) slot);
            status = sheet.filter(world, pos, revision, selected, key.charAt(4) - '0', held, labels);
            revision = sheet.revision();
            return;
        }
        switch (key) {
            case "Previous" -> start = Math.max(0, start - PAGE);
            case "Next" -> { if (start + PAGE < matches.size()) start += PAGE; }
            case "Clear", "Pin" -> {
                boolean clear = key.equals("Clear");
                if (!clear && selected == null) status = labels.ui("plan.choose");
                else if (sheet.pin(world, pos, revision, clear ? "" : selected.id())) {
                    revision = sheet.revision();
                    if (clear) selected = null;
                    status = clear ? labels.ui("plan.cleared") : labels.ui("plan.pinned");
                } else status = labels.ui("plan.unavailable");
            }
            case "Craft", "Stack" -> status = selected == null ? labels.ui("plan.choose")
                : selected.craft(world, pos, sheet, playerRef, 0, key.equals("Stack"));
        }
    }

    @Override protected void show(@Nonnull View view) {
        current();
        int side = sheet.side(world, pos);
        view.text("#Board", side + " × " + side + "   ·   " + labels.ui(side == 1 ? "plan.one" : "plan.sheets", side * side));
        for (int row = 0; row < ROWS.size(); row++) {
            var outputs = new ArrayList<ItemStack>(WIDTH);
            for (int i = 0; i < WIDTH; i++) {
                int index = start + row * WIDTH + i;
                outputs.add(index < matches.size() ? matches.get(index).product() : ItemStack.EMPTY);
            }
            view.slots("#" + ROWS.get(row), outputs);
        }
        view.text("#Page", matches.isEmpty() ? "0 / 0" : (1 + start / PAGE) + " / " + (1 + (matches.size() - 1) / PAGE));
        view.text("#Status", status);
        var product = selected == null ? ItemStack.EMPTY : selected.product();
        var language = playerRef.getLanguage();
        view.slots("#Output", List.of(product));
        view.text("#Product", selected == null ? labels.ui("plan.output") : product.getQuantity() + " × " + Format.name(product.getItem(), language));
        var pinned = RecipeBoard.find(sheet.recipe());
        view.text("#Pinned", pinned == null ? labels.ui("plan.blank") : labels.ui("plan.saved", Format.name(pinned.product().getItem(), language)));
        var bill = selected == null ? List.<BlueprintStation.Material>of() : selected.materials(world, pos, playerRef, pinned == selected ? sheet : null);
        for (int i = 0; i < 9; i++) {
            var row = i < bill.size() ? bill.get(i) : null;
            String name = "";
            if (row != null) {
                String family = selected.family(i);
                name = family.isEmpty() ? Format.name(Item.getAssetMap().getAsset(row.item()), language)
                    : labels.ui("blueprint.any", family.replace('_', ' '));
            }
            boolean saved = row != null && pinned == selected;
            view.visible("#RuleRow" + i, saved);
            if (saved) view.text("#Rule" + i + "Text", labels.ui(sheet.filtered(i) ? "timetable.remove" : "threshold.filter"));
            view.text("#Item" + i, name);
            view.text("#Count" + i, row == null ? "" : row.available() + " / " + row.needed());
            view.visible("#Short" + i, row != null && row.available() < row.needed());
        }
    }
}
