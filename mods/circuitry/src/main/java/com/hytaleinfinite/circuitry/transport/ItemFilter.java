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
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.UpgradeRack;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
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
        .append(new KeyedCodec<>("Builder", Codec.UUID_STRING), (f, id) -> f.builder = id, f -> f.builder)
        .documentation("Builder whose access is checked when this filter links inventories.").add()
        .append(new KeyedCodec<>("Samples", SimpleItemContainer.CODEC), (f, c) -> Containers.copy(c, f.samples), f -> f.samples)
        .documentation("Up to twelve example items.").add()
        .append(new KeyedCodec<>("BlockList", Codec.BOOLEAN), (f, v) -> f.blockList = v, f -> f.blockList)
        .documentation("Reject matching items instead of accepting only those.").add()
        .append(new KeyedCodec<>("MatchData", Codec.BOOLEAN), (f, v) -> f.data = v, f -> f.data)
        .documentation("Compare custom data.").add()
        .append(new KeyedCodec<>("MatchQuality", Codec.BOOLEAN), (f, v) -> f.quality = v, f -> f.quality)
        .documentation("Compare quality as well as custom data.").add()
        .append(new KeyedCodec<>("InputOnly", Codec.BOOLEAN), (f, v) -> f.inputOnly = v, f -> f.inputOnly)
        .documentation("Apply this filter to deposits only, without bypassing another filter.").add()
        .append(new KeyedCodec<>("MatchWear", Codec.BOOLEAN), (f, v) -> f.wear = v, f -> f.wear)
        .documentation("Compare durability.").add().build();

    private final SimpleItemContainer samples = new SimpleItemContainer(SIZE);
    private boolean blockList;
    private boolean data;
    private boolean quality;
    private boolean inputOnly;
    private boolean wear;
    private long lastPass;
    @Nullable private UUID builder;
    private boolean checkingAccess;

    void installed(UUID builder) { this.builder = builder; }

    public boolean canEdit(World world, int x, int y, int z, UUID user) {
        long here = BlockPos.pack(x, y, z);
        return at(world, x, y, z) == this && permitted(world, user, here, Transport.facing(world, here));
    }

    private boolean permitted(World world, @Nullable UUID actor, long pos, Direction face) {
        if (checkingAccess) return false;
        if (!MachinePermissions.registered()) return true;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var block = Blocks.type(world, x, y, z);
        checkingAccess = true;
        try {
            return block != null && !block.isUnknown() && MachinePermissions.check(new MachinePermissions.Contact(
                world, actor, x, y, z, face, MachinePermissions.Kind.USE, "Circuitry_Item_Filter", block, ItemStack.EMPTY, ""))
                != MachinePermissions.Decision.DENY;
        } finally {
            checkingAccess = false;
        }
    }

    public static ItemFilter at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public SimpleItemContainer samples() { return samples; }
    public boolean blocksListed() { return blockList; }
    public boolean matchesData() { return data; }
    public boolean matchesQuality() { return data && quality; }
    public boolean matchesWear() { return wear; }
    public boolean inputOnly() { return inputOnly; }
    public void toggleDirection() { inputOnly = !inputOnly; }

    public void cycleData() {
        if (!data) data = true;
        else if (!quality) quality = true;
        else data = quality = false;
    }

    public void configure(boolean block, boolean matchData, boolean matchWear) {
        blockList = block;
        data = matchData;
        if (!matchData) quality = false;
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
            && (!matchesQuality() || a.getQualityIndex() == b.getQualityIndex())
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
        long start = pos;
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
                return new End(base, side, filters == null ? port : new Gated(world, start, filters, pos, base, port, false));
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

    private record Gated(World world, long start, List<ItemFilter> filters, long target, long base,
                         ItemPort backing, boolean products) implements ItemPort {
        // A held port is valid only as long as every original mount still leads to the same inventory.
        private boolean live() {
            // A funnel, belt or machine socket can report an inventory beyond its own mount.
            long storage = MachinePermissions.registered() ? backing.storageBase(base) : base;
            List<UpgradeRack.Contact> route = List.of();
            if (storage != base && MachineModule.at(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)) != null) {
                route = UpgradeRack.contacts(world, base, storage);
                if (route == null) return false;
            }
            long pos = start;
            for (var filter : filters) {
                if (at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != filter) return false;
                Direction face = Transport.facing(world, pos);
                long next = BlockPos.offset(pos, face);
                if (!filter.permitted(world, filter.builder, pos, face) || !filter.permitted(world, filter.builder, next, face)
                        || next != base && !filter.permitted(world, filter.builder, base, face)
                        || route.isEmpty() && storage != base && storage != next
                            && !filter.permitted(world, filter.builder, storage, face)) return false;
                for (var cell : route) {
                    if (cell.pos() != base && !filter.permitted(world, filter.builder, cell.pos(), cell.face())) return false;
                }
                pos = next;
            }
            if (pos != target || Blocks.base(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != base
                    || !route.isEmpty() && !route.equals(UpgradeRack.contacts(world, base, storage))) return false;
            if (!MachinePermissions.registered()) return true;
            // A later permission callback can detach a filter that was checked earlier in the chain.
            pos = start;
            for (var filter : filters) {
                if (at(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != filter) return false;
                pos = BlockPos.offset(pos, Transport.facing(world, pos));
            }
            return pos == target;
        }

        // An explicit withdrawal sample is a targeted request. A deny list or a deposits-only rule
        // must never turn an ordinary pipe into a way to empty a machine's ingredient trays.
        private boolean targeted() {
            for (var filter : filters) {
                if (!filter.inputOnly && !filter.blockList && !filter.samples.isEmpty()) return true;
            }
            return false;
        }

        private ItemPort source() { return products && !targeted() ? backing.outputsOnly() : backing; }

        @Override public long storageBase(long adjacentBase) { return backing.storageBase(base); }

        @Override public Object storageKey(long adjacentBase) { return backing.storageKey(base); }

        @Override public int previewInsertFrom(@Nonnull ItemPort origin, @Nonnull ItemStack offer) {
            return !ItemStack.isEmpty(offer) && live() && accepts(offer, false)
                ? source().previewInsertFrom(origin, offer) : 0;
        }

        @Override public List<ItemPort> stockInputs(ItemStack sample) {
            if (!live() || !accepts(sample, false)) return List.of();
            var inputs = backing.stockInputs(sample);
            if (inputs.size() == 1 && inputs.getFirst() == backing) return List.of(this);
            return inputs.stream().<ItemPort>map(part ->
                new Gated(world, start, filters, target, base, part, products)).toList();
        }

        @Override public boolean bulkStock() { return live() && source().bulkStock(); }
        @Override public boolean designated(ItemStack sample) {
            return live() && accepts(sample, false) && source().designated(sample);
        }

        @Override public void visitStock(java.util.function.BiConsumer<ItemStack, Long> sink) {
            if (live()) source().visitStock((item, n) -> { if (live() && accepts(item, true)) sink.accept(item, n); });
        }

        @Override public int insertStock(ItemStack sample, int count, boolean simulate) {
            if (!live() || !accepts(sample, false)) return 0;
            int n = source().insertStock(sample, count, simulate);
            if (!simulate && n > 0) passed();
            return n;
        }

        @Override public int extractStock(ItemStack sample, int count, boolean simulate) {
            if (!live() || !accepts(sample, true)) return 0;
            int n = source().extractStock(sample, count, simulate);
            if (!simulate && n > 0) passed();
            return n;
        }

        @Override public List<ItemPort> stockSources() {
            if (!live()) return List.of();
            var sources = backing.stockSources();
            if (sources.size() == 1 && sources.getFirst() == backing) return List.of(this);
            return sources.stream().<ItemPort>map(part ->
                new Gated(world, start, filters, target, base, part, products)).toList();
        }

        private boolean accepts(ItemStack item, boolean withdrawal) {
            for (ItemFilter filter : filters) {
                if (withdrawal && filter.inputOnly()) continue;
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
        public int minimumInsert() { return backing.minimumInsert(); }

        @Override
        public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
            for (var stack : stacks) {
                if (ItemStack.isEmpty(stack) || !accepts(stack, false)) return false;
            }
            return live() && source().canInsertAll(stacks);
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            int n = !ItemStack.isEmpty(stack) && live() && accepts(stack, false) ? source().insert(stack, simulate) : 0;
            if (!simulate && n > 0) {
                passed();
            }
            return n;
        }

        @Override
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> test, boolean simulate) {
            if (max <= 0 || !live()) return null;
            boolean explicit = products && targeted();
            var from = products && !explicit ? backing.outputsOnly() : backing;
            ItemStack item = from.extract(max, s -> accepts(s, true) && test.test(s) && live()
                && (!explicit || targeted()) && accepts(s, true), simulate);
            if (!simulate && !ItemStack.isEmpty(item)) {
                passed();
            }
            return item;
        }

        @Override @Nonnull
        public ItemPort outputsOnly() {
            return products ? this : new Gated(world, start, filters, target, base, backing, true);
        }

        @Override public boolean canInsert() { return live() && source().canInsert(); }
        @Override public boolean canExtract() { return live() && source().canExtract(); }
    }

    @Override
    public ItemFilter clone() {
        ItemFilter copy = new ItemFilter();
        copy.builder = builder;
        copy.configure(blockList, data, wear);
        copy.quality = quality;
        copy.inputOnly = inputOnly;
        Containers.copy(samples, copy.samples);
        return copy;
    }
}
