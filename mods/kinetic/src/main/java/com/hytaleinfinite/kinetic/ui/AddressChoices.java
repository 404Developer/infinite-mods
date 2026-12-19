package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.kinetic.freight.AddressBook;
import java.util.List;
import java.util.Locale;

/** One private list per open editor. A suggestion never commits an order. */
final class AddressChoices {
    private final List<String> names;
    private List<String> filtered;
    private int index;

    AddressChoices(PlayerRef player, short skip) {
        names = filtered = AddressBook.collect(player, skip);
    }

    void filter(String search) {
        String part = search.strip().toLowerCase(Locale.ROOT);
        filtered = part.isEmpty() ? names
            : names.stream().filter(s -> s.toLowerCase(Locale.ROOT).contains(part)).toList();
        index = 0;
    }

    void cycle(String key) {
        if (!filtered.isEmpty()) index = Math.floorMod(index + ("Back".equals(key) ? -1 : 1), filtered.size());
    }

    String selected() { return filtered.isEmpty() ? "" : filtered.get(index); }

    boolean show(BlockScreen.View view, boolean available) {
        boolean visible = available && !filtered.isEmpty();
        view.visible("#Suggestions", visible);
        if (visible) view.text("#SuggestText", "Use " + selected() + "  ·  " + (index + 1) + " / " + filtered.size());
        return visible;
    }
}
