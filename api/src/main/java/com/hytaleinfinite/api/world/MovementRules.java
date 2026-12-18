package com.hytaleinfinite.api.world;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.annotation.Nullable;

/** Extra server exclusions for new moving loads. Saved assemblies can always be lowered. */
public final class MovementRules {
    private static volatile MovementRules active = new MovementRules();
    private final Set<String> blocks = new LinkedHashSet<>();
    private final Set<String> tags = new LinkedHashSet<>();

    public MovementRules(String... entries) {
        for (var entry : entries) {
            if (entry == null || entry.isBlank()) continue;
            String key = entry.strip();
            if (!key.startsWith("#")) blocks.add(key);
            else if (key.length() > 1) tags.add(key.substring(1).replace('=', AssetExtraInfo.Data.TAG_VALUE_SEPARATOR));
        }
    }

    public static MovementRules current() { return active; }
    public static void install(MovementRules rules) { active = java.util.Objects.requireNonNull(rules); }

    public boolean fixed(@Nullable BlockType type) {
        if (type == null || type == BlockType.EMPTY || blocks.isEmpty() && tags.isEmpty()) return false;
        var base = Blocks.withoutState(type);
        if (blocks.contains(type.getId()) || blocks.contains(base.getId())) return true;
        for (var tag : tags) {
            // Rule loading can precede asset registration. Resolve against the live tag registry.
            int index = AssetRegistry.getTagIndex(tag);
            if (index == AssetRegistry.TAG_NOT_FOUND) continue;
            if (type.hasTag(index) || base.hasTag(index)) return true;
            var item = base.getItem();
            var data = item == null ? null : item.getData();
            if (data != null && data.getExpandedTagIndexes() != null && data.getExpandedTagIndexes().contains(index)) return true;
        }
        return false;
    }
}
