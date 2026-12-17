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

/** Landing latch or moving cabin cell. A temporary support carries its own original block. */
public final class ElevatorStop implements Component<ChunkStore> {
    static final String ID = "KineticElevatorStop";
    static final long NONE = Long.MIN_VALUE;
    static ComponentType<ChunkStore, ElevatorStop> type;
    public static final BuilderCodec<ElevatorStop> CODEC = BuilderCodec.builder(ElevatorStop.class, ElevatorStop::new)
        .append(new KeyedCodec<>("Code", Codec.STRING), (s, v) -> s.code = LandingPage.code(v), s -> s.code)
        .documentation("Optional short floor code on this call contact.").add()
        .append(new KeyedCodec<>("Name", Codec.STRING), (s, v) -> s.name = LandingPage.clean(v), s -> s.name)
        .documentation("Optional landing name on a call contact.").add()
        .append(new KeyedCodec<>("High", Codec.BOOLEAN), (s, v) -> s.high = v, s -> s.high)
        .documentation("Last signal delivered to this call button.").add()
        .append(new KeyedCodec<>("Carrier", Codec.LONG), (s, v) -> s.carrier = v, s -> s.carrier)
        .documentation("Pulley holding this panel during a trip.").add()
        .append(new KeyedCodec<>("Glue", Codec.INTEGER), (s, v) -> s.glue = v & 0x7ffffff, s -> s.glue)
        .documentation("Three layers of cabin blocks joined to this control panel.").add()
        .append(new KeyedCodec<>("Original", Codec.STRING), (s, v) -> s.original = v == null ? "" : v, s -> s.original)
        .documentation("Exact original block type while a custom cabin cell is moving.").add()
        .append(new KeyedCodec<>("Rotation", Codec.INTEGER), (s, v) -> s.rotation = v, s -> s.rotation)
        .documentation("Original rotation including pitch and roll.").add()
        .append(new KeyedCodec<>("Layer", Codec.INTEGER), (s, v) -> s.layer = v, s -> s.layer)
        .documentation("Height of this moving cell above its floor.").add()
        .append(new KeyedCodec<>("Custom", Codec.LONG), (s, v) -> s.custom = v, s -> s.custom)
        .documentation("Custom cells awaiting restoration, stored on the controls in four layers of nine.").add()
        .build();

    String name = "";
    String code = "";
    long carrier = NONE;
    boolean high;
    int glue;
    String original = "";
    int rotation;
    int layer;
    long custom;
    long link = NONE;

    @Nullable
    static ElevatorStop at(World world, long pos) {
        return BlockEntities.get(type, world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** Empty for a normal block or an ordinary elevator panel. */
    public static String original(World world, long pos) {
        ElevatorStop stop = at(world, pos);
        return stop == null ? "" : stop.original;
    }

    /** Saved orientation of a custom block while its moving support occupies the cell. */
    public static int rotation(World world, long pos) {
        ElevatorStop stop = at(world, pos);
        return stop == null || stop.original.isEmpty() ? -1 : stop.rotation;
    }

    @Override
    public ElevatorStop clone() {
        ElevatorStop copy = new ElevatorStop();
        copy.name = name;
        copy.code = code;
        copy.high = high;
        copy.carrier = carrier;
        copy.glue = glue;
        copy.original = original;
        copy.rotation = rotation;
        copy.layer = layer;
        copy.custom = custom;
        return copy;
    }
}
