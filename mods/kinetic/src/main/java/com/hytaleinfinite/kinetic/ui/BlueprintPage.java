package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.blueprint.BlueprintArchive;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.blueprint.RecipeBoard;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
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
        "Board1", "Board2", "Board3", "Board4", "Save", "Craft", "Batch", "Jobs", "Pause", "SetOrigin", "Units",
        "Feed", "Missing", "Obstructions", "Files", "Shelf", "PrevFile", "NextFile", "Export", "Import");
    private final BlueprintStation station;
    private final List<Slot> slots;
    private int page;
    private int pages = 1;
    private long lastUpdate;
    private int cursor;
    @Nullable private ItemStack plan;
    private final Vector3i at;
    private List<RecipeBoard> catalog = List.of();
    private boolean recipes;
    private String query = "";
    private int choice;
    private int bookmark;
    private int shownBookmark, shownChoice;
    private String shownId = "";
    private String feedback = "";
    private boolean jobs, absolute, files, shared, overwrite;
    private int file = 1;
    private String origin = "";
    private String notice = "";
    @Nullable private CompletableFuture<BlueprintArchive.Result> pending;
    @Nullable private ItemStack exportSource;
    @Nullable private CompletableFuture<BlueprintArchive.Info> details;
    private int inspecting;
    private long nextInspection;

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
        return button.equals("SetOrigin") || button.equals("Save") || button.equals("Craft") || button.equals("Batch") || button.equals("Stock")
            || button.equals("Import") || button.equals("Export");
    }

    @Override
    protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        if (recipes) return true;
        // A job may wait for additional stock or for a signal to clear. Its drawing stays locked.
        return slot != null && slot.slot() == 0 && station.running();
    }

    @Override @Nonnull protected List<String> textFields() { return List.of("Origin", "Search"); }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        if (recipes && field.equals("Search") && value.length() <= 48) {
            query = value;
            catalog = RecipeBoard.search(query, playerRef.getLanguage());
            feedback = "";
            choice = page = 0;
        }
        if (jobs && !files && field.equals("Origin")) origin = value.length() <= 42 ? value.strip() : "";
    }

    private void setOrigin() {
        if (station.running()) {
            notice = "Stop before moving the drawing";
            return;
        }
        if (origin.isEmpty() && !station.symmetry()) {
            notice = station.usePin(world, at, plan) ? "Applied pinned drawing" : "Enter X Y Z or pin a drawing within " + BlueprintStation.OFFSET;
            return;
        }
        try {
            String[] parts = origin.split("[ ,]+", 4);
            if (parts.length != 3) throw new NumberFormatException();
            int[] settings = station.settings();
            for (int i = 0; i < 3; i++) {
                settings[i + 2] = Math.subtractExact(Integer.parseInt(parts[i]), absolute ? at.get(i) : 0);
            }
            if (!station.configure(world, at, settings)) notice = "Stay within " + BlueprintStation.OFFSET + " per axis";
        } catch (NumberFormatException | ArithmeticException invalid) {
            notice = "Enter three whole numbers for X Y Z";
        }
    }

    private void manage(String button) {
        if (pending != null) return;
        boolean replace = overwrite && Objects.equals(plan, exportSource) && button.equals("Export");
        overwrite = false;
        notice = "";
        if (button.equals("Files")) {
            files = !files;
            inspecting = 0;
            return;
        }
        if (files) {
            switch (button) {
                case "PrevFile" -> file = 1 + Math.floorMod(file - 2, BlueprintArchive.slots(shared));
                case "NextFile" -> file = 1 + file % BlueprintArchive.slots(shared);
                case "Shelf" -> {
                    if (BlueprintArchive.slots(!shared) == 0) return;
                    shared = !shared;
                    file = Math.min(file, BlueprintArchive.slots(shared));
                }
                case "Import", "Export" -> {
                    if (!Objects.equals(plan, station.inventory().getItemStack((short) 0))) return;
                    exportSource = button.equals("Export") ? plan : null;
                    pending = BlueprintArchive.request(playerRef.getUuid(), file, shared, button.equals("Export"), replace, plan);
                    notice = "Opening file " + file;
                }
            }
        } else {
            switch (button) {
                case "SetOrigin" -> setOrigin();
                case "Units" -> absolute = !absolute;
                case "Missing", "Feed", "Obstructions" -> {
                    if (station.running()) notice = "Stop before changing print settings";
                    else station.click(world, x, y, z, playerRef, button);
                }
            }
        }
    }

    /** The file picker follows one slot at a time. Ignore stale results after a shelf change. */
    private void fileInfo(View view, long tick) {
        int key = shared ? -file : file;
        if (key != inspecting && tick >= nextInspection && (details == null || details.isDone())) {
            inspecting = key;
            nextInspection = tick + 5;
            details = BlueprintArchive.inspect(playerRef.getUuid(), file, shared);
        }
        var result = key != inspecting || details == null || !details.isDone()
            ? new BlueprintArchive.Info("Reading file…", "")
            : details.isCompletedExceptionally() ? new BlueprintArchive.Info("File unavailable", "") : details.join();
        view.text("#FileTitle", result.title());
        view.text("#FileDetail", result.detail());
    }

    private void finishFile() {
        if (pending == null || !pending.isDone()) return;
        var request = pending;
        pending = null;
        if (request.isCompletedExceptionally()) {
            notice = "File unavailable";
            return;
        }
        var result = request.join();
        overwrite = result.confirm() && exportSource != null && exportSource.equals(station.inventory().getItemStack((short) 0));
        notice = result.message();
        if (result.data() == null) {
            if (exportSource != null && !result.confirm()) {
                inspecting = 0;
                nextInspection = 0;
            }
            return;
        }
        var ref = playerRef.getReference();
        if (ref != null && ref.isValid() && ref.getStore() == world.getEntityStore().getStore()) {
            var bag = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
            notice = result.copyTo(bag);
        }
    }

    @Override
    protected void click(@Nonnull String button) {
        if (button.equals("Jobs") && pending == null) {
            jobs = !jobs;
            recipes = false;
            catalog = List.of();
            files = overwrite = false;
            notice = "";
            return;
        }
        if (button.equals("Pause") || button.equals("Stop")) {
            station.click(world, x, y, z, playerRef, button);
            notice = "";
            return;
        }
        if (jobs && switch (button) {
            case "SetOrigin", "Units", "Missing", "Feed", "Obstructions", "Files", "PrevFile", "NextFile", "Shelf",
                "Import", "Export" -> true;
            default -> false;
        }) {
            manage(button);
            return;
        }
        if (pending != null || jobs && (button.equals("Recipes") || button.equals("Next") || button.equals("Previous"))) return;
        notice = "";
        if (button.equals("Stock") && (recipes
                || !Objects.equals(plan, station.inventory().getItemStack((short) 0)))) return;
        if (button.equals("Recipes")) {
            recipes = !recipes;
            if (recipes) {
                catalog = RecipeBoard.search(query, playerRef.getLanguage());
                choice = 0;
                if (!catalog.isEmpty()) select(0);
            } else {
                catalog = List.of();
            }
            page = 0;
            return;
        }
        if (recipes) {
            if (catalog.isEmpty()) return;
            if ((button.equals("Save") || button.equals("Craft") || button.equals("Batch"))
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
                case "Craft", "Batch" -> feedback = entry.craft(world, at, station, playerRef, bookmark, button.equals("Batch"));
                case "Previous", "Next" -> {
                    int delta = button.equals("Next") ? 1 : -1;
                    if (entry.size() > ROWS) page = Math.floorMod(page + delta, Math.ceilDiv(entry.size(), ROWS));
                    else select(Math.floorMod(bookmark + delta, 4));
                }
                default -> { }
            }
            return;
        }
        switch (button) {
            case "Previous" -> page = Math.floorMod(page - 1, pages);
            case "Next" -> page = (page + 1) % pages;
            default -> {
                if (BUTTONS.contains(button) && !button.equals("Feed") && !button.equals("Missing") && !button.equals("Obstructions")) {
                    station.click(world, x, y, z, playerRef, button);
                }
            }
        }
    }

    private void shift(int by) {
        choice = Math.floorMod(choice + by, catalog.size());
        page = 0;
    }

    private void select(int index) {
        bookmark = index;
        page = 0;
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
        boolean crafting = recipes;
        view.visible("#Setup", jobs && !files);
        view.visible("#Archive", jobs && files);
        view.text("#JobsText", jobs ? "Back" : "Options");
        view.visible("#Pause", station.running());
        view.text("#PauseText", station.paused() ? "Resume" : "Pause");
        if (jobs) {
            view.text("#UnitsText", absolute ? "World" : "Offset");
            view.text("#FeedText", station.pull() ? "Allow" : "Off");
            view.text("#MissingText", station.skip() ? "Skip" : "Wait");
            view.text("#ObstructionsText", switch (station.mode()) {
                case STRICT -> "Stop";
                case FILL -> "Fill gaps";
                case REPLACE -> "Replace";
                case SOLID -> "Cubes";
                case EXACT -> "Match air";
            });
            view.visible("#Shelf", BlueprintArchive.slots(!shared) > 0);
            view.text("#ShelfText", shared ? "Shared" : "Mine");
            view.text("#File", file + " / " + BlueprintArchive.slots(shared));
            view.text("#ExportText", overwrite ? "Replace" : "Export");
            view.visible("#Export", !shared);
            view.text("#FilesText", files ? "Options" : "Files");
        }
        view.visible("#Files", jobs);
        view.visible("#Draft", !crafting);
        view.visible("#Board", crafting);
        view.visible("#MirrorTools", station.symmetry() && !crafting);
        view.visible("#Stock", !crafting);
        view.visible("#PreviewTip", !crafting);
        if (!crafting) view.text("#PreviewTip", station.fuel(world, x, y, z, playerRef));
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
            if (!Objects.equals(current, exportSource)) overwrite = false;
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
        if (crafting && catalog.isEmpty()) {
            rows = List.of();
            shownChoice = -1;
            view.slots("#Output", List.of(ItemStack.EMPTY));
            view.text("#Product", "No matching recipes");
            view.text("#RecipeIndex", "0 / 0");
            view.text("#Saved", "Clear the search to see all recipes");
            view.text("#SaveText", "Save");
        } else if (crafting) {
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
        view.visible("#Empty", !jobs && rows.isEmpty());
        view.visible("#Materials", !jobs && !rows.isEmpty());
        view.text("#Page", crafting && pages <= 1 ? "Board " + (bookmark + 1) + " / 4" : (page + 1) + " / " + pages);
        for (int i = 0; i < ROWS; i++) {
            int index = page * ROWS + i;
            boolean visible = index < rows.size();
            view.visible("#Row" + i, visible);
            if (visible) {
                var material = rows.get(index);
                // The checklist has no slot bindings. Only real stock can be transferred.
                view.slots("#Icon" + i, List.of(new ItemStack(material.item(), 1)));
                String family = crafting ? catalog.get(choice).family(index) : "";
                view.text("#Item" + i, family.isEmpty() ? materialName(material.item()) : "Any " + family.replace('_', ' '));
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
        if (pending != null && pending.isDone()) {
            finishFile();
            show(view);
        }
        if (jobs && files) fileInfo(view, tick);
        if (cursor != station.progress() || tick - lastUpdate >= 10
                || !Objects.equals(plan, station.inventory().getItemStack((short) 0))) {
            show(view);
        }
        view.text("#Status", jobs && !notice.isEmpty() ? notice : !recipes ? station.status()
            : catalog.isEmpty() ? "No recipes match this search"
            : !feedback.isEmpty() ? feedback : catalog.get(choice).id().equals(shownId)
            ? "Craft again using items in your bag" : "Pick a board and save this recipe");
        int frame = station.working() ? (int) (tick % 30 * 16 / 30) + 1 : 0;
        view.visible("#TopIdle", frame == 0);
        for (int i = 1; i <= 16; i++) {
            view.visible("#Top" + i, i == frame);
        }
    }
}
