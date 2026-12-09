package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Locale;
import javax.annotation.Nullable;

/**
 * Makes a block part of a rotation network. Any mod's block joins by listing it in its block
 * entity, with no code:
 *
 * <pre>{@code
 * "BlockEntity": { "Components": { "InfiniteKinetic": { "Shape": "Cog", "Impact": 2 } } }
 * }</pre>
 *
 * <p>The values always come from the block's type, so changing them in an update reaches blocks
 * that are already placed.
 */
public final class KineticBlock implements Component<ChunkStore> {
    /** The name blocks use for this component in their JSON. */
    public static final String ID = "InfiniteKinetic";

    public static final BuilderCodec<KineticBlock> CODEC = BuilderCodec.builder(KineticBlock.class, KineticBlock::new)
        .documentation("Makes a block part of an Infinite rotation network.")
        .append(new KeyedCodec<>("Shape", Codec.STRING), KineticBlock::setShape, b -> pretty(b.shape))
        .documentation("Shaft (both ends of the axis), Cog (a shaft that also meshes with cogs beside it) or Face (front end only).")
        .add()
        .append(new KeyedCodec<>("Speed", Codec.FLOAT), (b, v) -> b.speed = v, b -> b.speed)
        .documentation("Makes the block a source that drives its network at this many RPM. Positive turns it counterclockwise looking at its front.")
        .add()
        .append(new KeyedCodec<>("Capacity", Codec.FLOAT), (b, v) -> b.capacity = v, b -> b.capacity)
        .documentation("Stress a source can carry, per RPM it turns at.")
        .add()
        .append(new KeyedCodec<>("Impact", Codec.FLOAT), (b, v) -> b.impact = v, b -> b.impact)
        .documentation("Stress the block puts on its network, per RPM it turns at.")
        .add()
        .append(new KeyedCodec<>("Teeth", Codec.INTEGER), (b, v) -> b.teeth = v, b -> b.teeth)
        .documentation("Teeth on the block's gear, if it has one: neighbours are turned half a tooth apart so they mesh.")
        .add()
        .build();

    private static ComponentType<ChunkStore, KineticBlock> type;

    private KineticShape shape = KineticShape.SHAFT;
    private float speed;
    private float capacity;
    private float impact;
    private int teeth;

    public KineticBlock() {}

    private KineticBlock(KineticBlock other) {
        shape = other.shape;
        speed = other.speed;
        capacity = other.capacity;
        impact = other.impact;
        teeth = other.teeth;
    }

    public static ComponentType<ChunkStore, KineticBlock> getComponentType() {
        return type;
    }

    static void setComponentType(ComponentType<ChunkStore, KineticBlock> componentType) {
        type = componentType;
    }

    /** The kinetic properties of a block type, or null if it doesn't take part in rotation. */
    @Nullable
    public static KineticBlock of(@Nullable BlockType blockType) {
        return Blocks.template(blockType, type);
    }

    public KineticShape shape() {
        return shape;
    }

    /** RPM this block drives its network at; 0 if it isn't a source. */
    public float speed() {
        return speed;
    }

    public boolean isSource() {
        return speed != 0;
    }

    public float capacity() {
        return capacity;
    }

    public float impact() {
        return impact;
    }

    public int teeth() {
        return teeth;
    }

    private void setShape(String value) {
        shape = KineticShape.valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    private static String pretty(KineticShape shape) {
        String name = shape.name();
        return name.charAt(0) + name.substring(1).toLowerCase(Locale.ROOT);
    }

    @Override
    public Component<ChunkStore> clone() {
        return new KineticBlock(this);
    }
}
