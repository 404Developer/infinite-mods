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
        .append(new KeyedCodec<>("Wooden", Codec.BOOLEAN), (s, v) -> s.wooden = v, s -> s.wooden)
        .documentation("A button that arrows press too, with a longer pulse.")
        .add()
        .append(new KeyedCodec<>("Crossing", Codec.BOOLEAN), (s, v) -> s.crossing = v, s -> s.crossing)
        .documentation("Two isolated conductors running through opposite pairs of ports.").add()
        .append(new KeyedCodec<>("Junction", Codec.BOOLEAN), (s, v) -> s.junction = v, s -> s.junction)
        .documentation("One conductor with four independently switchable ports.").add()
        .append(new KeyedCodec<>("Channel", Codec.INTEGER), (s, v) -> s.channel = Math.clamp(v, 0, 16), s -> s.channel)
        .documentation("Wire colour or tap selection from 1 to 16. A display remembers its bank from 1 to 4.").add()
        .append(new KeyedCodec<>("Bundled", Codec.BOOLEAN), (s, v) -> s.bundled = v, s -> s.bundled)
        .documentation("A cable carrying all sixteen colours independently.").add()
        .append(new KeyedCodec<>("Tap", Codec.BOOLEAN), (s, v) -> s.tap = v, s -> s.tap)
        .documentation("Reads one bundled channel at the back and outputs it at the front.").add()
        .append(new KeyedCodec<>("Ribbon", Codec.BOOLEAN), (s, v) -> s.ribbon = v, s -> s.ribbon)
        .documentation("Read-only indicator for four consecutive channels.").add()
        .append(new KeyedCodec<>("Closed", Codec.INTEGER), (s, v) -> s.closed = v & 15, s -> s.closed)
        .documentation("Disconnected junction ends, in local north, east, south, west order.").add()
        .append(new KeyedCodec<>("Dot", Codec.BOOLEAN), (s, v) -> s.dot = v, s -> s.dot)
        .documentation("A lone wire that powers only the block it is on. Any connection clears it.").add()
        .append(new KeyedCodec<>("Mounted", Codec.BOOLEAN), (s, v) -> s.mounted = v, s -> s.mounted)
        .documentation("This piece has a backing and detaches if the backing is removed.").add()
        .append(new KeyedCodec<>("Boundary", Codec.INTEGER), (s, v) -> s.boundary = v & 0xffffff, s -> s.boundary)
        .documentation("Links across chunk boundaries last observed while the neighbours were loaded.")
        .add().build();

    static final Direction[] LOCAL = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    static ComponentType<ChunkStore, SignalPart> type;
    boolean lever;
    boolean button;
    boolean wooden;
    boolean crossing;
    boolean junction;
    int channel;
    boolean bundled;
    boolean tap;
    boolean ribbon;
    int closed;
    int boundary;
    boolean mounted;
    boolean dot;

    boolean routed() {
        return crossing || junction;
    }

    boolean selector() { return tap || ribbon; }

    boolean cable() { return channel > 0 || bundled || selector(); }

    /** Save only the choice. Levels are always solved from the current world. */
    static boolean select(World world, int x, int y, int z) {
        SignalPart part = BlockEntities.get(type, world, x, y, z);
        if (part == null || !part.selector()) {
            return false;
        }
        int count = part.tap ? 16 : 4;
        part.channel = Math.clamp(part.channel, 1, count) % count + 1;
        BlockEntities.markChanged(world, x, y, z);
        SignalNetwork.of(world).changed(BlockPos.pack(x, y, z));
        LeverInteraction.sound(world, x, y, z, "Press");
        return true;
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

    /** Steps for which one press lasts. */
    int pulse() { return wooden ? SignalTimer.WOODEN : SignalTimer.PULSE; }

    @Nullable
    static SignalPart of(@Nullable BlockType block) {
        return Blocks.template(block, type);
    }

    @Override
    public SignalPart clone() {
        SignalPart copy = new SignalPart();
        copy.lever = lever;
        copy.button = button;
        copy.wooden = wooden;
        copy.crossing = crossing;
        copy.junction = junction;
        copy.channel = channel;
        copy.bundled = bundled;
        copy.tap = tap;
        copy.ribbon = ribbon;
        copy.closed = closed;
        copy.boundary = boundary;
        copy.mounted = mounted;
        copy.dot = dot;
        return copy;
    }
}
