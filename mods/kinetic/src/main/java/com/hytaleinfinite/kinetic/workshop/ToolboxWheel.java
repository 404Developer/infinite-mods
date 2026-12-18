package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.kinetic.workshop.ToolboxShortcuts.Nearby;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;

/** Keep targets in fixed positions while the wheel is open. Never retarget a click to a replacement box. */
final class ToolboxWheel extends BlockScreen {
    private static final List<String> GRIDS = List.of("Icon0", "Icon1", "Icon2", "Icon3",
        "Icon4", "Icon5", "Icon6", "Icon7", "Belt");
    private final Ref<EntityStore> actor;
    private final ItemContainer bar;
    private final List<Nearby> boxes;
    private Nearby selected;
    private short slot;
    private String notice = "";

    ToolboxWheel(PlayerRef player, World world, Ref<EntityStore> ref, InventoryComponent.Hotbar hotbar, List<Nearby> boxes) {
        super(player, world, boxes.getFirst().pos(), "Pages/Infinite/Kinetic_Toolbox_Wheel.ui");
        actor = ref;
        bar = hotbar.getInventory();
        slot = (short) Math.max(0, hotbar.getActiveSlot());
        this.boxes = List.copyOf(boxes);
    }

    @Override protected boolean isThere() {
        if (!actor.equals(WorkshopKit.live(world, playerRef))) return false;
        var hotbar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null || hotbar.getInventory() != bar || slot < 0 || slot >= bar.getCapacity()) return false;
        if (selected != null) return selected.present(world, actor);
        return boxes.stream().anyMatch(entry -> entry.present(world, actor));
    }

    @Override @Nonnull protected List<String> previewGrids() { return GRIDS; }
    @Override @Nonnull protected List<String> buttons() { return List.of("Back", "Open", "Unlink"); }
    @Override protected boolean requiresCurrentView(@Nonnull String key) { return true; }

    @Override protected void previewClick(@Nonnull String grid, int index, boolean right) {
        notice = "";
        if ("Belt".equals(grid)) {
            if (index < bar.getCapacity()) slot = (short) index;
            return;
        }
        int choice = GRIDS.indexOf(grid);
        if (index != 0 || choice < 0 || choice >= Toolbox.DRAWERS) return;
        if (selected == null) {
            if (choice >= boxes.size()) return;
            var entry = boxes.get(choice);
            if (entry.allowed(world, actor) && isThere()) {
                selected = entry;
                if (right) click("Open");
            }
            return;
        }
        if (!selected.allowed(world, actor) || !isThere()) return;
        var box = selected.box();
        var sample = box.first(choice);
        var held = bar.getItemStack(slot);
        if (ItemStack.isEmpty(sample)) {
            notice = "Choose a stocked drawer";
        } else if (!ItemStack.isEmpty(held) && !Toolbox.same(held, sample)) {
            notice = "Choose an empty or matching hotbar slot";
        } else {
            var store = actor.getStore();
            var links = store.ensureAndGetComponent(actor, ToolboxLinks.type);
            links.link(world, selected.pos(), box, slot, sample);
            WorkshopKit.session(store, actor).selection.choose(box, choice);
            notice = "Drawer " + (choice + 1) + " now supplies hotbar slot " + (slot + 1);
        }
    }

    @Override protected void click(@Nonnull String button) {
        notice = "";
        switch (button) {
            case "Back" -> selected = null;
            case "Unlink" -> {
                var links = actor.getStore().getComponent(actor, ToolboxLinks.type);
                if (links != null && links.linked(slot)) {
                    links.unlink(slot);
                    notice = "Disconnected slot " + (slot + 1);
                } else notice = "This slot has no link";
            }
            case "Open" -> {
                if (selected == null) {
                    notice = "Choose a toolbox first";
                } else if (selected.allowed(world, actor) && isThere()) {
                    var page = ToolboxPage.open(playerRef, world, selected.pos());
                    var store = actor.getStore();
                    if (page != null) store.getComponent(actor, Player.getComponentType()).getPageManager()
                        .openCustomPage(actor, store, page);
                }
            }
        }
    }

    private static String shortName(String text) {
        return text.length() > 21 ? text.substring(0, 20) + "…" : text;
    }

    @Override protected void show(@Nonnull View view) {}

    @Override protected void showLive(@Nonnull View view) {
        var links = actor.getStore().getComponent(actor, ToolboxLinks.type);
        String language = playerRef.getLanguage();
        view.text("#Title", selected == null ? "Nearby toolboxes" : selected.box().name(language));
        view.text("#Choice", "Hotbar slot " + (slot + 1));
        view.text("#Hint", selected == null ? "Select a toolbox" : "Select supplies to link this slot");
        for (int i = 0; i < Toolbox.DRAWERS; i++) {
            String name = "", count = "";
            var icon = ItemStack.EMPTY;
            boolean active = false;
            if (selected != null) {
                var box = selected.box();
                var sample = box.first(i);
                name = "Drawer " + (i + 1);
                count = "Empty";
                if (!ItemStack.isEmpty(sample)) {
                    icon = sample.withQuantity(1);
                    name = shortName(Format.name(icon.getItem(), language));
                    count = "Drawer " + (i + 1) + "   ·   " + box.count(i);
                    active = links != null && links.supplies(world, selected.pos(), box, slot, sample);
                }
            } else if (i < boxes.size()) {
                var entry = boxes.get(i);
                var pos = entry.pos();
                if (entry.present(world, actor)) {
                    name = shortName(entry.box().name(language));
                    icon = new ItemStack(entry.box().item);
                    count = pos.x + ", " + pos.y + ", " + pos.z;
                    active = links != null && links.matches(world, pos, entry.box(), slot);
                }
            }
            view.text("#Name" + i, name);
            view.text("#Count" + i, count);
            view.slots("#Icon" + i, List.of(icon));
            view.visible("#Active" + i, active);
        }
        var items = new ArrayList<ItemStack>();
        for (short i = 0; i < bar.getCapacity(); i++) {
            var item = bar.getItemStack(i);
            items.add(ItemStack.isEmpty(item) ? ItemStack.EMPTY : item);
            if (i < 9) {
                view.visible("#Slot" + i, i == slot);
                view.visible("#Supply" + i, links != null && links.linked(i));
            }
        }
        view.slots("#Belt", items);
        view.text("#Notice", !notice.isEmpty() ? notice : selected == null
            ? "Click a toolbox to pick supplies. Right-click to open all drawers."
            : "Click a hotbar slot, then a drawer to keep half a stack in that slot.");
    }
}
