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

/** "KineticChute": drops items from the block above it into the block below; see {@link Chutes}. */
public final class Chute implements Component<ChunkStore>, ItemPorts {
    public static final String ID = "KineticChute";
    /** The most items an ordinary chute carries at once. */
    public static final int CARRIES = 16;

    public static final BuilderCodec<Chute> CODEC = BuilderCodec.builder(Chute.class, Chute::new)
        .documentation("Drops items from the block above into the block below.")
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
        .append(new KeyedCodec<>("Outlet", Codec.INTEGER), (c, v) ->
            c.outlet = v >= 2 && v < Direction.ALL.length ? Direction.ALL[v] : Direction.DOWN,
            c -> c.outlet.ordinal())
        .documentation("Horizontal side of the inclined outlet, or down for a vertical chute.").add()
        .build();

    @Nullable
    private ItemStack items;
    private boolean smart;
    @Nullable private ItemStack sample;
    private int amount = 64;
    private boolean exact;
    Direction outlet = Direction.DOWN;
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
        powered = other.powered;
        falling = other.falling;
        wait = other.wait;
    }

    public boolean smart() { return smart; }
    public Direction outlet() { return smart ? Direction.DOWN : outlet; }
    public boolean powered() { return powered; }
    public boolean falling() { return falling && !powered && items != null; }
    public int amount() { return smart ? amount : CARRIES; }
    public void amount(int value) { amount = Math.clamp(value, 1, 64); }
    public boolean exact() { return smart && exact; }
    public void toggleExact() { exact = !exact; }

    @Nullable public ItemStack sample() { return smart ? sample : null; }

    public void sample(@Nullable ItemStack example) {
        sample = ItemStack.isEmpty(example) ? null : new ItemStack(example.getItemId(), 1);
    }

    boolean accepts(ItemStack stack) {
        return !powered && (sample() == null || sample.getItemId().equals(stack.getItemId()));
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

    private record Port(Chute chute, boolean inlet, boolean outlet) implements ItemPort {
        @Override public boolean canInsert() { return inlet && !chute.powered; }
        @Override public boolean canExtract() { return outlet && !chute.powered; }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (!inlet || !chute.isEmpty() || ItemStack.isEmpty(stack) || !chute.accepts(stack)) {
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
