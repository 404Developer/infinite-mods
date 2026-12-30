package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** Faces are in world space, including when a neighbour changes the visible shape of a pipe. */
public final class FluidPipe implements Component<ChunkStore> {
    static final String ID = "CircuitryFluidPipe";
    static ComponentType<ChunkStore, FluidPipe> type;
    public static final BuilderCodec<FluidPipe> CODEC = BuilderCodec.builder(FluidPipe.class, FluidPipe::new)
        .documentation("Routes fluid between connected ports.")
        .append(new KeyedCodec<>("Pull", Codec.INTEGER), (p, n) -> p.pull = n & 63, p -> p.pull)
        .documentation("Faces that draw fluid.").add()
        .append(new KeyedCodec<>("Closed", Codec.INTEGER), (p, n) -> p.closed = n & 63, p -> p.closed)
        .documentation("Faces disconnected with a wrench.").add()
        .append(new KeyedCodec<>("Inlets", Codec.INT_ARRAY), (p, n) -> {
            if (n.length == Direction.ALL.length) p.inlets = n.clone();
        }, p -> p.inlets).documentation("Next source reservoir on each pull face.").add()
        .append(new KeyedCodec<>("Next", Codec.INTEGER), (p, n) -> p.next = Math.max(-1, n), p -> p.next)
        .documentation("First outlet to try next time.").add().build();

    static final int LIMIT = 500;
    private static final int PERIOD = 3;
    private int pull;
    private int closed;
    // Derived from the attached port, never saved over the player's own end settings.
    private int controlled;
    private int exporting;
    private int fixed;
    private int next = -1;
    private int[] inlets = new int[Direction.ALL.length];
    private long due;
    private long idleSince = -1;
    private int interval;

    public static ComponentType<ChunkStore, FluidPipe> getComponentType() {
        return type;
    }

    @Nullable
    public static FluidPipe at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    void turn(java.util.function.UnaryOperator<Direction> turn) {
        var previous = inlets.clone();
        for (var face : Direction.ALL) inlets[turn.apply(face).ordinal()] = previous[face.ordinal()];
        pull = Direction.turnMask(pull, turn);
        closed = Direction.turnMask(closed, turn);
        controlled = Direction.turnMask(controlled, turn);
        exporting = Direction.turnMask(exporting, turn);
        fixed = Direction.turnMask(fixed, turn);
    }

    static int bit(Direction face) {
        return 1 << face.ordinal();
    }

    public boolean pulls(Direction side) {
        int active = (pull & ~(controlled | fixed)) | exporting;
        return open(side) && (active & bit(side)) != 0;
    }

    boolean storageControls(Direction face) {
        return (controlled & bit(face)) != 0;
    }

    void follow(Direction face, @Nullable SideMode flow) {
        int bit = bit(face);
        fixed &= ~bit;
        controlled = flow == null || flow == SideMode.BOTH ? controlled & ~bit : controlled | bit;
        exporting = flow == SideMode.EXPORT ? exporting | bit : exporting & ~bit;
    }

    /** A saved pull must not block deliveries to a replacement input-only port. */
    void followPort(Direction face, @Nullable SideMode flow, boolean canExtract) {
        follow(face, flow);
        if (flow == null && !canExtract) {
            fixed |= bit(face);
        }
    }

    public boolean open(Direction side) {
        return (closed & bit(side)) == 0;
    }

    void setMode(Direction side, SideMode mode) {
        pull = mode.out() ? pull | bit(side) : pull & ~bit(side);
        setOpen(side, mode != SideMode.OFF);
    }

    void setOpen(Direction side, boolean open) {
        closed = open ? closed & ~bit(side) : closed | bit(side);
        wake();
    }

    boolean due(long step) {
        return step >= due;
    }

    /** A busy pipe keeps its rate even when the line changes. */
    void connected() {
        if (interval > PERIOD) {
            wake();
        }
    }

    private void wake() {
        due = 0;
        idleSince = -1;
        interval = 0;
    }

    void attempted(long step, boolean moved, boolean boosted) {
        if (moved || idleSince < 0) {
            idleSince = step;
        }
        interval = step - idleSince < 100 ? (boosted ? 1 : PERIOD) : Math.min(40, 2 * interval);
        due = step + interval;
    }

    /** Stagger branch preference between pipes, then rotate on every attempt. */
    int firstOutlet(long pos, int count) {
        int seed = BlockPos.x(pos) + 31 * (BlockPos.z(pos) + 31 * BlockPos.y(pos));
        int first = next < 0 ? Math.floorMod(seed, count) : next % count;
        next = (first + 1) % count;
        return first;
    }

    /** Advance only after a paid pull. A full first cell cannot starve the rest of a shared face. */
    int firstSource(Direction side, int count) {
        return count < 2 ? 0 : Math.floorMod(inlets[side.ordinal()], count);
    }

    void pulled(Direction side, int index, int count) {
        inlets[side.ordinal()] = (index + 1) % count;
    }

    void restore(FluidPipe previous) {
        inlets = previous.inlets.clone();
        pull = previous.pull;
        closed = previous.closed;
        controlled = previous.controlled;
        exporting = previous.exporting;
        fixed = previous.fixed;
        next = previous.next;
        due = previous.due;
        idleSince = previous.idleSince;
        interval = previous.interval;
    }

    @Override
    public FluidPipe clone() {
        FluidPipe copy = new FluidPipe();
        copy.restore(this);
        return copy;
    }
}
