package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.event.RemovedAssetsEvent;
import com.hypixel.hytale.assetstore.map.BlockTypeAssetMap;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicLong;
import javax.annotation.Nullable;

/** Harvest filters are saved by crop ID. The order and contents of the picker can change at any time. */
public final class HarvestCrops {
    public static final String ALL = "All";
    private static final String PREFIX = "Plant_Crop_";
    private static final String BLOCK = "_Block";
    private static final String ETERNAL = "_Eternal";

    public record Crop(String id, String name, String icon) {}

    record Catalog(long revision, List<Crop> choices, Map<String, Crop> byBlock) {
        boolean offers(String id) {
            Crop crop = byBlock.get(id);
            return crop != null && id.equals(crop.id);
        }

        boolean matches(@Nullable String id, String block) {
            Crop crop = byBlock.get(block);
            // A perennial saved before its ordinary counterpart was installed still accepts itself.
            return crop != null && (ALL.equals(id) || crop.id.equals(id) || block.equals(id));
        }
    }

    private static final AtomicLong REVISION = new AtomicLong();
    private static volatile Catalog catalog;

    private HarvestCrops() {}

    static void setup(JavaPlugin plugin) {
        var events = plugin.getEventRegistry();
        events.register(LoadedAssetsEvent.class, BlockType.class,
            (LoadedAssetsEvent<String, BlockType, BlockTypeAssetMap<String, BlockType>> event) -> REVISION.incrementAndGet());
        events.register(RemovedAssetsEvent.class, BlockType.class,
            (RemovedAssetsEvent<String, BlockType, BlockTypeAssetMap<String, BlockType>> event) -> REVISION.incrementAndGet());
        events.register(LoadedAssetsEvent.class, Item.class,
            (LoadedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> event) -> REVISION.incrementAndGet());
        events.register(RemovedAssetsEvent.class, Item.class,
            (RemovedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> event) -> REVISION.incrementAndGet());
    }

    /** The screen keeps All available even when a search matches no individual crop. */
    public static List<Crop> choices() {
        return catalog().choices;
    }

    public static String name(@Nullable String id) {
        if (ALL.equals(id)) {
            return ALL;
        }
        if (id == null || id.isBlank()) {
            return "Unavailable";
        }
        Crop crop = catalog().byBlock.get(id);
        if (crop == null) {
            return "Unavailable · " + readable(id);
        }
        return id.equals(crop.id) ? crop.name : readable(id);
    }

    /** A page belongs to this particular fitting on an intact, loaded controller. */
    @Nullable
    public static MachineModule at(World world, int x, int y, int z) {
        MachineModule module = MachineModule.at(world, x, y, z);
        return module != null && module.harvester(world, x, y, z) != null ? module : null;
    }

    @Nullable
    public static String selected(World world, int x, int y, int z) {
        MachineModule module = at(world, x, y, z);
        return module == null ? null : selected(module);
    }

    /** Interpret old saves independently of which crops happen to be installed today. */
    public static String selected(MachineModule module) {
        if (module.crop != null) {
            return module.crop;
        }
        return switch (module.slot) {
            case 0 -> ALL;
            case 1 -> "Plant_Crop_Wheat_Block";
            case 2 -> "Plant_Crop_Corn_Block";
            case 3 -> "Plant_Crop_Carrot_Block";
            case 4 -> "Plant_Crop_Tomato_Block";
            case 5 -> "Plant_Crop_Potato_Block";
            case 6 -> "Plant_Crop_Cotton_Block";
            default -> ""; // Damaged settings must never enable unrelated crops.
        };
    }

    /** Revalidate both the clicked card and the support on the world thread before saving. */
    public static boolean select(World world, int x, int y, int z, @Nullable String id) {
        if (id == null || id.isBlank()) {
            return false;
        }
        MachineModule module = MachineModule.at(world, x, y, z);
        FieldMachine field = module == null ? null : module.harvester(world, x, y, z);
        if (field == null) {
            return false;
        }
        if (!ALL.equals(id) && !catalog().offers(id)) {
            return false;
        }
        if (!id.equals(module.crop)) {
            module.crop = id;
            module.slot = 0;
            BlockEntities.markChanged(world, x, y, z);
            if (field.crops()) {
                // Replan next tick. Retain progress only if this or another head still accepts that job.
                field.job = null;
                field.wait = 0;
            }
        }
        return true;
    }

    /** Compare exact registered base IDs. A missing pack leaves its old filter closed until it returns. */
    public static boolean matches(@Nullable String id, @Nullable BlockType block) {
        BlockType base = Blocks.withoutState(block);
        if (base == null || base.isUnknown() || base.getFarming() == null && !FieldFlowers.ripe(base)) {
            return false;
        }
        return catalog().matches(id, base.getId());
    }

    private static Catalog catalog() {
        Catalog snapshot = catalog;
        return snapshot != null && snapshot.revision == REVISION.get() ? snapshot : discover();
    }

    /** Scan once per asset revision. No world or block entity is retained between ticks. */
    private static synchronized Catalog discover() {
        long revision = REVISION.get();
        if (catalog != null && catalog.revision == revision) {
            return catalog;
        }
        List<Crop> plants = new ArrayList<>();
        for (BlockType block : BlockType.getAssetMap().getAssetMap().values()) {
            if (compatible(block)) {
                plants.add(describe(block));
            }
        }
        catalog = index(revision, plants);
        return catalog;
    }

    /** Sort by ID before assigning names so loading packs in a different order cannot swap cards. */
    static Catalog index(long revision, List<Crop> plants) {
        Map<String, Crop> index = new HashMap<>();
        Set<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.add(ALL);
        var order = Comparator.comparing((Crop crop) -> !crop.id.startsWith(PREFIX)).thenComparing(Crop::id);
        for (Crop crop : plants.stream().sorted(order).toList()) {
            // A base sorts before its eternal counterpart. Shared names, drops and parents
            // never imply a match, and a standalone perennial keeps its own ID.
            String id = crop.id;
            if (index.containsKey(id)) {
                continue;
            }
            if (id.endsWith(BLOCK + ETERNAL)) {
                Crop ordinary = index.get(id.substring(0, id.length() - ETERNAL.length()));
                if (ordinary != null) {
                    index.put(id, ordinary);
                    continue;
                }
            }
            index.put(id, distinctName(crop, names));
        }
        var byName = Comparator.comparing(Crop::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Crop::id);
        var choices = index.values().stream().distinct().sorted(byName).toList();
        return new Catalog(revision, choices, Map.copyOf(index));
    }

    private static Crop distinctName(Crop crop, Set<String> used) {
        if (used.add(crop.name)) {
            return crop;
        }
        String name = readable(crop.id);
        if (!used.add(name)) {
            name = crop.id;
            for (int n = 2; !used.add(name); n++) {
                name = crop.id + " " + n;
            }
        }
        return new Crop(crop.id, name, crop.icon);
    }

    /** Farming is also used by traps and sap deposits. Require a crop or plant and a real harvest state. */
    private static boolean compatible(BlockType base) {
        if (base != null && FieldFlowers.ripe(base)) return true;
        if (base == null || base.isState() || base.isUnknown() || base.getFarming() == null
                || base.getId() == null || base.getId().isBlank() || base.getId().startsWith("Template_") || ALL.equals(base.getId())
                || base.getFarming().getStages() == null || base.getFarming().getStages().isEmpty() || !plant(base)
                || Assembly.of(base) != null || Blocks.template(base, ItemContainerBlock.getComponentType()) != null
                || Blocks.template(base, FarmingBlock.getComponentType()) == null) {
            return false;
        }
        if (FieldSeeds.cap(base)) return true;
        if (base.getState() == null) return false;
        for (String name : base.getState().getStateNames()) {
            BlockType state = base.getBlockForState(name);
            if (state != null && state.isState() && state.getGathering() != null && state.getGathering().isHarvestable()
                    && state.getGathering().getHarvest() != null && Assembly.of(state) == null
                    && Blocks.template(state, ItemContainerBlock.getComponentType()) == null
                    && FieldWork.cropFits(state, RotationTuple.NONE.index())) {
                return true;
            }
        }
        return false;
    }

    private static boolean plant(BlockType base) {
        if (base.getId().startsWith(PREFIX) || plantData(base.getData())) {
            return true;
        }
        Item item = base.getItem();
        return item != null && (plantData(item.getData())
            || base.getFarming().getStages().containsKey("Harvested") && contains(item.getCategories(), "Blocks.Plants"));
    }

    private static boolean plantData(@Nullable AssetExtraInfo.Data data) {
        if (data == null) {
            return false;
        }
        if (data.getParentKey() instanceof String parent
                && (parent.startsWith(PREFIX) || parent.startsWith("Template_Crop_"))) {
            return true;
        }
        var tags = data.getRawTags();
        return tags != null && (contains(tags.get("Family"), "Crop") || contains(tags.get("Type"), "Plant"));
    }

    private static boolean contains(@Nullable String[] tags, String value) {
        if (tags != null) {
            for (String tag : tags) {
                if (value.equals(tag)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Crop describe(BlockType base) {
        String id = base.getId();
        Item icon = id.endsWith(BLOCK)
            ? Item.getAssetMap().getAsset(id.substring(0, id.length() - BLOCK.length()) + "_Item") : null;
        if (icon == null || icon.getIcon() == null || icon.getIcon().isBlank()) {
            icon = base.getItem();
        }
        String name = readable(id);
        if (!id.startsWith(PREFIX) && !FieldFlowers.ripe(base) && icon != null && icon.getTranslationKey() != null) {
            String title = Format.name(icon, I18nModule.DEFAULT_LANGUAGE);
            if (!title.equals(icon.getId())) {
                name = title;
            }
        }
        boolean drawable = icon != null && icon.getIcon() != null && !icon.getIcon().isBlank()
            && Item.getAssetMap().getAsset(icon.getId()) != null;
        return new Crop(id, name, drawable ? icon.getId() : "Circuitry_Harvest_Module");
    }

    private static String readable(String id) {
        if ("Plant_Flower_Tall_Yellow".equals(id)) return "Sunflower";
        if ("Plant_Flower_Tall_Purple".equals(id)) return "Lavender";
        String stem = id.startsWith(PREFIX) ? id.substring(PREFIX.length()) : id;
        if (stem.endsWith(BLOCK)) {
            stem = stem.substring(0, stem.length() - BLOCK.length());
        }
        String name = stem.replace("_Block_", "_").replace('_', ' ').strip();
        return name.isEmpty() ? id : name;
    }
}
