package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.ui.BlockScreen.View;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences.Search;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences.SearchSync;

/** A local text field. Only an enabled source can change the query another page opens with. */
public final class LinkedSearch {
    public enum Page {
        RECIPES("#RecipeSearch", SearchSync.RECIPES_TO_STOCK),
        STOCK("#Search", SearchSync.STOCK_TO_RECIPES);

        final String selector;
        final SearchSync outbound;

        Page(String selector, SearchSync outbound) {
            this.selector = selector;
            this.outbound = outbound;
        }
    }

    private final KineticText labels;
    private final Page page;
    private SearchSync mode;
    private String text;
    private boolean fill;

    public LinkedSearch(PlayerRef player, Page page) {
        this.labels = new KineticText(player);
        this.page = page;
        var ref = player.getReference();
        Search saved = ref != null && ref.isValid() ? WorkshopPreferences.search(ref) : Search.DEFAULT;
        mode = saved.mode();
        text = saved.text();
        fill = !text.isEmpty();
    }

    public String text() { return text; }

    private boolean sends() { return mode == page.outbound || mode == SearchSync.BOTH; }

    public void input(String value) {
        fill = false;
        text = Search.bound(value);
        if (sends()) save();
    }

    public void cycle() {
        mode = switch (mode) {
            case OFF -> SearchSync.RECIPES_TO_STOCK;
            case RECIPES_TO_STOCK -> SearchSync.STOCK_TO_RECIPES;
            case STOCK_TO_RECIPES -> SearchSync.BOTH;
            case BOTH -> SearchSync.OFF;
        };
        save();
    }

    private void save() {
        var ref = labels.viewer().getReference();
        if (ref != null && ref.isValid()) WorkshopPreferences.search(ref, new Search(mode, sends() ? text : ""));
    }

    public void show(View view) {
        view.text("#SearchSyncText", labels.ui(switch (mode) {
            case OFF -> "searchSync.off";
            case RECIPES_TO_STOCK -> "searchSync.toStock";
            case STOCK_TO_RECIPES -> "searchSync.toRecipes";
            case BOTH -> "searchSync.both";
        }));
        // Never reset the cursor or overwrite new input on a live stock update.
        if (fill) {
            view.inputValue(page.selector, text);
            fill = false;
        }
    }
}
