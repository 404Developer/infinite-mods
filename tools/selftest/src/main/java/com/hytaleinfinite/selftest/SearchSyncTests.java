package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.tutorial.FieldGuide;
import com.hytaleinfinite.kinetic.ui.FreightScreen;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences.Search;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences.SearchSync;
import java.util.List;
import java.util.function.Supplier;
import org.bson.BsonDocument;
import org.joml.Vector3d;

import static com.hytaleinfinite.kinetic.workshop.WorkshopPreferences.SearchSync.*;

/** Switch between real recipe and stock pages at the same private reader. */
record SearchSyncTests(SelfTest test, World world, PretendPlayer player, Supplier<FreightScreen> ledger) {
    private static final String SHAFT = "@Kinetic #Infinite.Transmission SHAFT", GEAR = "CoGwHeEL";

    private void stored(SearchSync mode, String text) {
        var ref = player.ref().getReference();
        var options = ref.getStore().getComponent(ref, WorkshopPreferences.type());
        Search expected = new Search(mode, text);
        test.expect(WorkshopPreferences.search(ref).equals(expected), "only the selected source writes the query · " + mode + " · " + text);
        if (options == null) return;
        var saved = WorkshopPreferences.CODEC.encode(options, new ExtraInfo());
        var loaded = WorkshopPreferences.CODEC.decode(saved, new ExtraInfo());
        test.expect(options.clone().search().equals(expected) && loaded.search().equals(new Search(mode, ""))
            && (text.isEmpty() || !saved.toString().contains(text)), "save only the direction, never the query · " + mode);
    }

    private void recipes() {
        test.expect(FieldGuide.recipes(world, player.ref()), "open the recipe browser for a shared query");
    }

    private void stock() {
        var page = ledger.get();
        if (test.expect(page != null && !player.hasPage(), "return to the same stock reader")) player.open(page);
    }

    private void recipeText(String text) {
        test.expect(player.seen().contains("#RecipeQuery") && text.equals(player.text("RecipeSearch"))
                && !player.seen().contains("#NoRecipes"),
            "recipe field and results open together · " + text + " · " + player.text("RecipeSearch"));
    }

    private void stockText(String text, String item, int count) {
        test.expect(text.equals(player.text("Search")) && player.slots("Icon0").equals(List.of("1 " + item))
            && !player.seen().contains("#Row1") && Integer.toString(count).equals(player.text("Total")),
            "stock field and row open together · " + text + " · " + player.text("Search") + " · " + player.text("Total"));
    }

    void run(Runnable then) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var rotation = new Rotation3f(head.getRotation());
        var start = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        byte active = bar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var old = bar.getInventory().getItemStack(slot);
        if (active < 0) bar.setActiveSlot((byte) slot, ref, store);
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(FieldGuide.ITEM), false);
        player.stand(start.x, start.y + 5, start.z);
        head.setRotation(new Rotation3f());
        test.expect(WorkshopPreferences.CODEC.decode(new BsonDocument(), new ExtraInfo()).search().equals(Search.DEFAULT)
            && Search.bound("a".repeat(47) + "🚂").length() == 47 && Search.bound("a".repeat(49)).length() == 48,
            "old profiles default to separate searches and long pastes cannot split a character");
        recipes();
        sequence(0, () -> {
            recipeText("");
            test.expect("Sync off".equals(player.text("SearchSyncText")), "stock queries are opt-in");
            player.type("RecipeSearch", "shaft #missing_category");
        }, () -> {
            test.expect(player.seen().contains("#NoRecipes"), "do not discard an unmatched tag filter");
            player.type("RecipeSearch", SHAFT);
        }, () -> {
            test.expect(!player.seen().contains("#NoRecipes"), "pack and category tags apply to recipe items");
            stored(OFF, "");
            player.click("SearchSync");
        }, () -> {
            stored(RECIPES_TO_STOCK, SHAFT);
            player.dismiss();
        }, this::stock, () -> {
            stockText(SHAFT, "Kinetic_Shaft", 3);
            test.expect("Recipes → Stock".equals(player.text("SearchSyncText")), "show the same direction in both menus");
            player.type("Search", GEAR);
            player.type("Destination", "West Yard");
        }, () -> {
            stored(RECIPES_TO_STOCK, SHAFT);
            test.expect("5".equals(player.text("Total")), "a one-way destination can still be filtered locally");
            player.dismiss();
        }, this::recipes, () -> {
            recipeText(SHAFT);
            player.click("Lessons");
        }, () -> player.type("Search", "Workshop"), () -> {
            stored(RECIPES_TO_STOCK, SHAFT);
            player.dismiss();
        }, this::stock, () -> {
            stockText(SHAFT, "Kinetic_Shaft", 3);
            player.type("Search", GEAR);
        }, () -> player.click("SearchSync"), () -> {
            stored(STOCK_TO_RECIPES, GEAR);
            player.dismiss();
        }, this::recipes, () -> {
            recipeText(GEAR);
            test.expect("Stock → Recipes".equals(player.text("SearchSyncText")), "the recipe field accepts one-way stock searches");
            player.click("Give0Trace");
        }, () -> {
            test.expect(player.seen().contains("#RecipeFocus"), "an explicit recipe focus takes priority over the shared terms");
            player.type("RecipeSearch", "ignored hidden field");
            player.click("SearchSync");
        }, () -> {
            stored(STOCK_TO_RECIPES, GEAR);
            player.click("Unfocus");
        }, () -> player.type("RecipeSearch", SHAFT), () -> {
            stored(STOCK_TO_RECIPES, GEAR);
            player.dismiss();
        }, this::stock, () -> {
            stockText(GEAR, "Kinetic_Cogwheel", 5);
            player.click("SearchSync");
        }, () -> player.type("Search", SHAFT), () -> {
            stored(BOTH, SHAFT);
            player.dismiss();
        }, this::recipes, () -> {
            recipeText(SHAFT);
            test.expect("Both ways".equals(player.text("SearchSyncText")), "both directions share one field");
            player.type("RecipeSearch", GEAR);
        }, () -> {
            stored(BOTH, GEAR);
            player.dismiss();
        }, this::stock, () -> {
            stockText(GEAR, "Kinetic_Cogwheel", 5);
            player.type("Search", "");
        }, () -> {
            stored(BOTH, "");
            player.dismiss();
        }, this::recipes, () -> {
            recipeText("");
            player.type("RecipeSearch", GEAR);
        }, () -> player.click("SearchSync"), () -> {
            stored(OFF, "");
            player.dismiss();
        }, this::stock, () -> {
            test.expect(player.text("Search").isEmpty() && "1 / 2".equals(player.text("Page"))
                && "Sync off".equals(player.text("SearchSyncText")), "turning off search sync clears the transfer");
            player.dismiss();
        }, () -> {
            bar.getInventory().setItemStackForSlot(slot, old, false);
            if (active < 0) bar.setActiveSlot(active, ref, store);
            player.stand(start.x, start.y, start.z);
            head.setRotation(rotation);
            then.run();
        });
    }

    private void sequence(int index, Runnable... steps) {
        test.later(5, () -> {
            steps[index].run();
            if (index + 1 < steps.length) sequence(index + 1, steps);
        });
    }
}
