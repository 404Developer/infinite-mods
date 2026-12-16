package com.hytaleinfinite.circuitry.transport;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Samples are descriptions only. Real items go directly into or out of the block on the mounting face. */
public final class ItemFilter implements Component<ChunkStore> {
    static final String ID = "CircuitryItemFilter";
    public static final short SIZE = 12;
    static ComponentType<ChunkStore, ItemFilter> type;
    public static final BuilderCodec<ItemFilter> CODEC = BuilderCodec.builder(ItemFilter.class, ItemFilter::new)
        .documentation("Filters access to the inventory it is mounted on.")
        .append(new KeyedCodec<>("Samples", SimpleItemContainer.CODEC), (f, c) -> Containers.copy(c, f.samples), f -> f.samples)
        .documentation("Up to twelve example items.").add()
        .append(new KeyedCodec<>("BlockList", Codec.BOOLEAN), (f, v) -> f.blockList = v, f -> f.blockList)
        .documentation("Reject matching items instead of accepting only those.").add()
        .append(new KeyedCodec<>("MatchData", Codec.BOOLEAN), (f, v) -> f.data = v, f -> f.data)
        .documentation("Compare custom data.").add()
        .append(new KeyedCodec<>("MatchWear", Codec.BOOLEAN), (f, v) -> f.wear = v, f -> f.wear)
        .documentation("Compare durability.").add().build();

    private final SimpleItemContainer samples = new SimpleItemContainer(SIZE);
    private boolean blockList;
    private boolean data;
    private boolean wear;
    private long lastPass;

    public static ItemFilter at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public SimpleItemContainer samples() { return samples; }
    public boolean blocksListed() { return blockList; }
    public boolean matchesData() { return data; }
    public boolean matchesWear() { return wear; }

    public void configure(boolean block, boolean matchData, boolean matchWear) {
        blockList = block;
        data = matchData;
        wear = matchWear;
    }

    public boolean remember(@Nullable ItemStack sample) {
        if (ItemStack.isEmpty(sample)) {
            return false;
        }
        short free = -1;
        for (short i = 0; i < SIZE; i++) {
            ItemStack stack = samples.getItemStack(i);
            if (ItemStack.isEmpty(stack)) {
                if (free == -1) {
                    free = i;
                }
            } else if (same(stack, sample)) {
                return false;
            }
        }
        return free != -1 && samples.setItemStackForSlot(free, sample.withQuantity(1), false).succeeded();
    }

    public boolean accepts(ItemStack item) {
        for (short slot = 0; slot < SIZE; slot++) {
            ItemStack sample = samples.getItemStack(slot);
            if (!ItemStack.isEmpty(sample) && same(sample, item)) {
                return !blockList;
            }
        }
        return blockList;
    }

    @SuppressWarnings("deprecation") // The public stack API still exposes custom item data through getMetadata().
    private boolean same(ItemStack a, ItemStack b) {
        return a.getItemId().equals(b.getItemId())
            && (!wear || a.getDurability() == b.getDurability() && a.getMaxDurability() == b.getMaxDurability())
            && (!data || Objects.equals(a.getMetadata(), b.getMetadata()));
    }

    /** Cosmetic time only. Transfer scheduling runs on the world clock. */
    public long lastPass() { return lastPass; }

    static ItemPort lookup(World world, int x, int y, int z, @Nullable Direction side) {
        if (at(world, x, y, z) == null) {
            return null;
        }
        End end = resolve(world, BlockPos.pack(x, y, z), side);
        return end == null ? null : end.port();
    }

    record End(long base, Direction side, ItemPort port) {
        // Different physical ports, including stacked reactor layers, may share one inventory.
        long storage() { return port.storageBase(base); }
    }

    /** A chain of filters can point back at itself. Walk it once and keep the real destination
     * identity so a pipe cannot feed its own source through another face or filter. */
    @Nullable
    static End resolve(World world, long pos, @Nullable Direction side) {
        List<ItemFilter> filters = null;
        while (true) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            ItemFilter f = at(world, x, y, z);
            if (f == null) {
                ItemPort port = ItemLookup.find(world, x, y, z, side);
                if (port == null) {
                    return null;
                }
                long base = Blocks.base(world, x, y, z);
                return new End(base, side, filters == null ? port : new Gated(filters, base, port));
            }
            if (filters == null) {
                filters = new ArrayList<>();
            }
            if (filters.contains(f)) {
                return null;
            }
            filters.add(f);
            Direction towards = Transport.facing(world, pos);
            pos = BlockPos.offset(pos, towards);
            side = towards.opposite();
        }
    }

    private record Gated(List<ItemFilter> filters, long base, ItemPort backing) implements ItemPort {
        @Override public long storageBase(long adjacentBase) { return backing.storageBase(base); }

        private boolean accepts(ItemStack item) {
            for (ItemFilter filter : filters) {
                if (!filter.accepts(item)) {
                    return false;
                }
            }
            return true;
        }

        private void passed() {
            long now = System.nanoTime();
            for (ItemFilter filter : filters) {
                filter.lastPass = now;
            }
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            int n = accepts(stack) ? backing.insert(stack, simulate) : 0;
            if (!simulate && n > 0) {
                passed();
            }
            return n;
        }

        @Override
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> test, boolean simulate) {
            ItemStack item = backing.extract(max, s -> accepts(s) && test.test(s), simulate);
            if (!simulate && !ItemStack.isEmpty(item)) {
                passed();
            }
            return item;
        }

        @Override public boolean canInsert() { return backing.canInsert(); }
        @Override public boolean canExtract() { return backing.canExtract(); }
    }

    @Override
    public ItemFilter clone() {
        ItemFilter copy = new ItemFilter();
        copy.configure(blockList, data, wear);
        Containers.copy(samples, copy.samples);
        return copy;
    }
}
