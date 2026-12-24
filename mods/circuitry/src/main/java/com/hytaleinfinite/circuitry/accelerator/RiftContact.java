package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.circuitry.machine.MachineContact;
import java.util.UUID;
import javax.annotation.Nullable;

/** Explicit contact authorization belongs only to the creator and the exact world cell they armed. */
final class RiftContact {
    static final BuilderCodec<RiftContact> CODEC = BuilderCodec.builder(RiftContact.class, RiftContact::new)
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (c, v) -> c.owner = v, c -> c.owner).add()
        .append(new KeyedCodec<>("World", Codec.UUID_STRING), (c, v) -> c.realm = v, c -> c.realm).add()
        .append(new KeyedCodec<>("Gate", Codec.LONG), (c, v) -> c.gate = v, c -> c.gate).add()
        .build();

    private UUID owner, realm;
    private long gate = Long.MIN_VALUE;
    private final MachineContact hazard = new MachineContact(MachineContact.Area.RIFT);

    private RiftContact() {}
    RiftContact(UUID owner, UUID realm, long gate) {
        this.owner = owner;
        this.realm = realm;
        this.gate = gate;
    }

    boolean matches(World world, long pos, @Nullable UUID creator) {
        return gate == pos && owner != null && owner.equals(creator) && realm != null
            && realm.equals(world.getWorldConfig().getUuid());
    }

    RiftContact copy() { return new RiftContact(owner, realm, gate); }

    void tick(World world, FieldRift hole) {
        hazard.tick(world, gate, owner, () -> hole.activeContact(world, gate, this));
    }
}
