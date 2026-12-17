package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.kinetic.freight.Parcel;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Compose locally and validate again when the player applies the name to the held tag. */
public final class AddressPage extends HeldItemPage {
    private String draft = "";
    private String notice = "Try Shop ?, Dock [1-3] or {East,West} Hall";

    private AddressPage(PlayerRef reader, World world, ItemContainer bar, short slot) {
        super(reader, world, bar, slot, "Kinetic_Address_Tag");
    }

    public static boolean open(PlayerRef reader, World world, @Nullable InteractionContext context) {
        return openItem(reader, world, context, Parcel.TAG, AddressPage::new);
    }

    @Override @Nonnull protected List<String> buttons() { return List.of("Save", "Blank"); }
    @Override @Nonnull protected List<String> textFields() { return List.of("Entry"); }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        draft = Parcel.clean(value);
        notice = draft.isEmpty() ? "Check the name, ranges and groups" : "";
    }

    @Override protected void click(@Nonnull String key) {
        if (!"Save".equals(key) && !"Blank".equals(key)) return;
        String value = "Blank".equals(key) ? Parcel.BLANK : draft;
        if (value.isEmpty()) {
            notice = "Enter an address of up to " + Parcel.NAME_LENGTH + " characters";
        } else if (update(Parcel.tune(held, value))) {
            notice = "Saved · Press F with this tag to set a destination";
        }
    }

    @Override protected void show(@Nonnull View view) {
        view.text("#Current", Parcel.destination(held));
        view.text("#Notice", notice);
    }

    @Override protected void showLive(@Nonnull View view) {
        int frame = (int) ((world.getTick() / 3) & 15);
        for (int i = 0; i < 16; i++) view.visible("#Top" + (i + 1), frame == i);
    }
}
