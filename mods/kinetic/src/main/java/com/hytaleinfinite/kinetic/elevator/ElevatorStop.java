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
import java.util.BitSet;
import javax.annotation.Nullable;

/** Landing latch or moving cabin cell. A temporary support carries its own original block. */
public final class ElevatorStop implements Component<ChunkStore> {
    static final String ID = "KineticElevatorStop";
    static final long NONE = Long.MIN_VALUE;
    static ComponentType<ChunkStore, ElevatorStop> type;
    public static final BuilderCodec<ElevatorStop> CODEC = BuilderCodec.builder(ElevatorStop.class, ElevatorStop::new)
        .append(new KeyedCodec<>("DoorSides", Codec.STRING), (s, v) -> s.doors = Doors.read(v), s -> s.doors.name())
        .documentation("Sides to open on arrival at this landing.").add()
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
        .append(new KeyedCodec<>("Custom", Codec.LONG), (s, v) -> CabinCells.readCore(s.custom, v), s -> CabinCells.core(s.custom))
        .documentation("Custom cells over the central nine panels awaiting restoration.").add()
        .append(new KeyedCodec<>("ExtendedCustom", Codec.INT_ARRAY),
            (s, v) -> CabinCells.readExtra(s.custom, v), s -> CabinCells.extra(s.custom))
        .documentation("Additional custom floor, wall and roof cells awaiting restoration.").add()
        .build();

    enum Doors {
        ALL("All", 15), NORTH("North", 1), EAST("East", 2), SOUTH("South", 4), WEST("West", 8),
        NS("N/S", 5), EW("E/W", 10), CLOSED("Off", 0);

        final String label;
        final int mask;
        Doors(String label, int mask) {
            this.label = label;
            this.mask = mask;
        }

        static Doors read(String value) {
            for (var sides : values()) if (sides.name().equals(value)) return sides;
            return ALL;
        }

        boolean opens(long pulley, long gate) {
            int x = BlockPos.x(gate) - BlockPos.x(pulley);
            int z = BlockPos.z(gate) - BlockPos.z(pulley);
            return (mask & (z < 0 ? 1 : x > 0 ? 2 : z > 0 ? 4 : 8)) != 0;
        }
    }

    Doors doors = Doors.ALL;
    String name = "";
    String code = "";
    long carrier = NONE;
    boolean high;
    int glue;
    String original = "";
    int rotation;
    int layer;
    BitSet custom = new BitSet(0);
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
        copy.doors = doors;
        copy.high = high;
        copy.carrier = carrier;
        copy.glue = glue;
        copy.original = original;
        copy.rotation = rotation;
        copy.layer = layer;
        copy.custom = (BitSet) custom.clone();
        return copy;
    }
}
