package com.hytaleinfinite.kinetic.logistics;

import com.hypixel.hytale.codec.Codec;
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

/** "KineticChute" hands each load to the selected outlet. See {@link Chutes}. */
public final class Chute implements Component<ChunkStore>, ItemPorts {
    public static final String ID = "KineticChute";
    /** The most items an ordinary chute carries at once. */
    public static final int CARRIES = 16;

    public static final BuilderCodec<Chute> CODEC = BuilderCodec.builder(Chute.class, Chute::new)
        .documentation("Drops items from the block above into a straight or inclined outlet.")
        .append(new KeyedCodec<>("Items", ItemStack.CODEC), (c, v) -> c.items = ItemStack.isEmpty(v) ? null : v, c -> c.items)
        .documentation("What's falling through it.")
        .add()
        .append(new KeyedCodec<>("Smart", Codec.BOOLEAN), (c, v) -> c.smart = v, c -> c.smart)
        .documentation("Whether the chute has an adjustable intake.").add()
        .append(new KeyedCodec<>("Sample", ItemStack.CODEC), Chute::sample, c -> c.sample)
        .documentation("An example to match, never part of the load.").add()
        .append(new KeyedCodec<>("Amount", Codec.INTEGER), Chute::amount, c -> c.amount)
        .documentation("How many to take from the inventory above.").add()
        .append(new KeyedCodec<>("Exact", Codec.BOOLEAN), (c, v) -> c.exact = v, c -> c.exact)
        .documentation("Wait for a full batch.").add()
        .append(new KeyedCodec<>("Powered", Codec.BOOLEAN), (c, v) -> c.powered = v, Chute::powered)
        .documentation("Keep a paused intake shut until the first signal update after loading.").add()
        .append(new KeyedCodec<>("Outlet", Codec.INTEGER), (c, v) ->
            c.outlet = v >= 2 && v < Direction.ALL.length ? Direction.ALL[v] : Direction.DOWN,
            c -> c.outlet.ordinal())
        .documentation("Horizontal side of the inclined outlet, or down for a vertical chute.").add()
        .append(new KeyedCodec<>("Drop", Codec.INTEGER), (c, v) -> c.drop = v == 2 ? 2 : 1, Chute::drop)
        .documentation("How many levels lower the selected chute is. Older outlets drop one level.").add()
        .append(new KeyedCodec<>("FallTicks", Codec.INTEGER), (c, v) -> {
            c.wait = Math.clamp(v, 0, 2 * Chutes.FALL_TICKS);
            c.falling = c.wait > 0;
        }, c -> c.falling && c.items != null ? c.wait : 0)
        .documentation("Remaining travel time of the load, including while paused.").add()
        .build();

    @Nullable
    private ItemStack items;
    private boolean smart;
    @Nullable private ItemStack sample;
    private int amount = 64;
    private boolean exact;
    Direction outlet = Direction.DOWN;
    int drop = 1;
    boolean blocked;
    boolean powered;
    boolean falling;
    /** Ticks until it next does something: hands on what it holds, or looks for more. */
    int wait;

    public Chute() {}

    private Chute(Chute other) {
        items = other.items;
        smart = other.smart;
        sample = other.sample;
        amount = other.amount;
        exact = other.exact;
        outlet = other.outlet;
        drop = other.drop;
        blocked = other.blocked;
        powered = other.powered;
        falling = other.falling;
        wait = other.wait;
    }

    public boolean smart() { return smart; }
    public Direction outlet() { return outlet; }
    public int drop() { return outlet == Direction.DOWN ? 1 : drop; }
    public boolean powered() { return smart && powered; }
    public boolean falling() { return falling && !powered() && !blocked && items != null; }
    public int amount() { return smart ? amount : CARRIES; }
    public void amount(int value) { amount = Math.clamp(value, 1, 64); }
    public boolean exact() { return smart && exact; }
    public void toggleExact() { exact = !exact; }

    @Nullable public ItemStack sample() { return smart ? sample : null; }

    public void sample(@Nullable ItemStack example) {
        sample = ItemStack.isEmpty(example) ? null : new ItemStack(example.getItemId(), 1);
    }

    private boolean matches(ItemStack stack) {
        return sample() == null || sample.getItemId().equals(stack.getItemId());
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
        falling = true;
        wait = Chutes.FALL_TICKS * drop();
    }

    /** Gives up {@code count} of what it holds. */
    void give(int count) {
        items = items == null || count >= items.getQuantity() ? null : items.withQuantity(items.getQuantity() - count);
    }

    /** A bend feeds its receiver directly. A cached port underneath must follow wrench changes. */
    @Override
    @Nonnull
    public ItemPort port(@Nullable Direction side) {
        return new Port(this, side);
    }

    private record Port(Chute chute, @Nullable Direction side) implements ItemPort {
        @Override public boolean canInsert() { return side != Direction.DOWN && !chute.powered(); }
        @Override public boolean canExtract() {
            return !chute.powered() && (side == null || side == Direction.DOWN && chute.outlet == Direction.DOWN);
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (!canInsert() || !chute.isEmpty() || ItemStack.isEmpty(stack) || !chute.matches(stack)) {
                return 0;
            }
            int count = Math.min(chute.amount(), stack.getQuantity());
            if (!simulate) {
                chute.take(stack.withQuantity(count));
            }
            return count;
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            ItemStack held = chute.items;
            if (!canExtract() || held == null || max <= 0 || !filter.test(held)) {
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
