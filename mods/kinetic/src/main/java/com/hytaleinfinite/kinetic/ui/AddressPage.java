package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.freight.AddressBook;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Compose locally and validate again when the player applies the name to the held tag. */
public final class AddressPage extends HeldItemPage {
    private final List<String> addresses;
    private List<String> filtered;
    private int choice;
    private String draft = "";
    private String notice = "Try Shop ?, Dock [1-3] or {East,West} Hall";

    private AddressPage(PlayerRef reader, World world, ItemContainer bar, short slot) {
        super(reader, world, bar, slot, "Kinetic_Address_Tag");
        addresses = filtered = AddressBook.collect(reader, slot);
    }

    public static boolean open(PlayerRef reader, World world, @Nullable InteractionContext context) {
        return openItem(reader, world, context, Parcel.TAG, AddressPage::new);
    }

    @Override @Nonnull protected List<String> buttons() { return List.of("Save", "Blank", "Back", "Forward", "Suggest"); }
    @Override @Nonnull protected List<String> textFields() { return List.of("Entry"); }

    @Override protected boolean requiresCurrentView(@Nonnull String key) { return "Suggest".equals(key); }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        draft = Parcel.clean(value);
        String part = value.strip().toLowerCase(Locale.ROOT);
        filtered = part.isEmpty() ? addresses
            : addresses.stream().filter(s -> s.toLowerCase(Locale.ROOT).contains(part)).toList();
        choice = 0;
        notice = draft.isEmpty() && !part.isEmpty() ? "Check the name, ranges and groups" : "";
    }

    @Override protected void click(@Nonnull String key) {
        String value;
        switch (key) {
            case "Save" -> value = draft;
            case "Blank" -> value = Parcel.BLANK;
            case "Suggest" -> {
                if (filtered.isEmpty()) return;
                value = filtered.get(choice);
            }
            case "Back", "Forward" -> {
                if (!filtered.isEmpty()) choice = Math.floorMod(choice + ("Back".equals(key) ? -1 : 1), filtered.size());
                return;
            }
            default -> { return; }
        }
        if (value.isEmpty()) {
            notice = "Enter an address of up to " + Parcel.NAME_LENGTH + " characters";
        } else if (update(Parcel.tune(held, value))) {
            notice = "Saved · Press F with this tag to set a destination";
        }
    }

    @Override protected void show(@Nonnull View view) {
        view.text("#Current", Parcel.destination(held));
        view.text("#Notice", notice);
        view.visible("#Suggestions", !filtered.isEmpty());
        if (!filtered.isEmpty()) {
            view.text("#SuggestText", "Use " + filtered.get(choice) + "  ·  " + (choice + 1) + " / " + filtered.size());
        }
    }

    @Override protected void showLive(@Nonnull View view) {
        int frame = (int) ((world.getTick() / 3) & 15);
        for (int i = 0; i < 16; i++) view.visible("#Top" + (i + 1), frame == i);
    }
}
