package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.UUID;
import javax.annotation.Nullable;

/** Identifies an installed optical endpoint or pending fixture. A controller also records its
 * most recent active Start separately from the program, so a copied program cannot undo Stop.
 * Neither id is transferred to a dropped item, a replacement or an ordinary copy. */
public final class LaserEndpoint implements Component<ChunkStore> {
    private static final BuilderCodec<LaserEndpoint> CODEC = BuilderCodec.builder(LaserEndpoint.class, LaserEndpoint::new)
        .documentation("An installed laser, its receiver or a pending fixture.")
        .append(new KeyedCodec<>("Identity", Codec.UUID_STRING), (e, id) -> e.identity = id, e -> e.identity)
        .documentation("Installation identity shared by every beam aimed at this block.").add()
        .append(new KeyedCodec<>("ActiveStart", Codec.UUID_STRING), (e, id) -> e.activeStart = id, e -> e.activeStart)
        .documentation("Installation's currently authorized run. Cleared when it stops.").add()
        .build();
    private static ComponentType<ChunkStore, LaserEndpoint> type;
    @Nullable private UUID identity;
    @Nullable private UUID activeStart;

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(LaserEndpoint.class, "CircuitryLaserEndpoint", CODEC);
    }

    public static ComponentType<ChunkStore, LaserEndpoint> getComponentType() { return type; }

    @Nullable
    private static LaserEndpoint at(World world, long base, boolean bind) {
        int x = BlockPos.x(base), y = BlockPos.y(base), z = BlockPos.z(base);
        var ref = BlockModule.getBlockEntity(world, x, y, z);
        if (ref == null || !ref.isValid()) return null;
        var store = ref.getStore();
        return bind ? store.ensureAndGetComponent(ref, type) : store.getComponent(ref, type);
    }

    static boolean start(World world, long controller, UUID id) {
        var tag = at(world, controller, true);
        if (tag == null) return false;
        tag.activeStart = id;
        return true;
    }

    static boolean current(World world, long controller, LaserRun run) {
        var tag = at(world, controller, false);
        return tag != null && run.start().id().equals(tag.activeStart);
    }

    static void revoke(World world, long controller, LaserRun run) {
        var tag = at(world, controller, false);
        if (tag != null && run.start().id().equals(tag.activeStart)) tag.activeStart = null;
    }

    @Nullable
    static UUID identity(World world, long base, boolean bind) {
        var tag = at(world, base, bind);
        if (tag == null) return null;
        if (bind && tag.identity == null) {
            tag.identity = UUID.randomUUID();
            BlockEntities.markChanged(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base));
        }
        return tag.identity;
    }

    @Override public LaserEndpoint clone() { return new LaserEndpoint(); }

    @Override public LaserEndpoint cloneSerializable() {
        var copy = new LaserEndpoint();
        copy.identity = identity;
        copy.activeStart = activeStart;
        return copy;
    }
}
