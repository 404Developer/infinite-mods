package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Clicking a carried stack records one sample. A click on the sample only forgets it. */
public final class FilterPage extends BlockScreen {
    public static final String ID = "Circuitry_Item_Filter";
    private final ItemFilter filter;
    private final List<Slot> samples = new ArrayList<>();

    private FilterPage(PlayerRef player, World world, Vector3i pos) {
        super(player, world, pos, "Pages/Infinite/" + ID + ".ui");
        filter = ItemFilter.at(world, x, y, z);
        for (short i = 0; i < ItemFilter.SIZE; i++) {
            samples.add(Slot.output("Sample" + i, filter.samples(), i));
        }
    }

    @Nullable
    public static FilterPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return EnergyScreen.open(block, ItemFilter::at, (world, pos) -> new FilterPage(player, world, pos));
    }

    @Override
    protected boolean isThere() {
        return filter != null && filter.canEdit(world, x, y, z, playerRef.getUuid());
    }

    @Override @Nonnull
    protected List<Slot> slots() { return samples; }

    @Override @Nonnull
    protected List<String> buttons() { return List.of("Rule", "Data", "Wear", "Direction", "Clear"); }

    @Override
    protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        if (slot != null) {
            filter.samples().removeItemStackFromSlot(slot.slot());
        } else {
            filter.remember(carried);
        }
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    @Override
    protected void click(@Nonnull String button) {
        boolean block = filter.blocksListed(), data = filter.matchesData(), wear = filter.matchesWear();
        switch (button) {
            case "Rule" -> filter.configure(!block, data, wear);
            case "Data" -> filter.cycleData();
            case "Wear" -> filter.configure(block, data, !wear);
            case "Direction" -> filter.toggleDirection();
            case "Clear" -> filter.samples().clear();
            default -> { return; }
        }
        BlockEntities.markChanged(world, x, y, z);
    }

    private String text(String key) {
        return Objects.requireNonNullElse(I18nModule.get().getMessage(playerRef.getLanguage(), "circuitry.filter." + key), key);
    }

    @Override
    protected void show(@Nonnull View view) {
        view.text("#RuleText", text(filter.blocksListed() ? "block" : "allow"));
        view.text("#DataText", text(filter.matchesQuality() ? "dataQuality" : filter.matchesData() ? "dataYes" : "dataNo"));
        view.text("#DirectionText", text(filter.inputOnly() ? "inputOnly" : "bothWays"));
        view.text("#WearText", text(filter.matchesWear() ? "wearYes" : "wearNo"));
        view.text("#Hint", text(filter.blocksListed() ? "blockHint" : "allowHint"));
    }

    @Override
    protected void showLive(@Nonnull View view) {
        long since = System.nanoTime() - filter.lastPass();
        int frame = filter.lastPass() != 0 && since >= 0 && since < 640_000_000L ? (int) (System.nanoTime() / 40_000_000L & 15) + 1 : 0;
        view.visible("#TopIdle", frame == 0);
        EnergyScreen.showOne(view, "#Top", 16, frame);
    }
}
