package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.blueprint.RecipeBoard;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Shared drafting controls. The checklist page and its item pictures belong to the viewer. */
public final class BlueprintPage extends BlockScreen {
    public static final String ID = "Kinetic_Blueprint";
    private static final int ROWS = 4;
    private static final List<String> BUTTONS = List.of("Rotate", "Mirror", "XMinus", "XPlus",
        "YMinus", "YPlus", "ZMinus", "ZPlus", "Preview", "Print", "Stop", "Previous", "Next",
        "Stock", "Link", "Diagonal", "Recipes", "BackFive", "BackOne", "NextOne", "NextFive",
        "Board1", "Board2", "Board3", "Board4", "Save", "Craft");
    private final BlueprintStation station;
    private final List<Slot> slots;
    private int page;
    private int pages = 1;
    private long lastUpdate;
    private int cursor;
    @Nullable private ItemStack plan;
    private final Vector3i at;
    private List<RecipeBoard> catalog = List.of();
    private int choice;
    private int bookmark;
    private int shownBookmark, shownChoice;
    private String shownId = "";
    private String feedback = "";

    private BlueprintPage(PlayerRef player, World world, Vector3i pos, BlueprintStation station) {
        super(player, world, pos, "Pages/Infinite/" + (station.symmetry() ? "Kinetic_Symmetry_Mirror" : ID) + ".ui");
        this.station = station;
        at = new Vector3i(pos);
        var inputs = new ArrayList<Slot>();
        inputs.add(slot("Plan", 0));
        for (int i = 0; i < 9; i++) {
            inputs.add(slot("Supply" + i, i + 1));
        }
        slots = List.copyOf(inputs);
    }

    private Slot slot(String name, int index) {
        return new Slot(name, station.inventory(), (short) index, stack -> station.accepts(index, stack));
    }

    @Nullable
    public static BlueprintPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) {
            return null;
        }
        var store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        if (pos == null) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        var station = BlueprintStation.at(world, pos.x, pos.y, pos.z);
        return station == null ? null : new BlueprintPage(player, world, pos, station);
    }

    @Override
    protected boolean isThere() {
        if (BlueprintStation.at(world, x, y, z) != station) {
            return false;
        }
        var ref = playerRef.getReference();
        if (ref == null) {
            // A detached viewer can inspect the initial page. BlockScreen requires a live player for clicks.
            return true;
        }
        if (!ref.isValid() || ref.getStore() != world.getEntityStore().getStore()
                || ref.getStore().getComponent(ref, DeathComponent.getComponentType()) != null) {
            return false;
        }
        var transform = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 144;
    }

    @Override @Nonnull protected List<Slot> slots() { return slots; }
    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }

    @Override
    protected boolean requiresCurrentView(@Nonnull String button) {
        return button.equals("Save") || button.equals("Craft") || button.equals("Stock");
    }

    @Override
    protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        if (!catalog.isEmpty()) return true;
        // A job may wait for additional stock or for a signal to clear. Its drawing stays locked.
        return slot != null && slot.slot() == 0 && station.running();
    }

    @Override
    protected void click(@Nonnull String button) {
        if (button.equals("Stock") && (!catalog.isEmpty()
                || !Objects.equals(plan, station.inventory().getItemStack((short) 0)))) return;
        if (button.equals("Recipes")) {
            if (catalog.isEmpty()) {
                catalog = RecipeBoard.catalog();
                choice = 0;
                if (!catalog.isEmpty()) select(0);
            } else {
                catalog = List.of();
            }
            page = 0;
            return;
        }
        if (!catalog.isEmpty()) {
            if ((button.equals("Save") || button.equals("Craft"))
                    && (shownBookmark != bookmark || shownChoice != choice)) return;
            var entry = catalog.get(choice);
            feedback = "";
            switch (button) {
                case "Board1", "Board2", "Board3", "Board4" -> select(button.charAt(5) - '1');
                case "BackFive" -> shift(-5);
                case "BackOne" -> shift(-1);
                case "NextOne" -> shift(1);
                case "NextFive" -> shift(5);
                case "Save" -> feedback = entry.pin(world, at, station, playerRef, bookmark, shownId)
                    ? "Saved to board " + (bookmark + 1) : "Board changed · Check the slot";
                case "Craft" -> feedback = entry.craft(world, at, station, playerRef, bookmark);
                case "Stop" -> station.click(world, x, y, z, playerRef, "Stop");
                case "Previous", "Next" -> select(Math.floorMod(bookmark + (button.equals("Next") ? 1 : -1), 4));
                default -> { }
            }
            return;
        }
        switch (button) {
            case "Previous" -> page = Math.floorMod(page - 1, pages);
            case "Next" -> page = (page + 1) % pages;
            default -> {
                if (BUTTONS.contains(button)) {
                    station.click(world, x, y, z, playerRef, button);
                }
            }
        }
    }

    private void shift(int by) {
        choice = Math.floorMod(choice + by, catalog.size());
    }

    private void select(int index) {
        bookmark = index;
        feedback = "";
        String saved = station.bookmark(index);
        for (int i = 0; i < catalog.size(); i++) {
            if (saved.equals(catalog.get(i).id())) {
                choice = i;
                return;
            }
        }
        for (var row : station.materials()) {
            if (row.available() >= row.needed()) continue;
            for (int i = 0; i < catalog.size(); i++) {
                if (row.item().equals(catalog.get(i).product().getItemId())) {
                    choice = i;
                    return;
                }
            }
        }
    }

    private String materialName(String id) {
        var item = Item.getAssetMap().getAsset(id);
        String name = item == null ? id : Format.name(item, playerRef.getLanguage());
        return name.codePointCount(0, name.length()) <= 21 ? name : name.substring(0, name.offsetByCodePoints(0, 20)) + "…";
    }

    @Override
    protected void show(@Nonnull View view) {
        lastUpdate = world.getTick();
        boolean crafting = !catalog.isEmpty();
        view.visible("#Draft", !crafting);
        view.visible("#Board", crafting);
        view.visible("#MirrorTools", station.symmetry() && !crafting);
        view.visible("#Stock", !crafting);
        view.visible("#PreviewTip", !crafting);
        view.visible("#TransferTip", !crafting);
        view.visible("#StockTip", crafting);
        view.visible("#BagTip", crafting);
        view.visible("#Preview", !crafting);
        view.visible("#Print", !crafting);
        view.visible("#Ingredients", crafting);
        view.text("#RecipesText", crafting ? "Drawing" : "Recipes");
        if (station.symmetry()) {
            view.text("#LinkText", LiveMirror.linked(world, playerRef, station, false) ? "Unlink" : "Link");
            view.text("#DiagonalText", LiveMirror.linked(world, playerRef, station, true) ? "Unlink" : "Link 45°");
        }
        var current = station.inventory().getItemStack((short) 0);
        if (!Objects.equals(current, plan)) {
            page = 0;
            plan = current;
        }
        cursor = station.progress();
        int total = station.total();
        view.text("#Progress", cursor + " / " + total);
        for (int i = 0; i < 16; i++) {
            view.visible("#Fill" + i, total > 0 && (i + 1) * total <= cursor * 16);
        }
        view.text("#Dimensions", station.dimensions());
        view.text("#Transform", station.transform());
        view.text("#Offset", station.offset());
        List<BlueprintStation.Material> rows;
        if (crafting) {
            var entry = catalog.get(choice);
            rows = entry.materials(world, at, playerRef);
            shownBookmark = bookmark;
            shownChoice = choice;
            shownId = station.bookmark(bookmark);
            view.slots("#Output", List.of(entry.product()));
            view.text("#Product", entry.product().getQuantity() + " × " + materialName(entry.product().getItemId()));
            view.text("#RecipeIndex", (choice + 1) + " / " + catalog.size());
            String name = catalog.stream().filter(candidate -> candidate.id().equals(shownId))
                .map(candidate -> materialName(candidate.product().getItemId())).findFirst().orElse(shownId.isEmpty() ? "Empty" : "Unavailable");
            view.text("#Saved", "Board " + (bookmark + 1) + " · " + name);
            view.text("#SaveText", shownId.isEmpty() || shownId.equals(entry.id()) ? "Save" : "Replace");
        } else {
            rows = station.materials();
        }
        pages = Math.max(1, Math.ceilDiv(rows.size(), ROWS));
        page = Math.min(page, pages - 1);
        view.visible("#Empty", rows.isEmpty());
        view.visible("#Materials", !rows.isEmpty());
        view.text("#Page", crafting ? "Board " + (bookmark + 1) + " / 4" : (page + 1) + " / " + pages);
        for (int i = 0; i < ROWS; i++) {
            int index = page * ROWS + i;
            boolean visible = index < rows.size();
            view.visible("#Row" + i, visible);
            if (visible) {
                var material = rows.get(index);
                // The checklist has no slot bindings. Only real stock can be transferred.
                view.slots("#Icon" + i, List.of(new ItemStack(material.item(), 1)));
                view.text("#Item" + i, materialName(material.item()));
                view.text("#Count" + i, material.available() + " / " + material.needed());
                boolean shortage = material.available() < material.needed();
                view.visible("#Short" + i, shortage);
                view.visible("#Enough" + i, !shortage);
            }
        }
    }

    @Override
    protected void showLive(@Nonnull View view) {
        // Count the remaining materials after each placement and periodically for automated deliveries.
        long tick = world.getTick();
        if (cursor != station.progress() || tick - lastUpdate >= 10
                || !Objects.equals(plan, station.inventory().getItemStack((short) 0))) {
            show(view);
        }
        view.text("#Status", catalog.isEmpty() ? station.status()
            : !feedback.isEmpty() ? feedback : catalog.get(choice).id().equals(shownId)
            ? "Craft again using items in your bag" : "Pick a board and save this recipe");
        int frame = station.working() ? (int) (tick % 30 * 16 / 30) + 1 : 0;
        view.visible("#TopIdle", frame == 0);
        for (int i = 1; i <= 16; i++) {
            view.visible("#Top" + i, i == frame);
        }
    }
}
