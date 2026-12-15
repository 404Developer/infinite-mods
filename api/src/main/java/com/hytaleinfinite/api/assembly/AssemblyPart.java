package com.hytaleinfinite.api.assembly;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.Blocks;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * "InfinitePart": a block that machines are built from (see {@link Assembly}).
 *
 * <pre>{@code
 * "InfinitePart": { "Outline": "My_Frame_Outline" }
 * }</pre>
 *
 * <p>The block needs a state {@link Assembly#BUILT}, which it's in while it's built into a machine:
 * as solid as ever, but with nothing to see, as the machine's own model is there instead. In that
 * state its {@code Use} interaction is an {@link AssemblyInteraction}, as the machine's is.
 */
public final class AssemblyPart implements Component<ChunkStore> {
    public static final String ID = "InfinitePart";

    public static final BuilderCodec<AssemblyPart> CODEC = BuilderCodec.builder(AssemblyPart.class, AssemblyPart::new)
        .documentation("A block that machines are built from.")
        .append(new KeyedCodec<>("Outline", Codec.STRING), (p, v) -> p.outline = v, p -> p.outline)
        .documentation("The particle system that shows a player where one goes, round the middle of the block's place.")
        .add()
        .build();

    private static ComponentType<ChunkStore, AssemblyPart> componentType;

    /** Definitions registered during plugin setup. Installed parts and their quality belong to each world. */
    private record Tiers(String nameKey, List<String> blocks) {}
    private static final Map<String, Tiers> TIERS = new HashMap<>();

    /**
     * Allow a plan asking for the first block to accept any block in order of increasing quality.
     * A plan asking for another specific part still requires that exact block. The name describes
     * the whole family when listing missing parts.
     */
    public static void registerTiers(@Nonnull String nameKey, @Nonnull List<String> blocks) {
        List<String> ordered = List.copyOf(blocks);
        if (ordered.isEmpty() || Set.copyOf(ordered).size() != ordered.size()) {
            throw new IllegalArgumentException("Expected distinct assembly part tiers");
        }
        if (TIERS.putIfAbsent(ordered.getFirst(), new Tiers(nameKey, ordered)) != null) {
            throw new IllegalArgumentException("Already registered tiers for " + ordered.getFirst());
        }
    }

    /** A positive tier, zero for a matching ungraded part, or -1 for a mismatch. */
    static int grade(String required, @Nullable String offered) {
        if (offered == null) {
            return -1;
        }
        Tiers tiers = TIERS.get(required);
        if (tiers == null) {
            return required.equals(offered) ? 0 : -1;
        }
        int index = tiers.blocks.indexOf(offered);
        return index < 0 ? -1 : index + 1;
    }

    static String name(String required, String language, boolean alternatives) {
        Tiers tiers = alternatives ? TIERS.get(required) : null;
        I18nModule texts = I18nModule.get();
        if (tiers != null && texts != null) {
            String label = texts.getMessage(language, tiers.nameKey);
            if (label != null && !label.isBlank()) {
                return label;
            }
        }
        Item item = Item.getAssetMap().getAsset(required);
        return item == null ? required : Format.name(item, language);
    }

    private String outline = "";

    public AssemblyPart() {}

    static void setComponentType(@Nonnull ComponentType<ChunkStore, AssemblyPart> type) {
        componentType = type;
    }

    @Nonnull
    public static ComponentType<ChunkStore, AssemblyPart> getComponentType() {
        return componentType;
    }

    /** What a block says in its JSON of itself as a part of machines; null if it isn't one. */
    @Nullable
    public static AssemblyPart of(@Nullable BlockType type) {
        return Blocks.template(type, componentType);
    }

    /** The particle system that shows a player where one goes, or "". */
    @Nonnull
    public String outline() {
        return outline;
    }

    @Override
    public Component<ChunkStore> clone() {
        AssemblyPart copy = new AssemblyPart();
        copy.outline = outline;
        return copy;
    }
}
