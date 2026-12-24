package com.hytaleinfinite.circuitry.transport;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nullable;

/** One bit per world face. Connections are rebuilt from neighbours, settings belong to the pipe. */
public final class ItemPipe implements Component<ChunkStore> {
    static final String ID = "CircuitryItemPipe";
    static ComponentType<ChunkStore, ItemPipe> type;
    public static final BuilderCodec<ItemPipe> CODEC = BuilderCodec.builder(ItemPipe.class, ItemPipe::new)
        .documentation("Carries stacks between connected inventories.")
        .append(new KeyedCodec<>("Pull", Codec.INTEGER), (p, n) -> p.pull = n & 63, p -> p.pull)
        .documentation("Faces that take items from an inventory.").add()
        .append(new KeyedCodec<>("Closed", Codec.INTEGER), (p, n) -> p.closed = n & 63, p -> p.closed)
        .documentation("Faces disconnected with a wrench.").add()
        .append(new KeyedCodec<>("Pending", ItemStack.CODEC), (p, s) -> p.pending = ItemStack.isEmpty(s) ? null : s, p -> p.pending)
        .documentation("Remainder if a destination accepted less than it advertised.").add()
        .append(new KeyedCodec<>("Origin", Codec.LONG), (p, n) -> p.origin = n, p -> p.origin)
        .documentation("Inventory the remainder came from.").add().build();

    private int pull;
    private int closed;
    // Derived from the attached port, never saved over the player's own end settings.
    private int controlled;
    private int exporting;
    private int fixed;
    @Nullable ItemStack pending;
    long origin;
    private long next;
    private long lastSuccess = -1;
    private int interval;
    private boolean boosted;

    public static ComponentType<ChunkStore, ItemPipe> getComponentType() {
        return type;
    }

    public static ItemPipe at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    void turn(java.util.function.UnaryOperator<Direction> turn) {
        pull = Direction.turnMask(pull, turn);
        closed = Direction.turnMask(closed, turn);
        controlled = Direction.turnMask(controlled, turn);
        exporting = Direction.turnMask(exporting, turn);
        fixed = Direction.turnMask(fixed, turn);
    }

    void remap(java.util.Map<Long, Long> destinations) {
        if (pending != null) origin = destinations.getOrDefault(origin, origin);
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
    void followPort(Direction face, @Nullable SideMode flow, boolean canExtract, boolean splitterOutput) {
        follow(face, flow);
        if (flow == null && !canExtract) {
            fixed |= bit(face);
        } else if (splitterOutput && canExtract) {
            // The splitter owns its output selection, including through a mounted filter.
            exporting |= bit(face);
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

    boolean due(long step, boolean boost) {
        return step >= next || boost && !boosted;
    }

    private void wake() {
        next = 0;
        lastSuccess = -1;
        interval = 0;
    }

    void connected() {
        // An idle line can be sleeping for up to two seconds. Keep active transfer limits intact.
        if (interval > (boosted ? 1 : 5)) {
            wake();
        }
    }

    void attempted(long step, boolean boost, boolean moved) {
        boosted = boost;
        int normal = boost ? 1 : 5;
        if (moved || lastSuccess < 0) {
            lastSuccess = step;
        }
        interval = step - lastSuccess < 100 ? normal : Math.min(40, 2 * Math.max(interval, normal));
        next = step + interval;
    }

    List<ItemStack> contents() {
        return pending == null ? List.of() : List.of(pending);
    }

    /** Changing the visible connections must not reset a pipe's settings or its transfer timer. */
    void restore(ItemPipe previous) {
        pull = previous.pull;
        closed = previous.closed;
        controlled = previous.controlled;
        exporting = previous.exporting;
        fixed = previous.fixed;
        pending = previous.pending;
        origin = previous.origin;
        next = previous.next;
        lastSuccess = previous.lastSuccess;
        interval = previous.interval;
        boosted = previous.boosted;
    }

    @Override
    public ItemPipe clone() {
        ItemPipe copy = new ItemPipe();
        copy.restore(this);
        return copy;
    }
}
