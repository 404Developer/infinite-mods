package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Drawer grids display actual stacks. Every transfer goes through the same matching rules as a hand deposit. */
public final class ToolboxPage extends BlockScreen {
    public static final String ID = "Kinetic_Toolbox_Drawers";
    private static final List<String> GRIDS = List.of("Drawer0", "Drawer1", "Drawer2", "Drawer3",
        "Drawer4", "Drawer5", "Drawer6", "Drawer7", "Belt");
    private final Ref<EntityStore> actor;
    private final Vector3i pos;
    private final Toolbox box;
    private final ItemContainer bar;
    private int drawer;
    private short slot;
    private String notice = "";

    private ToolboxPage(PlayerRef player, World world, Vector3i pos, Ref<EntityStore> ref,
                        Toolbox box, InventoryComponent.Hotbar hotbar) {
        super(player, world, pos, "Pages/Infinite/Kinetic_Toolbox_Drawers.ui");
        actor = ref;
        this.pos = new Vector3i(pos);
        this.box = box;
        bar = hotbar.getInventory();
        slot = (short) Math.max(0, hotbar.getActiveSlot());
        drawer = Math.max(0, WorkshopKit.session(ref.getStore(), ref).selection.selected(box, false));
    }

    @Nullable
    public static ToolboxPage open(PlayerRef player, World world, Vector3i pos) {
        var actor = world.isInThread() ? WorkshopKit.live(world, player) : null;
        if (actor == null || !near(actor, pos)) return null;
        var box = Toolbox.at(world, pos.x, pos.y, pos.z);
        if (box == null) return null;
        var hotbar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null) return null;
        var page = new ToolboxPage(player, world, pos, actor, box, hotbar);
        if (!page.isThere()) return null;
        box.openTicks = Math.max(12, world.getTps());
        return page;
    }

    static boolean near(Ref<EntityStore> ref, Vector3i pos) {
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && ToolboxLinks.inRange(body.getPosition().distanceSquared(pos.x + .5, pos.y + .5, pos.z + .5));
    }

    @Override protected boolean isThere() {
        if (!actor.equals(WorkshopKit.live(world, playerRef)) || !near(actor, pos) || Toolbox.at(world, x, y, z) != box) return false;
        var hotbar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        return hotbar != null && hotbar.getInventory() == bar && slot >= 0 && slot < bar.getCapacity();
    }

    @Override @Nonnull protected List<String> previewGrids() { return GRIDS; }
    @Override @Nonnull protected List<String> buttons() { return List.of("Take", "Link", "Store", "Return", "Tint"); }
    @Override protected boolean requiresCurrentView(@Nonnull String key) { return true; }

    @Override protected void previewClick(@Nonnull String grid, int index, boolean right) {
        notice = "";
        if ("Belt".equals(grid)) {
            if (index >= bar.getCapacity()) return;
            slot = (short) index;
            if (right) click("Store");
        } else if (index < Toolbox.STACKS) {
            int choice = GRIDS.indexOf(grid);
            if (choice < 0 || choice >= Toolbox.DRAWERS) return;
            drawer = choice;
            WorkshopKit.session(actor.getStore(), actor).selection.choose(box, drawer);
            if (right) click("Link");
        }
    }

    @Override protected void click(@Nonnull String button) {
        if (!ToolboxShortcuts.allowed(world, actor, pos, box) || !isThere()) {
            notice = "Toolbox unavailable";
            return;
        }
        var store = actor.getStore();
        var links = store.getComponent(actor, ToolboxLinks.type);
        var sample = box.first(drawer);
        var held = bar.getItemStack(slot);
        boolean linked = links != null && links.matches(world, pos, box, slot);
        if ("Tint".equals(button)) {
            notice = ToolboxPaint.apply(world, actor, pos, box, bar, slot, held, this::isThere);
            return;
        }
        if ("Link".equals(button)) {
            if (linked) {
                links.unlink(slot);
                notice = "Disconnected hotbar slot " + (slot + 1);
            } else if (sample == null) notice = "Select a stocked drawer first";
            else if (!ItemStack.isEmpty(held) && !Toolbox.same(held, sample)) notice = "Choose an empty or matching hotbar slot";
            else {
                store.ensureAndGetComponent(actor, ToolboxLinks.type).link(world, pos, box, slot, sample);
                notice = "Slot " + (slot + 1) + " now keeps half a stack from drawer " + (drawer + 1);
            }
            return;
        }
        int moved;
        switch (button) {
            case "Take" -> {
                moved = box.supply(drawer, bar, slot, Integer.MAX_VALUE, this::isThere);
                notice = moved > 0 ? "Took " + moved + " into slot " + (slot + 1) : "Choose a stocked drawer and a matching or empty slot";
            }
            case "Store" -> {
                moved = box.deposit(bar, slot, this::isThere);
                if (moved > 0) drawer = Math.max(0, box.find(held, false));
                notice = moved > 0 ? "Stored " + moved + " items" : "Nothing fits from that slot";
            }
            case "Return" -> {
                int amount = depositMatches(bar, links);
                if (!isThere()) return;
                var storage = store.getComponent(actor, InventoryComponent.Storage.getComponentType());
                if (storage != null) amount += depositMatches(storage.getInventory(), null);
                if (!isThere()) return;
                var backpack = store.getComponent(actor, InventoryComponent.Backpack.getComponentType());
                if (backpack != null) amount += depositMatches(backpack.getInventory(), null);
                moved = amount;
                notice = "Returned " + amount + " matching items · Disconnected this box's slots";
            }
            default -> { return; }
        }
        if (moved > 0) {
            if (links != null && !"Return".equals(button)) links.unlink(slot);
            ToolboxUse.changed(world, box, x, y, z);
        }
    }

    private int depositMatches(ItemContainer items, @Nullable ToolboxLinks links) {
        int moved = 0;
        for (short i = 0; i < items.getCapacity() && isThere(); i++) {
            boolean here = links != null && links.matches(world, pos, box, i);
            if (here) links.unlink(i);
            else if (links != null && links.linked(i)) continue;
            if (here || box.find(items.getItemStack(i), false) >= 0) moved += box.deposit(items, i, this::isThere);
        }
        return moved;
    }

    @Override protected void show(@Nonnull View view) {
        view.text("#Position", x + ", " + y + ", " + z);
    }

    @Override protected void showLive(@Nonnull View view) {
        // Keep the lid open between screen updates, including the 30-tick
        // refresh interval while the client acknowledges the previous view.
        box.openTicks = Math.max(box.openTicks, Math.max(32, world.getTps()));
        var links = actor.getStore().getComponent(actor, ToolboxLinks.type);
        var selected = links != null && links.matches(world, pos, box, slot);
        view.text("#Title", box.name(playerRef.getLanguage()));
        var pigment = bar.getItemStack(slot);
        String tint = ItemStack.isEmpty(pigment) ? null : Toolbox.TINTS.get(pigment.getItemId());
        view.text("#TintText", tint == null ? "Repaint" : "Paint " + tint.substring(Toolbox.PREFIX.length()).replace('_', ' '));
        view.text("#LinkText", selected ? "Unlink slot" : "Link slot");
        view.text("#Choice", "Drawer " + (drawer + 1) + "     /     Hotbar " + (slot + 1));
        for (int i = 0; i < Toolbox.DRAWERS; i++) {
            view.slots("#Drawer" + i, box.drawer(i));
            view.visible("#Selected" + i, i == drawer);
            int total = box.count(i);
            String text = total == 0 ? "Empty" : Integer.toString(total);
            if (links != null && links.supplies(world, pos, box, slot, box.first(i))) text = "Linked";
            view.text("#Count" + i, text);
        }
        var belt = new ArrayList<ItemStack>();
        for (short i = 0; i < bar.getCapacity(); i++) {
            var stack = bar.getItemStack(i);
            belt.add(ItemStack.isEmpty(stack) ? ItemStack.EMPTY : stack);
            if (i < 9) {
                view.visible("#Active" + i, slot == i);
                view.visible("#Supply" + i, links != null && links.matches(world, pos, box, i));
            }
        }
        view.slots("#Belt", belt);
        view.text("#Notice", notice.isEmpty() ? "Select a drawer and a hotbar slot. Right-click a drawer to link, or a slot to store." : notice);
    }
}
