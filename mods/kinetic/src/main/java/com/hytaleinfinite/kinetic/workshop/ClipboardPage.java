package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Only the holder of this particular clipboard can change it. The draft and cursor are local to its page. */
public final class ClipboardPage extends BlockScreen {
    private static final List<String> BUTTONS = List.of("Notes", "Supplies", "Settings", "Share",
        "Row0", "Row1", "Row2", "Row3", "Check0", "Check1", "Check2", "Check3",
        "Up", "Down", "Add", "Write", "Remove", "Previous", "Next");
    private static final int ROWS = 4;

    private WorkshopUse.Hand hand;
    private int selected;
    private int page;
    private boolean supplies;
    private boolean settings;
    private String draft = "";
    private String hint = "Select a note to edit it · Tick a box to finish";
    private boolean removing;

    private ClipboardPage(WorkshopUse.Hand hand) {
        super(hand.player(), hand.world(), new Vector3i(), "Pages/Infinite/Kinetic_Work_Clipboard.ui");
        this.hand = hand;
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

    @Override protected boolean isThere() { return hand.holding(); }
    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }
    @Override @Nonnull protected List<String> textFields() { return List.of("Draft"); }

    @Override
    protected boolean requiresCurrentView(@Nonnull String name) {
        return name.equals("Remove") || name.equals("Share") || name.equals("Write");
    }

    @Override
    protected void input(@Nonnull String field, @Nonnull String value) {
        if (settings) return;
        removing = false;
        draft = ClipboardBook.valid(value) ? value.strip() : "";
        hint = draft.isEmpty() ? "Use 1–40 plain characters" : "Add a new line or replace the selected line";
    }

    private void select(int index, int size) {
        selected = Math.clamp(index, 0, Math.max(0, size - 1));
        page = selected / ROWS;
    }

    private void commit(ItemStack updated, String message) {
        if (!isThere() || !hand.replace(updated)) {
            hint = "Clipboard changed · Reopen the page";
            return;
        }
        hand = new WorkshopUse.Hand(world, playerRef, hand.bar(), hand.slot(), updated, hand.creative(), hand.crouch(), null);
        hint = message;
    }

    private void share() {
        var bar = hand.bar();
        short slot = (short) ((hand.slot() + 1) % bar.getCapacity());
        var other = bar.getItemStack(slot);
        var copy = ClipboardBook.share(hand.item(), other);
        if (slot == hand.slot() || copy == null || !WorkshopKit.replace(bar, slot, other, copy)) {
            hint = "Put a blank clipboard in the next hotbar slot";
            return;
        }
        hint = "Shared all three pages with the next clipboard";
    }

    @Override
    protected void click(@Nonnull String button) {
        if (!isThere() || !BUTTONS.contains(button)) return;
        boolean confirmed = removing;
        removing = false;
        if (button.equals("Notes") || button.equals("Supplies") || button.equals("Settings")) {
            selected = page = 0;
            settings = button.equals("Settings");
            supplies = button.equals("Supplies");
            hint = settings ? "Crouch and right-click a matching machine to paste"
                : supplies ? "A fresh printer snapshot replaces this list"
                : "Select a line, then type its replacement";
            return;
        }
        if (button.equals("Share")) {
            share();
            return;
        }

        var profiles = ClipboardBook.profiles(hand.item());
        var lines = new ArrayList<>(ClipboardBook.lines(hand.item(), supplies));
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
                hint = settings ? profiles.get(index).line(hand.item()) : "Line " + (index + 1) + " selected";
                return;
            }
            var before = lines.get(index);
            lines.set(index, new ClipboardBook.Line(before.text(), !before.done()));
            commit(ClipboardBook.write(hand.item(), supplies, lines), before.done() ? "Reopened" : "Checked off");
            return;
        }
        if (button.equals("Remove") && size > 0) {
            if (!confirmed) {
                removing = true;
                hint = "Press Remove again to erase line " + (selected + 1);
                return;
            }
            if (settings) {
                commit(profiles.get(selected).forget(hand.item()), "Removed this preset");
            } else {
                lines.remove(selected);
                commit(ClipboardBook.write(hand.item(), supplies, lines), "Removed one line");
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
            if (draft.isEmpty()) {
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
        commit(ClipboardBook.write(hand.item(), supplies, lines), "Saved line " + (selected + 1));
    }

    private static String fit(String text, int limit) {
        return text.codePointCount(0, text.length()) <= limit ? text : text.substring(0, text.offsetByCodePoints(0, limit - 1)) + "…";
    }

    @Override
    protected void show(@Nonnull View view) {
        var profiles = ClipboardBook.profiles(hand.item());
        var lines = ClipboardBook.lines(hand.item(), supplies);
        int size = settings ? profiles.size() : lines.size();
        String title = settings ? "Machine settings" : supplies ? "Missing supplies" : "Workshop notes";
        view.text("#Title", title + " · " + size);
        view.text("#Page", (page + 1) + " / " + Math.max(1, Math.ceilDiv(size, ROWS)));
        view.text("#Hint", fit(hint, 54));
        view.visible("#Editors", !settings);
        view.visible("#PasteTip", settings);
        view.visible("#Empty", size == 0);
        view.text("#Empty", settings ? "Right-click a machine to record its settings"
            : supplies ? "Copy a printer or mirror to list its shortages" : "Type a note below and press Add");
        for (int i = 0; i < ROWS; i++) {
            int index = page * ROWS + i;
            boolean present = index < size;
            view.visible("#Line" + i, present);
            if (!present) continue;
            view.visible("#Selected" + i, selected == index);
            view.visible("#Check" + i, !settings);
            view.visible("#Checked" + i, !settings && lines.get(index).done());
            view.text("#Number" + i, Integer.toString(index + 1));
            view.text("#Note" + i, settings ? fit(profiles.get(index).line(hand.item()), 44) : lines.get(index).text());
        }
    }
}
