package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import javax.annotation.Nullable;

/** Track the signal latch on a landing and the pulley holding a moving panel. */
public final class ElevatorStop implements Component<ChunkStore> {
    static final String ID = "KineticElevatorStop";
    static final long NONE = Long.MIN_VALUE;
    static ComponentType<ChunkStore, ElevatorStop> type;
    static final BuilderCodec<ElevatorStop> CODEC = BuilderCodec.builder(ElevatorStop.class, ElevatorStop::new)
        .append(new KeyedCodec<>("High", Codec.BOOLEAN), (s, v) -> s.high = v, s -> s.high)
        .documentation("Last signal delivered to this call button.").add()
        .append(new KeyedCodec<>("Carrier", Codec.LONG), (s, v) -> s.carrier = v, s -> s.carrier)
        .documentation("Pulley holding this panel during a trip.").add()
        .append(new KeyedCodec<>("Glue", Codec.INTEGER), (s, v) -> s.glue = v & 0x7ffffff, s -> s.glue)
        .documentation("Three layers of cabin blocks joined to this control panel.").add()
        .build();

    long carrier = NONE;
    boolean high;
    int glue;
    long link = NONE;

    @Nullable
    static ElevatorStop at(World world, long pos) {
        return BlockEntities.get(type, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    @Override
    public ElevatorStop clone() {
        ElevatorStop copy = new ElevatorStop();
        copy.high = high;
        copy.carrier = carrier;
        copy.glue = glue;
        return copy;
    }
}
