package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One visitor's file browser. The physical table owns no inventory or private drawings. */
public final class DraftingTable extends BlockScreen {
    public static final String ITEM = "Kinetic_Drafting_Table";
    private static final int ROWS = 10;
    private static final List<String> ACTIONS = List.of("BackPage", "MorePage", "Shelf", "Refresh", "Import", "Export", "Copy", "Previous", "Next",
        "Codes", "MakeCode", "ReadCode", "File1", "File2", "File3", "File4", "File5", "File6", "File7", "File8", "File9", "File10");

    public static final class Use extends BlockInteraction {
        static final BuilderCodec<Use> CODEC = BuilderCodec.builder(Use.class, Use::new, SimpleBlockInteraction.CODEC)
            .documentation("Browse your drawing files, import or copy a scroll at a Drafting Table.").build();

        @Override
        protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                                   @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
            var entity = context.getEntity();
            return entity != null && BlockScreen.open(ITEM, entity, buffer.getStore(), world, at);
        }
    }

    private record Scroll(short slot, ItemStack item) {}
    private int file = 1, blank;
    private boolean shared;
    private String status = "";
    private String code = "";
    private boolean sharing, replaceField;
    private long nextCode;
    private long nextRefresh;
    private List<Scroll> drawings = List.of();
    @Nullable private Scroll selected, replacing, writing;
    private String title = "", dimensions = "";
    private List<ItemStack> examples = List.of();
    private List<BlueprintArchive.Info> shelf = List.of();
    @Nullable private CompletableFuture<List<BlueprintArchive.Info>> listing;
    @Nullable private CompletableFuture<BlueprintArchive.Result> request;

    private DraftingTable(PlayerRef player, World world, Vector3i at) {
        super(player, world, at, "Pages/Infinite/" + ITEM + ".ui");
    }

    @Nullable public static DraftingTable open(PlayerRef player, World world, Vector3i at) {
        var page = new DraftingTable(player, world, at);
        if (!page.isThere()) return null;
        page.refresh();
        return page;
    }

    @Override protected boolean isThere() {
        if (BlueprintPreview.nearby(world, playerRef, x, y, z, 12) == null || !BlueprintPlan.loaded(world, x, y, z)) return false;
        var type = Blocks.type(world, x, y, z);
        return type != null && ITEM.equals(type.getId());
    }

    @Override @Nonnull protected List<String> buttons() { return ACTIONS; }

    @Override @Nonnull protected List<String> textFields() { return List.of("Code"); }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        if (!sharing || !"Code".equals(field)) return;
        code = value.length() <= BlueprintArchive.CODE_LENGTH + 2 ? value.strip() : "";
        status = code.isEmpty() ? "Paste a drawing code up to 256 KiB" : "Read code writes the drawing to one blank Blueprint";
    }

    @Override protected boolean requiresCurrentView(@Nonnull String button) {
        return button.startsWith("File") || button.endsWith("Code") || button.equals("Import") || button.equals("Export") || button.equals("Copy");
    }

    private ItemContainer bag() {
        var actor = playerRef.getReference();
        return InventoryComponent.getCombined(actor.getStore(), actor, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
    }

    private int offset() { return (file - 1) / ROWS * ROWS; }

    private int pages() { return Math.ceilDiv(BlueprintArchive.slots(shared), ROWS); }

    private void refresh() {
        shelf = List.of();
        nextRefresh = world.getTick() + 8;
        var owner = playerRef.getUuid();
        boolean common = shared;
        // Read sequentially off the world thread. A visitor can have at most one shelf scan in flight.
        CompletableFuture<List<BlueprintArchive.Info>> scan = CompletableFuture.completedFuture(new ArrayList<>());
        int end = Math.min(offset() + ROWS, BlueprintArchive.slots(shared));
        for (int i = offset() + 1; i <= end; i++) {
            int index = i;
            scan = scan.thenCompose(list -> BlueprintArchive.inspect(owner, index, common).thenApply(info -> {
                list.add(info);
                return list;
            }));
        }
        listing = scan;
    }

    private void select(@Nullable Scroll scroll) {
        if (Objects.equals(selected, scroll)) return;
        selected = scroll;
        replacing = null;
        title = dimensions = "";
        examples = List.of();
        if (scroll == null) return;
        var plan = BlueprintPlan.read(scroll.item);
        if (plan == null) {
            title = "Unreadable drawing";
            return;
        }
        String name = BlueprintArchive.title(scroll.item, plan);
        title = name.isEmpty() ? "Untitled drawing" : name;
        dimensions = plan.dimensions() + "   ·   " + plan.cells().size() + " blocks";
        examples = plan.costs().entrySet().stream().limit(5).map(e -> new ItemStack(e.getKey(), e.getValue())).toList();
    }

    private void inventory(ItemContainer bag) {
        var live = new ArrayList<Scroll>();
        blank = 0;
        for (short i = 0; i < bag.getCapacity(); i++) {
            var stack = bag.getItemStack(i);
            if (ItemStack.isEmpty(stack) || !BlueprintPlan.ITEM.equals(stack.getItemId()) || stack.getQuantity() != 1) continue;
            if (SurveyInteraction.blank(stack)) blank++;
            else if (SurveyInteraction.hasDrawing(stack)) live.add(new Scroll(i, stack));
        }
        drawings = live;
        if (!drawings.contains(selected)) select(drawings.isEmpty() ? null : drawings.getFirst());
    }

    @Override protected void click(@Nonnull String button) {
        if (request != null || !ACTIONS.contains(button)) return;
        if (sharing ? button.equals("Import") || button.equals("Export") : button.endsWith("Code")) return;
        var bag = bag();
        var before = selected;
        boolean replace = replacing != null && replacing.equals(selected);
        replacing = null;
        inventory(bag);
        status = "";
        if (!Objects.equals(before, selected) && (button.equals("Copy") || button.equals("Export") || button.equals("MakeCode"))) {
            status = "Drawing changed · Select it again";
            return;
        }
        if (button.startsWith("File")) {
            int next = offset() + Integer.parseInt(button.substring(4));
            if (next <= BlueprintArchive.slots(shared)) file = next;
            return;
        }
        switch (button) {
            case "BackPage", "MorePage" -> {
                if (listing != null || pages() < 2) return;
                int page = Math.floorMod(offset() / ROWS + (button.equals("MorePage") ? 1 : -1), pages());
                file = page * ROWS + 1;
                refresh();
            }
            case "Refresh", "Shelf" -> {
                if (listing != null || button.equals("Refresh") && world.getTick() < nextRefresh) return;
                if (button.equals("Shelf")) {
                    if (BlueprintArchive.slots(!shared) == 0) return;
                    shared = !shared;
                    file = Math.min(file, BlueprintArchive.slots(shared));
                }
                refresh();
            }
            case "Previous", "Next" -> {
                if (!drawings.isEmpty()) {
                    int i = drawings.indexOf(selected) + (button.equals("Next") ? 1 : -1);
                    select(drawings.get(Math.floorMod(i, drawings.size())));
                }
            }
            case "Codes" -> {
                sharing = !sharing;
                code = "";
                replaceField = sharing;
                if (sharing) status = "Make a code from the chosen drawing, or paste one to import";
            }
            case "MakeCode" -> {
                if (world.getTick() < nextCode) return;
                nextCode = world.getTick() + 4;
                var text = selected == null ? null : BlueprintArchive.share(selected.item);
                if (text == null) status = "Choose a saved drawing up to 256 KiB";
                else {
                    code = text;
                    replaceField = true;
                    status = "Select the field and copy all · Base64 drawing without the pin";
                }
            }
            case "ReadCode" -> {
                if (world.getTick() < nextCode) return;
                nextCode = world.getTick() + 4;
                if (blank == 0) status = "Carry a blank Blueprint to import";
                else status = BlueprintArchive.importCode(code, bag);
            }
            case "Copy" -> {
                if (selected == null) status = "Carry a saved drawing to copy";
                else if (blank == 0) status = "Carry a blank Blueprint for the copy";
                else status = BlueprintArchive.duplicate(selected.item, bag);
            }
            case "Import", "Export" -> {
                boolean write = button.equals("Export");
                if (listing != null) status = "Wait for the shelf";
                else if (write && shared) status = "Shared files are read-only";
                else if (write && selected == null) status = "Carry a saved drawing to export";
                else if (!write && blank == 0) status = "Carry a blank Blueprint to import";
                else {
                    writing = write ? selected : null;
                    request = BlueprintArchive.request(playerRef.getUuid(), file, shared, write, replace,
                        writing == null ? null : writing.item);
                    status = "Opening file " + file;
                }
            }
        }
    }

    @Override protected void showLive(@Nonnull View view) {
        if (listing != null && listing.isDone()) {
            if (listing.isCompletedExceptionally()) status = "Shelf unavailable";
            else shelf = listing.join();
            listing = null;
            show(view);
        }
        if (request != null && request.isDone()) {
            if (request.isCompletedExceptionally()) status = "File unavailable";
            else {
                var result = request.join();
                status = result.copyTo(bag());
                if (result.confirm() && Objects.equals(writing, selected)) replacing = selected;
                else if (writing != null) refresh();
            }
            writing = null;
            request = null;
            show(view);
        }
    }

    @Override protected void show(@Nonnull View view) {
        inventory(bag());
        view.text("#Heading", shared ? "Shared drawings" : "My drawings");
        view.text("#ShelfText", shared ? "My files" : "Shared");
        view.visible("#Shelf", BlueprintArchive.slots(!shared) > 0);
        view.visible("#ShelfNavigation", pages() > 1);
        view.text("#ShelfPage", "Page " + (offset() / ROWS + 1) + " / " + pages());
        for (int i = 1; i <= ROWS; i++) {
            int index = offset() + i;
            boolean present = index <= BlueprintArchive.slots(shared);
            view.visible("#File" + i, present);
            view.text("#Index" + i, !present ? "" : index < 10 ? "0" + index : Integer.toString(index));
            var info = shelf.size() < i ? null : shelf.get(i - 1);
            view.text("#Name" + i, !present ? "" : info == null ? "…" : info.title());
            view.text("#Detail" + i, info == null ? "" : info.detail());
            view.visible("#Selected" + i, file == index);
        }
        view.visible("#FileNumber", !sharing);
        view.visible("#Import", !sharing);
        view.visible("#Export", !sharing && !shared);
        view.visible("#ReadOnly", !sharing && shared);
        view.visible("#Transfer", sharing);
        view.text("#CodesText", sharing ? "Files" : "Codes");
        if (sharing && replaceField) {
            view.inputValue("#Code", code);
            replaceField = false;
        }
        view.text("#ExportText", replacing == null ? "Export" : "Replace");
        view.text("#FileNumber", "File " + file);
        view.text("#Chosen", selected == null ? "No saved drawings" : title);
        view.text("#Size", dimensions);
        view.text("#Position", selected == null ? "0 / 0" : (drawings.indexOf(selected) + 1) + " / " + drawings.size());
        view.text("#Blanks", blank + (blank == 1 ? " blank Blueprint" : " blank Blueprints"));
        var slots = new ArrayList<>(examples);
        while (slots.size() < 5) slots.add(ItemStack.EMPTY);
        view.slots("#Materials", slots);
        view.text("#Notice", !status.isEmpty() ? status : listing != null ? "Reading files…"
            : sharing ? "Paste a Base64 drawing or make a code to share" : "Import and Copy each use one blank Blueprint");
    }
}
