package com.hytaleinfinite.api.kinetic;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** Two opposed side sockets connect parallel shafts in a straight run. */
public final class KineticChain implements Component<ChunkStore> {
    static final String ID = "InfiniteChain";
    static final BuilderCodec<KineticChain> CODEC = BuilderCodec.builder(KineticChain.class, KineticChain::new)
        .append(new KeyedCodec<>("RunAxis", Codec.INTEGER), (c, v) -> c.axis = v >= 0 && v <= 2 ? v : -1, c -> c.axis)
        .documentation("World axis of the side sockets, or -1 until the drive joins a run.")
        .add()
        .build();
    static ComponentType<ChunkStore, KineticChain> type;
    private int axis = -1;

    @Override
    public KineticChain clone() {
        KineticChain copy = new KineticChain();
        copy.axis = axis;
        return copy;
    }

    /** Registered by an adjustable drive. Read the settled input when solving, including after reload. */
    public static void signal(World world, int x, int y, int z, int previous, int level) {
        if (previous != level) {
            KineticNetworks.of(world).controlChanged(x, y, z);
        }
    }

    /** Virtual tooth count relative to a standard 16-tooth sprocket. Equal sprockets cancel. */
    static int teeth(int level) {
        return level == 0 ? 16 : 17 + level;
    }

    record Drive(int axis, int teeth, boolean across) {
        String variant() {
            return (across ? "Across" : "") + (teeth > 16 ? "Shifted" : "");
        }
    }

    static Drive read(World world, int x, int y, int z, KineticShape shape, RotationTuple rotation) {
        KineticChain chain = BlockEntities.get(type, world, x, y, z);
        int axis = chain == null ? -1 : chain.axis;
        Direction side = Direction.of(Blocks.rotate(rotation, 1, 0, 0));
        int level = shape == KineticShape.ADJUSTABLE_CHAIN ? SignalInputs.level(world, x, y, z) : 0;
        return new Drive(axis, teeth(level), axis >= 0 && side != null && side.axis() != axis);
    }

    /** A new drive prefers extending an existing run, then joining two loose ends. Axis breaks ties. */
    static void align(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        KineticChain self = BlockEntities.get(type, world, x, y, z);
        int shaft = shaft(world, x, y, z);
        if (self == null || shaft < 0 || self.axis >= 0 && self.axis != shaft) {
            return;
        }
        int[] score = new int[3];
        for (Direction side : Direction.ALL) {
            if (side.axis() == shaft) {
                continue;
            }
            KineticChain next = available(world, x + side.dx, y + side.dy, z + side.dz, shaft, side.axis());
            if (next != null) {
                score[side.axis()] += next.axis == side.axis() ? 3 : 1;
            }
        }
        int best = -1;
        for (int i = 0; i < score.length; i++) {
            if (score[i] > 0 && (best < 0 || score[i] > score[best])) {
                best = i;
            }
        }
        self.setAxis(world, x, y, z, best);
        for (Direction side : Direction.ALL) {
            if (side.axis() == best) {
                int nx = x + side.dx, ny = y + side.dy, nz = z + side.dz;
                KineticChain next = available(world, nx, ny, nz, shaft, best);
                if (next != null) {
                    next.setAxis(world, nx, ny, nz, best);
                }
            }
        }
    }

    /** A detached end can turn to join a new neighbour. Never pull apart a run or turn a sleeping end. */
    @Nullable
    private static KineticChain available(World world, int x, int y, int z, int shaft, int axis) {
        if (shaft(world, x, y, z) != shaft) {
            return null;
        }
        KineticChain next = BlockEntities.get(type, world, x, y, z);
        if (next == null || next.axis < 0 || next.axis == axis) {
            return next;
        }
        for (Direction d : Direction.ALL) {
            if (d.axis() != next.axis) {
                continue;
            }
            int nx = x + d.dx, ny = y + d.dy, nz = z + d.dz;
            if (Blocks.type(world, nx, ny, nz) == null) {
                return null;
            }
            if (shaft(world, nx, ny, nz) == shaft) {
                KineticChain mate = BlockEntities.get(type, world, nx, ny, nz);
                if (mate == null || mate.axis == next.axis) {
                    return null;
                }
            }
        }
        return next;
    }

    private static int shaft(World world, int x, int y, int z) {
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, y, z));
        if (block == null || !block.shape().isChain()) {
            return -1;
        }
        Direction front = block.front(Blocks.rotation(world, x, y, z));
        return front == null ? -1 : front.axis();
    }

    private void setAxis(World world, int x, int y, int z, int value) {
        if (axis != value) {
            axis = value;
            BlockEntities.markChanged(world, x, y, z);
            KineticNetworks.of(world).controlChanged(x, y, z);
        }
    }
}
