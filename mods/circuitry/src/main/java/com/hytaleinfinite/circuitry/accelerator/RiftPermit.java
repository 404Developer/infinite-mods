package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.UUID;
import javax.annotation.Nullable;

/** A gate's program and its original installation must still agree about unattended pulls.
 * Restoring the old program alone cannot undo a stop or widen its approved search. */
final class RiftPermit implements Component<ChunkStore> {
    private static final BuilderCodec<RiftPermit> CODEC = BuilderCodec.builder(RiftPermit.class, RiftPermit::new)
        .append(new KeyedCodec<>("Run", Codec.UUID_STRING), (p, v) -> p.run = v, p -> p.run).add()
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (p, v) -> p.owner = v, p -> p.owner).add()
        .append(new KeyedCodec<>("World", Codec.UUID_STRING), (p, v) -> p.realm = v, p -> p.realm).add()
        .append(new KeyedCodec<>("Gate", Codec.LONG), (p, v) -> p.gate = v, p -> p.gate).add()
        .append(new KeyedCodec<>("Extended", Codec.BOOLEAN), (p, v) -> p.extended = v, p -> p.extended).add()
        .build();
    private static ComponentType<ChunkStore, RiftPermit> type;
    private UUID run, owner, realm;
    private long gate = Long.MIN_VALUE;
    private Boolean extended;

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(RiftPermit.class, "CircuitryRiftPermit", CODEC);
    }

    @Nullable private static RiftPermit at(World world, long pos, boolean create) {
        var ref = BlockModule.getBlockEntity(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (ref == null || !ref.isValid()) return null;
        var store = ref.getStore();
        return create ? store.ensureAndGetComponent(ref, type) : store.getComponent(ref, type);
    }

    @Nullable static UUID authorize(World world, long pos, UUID user, boolean extended) {
        var permit = at(world, pos, true);
        if (permit == null) return null;
        permit.owner = user;
        permit.realm = world.getWorldConfig().getUuid();
        permit.gate = pos;
        permit.extended = extended;
        permit.run = UUID.randomUUID();
        return permit.run;
    }

    static boolean current(World world, long pos, @Nullable UUID user, boolean extended, @Nullable UUID run) {
        if (run == null || user == null) return false;
        var permit = at(world, pos, false);
        return permit != null && run.equals(permit.run) && user.equals(permit.owner)
            && world.getWorldConfig().getUuid().equals(permit.realm) && pos == permit.gate
            && permit.extended != null && extended == permit.extended;
    }

    static void revoke(World world, long pos) {
        var permit = at(world, pos, false);
        if (permit != null) permit.run = null;
    }

    @Override public RiftPermit clone() { return new RiftPermit(); }

    @Override public RiftPermit cloneSerializable() {
        var copy = new RiftPermit();
        copy.run = run;
        copy.owner = owner;
        copy.realm = realm;
        copy.gate = gate;
        copy.extended = extended;
        return copy;
    }
}
