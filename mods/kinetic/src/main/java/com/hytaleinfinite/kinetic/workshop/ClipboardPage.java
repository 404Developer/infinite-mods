package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.kinetic.instruments.LivePages;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Only the holder of this particular clipboard can change it. The draft and cursor are local to its page. */
public final class ClipboardPage extends BlockScreen {
    private static final List<String> BUTTONS = List.of("Notes", "Supplies", "Settings", "Share", "Live",
        "Row0", "Row1", "Row2", "Row3", "Check0", "Check1", "Check2", "Check3",
        "Up", "Down", "Add", "Write", "Remove", "ClearDone", "Previous", "Next");
    private static final int ROWS = ClipboardBook.ROWS;

    private WorkshopUse.Hand hand;
    private final PostedClipboard posted;
    private ItemStack current;
    private int selected;
    private int page;
    private boolean supplies;
    private boolean settings;
    private boolean live;
    private List<String> readings = List.of();
    private long checked = Long.MIN_VALUE;
    private String draft = "";
    private String hint = "Select a note to edit it · Tick a box to finish";
    private String removing;

    private ClipboardPage(WorkshopUse.Hand hand) {
        super(hand.player(), hand.world(), new Vector3i(), "Pages/Infinite/Kinetic_Work_Clipboard.ui");
        this.hand = hand;
        posted = null;
        current = hand.item();
    }

    private ClipboardPage(World world, PlayerRef reader, Vector3i target, PostedClipboard board) {
        super(reader, world, target, "Pages/Infinite/Kinetic_Work_Clipboard.ui");
        posted = board;
        current = board.item();
        int size = ClipboardBook.lines(current, false).size();
        select(board.page() * ROWS, size);
        hint = "Shared notes · Changes are visible to everyone";
        if (sample()) openReadings();
    }

    static boolean open(World world, PlayerRef reader, Vector3i target, PostedClipboard board) {
        var ref = WorkshopKit.live(world, reader);
        if (ref == null) return false;
        var pages = ref.getStore().getComponent(ref, Player.getComponentType()).getPageManager();
        if (pages.getCustomPage() != null) return false;
        pages.openCustomPage(ref, ref.getStore(), new ClipboardPage(world, reader, target, board));
        return true;
    }

    static boolean open(WorkshopUse.Hand hand) {
        var request = hand.detached();
        if (hand.context() == null) return openNow(request);
        hand.world().execute(() -> openNow(request));
        return true;
    }

    private static boolean openNow(WorkshopUse.Hand hand) {
        var ref = WorkshopKit.live(hand.world(), hand.player());
        if (ref == null || !hand.holding()) return false;
        var player = ref.getStore().getComponent(ref, Player.getComponentType());
        if (player.getPageManager().getCustomPage() != null) return false;
        player.getPageManager().openCustomPage(ref, ref.getStore(), new ClipboardPage(hand));
        return true;
    }

    @Override protected boolean isThere() {
        if (posted == null) return hand.holding();
        var ref = WorkshopKit.live(world, playerRef);
        return ref != null && PostedClipboard.at(world, x, y, z) == posted
            && WorkshopAim.visible(world, ref, new Vector3i(x, y, z));
    }

    private boolean refresh() {
        if (posted == null || posted.item() == current) return false;
        current = posted.item();
        removing = null;
        selected = page = 0;
        hint = "Shared notes changed · Select the line again";
        return true;
    }

    private boolean sample() {
        if (posted == null || world.getTick() == checked) return false;
        checked = world.getTick();
        List<String> next = LivePages.read(world, x, y, z);
        if (next.equals(readings)) return false;
        boolean changed = live || readings.isEmpty() != next.isEmpty();
        readings = next;
        if (live) page = Math.min(page, Math.max(0, readings.size() - 1) / ROWS);
        return changed;
    }

    private void openReadings() {
        settings = supplies = false;
        live = true;
        page = 0;
        for (int i = 0; i < readings.size(); i++) {
            if (!readings.get(i).isEmpty()) {
                page = i / ROWS;
                break;
            }
        }
    }

    @Override protected void showLive(@Nonnull View view) {
        if (sample() || refresh()) show(view);
    }
    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }
    @Override @Nonnull protected List<String> textFields() { return List.of("Draft"); }

    @Override
    protected boolean requiresCurrentView(@Nonnull String name) {
        return posted != null || name.equals("Remove") || name.equals("ClearDone") || name.equals("Share") || name.equals("Write");
    }

    @Override
    protected void input(@Nonnull String field, @Nonnull String value) {
        if (settings || live) return;
        removing = null;
        draft = ClipboardBook.valid(value, supplies) ? value.strip() : "";
        hint = draft.isEmpty() ? "Use 1–" + (supplies ? ClipboardBook.LENGTH : ClipboardBook.NOTE_LENGTH)
            + " plain characters" : "Add a new line or replace the selected line";
    }

    private void select(int index, int size) {
        selected = Math.clamp(index, 0, Math.max(0, size - 1));
        page = selected / ROWS;
        if (posted != null && !settings && !supplies && selected < size) {
            posted.showPage(world, x, y, z, page);
        }
    }

    private void commit(ItemStack updated, String message) {
        if (!isThere() || !(posted == null ? hand.replace(updated) : posted.write(world, x, y, z, current, updated))) {
            hint = "Clipboard changed · Reopen the page";
            return;
        }
        current = updated;
        if (posted == null) hand = new WorkshopUse.Hand(world, playerRef, hand.bar(), hand.slot(), updated,
            hand.creative(), hand.crouch(), null);
        hint = message;
    }

    private void share() {
        var ref = WorkshopKit.live(world, playerRef);
        if (ref == null) return;
        var hotbar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (hotbar == null || hotbar.getActiveSlot() < 0) return;
        var bar = hotbar.getInventory();
        short slot = posted == null ? (short) ((hand.slot() + 1) % bar.getCapacity()) : hotbar.getActiveSlot();
        var other = bar.getItemStack(slot);
        var copy = ClipboardBook.share(current, other);
        if (posted == null && slot == hand.slot() || copy == null || !WorkshopKit.replace(bar, slot, other, copy)) {
            hint = posted == null ? "Put a blank clipboard in the next hotbar slot" : "Hold a blank clipboard to take a copy";
            return;
        }
        hint = posted == null ? "Shared all three pages with the next clipboard" : "Shared all three pages with your clipboard";
    }

    @Override
    protected void click(@Nonnull String button) {
        if (!isThere() || !BUTTONS.contains(button) || refresh()) return;
        boolean confirmed = button.equals(removing);
        removing = null;
        if (button.equals("Notes") || button.equals("Supplies") || button.equals("Settings")) {
            selected = page = 0;
            live = false;
            settings = button.equals("Settings");
            supplies = button.equals("Supplies");
            if (posted != null && !settings && !supplies) posted.showPage(world, x, y, z, page);
            hint = settings ? "Left-click a matching machine to paste"
                : supplies ? "A fresh printer snapshot replaces this list"
                : "Select a line, then type its replacement";
            return;
        }
        if (button.equals("Live")) {
            if (posted != null && !readings.isEmpty()) openReadings();
            return;
        }
        if (live) {
            if (button.equals("Next") || button.equals("Previous")) {
                int count = Math.max(1, Math.ceilDiv(readings.size(), ROWS));
                page = Math.floorMod(page + (button.equals("Next") ? 1 : -1), count);
            }
            return;
        }
        if (button.equals("Share")) {
            share();
            return;
        }

        var profiles = ClipboardBook.profiles(current);
        var lines = new ArrayList<>(ClipboardBook.lines(current, supplies));
        int size = settings ? profiles.size() : lines.size();
        if (button.equals("Next") || button.equals("Previous")) {
            int pages = Math.max(1, Math.ceilDiv(size, ROWS));
            select(Math.floorMod(page + (button.equals("Next") ? 1 : -1), pages) * ROWS, size);
            hint = "Page " + (page + 1) + " of " + pages;
            return;
        }
        if (button.startsWith("Row") || button.startsWith("Check")) {
            int index = page * ROWS + button.charAt(button.length() - 1) - '0';
            if (index >= size) return;
            select(index, size);
            if (settings || button.startsWith("Row")) {
                hint = settings ? profiles.get(index).line(current) : "Line " + (index + 1) + " selected";
                return;
            }
            var before = lines.get(index);
            lines.set(index, new ClipboardBook.Line(before.text(), !before.done()));
            commit(ClipboardBook.write(current, supplies, lines), before.done() ? "Reopened" : "Checked off");
            return;
        }
        if (button.equals("ClearDone") && !settings) {
            long done = lines.stream().filter(ClipboardBook.Line::done).count();
            if (done == 0) {
                hint = "No checked lines to clear";
            } else if (!confirmed) {
                removing = button;
                hint = "Press Clear done again to erase " + done + " checked lines";
            } else {
                lines.removeIf(ClipboardBook.Line::done);
                commit(ClipboardBook.write(current, supplies, lines), "Cleared " + done + " checked lines");
                select(selected, lines.size());
            }
            return;
        }
        if (button.equals("Remove") && size > 0) {
            if (!confirmed) {
                removing = button;
                hint = "Press Remove again to erase line " + (selected + 1);
                return;
            }
            if (settings) {
                commit(profiles.get(selected).forget(current), "Removed this preset");
            } else {
                lines.remove(selected);
                commit(ClipboardBook.write(current, supplies, lines), "Removed one line");
            }
            select(selected, size - 1);
            return;
        }
        if (settings) return;
        if (button.equals("Down") || button.equals("Up")) {
            int index = selected + (button.equals("Up") ? -1 : 1);
            if (index < 0 || index >= size) return;
            Collections.swap(lines, selected, index);
            select(index, size);
        } else if (button.equals("Write") || button.equals("Add")) {
            if (!ClipboardBook.valid(draft, supplies)) {
                hint = "Type a note first";
                return;
            }
            if (button.equals("Add")) {
                if (size >= ClipboardBook.limit(supplies)) {
                    hint = "All " + ClipboardBook.limit(supplies) + " lines are in use";
                    return;
                }
                lines.add(new ClipboardBook.Line(draft, false));
                select(size, size + 1);
            } else if (size > 0) {
                lines.set(selected, new ClipboardBook.Line(draft, lines.get(selected).done()));
            } else {
                hint = "Add the first note";
                return;
            }
        } else {
            return;
        }
        commit(ClipboardBook.write(current, supplies, lines), "Saved line " + (selected + 1));
    }

    /** Keep words intact where possible. Hard breaks never split a surrogate pair. */
    private static int wrap(String text) {
        int split = text.lastIndexOf(' ', 40);
        if (split >= Math.max(16, text.length() - 40)) return split;
        int mid = Math.min(36, (text.length() + 1) / 2);
        return Character.isLowSurrogate(text.charAt(mid)) ? mid + 1 : mid;
    }

    private static String fit(String text, int limit) {
        return text.codePointCount(0, text.length()) <= limit ? text : text.substring(0, text.offsetByCodePoints(0, limit - 1)) + "…";
    }

    @Override
    protected void show(@Nonnull View view) {
        refresh();
        sample();
        var profiles = settings ? ClipboardBook.profiles(current) : List.<ClipboardBook.Profile>of();
        var lines = live || settings ? List.<ClipboardBook.Line>of() : ClipboardBook.lines(current, supplies);
        int size = live ? readings.size() : settings ? profiles.size() : lines.size();
        String title = live ? "Live readings" : settings ? "Machine settings" : supplies ? "Printer supplies" : "Workshop notes";
        view.text("#Title", title + " · " + size);
        view.text("#Page", (page + 1) + " / " + Math.max(1, Math.ceilDiv(size, ROWS)));
        view.text("#Hint", live ? "Read only · Select Notes to edit the saved clipboard" : fit(hint, 54));
        view.visible("#Live", !readings.isEmpty());
        view.visible("#Editors", !settings && !live);
        view.visible("#Remove", !live);
        view.visible("#Share", !live);
        view.visible("#ClearDone", !settings && !live && lines.stream().anyMatch(ClipboardBook.Line::done));
        view.visible("#PasteTip", settings);
        view.visible("#Empty", size == 0);
        view.text("#Empty", live ? "Waiting for a linked reading" : settings ? java.util.Objects.requireNonNullElse(
            I18nModule.get().getMessage(playerRef.getLanguage(), "kinetic.workshop.control"),
            "Right-click a machine to record its settings")
            : supplies ? "Copy a printer or mirror to list its materials" : "Type a note below and press Add");
        for (int i = 0; i < ROWS; i++) {
            int index = page * ROWS + i;
            boolean present = index < size;
            view.visible("#Line" + i, present);
            if (!present) continue;
            view.visible("#Selected" + i, !live && selected == index);
            view.visible("#Check" + i, !settings && !live);
            view.visible("#Checked" + i, !settings && !live && lines.get(index).done());
            view.text("#Number" + i, Integer.toString(index + 1));
            String text = live ? readings.get(index) : settings ? fit(profiles.get(index).line(current), 44) : lines.get(index).text();
            int split = settings || text.length() <= 40 ? 0 : wrap(text);
            view.text("#Note" + i, split == 0 ? text : "");
            view.text("#Upper" + i, split == 0 ? "" : text.substring(0, split).stripTrailing());
            view.text("#Lower" + i, split == 0 ? "" : text.substring(split).stripLeading());
        }
    }
}
