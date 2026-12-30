package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.ArrayList;
import java.util.List;

/** A private search projection. Only real cargo positions may be debited. */
final class PackLayout {
    static final List<String> BUTTONS = List.of("Organise", "LayoutBack", "LayoutClear", "LayoutOrder", "LayoutSort",
        "LayoutProtect", "LayoutExclude", "LayoutMemory", "LayoutTake", "LayoutOne");
    boolean open;
    private ItemStack shown;
    private List<Integer> matches;
    private String query = "";
    private boolean reset;
    int selected = -1, order;

    void clear() {
        reset = true;
        find("");
    }

    void find(String text) {
        query = text.substring(0, text.offsetByCodePoints(0, Math.min(40, text.codePointCount(0, text.length())))).strip();
        selected = -1;
    }

    boolean current(ItemStack shell) { return open && shell != null && shown == shell; }

    private ItemStack preview(Pack bag, int index) {
        var stack = bag.items().getItemStack((short) index);
        if (!ItemStack.isEmpty(stack)) return bag.space() == null ? stack : bag.space().display(stack, index);
        var memory = bag.memory(index);
        return memory == null ? ItemStack.EMPTY : memory;
    }

    int size(Pack bag, ItemStack shell, String language) {
        shown = shell;
        matches = null;
        if (query.isEmpty()) return bag.items().getCapacity();
        var search = new TraySearch(query);
        matches = new ArrayList<>();
        for (int i=0; i<bag.items().getCapacity(); i++) if (search.matches(preview(bag,i),language)) matches.add(i);
        if (!matches.contains(selected)) selected = -1;
        return matches.size();
    }

    int slot(Pack bag, int visible) {
        if (visible < 0 || visible >= bag.items().getCapacity()) return -1;
        return matches == null ? visible : visible < matches.size() ? matches.get(visible) : -1;
    }

    List<ItemStack> grid(Pack bag, int page) {
        var rows = new ArrayList<ItemStack>(27);
        for (int i=0; i<27; i++) {
            int real = slot(bag, page * 27 + i);
            rows.add(real < 0 ? ItemStack.EMPTY : preview(bag, real));
        }
        return rows;
    }

    void marks(BlockScreen.View view, Pack bag, int page) {
        for (int i=0; i<27; i++) {
            int real = bag == null ? -1 : open ? slot(bag, page * 27 + i) : page * 27 + i;
            boolean valid = real >= 0 && real < bag.items().getCapacity();
            view.visible("#Guard" + i, valid && bag.protectedSlot(real));
            view.visible("#Pinned" + i, valid && bag.excluded(real));
            view.visible("#Memo" + i, valid && bag.memory(real) != null);
        }
    }

    void show(BlockScreen.View view, Pack bag) {
        if (reset) {
            view.inputValue("#LayoutFind", query);
            reset = false;
        }
        view.text("#SideTitle", "Organise pack");
        view.text("#Modules", matches == null ? "Search by name, @source or #tag" : matches.size() + " matching slots");
        view.text("#LayoutOrderText", "Sort by   /   " + StorePreset.SORTS.get(order));
        boolean ready = selected >= 0 && selected < bag.items().getCapacity();
        if (!ready) selected = -1;
        view.text("#LayoutSlot", !ready ? "Choose a cargo slot" : "Slot " + (selected+1) + "   /   "
            + (bag.units(selected) > 0 ? bag.units(selected) + " stored" : bag.memory(selected) == null ? "Empty" : "Sample only"));
        view.text("#LayoutProtectText", ready && bag.protectedSlot(selected) ? "Unprotect" : "Protect");
        view.text("#LayoutExcludeText", ready && bag.excluded(selected) ? "Include in sort" : "Skip in sort");
        view.text("#LayoutMemoryText", ready && bag.memory(selected) != null ? "Forget sample" : "Remember sample");
    }
}
