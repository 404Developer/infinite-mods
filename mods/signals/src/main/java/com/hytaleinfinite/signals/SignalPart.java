package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** The switch position and wire appearance are block states. Strength is solved from the switches. */
public final class SignalPart implements Component<ChunkStore> {
    public static final String ID = "InfiniteSignalPart";
    public static final BuilderCodec<SignalPart> CODEC = BuilderCodec.builder(SignalPart.class, SignalPart::new)
        .documentation("A surface wire or a control that feeds the wires beside it.")
        .append(new KeyedCodec<>("Lever", Codec.BOOLEAN), (s, v) -> s.lever = v, s -> s.lever)
        .documentation("A lever holds its signal until switched again.")
        .add()
        .append(new KeyedCodec<>("Button", Codec.BOOLEAN), (s, v) -> s.button = v, s -> s.button)
        .documentation("A button sends one timed pulse per press.")
        .add()
        .append(new KeyedCodec<>("Crossing", Codec.BOOLEAN), (s, v) -> s.crossing = v, s -> s.crossing)
        .documentation("Two isolated conductors running through opposite pairs of ports.").add()
        .append(new KeyedCodec<>("Junction", Codec.BOOLEAN), (s, v) -> s.junction = v, s -> s.junction)
        .documentation("One conductor with four independently switchable ports.").add()
        .append(new KeyedCodec<>("Closed", Codec.INTEGER), (s, v) -> s.closed = v & 15, s -> s.closed)
        .documentation("Disconnected junction ends, in local north, east, south, west order.")
        .add().build();

    static final Direction[] LOCAL = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    static ComponentType<ChunkStore, SignalPart> type;
    boolean lever;
    boolean button;
    boolean crossing;
    boolean junction;
    int closed;

    boolean routed() {
        return crossing || junction;
    }

    /** The flat plate can be on any face. Ignore the depth of the click when choosing a port. */
    public static boolean adjust(World world, int x, int y, int z, @Nullable BlockHit hit) {
        SignalPart part = BlockEntities.get(type, world, x, y, z);
        if (part == null || !part.junction || hit == null) {
            return false;
        }
        var rotation = Blocks.rotation(world, x, y, z);
        Direction normal = Direction.of(Blocks.rotate(rotation, 0, 1, 0));
        Direction port = WrenchInteraction.nearestEnd(hit, side -> side.axis() != normal.axis());
        for (int i = 0; i < LOCAL.length; i++) {
            Direction d = LOCAL[i];
            if (port == Direction.of(Blocks.rotate(rotation, d.dx, d.dy, d.dz))) {
                part.closed ^= 1 << i;
                BlockEntities.markChanged(world, x, y, z);
                SignalNetwork.of(world).changed(BlockPos.pack(x, y, z));
                return true;
            }
        }
        return false;
    }

    boolean source() {
        return lever || button;
    }

    @Nullable
    static SignalPart of(@Nullable BlockType block) {
        return Blocks.template(block, type);
    }

    @Override
    public SignalPart clone() {
        SignalPart copy = new SignalPart();
        copy.lever = lever;
        copy.button = button;
        copy.crossing = crossing;
        copy.junction = junction;
        copy.closed = closed;
        return copy;
    }
}
