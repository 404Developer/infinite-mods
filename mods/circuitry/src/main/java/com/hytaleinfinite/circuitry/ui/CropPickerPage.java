package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.machine.HarvestCrops;
import com.hytaleinfinite.circuitry.machine.HarvestCrops.Crop;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Each visitor browses independently. Only the exact choice on the fitted module is shared. */
public final class CropPickerPage extends BlockScreen {
    public static final String ID = "Circuitry_Harvest_Module";
    public static final int PAGE_SIZE = 12;
    private static final int MAX_QUERY = 64;
    private static final List<String> BUTTONS = actions();

    private final MachineModule module;
    /** Stable for one registry revision. Invalidate it on a new query to filter once per draw. */
    @Nullable private List<Crop> catalogue;
    private List<Crop> matches;
    private List<Crop> visible = List.of();
    private String query = "";
    private int pageIndex;
    private String shownSelection;

    private CropPickerPage(PlayerRef player, World world, Vector3i pos, MachineModule module) {
        super(player, world, pos, "Pages/Infinite/" + ID + ".ui");
        this.module = module;
        catalogue = HarvestCrops.choices();
        matches = catalogue;
        // Reveal a saved choice on open. Later edits from other players must not move these keys.
        String selected = HarvestCrops.selected(module);
        if (!HarvestCrops.ALL.equals(selected)) {
            for (int i = 0; i < matches.size(); i++) {
                if (selected.equals(matches.get(i).id())) {
                    pageIndex = i / PAGE_SIZE;
                    break;
                }
            }
        }
    }

    @Nullable
    public static CropPickerPage placed(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return EnergyScreen.open(block, HarvestCrops::at, (world, pos) -> open(player, world, pos));
    }

    @Nullable
    public static CropPickerPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        if (!nearby(player, world, pos.x, pos.y, pos.z)) {
            return null;
        }
        MachineModule module = HarvestCrops.at(world, pos.x, pos.y, pos.z);
        return module == null ? null : new CropPickerPage(player, world, pos, module);
    }

    private static boolean nearby(PlayerRef player, World world, int x, int y, int z) {
        var ref = world.isInThread() ? ChargeStations.live(world, player) : null;
        if (ref == null) {
            return false;
        }
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64;
    }

    @Override
    protected boolean isThere() {
        return nearby(playerRef, world, x, y, z) && HarvestCrops.at(world, x, y, z) == module;
    }

    private static List<String> actions() {
        List<String> keys = new ArrayList<>(List.of("Previous", "Next", "All"));
        for (int i = 0; i < PAGE_SIZE; i++) {
            keys.add("Pick" + i);
        }
        return List.copyOf(keys);
    }

    @Override @Nonnull
    protected List<String> buttons() { return BUTTONS; }

    @Override @Nonnull
    protected List<String> textFields() { return List.of("Search"); }

    @Override
    protected boolean requiresCurrentView(@Nonnull String button) {
        return button.startsWith("Pick");
    }

    public int pageIndex() { return pageIndex; }
    public String query() { return query; }
    public List<Crop> visibleCrops() { return visible; }

    /** Keep the catalogue's order, including when names from different packs coincide. */
    @Nonnull
    public static List<Crop> search(@Nonnull List<Crop> crops, @Nonnull String query) {
        String raw = query.strip();
        if (raw.isEmpty()) {
            return List.copyOf(crops);
        }
        // Do not let a common ID prefix like Plant_Crop_ match every single-letter name search.
        String term = fold(raw);
        boolean identifier = raw.indexOf('_') >= 0 || raw.indexOf(':') >= 0;
        return crops.stream()
            .filter(crop -> fold(crop.name()).contains(term) || raw.equalsIgnoreCase(crop.id())
                || identifier && fold(crop.id()).contains(term))
            .toList();
    }

    private static String fold(String text) {
        return text.toLowerCase(Locale.ROOT).replace('_', ' ').replace('-', ' ');
    }

    /** A zero-based page of read-only previews, including a possibly short final page. */
    @Nonnull
    public static List<Crop> page(@Nonnull List<Crop> crops, int index) {
        long start = (long) index * PAGE_SIZE;
        if (start < 0 || start >= crops.size()) {
            return List.of();
        }
        return List.copyOf(crops.subList((int) start, (int) Math.min(start + PAGE_SIZE, crops.size())));
    }

    @Override
    protected void input(@Nonnull String field, @Nonnull String value) {
        String text = value.substring(0, Math.min(MAX_QUERY, value.length()));
        if (!"Search".equals(field) || query.equals(text)) {
            return;
        }
        query = text;
        // Coalesce rapid typing into one search at the next draw. A queued click still refers
        // to the old cards, so do not assign any of the new results to a button just yet.
        pageIndex = 0;
        visible = List.of();
        catalogue = null;
    }

    @Override
    protected void click(@Nonnull String button) {
        switch (button) {
            case "All" -> HarvestCrops.select(world, x, y, z, HarvestCrops.ALL);
            case "Previous" -> {
                if (!visible.isEmpty() && pageIndex > 0) {
                    pageIndex--;
                    visible = List.of();
                }
            }
            case "Next" -> {
                if (!visible.isEmpty() && pageIndex + 1 < pages()) {
                    pageIndex++;
                    visible = List.of();
                }
            }
            default -> {
                for (int i = 0; i < visible.size(); i++) {
                    if (button.equals("Pick" + i)) {
                        HarvestCrops.select(world, x, y, z, visible.get(i).id());
                        return;
                    }
                }
            }
        }
    }

    private int pages() {
        return Math.ceilDiv(matches.size(), PAGE_SIZE);
    }

    @Override
    protected void show(@Nonnull View view) {
        List<Crop> choices = HarvestCrops.choices();
        if (choices != catalogue) {
            catalogue = choices;
            matches = search(choices, query);
            pageIndex = Math.max(0, Math.min(pageIndex, pages() - 1));
        }
        visible = page(matches, pageIndex);
        view.text("#Count", Integer.toString(matches.size()));
        view.text("#Page", (matches.isEmpty() ? 0 : pageIndex + 1) + " / " + pages());
        view.visible("#NoResults", matches.isEmpty());
        view.visible("#Previous", pageIndex > 0);
        view.visible("#Next", pageIndex + 1 < pages());
        for (int i = 0; i < PAGE_SIZE; i++) {
            view.visible("#Card" + i, i < visible.size());
            if (i < visible.size()) {
                Crop crop = visible.get(i);
                view.text("#Name" + i, crop.name());
                view.slots("#Icon" + i, List.of(new ItemStack(crop.icon(), 1)));
            }
        }
        shownSelection = null;
    }

    @Override
    protected void showLive(@Nonnull View view) {
        String selected = HarvestCrops.selected(module);
        if (selected.equals(shownSelection)) {
            return;
        }
        shownSelection = selected;
        view.text("#Selected", HarvestCrops.name(selected));
        view.visible("#ChosenAll", selected.equals(HarvestCrops.ALL));
        for (int i = 0; i < PAGE_SIZE; i++) {
            view.visible("#Chosen" + i, i < visible.size() && selected.equals(visible.get(i).id()));
        }
    }
}
