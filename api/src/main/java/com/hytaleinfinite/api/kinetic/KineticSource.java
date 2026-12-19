package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Gives a source block a speed of its own, kept with the block, which code can change while it
 * stands: a motor set from its screen, a crank while it's turned, a water wheel as its water flows.
 * A block lists it beside its {@link KineticBlock} component, with the speed it starts at:
 *
 * <pre>{@code
 * "InfiniteKineticSource": { "Speed": 16 }
 * }</pre>
 *
 * <p>Its network then turns at the block's own speed in place of its type's {@code Speed}, and
 * {@link #set} changes it. The block's type still gives its {@code Capacity}.
 */
public final class KineticSource implements Component<ChunkStore> {
    /** The name blocks use for this component in their JSON. */
    public static final String ID = "InfiniteKineticSource";
    /**
     * Default RPM limit in either direction. See {@link #maxSpeed()} for the server limit. A
     * network whose gears would turn any block faster stops instead.
     */
    public static final float MAX_SPEED = 256;

    public static int maxSpeed() { return DriveRules.current().maxRpm(); }

    public static final BuilderCodec<KineticSource> CODEC = BuilderCodec.builder(KineticSource.class, KineticSource::new)
        .documentation("Gives a source block a speed of its own, which code can change.")
        .append(new KeyedCodec<>("Speed", Codec.FLOAT), (s, v) -> s.speed = clamp(v), s -> s.speed)
        .documentation("RPM it drives its network at, counterclockwise looking at its front; negative turns it the other way.")
        .add()
        .append(new KeyedCodec<>("CapacityFactor", Codec.FLOAT), (s, v) -> s.factor = factor(v), s -> s.factor)
        .documentation("Fraction or multiple of the rated torque. Old sources keep their full rating.").add()
        .build();

    private static ComponentType<ChunkStore, KineticSource> type;

    private float speed;
    private float factor = 1;

    public KineticSource() {}

    /** Momentary shaft input for a drive which has no block entity in the world. */
    public static KineticSource temporary(float rpm) {
        var source = new KineticSource();
        source.speed = clamp(rpm);
        return source;
    }

    private KineticSource(KineticSource other) {
        speed = other.speed;
        factor = other.factor;
    }

    public static ComponentType<ChunkStore, KineticSource> getComponentType() {
        return type;
    }

    static void setComponentType(ComponentType<ChunkStore, KineticSource> componentType) {
        type = componentType;
    }

    /** Whether blocks of this type have a speed of their own. */
    public static boolean hasOwnSpeed(@Nullable BlockType blockType) {
        return Blocks.template(blockType, type) != null;
    }

    /**
     * The block's own speed, or null if its type gives it none (or it isn't loaded). A block placed
     * before its type had a speed of its own turns at the speed its type starts at. Call on the
     * world's thread.
     */
    @Nullable
    public static Float get(@Nonnull World world, int x, int y, int z) {
        var source = read(world, x, y, z);
        return source == null ? null : source.speed;
    }

    @Nullable
    static KineticSource read(World world, int x, int y, int z) {
        KineticSource source = BlockEntities.get(type, world, x, y, z);
        if (source == null) {
            source = Blocks.template(Blocks.type(world, x, y, z), type);
        }
        return source;
    }

    float factor() { return factor; }

    private static float factor(float value) {
        return Float.isFinite(value) ? Math.clamp(value, 0f, 2f) : 0;
    }

    /**
     * Sets the block's own speed, kept to {@link #maxSpeed()} either way; its network is solved again
     * next tick. Returns false if the block has no speed of its own. Call on the world's thread, from
     * a world tick, an interaction or {@code world.execute}: a block placed before its type had a
     * speed of its own is given the component here, which can't happen inside a block system.
     */
    public static boolean set(@Nonnull World world, int x, int y, int z, float rpm) {
        return set(world, x, y, z, rpm, 1);
    }

    /** Change speed and torque together, for sources that share a fixed power budget. */
    public static boolean set(@Nonnull World world, int x, int y, int z, float rpm, float capacityFactor) {
        KineticSource source = BlockEntities.get(type, world, x, y, z);
        if (source == null) {
            source = add(world, x, y, z);
            if (source == null) {
                return false;
            }
        }
        float speed = clamp(rpm);
        float factor = speed == 0 ? 1 : factor(capacityFactor);
        if (source.speed != speed || source.factor != factor) {
            source.speed = speed;
            source.factor = factor;
            BlockEntities.markChanged(world, x, y, z);
            KineticNetworks.of(world).markDirty(x, y, z);
        }
        return true;
    }

    public float speed() {
        return speed;
    }

    /**
     * Gives a block placed before its type had a speed of its own the component its type now
     * lists, starting at its type's speed. Null if its type lists none.
     */
    @Nullable
    private static KineticSource add(@Nonnull World world, int x, int y, int z) {
        KineticSource template = Blocks.template(Blocks.type(world, x, y, z), type);
        if (template == null) {
            return null;
        }
        Ref<ChunkStore> entity = BlockModule.getBlockEntity(world, x, y, z);
        Store<ChunkStore> store = world.getChunkStore().getStore();
        if (entity == null || !entity.isValid()) {
            return null;
        }
        KineticSource source = new KineticSource(template);
        store.addComponent(entity, type, source);
        return source;
    }

    private static float clamp(float rpm) {
        if (Float.isNaN(rpm)) {
            return 0;
        }
        float speed = Math.clamp(rpm, -maxSpeed(), maxSpeed());
        return speed == 0 ? 0 : speed; // no negative zero
    }

    @Override
    public Component<ChunkStore> clone() {
        return new KineticSource(this);
    }
}
