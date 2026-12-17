package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import com.hytaleinfinite.kinetic.logistics.SupplyCrate;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The sample is a picture of the selection. It never goes into a player's pockets. */
public final class FeedPage extends BlockScreen {
    public static final String ID = "Kinetic_Feed";
    private final Chute chute;
    private final SupplyCrate crate;
    private final SimpleItemContainer preview = new SimpleItemContainer((short) 1);
    private final List<Slot> slots = List.of(Slot.output("Sample0", preview, 0));

    private FeedPage(PlayerRef player, World world, Vector3i pos, Chute chute, SupplyCrate crate) {
        super(player, world, pos, chute == null ? "Pages/Infinite/Kinetic_Creative_Supply_Crate.ui"
            : "Pages/Infinite/Kinetic_Smart_Chute.ui");
        this.chute = chute;
        this.crate = crate;
    }

    @Nullable
    public static FeedPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) {
            return null;
        }
        var store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        if (pos == null) {
            return null;
        }
        World world = store.getExternalData().getWorld();
        return open(player, world, pos);
    }

    @Nullable
    public static FeedPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        Chute chute = Chutes.at(world, pos.x, pos.y, pos.z);
        if (chute != null && chute.smart()) {
            return new FeedPage(player, world, pos, chute, null);
        }
        SupplyCrate crate = SupplyCrate.at(world, pos.x, pos.y, pos.z);
        return crate != null && SupplyCrate.creative(world, player) ? new FeedPage(player, world, pos, null, crate) : null;
    }

    @Override protected boolean isThere() {
        return chute != null ? Chutes.at(world, x, y, z) == chute
            : SupplyCrate.at(world, x, y, z) == crate && SupplyCrate.creative(world, playerRef);
    }

    @Override @Nonnull protected List<Slot> slots() { return slots; }

    @Override @Nonnull protected List<String> buttons() {
        return chute == null ? List.of("Intake", "Listing") : List.of("Limit", "Less", "Minus", "Plus", "More");
    }

    @Override
    protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        if (slot != null || !ItemStack.isEmpty(carried)) {
            if (chute != null) {
                chute.sample(carried);
            } else {
                crate.configure(world, playerRef, carried);
            }
            BlockEntities.markChanged(world, x, y, z);
        }
        return true;
    }

    @Override
    protected void click(@Nonnull String button) {
        if (chute == null) {
            switch (button) {
                case "Intake" -> crate.toggleInputs(world, playerRef);
                case "Listing" -> crate.toggleListing(world, playerRef);
                default -> { return; }
            }
            BlockEntities.markChanged(world, x, y, z);
            return;
        }
        switch (button) {
            case "Limit" -> chute.toggleExact();
            case "Less" -> chute.amount(chute.amount() - 8);
            case "Minus" -> chute.amount(chute.amount() - 1);
            case "Plus" -> chute.amount(chute.amount() + 1);
            case "More" -> chute.amount(chute.amount() + 8);
            default -> { return; }
        }
        BlockEntities.markChanged(world, x, y, z);
    }

    @Override
    protected void show(@Nonnull View view) {
        ItemStack sample = chute == null ? crate.sample() : chute.sample();
        if (sample == null) {
            preview.removeItemStackFromSlot((short) 0);
            view.text("#Choice", chute == null ? "Choose an item below" : "Any item");
        } else {
            preview.setItemStackForSlot((short) 0, sample, false);
            String choice = chute != null && chute.filter() != null ? chute.filter().describe()
                : sample.getItem() == null ? sample.getItemId() : Format.name(sample.getItem(), playerRef.getLanguage());
            view.text("#Choice", choice.length() <= 36 ? choice : choice.substring(0, 35) + "…");
        }
        if (chute != null) {
            view.text("#LimitText", chute.exact() ? "Exactly" : "Up to");
            view.text("#Amount", Integer.toString(chute.amount()));
        } else {
            view.text("#IntakeText", crate.destroysInputs() ? "Delete" : "Reject");
            view.text("#ListingText", crate.listed() ? "Listed" : "Local");
        }
    }

    @Override
    protected void showLive(@Nonnull View view) {
        boolean moving = chute == null ? crate.supplying(world) : chute.falling();
        int frame = moving ? (int) (world.getTick() & 15) + 1 : 0;
        view.visible("#TopIdle", frame == 0);
        for (int i = 1; i <= 16; i++) {
            view.visible("#Top" + i, frame == i);
        }
        if (chute == null) {
            String source = crate.sample() == null ? "No supply" : crate.listed() ? "Stock Link" : "Local";
            view.text("#Status", !SupplyCrate.enabled(world) ? "Paused · Creative only"
                : source + (crate.destroysInputs() ? " · Deletes all inputs" : " · Rejects inputs"));
        } else {
            view.text("#Status", chute.powered() ? "Paused by signal"
                : chute.filter() != null && !chute.filter().ready() ? "Set up the filter card first"
                : chute.gathering() ? "Combining · " + chute.items().getQuantity() + " / " + chute.amount()
                : chute.falling() ? chute.rising() ? "Lifting" : "Transferring"
                : !chute.isEmpty() ? "Waiting for space at the outlet"
                : chute.rising() ? "Fan lift · Drawing from below"
                : chute.exact() ? "Waiting for a full batch above" : "Ready to pull from above");
        }
    }
}
