package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.ui.BlockScreen;
import java.util.List;
import java.util.UUID;

/** A private draft. Reading a Store Card never applies it or grants access to its author's store. */
final class SettingsPanel {
    static final List<String> BUTTONS = List.of("Settings", "SettingsBack", "SortChoice", "Destination",
        "KeepSearch", "KeepTab", "UseHere", "UseDefaults", "SetDefault", "WriteCard", "ReadCard", "WriteSlots", "ReadSlots");
    private final SlotCard slots = new SlotCard();
    private final UUID store;
    private final PlayerRef player;
    private final StoreControls controls;
    private StorePreset choice;
    private ItemStack shown, overwrite;
    private UUID replace;
    private boolean updateName;
    boolean visible;

    SettingsPanel(Wall wall, PlayerRef player, StoreControls controls) {
        this.store = wall.root.id();
        this.player = player;
        this.controls = controls;
        var prefs = StorePreferences.of(player, false);
        changeTo(prefs == null ? StorePreset.STANDARD : prefs.preset(store));
        if (prefs != null) {
            controls.open = prefs.controls(store, controls.open);
            controls.restoreQuery(prefs.query(store));
        }
        controls.order = choice.order();
        controls.hotbar = choice.has(StorePreset.HOTBAR);
    }

    private void changeTo(StorePreset next) {
        slots.cancel();
        choice = next;
        updateName = true;
        overwrite = null;
        replace = null;
    }

    void remember() {
        var prefs = StorePreferences.of(player, false);
        if (prefs != null) prefs.remember(store, controls.query(), controls.open);
    }

    void name(String value) {
        if (visible) {
            slots.cancel();
            choice = choice.named(value.strip());
            overwrite = null;
            replace = null;
        }
    }

    void show(BlockScreen.View view, Carry carry) {
        var prefs = StorePreferences.of(player, false);
        var active = prefs == null ? StorePreset.STANDARD : prefs.preset(store);
        boolean custom = prefs != null && prefs.custom(store);
        view.text("#SideTitle", "Personal settings");
        view.text("#Modules", (custom ? "This store" : "My default") + "    /    " + active.name());
        if (updateName) {
            view.inputValue("#PresetName", choice.name());
            updateName = false;
        }
        view.text("#SortChoiceText", "Sort by    /    " + StorePreset.SORTS.get(choice.order()));
        view.text("#DestinationText", "Take into    /    " + (choice.has(StorePreset.HOTBAR) ? "Hotbar first" : "Inventory first"));
        view.text("#KeepSearchText", "Remember search    /    " + (choice.has(StorePreset.SEARCH) ? "On" : "Off"));
        view.text("#KeepTabText", "Remember open tab    /    " + (choice.has(StorePreset.TAB) ? "On" : "Off"));
        shown = carry.hand().get();
        if (shown != overwrite) overwrite = null;
        var card = StorePreset.read(shown);
        slots.show(view,carry,controls.focus.root,shown);
        view.text("#CardInfo", !StorePreset.card(shown) ? "Hold a Store Card to share settings."
            : SlotCard.attached(shown) ? (card == null ? "Card" : card.name()) + "    /    Slot layout"
            : StorePreset.blank(shown) ? "Blank Store Card" : card == null ? "Unsupported Store Card" : "Card    /    " + card.name());
        view.text("#WriteCardText", overwrite == null ? "Write card" : "Replace preset");
        view.text("#UseHereText", replace == null ? "Use here" : "Replace oldest");
    }

    String click(String button, Carry carry) {
        if ("Settings".equals(button) || "SettingsBack".equals(button)) {
            visible = "Settings".equals(button);
            var prefs = StorePreferences.of(player, false);
            changeTo(prefs == null ? StorePreset.STANDARD : prefs.preset(store));
            return "";
        }
        if (!visible) return "";
        if (!"WriteCard".equals(button)) overwrite = null;
        if (!"UseHere".equals(button)) replace = null;
        if (button.equals("WriteSlots") || button.equals("ReadSlots")) return slots.edit(button,carry,controls,shown);
        slots.cancel();
        switch (button) {
            case "SortChoice" -> choice = choice.next();
            case "Destination" -> choice = choice.toggle(StorePreset.HOTBAR);
            case "KeepSearch" -> choice = choice.toggle(StorePreset.SEARCH);
            case "KeepTab" -> choice = choice.toggle(StorePreset.TAB);
            case "ReadCard", "WriteCard" -> {
                var hand = carry.hand();
                if (hand.get() != shown || !StorePreset.card(shown)) return "Check the Store Card in your hand.";
                var imported = StorePreset.read(shown);
                if ("ReadCard".equals(button)) {
                    if (imported == null) return "Blank or unsupported card. No settings changed.";
                    changeTo(imported);
                    return "Read " + imported.name() + ". Choose Use here or Set my default to apply.";
                }
                if (!choice.valid()) return "Use a preset name of 1 to 24 characters.";
                if (imported != null && overwrite != shown) {
                    overwrite = shown;
                    return "This card already holds " + imported.name() + ". Confirm to replace it.";
                }
                overwrite = null;
                return hand.replace(shown, choice.write(shown)) ? "Stored " + choice.name() + " on the card."
                    : "Unable to write safely. The card was left alone.";
            }
            case "UseHere", "UseDefaults", "SetDefault" -> {
                var prefs = StorePreferences.of(player, true);
                if (prefs == null) return "Player unavailable.";
                boolean global = "SetDefault".equals(button);
                if ("UseDefaults".equals(button)) prefs.forget(store);
                else if (!choice.valid()) return "Use a preset name of 1 to 24 characters.";
                else if (replace != null) {
                    var expected = replace;
                    replace = null;
                    if (!prefs.replaceOldest(expected, store, choice)) return "Settings changed. Try Use here again.";
                } else if (!prefs.save(global ? null : store, choice)) {
                    replace = prefs.oldestIfFull();
                    return replace == null ? "Unable to save these settings."
                        : "All 64 slots used. Replace the oldest override (" + prefs.preset(replace).name() + ")?";
                }
                changeTo(prefs.preset(store));
                controls.order = choice.order();
                controls.hotbar = choice.has(StorePreset.HOTBAR);
                remember();
                return global ? "Default saved. Existing overrides stay in place."
                    : "Using " + choice.name() + " at this store.";
            }
            default -> { return ""; }
        }
        return "Choose Use here or Set my default to save these choices.";
    }
}
