package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.circuitry.storage.CarryCase;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A shared case can have several viewers. Moving the case invalidates its old pages. */
public final class StoragePage extends PhysicalPage {
    public static final String ID = CarryCase.ITEM;
    private final CarryCase box;
    private final List<Slot> trays;

    private StoragePage(PlayerRef player, World world, Vector3i pos, CarryCase box) {
        super(player, world, pos, "Pages/Infinite/" + ID + ".ui");
        this.box = box;
        var slots = new ArrayList<Slot>();
        for (short i = 0; i < CarryCase.SLOTS; i++) {
            slots.add(new Slot("Tray" + (i + 1), box.items(), i, box::takes));
        }
        trays = List.copyOf(slots);
    }

    public static void setup() {
        BlockScreen.register(ID, StoragePage::open);
    }

    @Nullable
    public static StoragePage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        CarryCase box = CarryCase.at(world, block.x, block.y, block.z);
        return box == null ? null : new StoragePage(player, world, block, box);
    }

    @Override
    protected boolean isThere() {
        return CarryCase.at(world, x, y, z) == box;
    }

    @Override
    @Nonnull
    protected List<Slot> slots() {
        return trays;
    }

    @Override
    @Nonnull
    protected List<String> buttons() {
        return List.of();
    }

    @Override
    protected void click(@Nonnull String button) {}

    @Override
    protected void show(@Nonnull View view) {}

    @Override
    protected void showLive(@Nonnull View view) {
        if (playerRef.getReference() != null) {
            box.view(playerRef);
        }
        long items = 0;
        for (short i = 0; i < CarryCase.SLOTS; i++) {
            var stack = box.items().getItemStack(i);
            if (stack != null) {
                items += stack.getQuantity();
            }
        }
        view.text("#Total", Format.number(items));
        view.text("#Used", box.used() + " / " + CarryCase.SLOTS);
        EnergyScreen.showTop(view, (int) (world.getTick() / 3 % EnergyScreen.TOP_FRAMES) + 1);
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        super.onDismiss(ref, store);
        box.closed(playerRef);
    }
}
