package com.hytaleinfinite.api.fluid;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hytaleinfinite.api.world.Blocks;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

/** Resolve portable fluid names against the server's actual world source assets. */
public final class WorldLiquids {
    /** Opt into neighbour wakeups on API bucket transfers and declare the direction of gravity. */
    public interface Spreading {
        boolean rises(Fluid fluid);
    }

    private static final String SOURCE = "_Source";

    private record Definition(String name, String source) {}
    private record Catalog(Map<String, Definition> liquids, Map<String, String> sources) {}
    private static volatile Catalog catalog = new Catalog(Map.of(), Map.of());

    private WorldLiquids() {}

    /** Plugins register during setup, before all server assets are necessarily loaded. */
    static synchronized void register(String id, String name, @Nullable String source) {
        if (!identifier(id) || name == null || name.isBlank() || name.length() > 128
                || name.chars().anyMatch(Character::isISOControl) || !FluidContainers.skin(id).equals("Sample")
                || "MosshornMilk".equals(id) || source != null && (!identifier(source)
                || "Water_Source_NoRegen".equals(source) || "Water_NoRegen".equals(source)
                || "Water_Finite".equals(source) || !FluidContainers.skin(source).equals("Sample")
                || source.endsWith(SOURCE) && !source.equals(id + SOURCE))) {
            throw new IllegalArgumentException("Invalid fluid registration for " + id);
        }
        var entry = new Definition(name, source == null ? id + SOURCE : source);
        var old = catalog;
        if (entry.equals(old.liquids.get(id))) return;
        if (old.liquids.containsKey(id) || old.sources.containsKey(entry.source)
                || old.liquids.containsKey(entry.source) || old.sources.containsKey(id)) {
            throw new IllegalArgumentException("Conflicting fluid id or source for " + id);
        }
        var liquids = new HashMap<>(old.liquids);
        liquids.put(id, entry);
        var sources = new HashMap<>(old.sources);
        sources.put(entry.source, id);
        catalog = new Catalog(Map.copyOf(liquids), Map.copyOf(sources));
    }

    private static boolean identifier(String id) {
        return id != null && id.length() <= 128 && id.matches("[a-zA-Z0-9][a-zA-Z0-9_:.-]*");
    }

    /** Stable read-only snapshot, including add-on fluids without a source block. */
    public static java.util.Set<String> registeredIds() { return catalog.liquids.keySet(); }

    @Nullable
    static String name(String id) {
        Definition def = catalog.liquids.get(id);
        return def == null ? null : def.name;
    }

    /** Check hasSource before placing. Registration alone cannot create a world liquid asset. */
    public static String sourceId(String id) {
        Definition def = catalog.liquids.get(id);
        return def != null ? def.source : id + SOURCE;
    }

    public static boolean hasSource(String id) {
        if (id == null || id.isBlank() || id.length() > 128) return false;
        String key = sourceId(id);
        var source = Fluid.getAssetMap().getAsset(key);
        return source != null && source != Fluid.EMPTY && !source.isUnknown() && key.equals(source.getId());
    }

    public static boolean source(@Nullable Fluid fluid) {
        return fluid != null && !fluid.isUnknown() && fluid.getId() != null
            && (fluid.getId().endsWith(SOURCE) || "Water_Source_NoRegen".equals(fluid.getId())
                || catalog.sources.containsKey(fluid.getId()));
    }

    /** Do not split ids at the first underscore. Slime_Red and Tar_Void are distinct liquids. */
    public static String liquid(@Nullable Fluid fluid) {
        if (fluid == null || fluid.isUnknown() || fluid.getId() == null) return "";
        String id = fluid.getId();
        if ("Water_Source_NoRegen".equals(id) || "Water_NoRegen".equals(id) || "Water_Finite".equals(id)) return "Water";
        String registered = catalog.sources.get(id);
        if (registered != null) return registered;
        if (id.endsWith(SOURCE)) return id.substring(0, id.length() - SOURCE.length());
        return hasSource(id) ? id : "";
    }

    /** Non-destructive pours may share a cell with ordinary foliage. */
    public static boolean permeable(@Nullable BlockType block) {
        return block != null && (BlockType.EMPTY_KEY.equals(block.getId())
            || block.getId().startsWith("Plant_") && Blocks.isClear(block) && block.getBlockEntity() == null);
    }
}
