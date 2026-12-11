package com.hytaleinfinite.api.assembly;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.Blocks;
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
