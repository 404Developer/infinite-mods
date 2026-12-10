package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** "KineticChute": drops items from the block above it into the block below; see {@link Chutes}. */
public final class Chute implements Component<ChunkStore>, ItemPorts {
    public static final String ID = "KineticChute";
    /** The most items a chute carries at once. */
    public static final int CARRIES = 16;

    public static final BuilderCodec<Chute> CODEC = BuilderCodec.builder(Chute.class, Chute::new)
        .documentation("Drops items from the block above into the block below.")
        .append(new KeyedCodec<>("Items", ItemStack.CODEC), (c, v) -> c.items = ItemStack.isEmpty(v) ? null : v, c -> c.items)
        .documentation("What's falling through it.")
        .add()
        .build();

    @Nullable
    private ItemStack items;
    /** Ticks until it next does something: hands on what it holds, or looks for more. */
    int wait;

    public Chute() {}

    private Chute(Chute other) {
        items = other.items;
    }

    public boolean isEmpty() {
        return items == null;
    }

    /** What's falling through it, or null. */
    @Nullable
    public ItemStack items() {
        return items;
    }

    /** All it holds. */
    @Nonnull
    public List<ItemStack> contents() {
        return items == null ? List.of() : List.of(items);
    }

    /** Takes items in at the top: an empty chute only. */
    void take(@Nonnull ItemStack stack) {
        items = stack;
        wait = Chutes.FALL_TICKS;
    }

    /** Gives up {@code count} of what it holds. */
    void give(int count) {
        items = items == null || count >= items.getQuantity() ? null : items.withQuantity(items.getQuantity() - count);
    }

    /** Takes items from above and at its sides, and gives them below. */
    @Override
    @Nonnull
    public ItemPort port(@Nullable Direction side) {
        return new Port(this, side != Direction.DOWN, side == null || side == Direction.DOWN);
    }

    private record Port(Chute chute, boolean canInsert, boolean canExtract) implements ItemPort {
        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (!canInsert || !chute.isEmpty() || ItemStack.isEmpty(stack)) {
                return 0;
            }
            int count = Math.min(CARRIES, stack.getQuantity());
            if (!simulate) {
                chute.take(stack.withQuantity(count));
            }
            return count;
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            ItemStack held = chute.items;
            if (!canExtract || held == null || max <= 0 || !filter.test(held)) {
                return null;
            }
            int count = Math.min(max, held.getQuantity());
            if (!simulate) {
                chute.give(count);
            }
            return held.withQuantity(count);
        }
    }

    @Override
    public Component<ChunkStore> clone() {
        return new Chute(this);
    }
}
