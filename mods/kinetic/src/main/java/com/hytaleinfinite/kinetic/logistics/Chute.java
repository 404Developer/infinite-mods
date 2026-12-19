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
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.handling.RoutingTools;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** "KineticChute" hands each load to the selected outlet. See {@link Chutes}. */
public final class Chute implements Component<ChunkStore>, ItemPorts.Station {
    public static final String ID = "KineticChute";
    /** Maximum pull from an inventory. An incoming load can fill a whole stack. */
    public static final int CARRIES = 16;
    public enum Cover { OPEN, WINDOW, STEEL }

    public static final BuilderCodec<Chute> CODEC = BuilderCodec.builder(Chute.class, Chute::new)
        .documentation("Drops items from the block above into a straight or inclined outlet.")
        .append(new KeyedCodec<>("Items", ItemStack.CODEC), (c, v) -> c.items = ItemStack.isEmpty(v) ? null : v, c -> c.items)
        .documentation("What's falling through it.")
        .add()
        .append(new KeyedCodec<>("Cover", Codec.INTEGER), (c, v) -> c.cover = Cover.values()[Math.clamp(v, 0, 2)], c -> c.cover.ordinal())
        .documentation("Straight chute sides, an inspection window or a steel casing.").add()
        .append(new KeyedCodec<>("Smart", Codec.BOOLEAN), (c, v) -> c.smart = v, c -> c.smart)
        .documentation("Whether the chute has an adjustable intake.").add()
        .append(new KeyedCodec<>("Sample", ItemStack.CODEC), Chute::sample, c -> c.sample)
        .documentation("An example to match, never part of the load.").add()
        .append(new KeyedCodec<>("Amount", Codec.INTEGER), Chute::amount, c -> c.amount)
        .documentation("How many to take from the inventory above.").add()
        .append(new KeyedCodec<>("Exact", Codec.BOOLEAN), (c, v) -> c.exact = v, c -> c.exact)
        .documentation("Wait for a full batch.").add()
        .append(new KeyedCodec<>("Gathering", Codec.BOOLEAN), (c, v) -> c.gathering = v, Chute::gathering)
        .documentation("An exact batch still being gathered from smaller upstream stacks.").add()
        .append(new KeyedCodec<>("Powered", Codec.BOOLEAN), (c, v) -> {
            c.powered = v;
            c.settle = v ? Chutes.RETRY_TICKS : 0;
        }, Chute::powered)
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
    Cover cover = Cover.OPEN;
    private boolean smart;
    @Nullable private ItemStack sample;
    @Nullable private HandlingFilter filter;
    private boolean gathering;
    // Air pressure and available exits are recalculated from loaded neighbours each tick.
    float air;
    boolean sideOutput;
    private int amount = 64;
    private boolean exact;
    Direction outlet = Direction.DOWN;
    int drop = 1;
    boolean blocked;
    boolean powered;
    int settle;
    boolean falling;
    /** Ticks until it next does something: hands on what it holds, or looks for more. */
    int wait;

    public Chute() {}

    private Chute(Chute other) {
        items = other.items;
        smart = other.smart;
        cover = other.cover;
        sample = other.sample;
        filter = other.filter;
        gathering = other.gathering;
        air = other.air;
        sideOutput = other.sideOutput;
        amount = other.amount;
        exact = other.exact;
        outlet = other.outlet;
        drop = other.drop;
        blocked = other.blocked;
        powered = other.powered;
        settle = other.settle;
        falling = other.falling;
        wait = other.wait;
    }

    public boolean smart() { return smart; }
    public Cover cover() { return outlet == Direction.DOWN ? cover : Cover.OPEN; }
    boolean sealed() { return cover() == Cover.STEEL; }
    public Direction outlet() { return outlet; }

    public void turnOutlet(java.util.function.UnaryOperator<Direction> turn) {
        if (outlet.dy == 0) {
            Direction next = turn.apply(outlet);
            if (next.dy == 0) outlet = next;
        }
    }
    /** The moving version stores its outlet in block-local coordinates. */
    public String mountedState() { return ChuteSlope.state(outlet, drop(), powered(), blocked, cover()); }

    public double windowHeight() {
        double progress = falling() ? Math.clamp(1 - wait / (double) travelTicks(), 0, 1) : .5;
        return .25 + (rising() ? 1 : -1) * (progress - .5) * .24;
    }

    public int drop() { return outlet == Direction.DOWN ? 1 : drop; }
    public boolean powered() { return smart && powered; }
    public boolean rising() { return air > 0; }
    public float airflow() { return air; }
    public boolean blocked() { return blocked; }
    public int travelTicks() { return Math.max(2, Math.round(Chutes.FALL_TICKS / (1 + Math.abs(air) / 128))); }
    public boolean gathering() { return gathering && exact() && items != null && items.getQuantity() < amount(); }
    @Nullable public HandlingFilter filter() { return smart ? filter : null; }
    public boolean falling() { return falling && !powered() && !blocked && items != null; }
    public int amount() { return smart ? amount : CARRIES; }
    public void amount(int value) {
        amount = Math.clamp(value, 1, 64);
        if (items != null && items.getQuantity() >= amount) gathering = false;
    }
    public boolean exact() { return smart && exact; }
    public void toggleExact() { exact = !exact; gathering = false; }

    @Nullable public ItemStack sample() { return smart ? sample : null; }

    public void sample(@Nullable ItemStack example) {
        filter = null;
        sample = null;
        if (!ItemStack.isEmpty(example)) {
            String id = example.getItemId();
            if (RoutingTools.card(example)) {
                filter = HandlingFilter.read(example);
                sample = example.withQuantity(1);
            } else {
                sample = new ItemStack(id, 1);
            }
        }
        if (gathering && items != null && !matches(items)) gathering = false;
    }

    boolean matches(ItemStack stack) {
        if (gathering() && !items.equals(stack.withQuantity(items.getQuantity()))) return false;
        if (filter() != null) return filter.accepts(stack);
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

    /** Space in the current pull, independent of the stack handed in by another outlet. */
    int room() {
        return items == null ? amount() : gathering() ? amount() - items.getQuantity() : 0;
    }

    /** The source has already relinquished this load. Smaller segments may finish one exact batch. */
    void take(@Nonnull ItemStack stack) {
        items = items == null ? stack : items.withQuantity(items.getQuantity() + stack.getQuantity());
        gathering = exact() && items.getQuantity() < amount();
        falling = !gathering;
        wait = gathering ? 0 : travelTicks() * drop();
    }

    int receive(ItemStack stack, boolean simulate, boolean internal) {
        if (ItemStack.isEmpty(stack) || powered() || blocked || room() == 0 || !matches(stack)) return 0;
        int limit = stack.getItem().getMaxStack();
        if (exact() && (amount() > limit || !internal && stack.getQuantity() < room())) return 0;
        int count = Math.min(smart ? Math.min(room(), limit) : limit, stack.getQuantity());
        if (!simulate && count > 0) take(stack.withQuantity(count));
        return count;
    }

    /** Gives up {@code count} of what it holds. */
    void give(int count) {
        items = items == null || count >= items.getQuantity() ? null : items.withQuantity(items.getQuantity() - count);
        if (items == null) {
            gathering = false;
            falling = false;
            wait = 0;
        }
    }

    /** A bend feeds its receiver directly. A cached port underneath must follow wrench changes. */
    @Override
    @Nonnull
    public ItemPort port(@Nullable Direction side) {
        return new Port(this, side);
    }

    private record Port(Chute chute, @Nullable Direction side) implements ItemPort {
        @Override public boolean canInsert() {
            return !chute.powered() && !chute.blocked && (side == null || side.dy != 0 || !chute.sealed())
                && side != (chute.rising() ? Direction.UP : Direction.DOWN);
        }

        @Override public boolean canExtract() {
            if (chute.powered() || chute.blocked) return false;
            if (side == null) return true;
            if (side.dy == 0) return !chute.sealed();
            return chute.rising() ? side == Direction.UP : side == Direction.DOWN && chute.outlet == Direction.DOWN;
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            return canInsert() ? chute.receive(stack, simulate, false) : 0;
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            ItemStack held = chute.items;
            if (!canExtract() || held == null || chute.gathering() || max <= 0 || !filter.test(held)) {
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
