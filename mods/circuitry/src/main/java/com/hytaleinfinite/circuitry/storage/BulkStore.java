package com.hytaleinfinite.circuitry.storage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.Objects;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One exact item variant and a count. Overflow reserves one additional stack in the same ledger.
 * It is included in extraction, saves and pickup until an inventory below actually accepts it.
 */
public final class BulkStore extends StorageBlock<BulkStore> implements ItemPorts, ItemPort {
    public static final String ID = "CircuitryBulkStore";
    public static final String SMALL = "Circuitry_Bulk_Store";
    public static final String LARGE = SMALL + "_Large";
    public static final int STANDARD = 8_192;
    public static final int INDUSTRIAL = 65_536;
    public static final BuilderCodec<BulkStore> CODEC = BuilderCodec.builder(BulkStore.class, BulkStore::new)
        .documentation("Single-variant store with an optional type lock and overflow outlet.")
        .append(new KeyedCodec<>("Capacity", Codec.INTEGER), (b, v) -> b.capacity = v, BulkStore::capacity)
        .documentation("Items before overflow.").add()
        .append(new KeyedCodec<>("Sample", ItemStack.CODEC), (b, s) -> b.sample = s, BulkStore::sample)
        .documentation("Exact stack data, including custom metadata. The sample owns no items.").add()
        .append(new KeyedCodec<>("Count", Codec.INTEGER), (b, v) -> b.count = v, BulkStore::count)
        .documentation("Total items including any queued overflow.").add()
        .append(new KeyedCodec<>("Locked", Codec.BOOLEAN), (b, v) -> b.locked = v, BulkStore::locked)
        .documentation("Keep the sample after the last item leaves.").add()
        .append(new KeyedCodec<>("Overflow", Codec.BOOLEAN), (b, v) -> b.overflow = v, BulkStore::overflow)
        .documentation("Send surplus to the inventory below.").add()
        .append(new KeyedCodec<>("Automation", FLOW), (b, mode) -> b.mode = mode, BulkStore::automation)
        .documentation("Direction of automatic transfers. Existing stores allow both directions.").add()
        .afterDecode(BulkStore::normalize).build();

    private int capacity = STANDARD;
    private ItemStack sample;
    private int count;
    private boolean locked;
    private boolean overflow;
    private boolean routing;
    private boolean validLedger = true;

    private void normalize() {
        validLedger = (capacity == STANDARD || capacity == INDUSTRIAL) && count >= 0
            && (ItemStack.isEmpty(sample) ? count == 0 && !locked : sample.getQuantity() == 1);
        capacity = capacity == INDUSTRIAL ? INDUSTRIAL : STANDARD;
        if (ItemStack.isEmpty(sample)) {
            count = 0;
            sample = null;
            locked = false;
        } else {
            sample = sample.withQuantity(1);
            count = Math.max(0, count);
            if (count == 0 && !locked) sample = null;
        }
    }

    @Nullable
    public static BulkStore at(World world, int x, int y, int z) {
        return IndustrialStorage.get(IndustrialStorage.bulk, world, x, y, z);
    }

    public int count() { return count; }
    public int capacity() { return capacity; }
    public boolean locked() { return locked; }
    public boolean overflow() { return overflow; }
    public SideMode automation() { return mode; }
    public int queued() { return Math.max(0, count - capacity); }
    @Nullable public ItemStack sample() { return sample; }
    private boolean canRoute() { return overflow && mode != SideMode.OFF && queued() > 0; }
    @Override boolean needsTick() { return dirty || canRoute(); }

    @Override boolean validContents() {
        return validLedger && (sample == null ? count == 0 : packable(sample) && queued() <= sample.getItem().getMaxStack());
    }

    @Override public BulkStore clone() {
        var copy = new BulkStore();
        copy.capacity = capacity;
        copy.copyFrom(this);
        return copy;
    }

    @Override void copyFrom(BulkStore source) {
        sample = source.sample;
        count = source.count;
        locked = source.locked;
        overflow = source.overflow;
        mode = source.mode;
    }

    @Override String item() { return capacity == INDUSTRIAL ? LARGE : SMALL; }
    @Override boolean pristine() { return count == 0 && !locked && !overflow && mode == SideMode.BOTH; }
    @Override ItemStack write(ItemStack shell) { return label(shell, CODEC, this); }
    @Override String describe() {
        String name = sample == null ? "Empty" : Format.name(sample.getItem(), I18nModule.DEFAULT_LANGUAGE);
        return name + " · " + Format.number(Math.min(count, capacity)) + " / " + Format.number(capacity)
            + (locked ? " · Locked" : " · Unlocked") + "\nAutomation " + flowText() + " · " + overflowText()
            + (queued() == 0 ? "" : " · " + queued() + " waiting");
    }

    String overflowText() {
        if (!overflow) return "Overflow off";
        return mode == SideMode.OFF ? "Overflow paused while sealed" : "Overflow to inventory below";
    }

    void toggleOverflow() {
        overflow = !overflow;
        dirty = true;
    }

    /** Reserve a type without consuming the template. A nonempty store always locks its actual type. */
    public boolean toggleLock(@Nullable ItemStack template) {
        if (!available()) return false;
        if (sample == null) {
            if (!packable(template) || Containers.holdsItems(template)) return false;
            sample = template.withQuantity(1);
        }
        locked = !locked;
        dirty = true;
        if (!locked && count == 0) sample = null;
        return true;
    }

    @Override @Nullable public ItemPort port(@Nullable Direction side) {
        return detached || mode == SideMode.OFF ? null : this;
    }

    private boolean available() { return !detached && !routing; }
    @Override public boolean canInsert() { return available() && mode.in(); }
    @Override public boolean canExtract() { return available() && mode.out(); }

    /** The front hatch still works by hand when pipes are sealed. It shares the same ledger and type lock. */
    final ItemPort hatch = new ItemPort() {
        @Override public boolean canInsert() { return available(); }
        @Override public boolean canExtract() { return available(); }

        @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
            return deposit(stack, simulate);
        }

        @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            return withdraw(max, filter, simulate);
        }
    };

    @SuppressWarnings("deprecation") // Compare custom payloads as well as normal stack attributes.
    private boolean matches(ItemStack stack) {
        return sample == null || sample.getItemId().equals(stack.getItemId())
            && sample.getQualityIndex() == stack.getQualityIndex()
            && sample.getDurability() == stack.getDurability() && sample.getMaxDurability() == stack.getMaxDurability()
            && Objects.equals(sample.getMetadata(), stack.getMetadata());
    }

    @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
        return mode.in() ? deposit(stack, simulate) : 0;
    }

    private int deposit(ItemStack stack, boolean simulate) {
        if (!available() || !packable(stack) || Containers.holdsItems(stack) || !matches(stack)) return 0;
        int extra = overflow ? stack.getItem().getMaxStack() : 0;
        int accepted = Math.clamp(Math.min(Integer.MAX_VALUE, (long) capacity + extra) - count, 0, stack.getQuantity());
        if (accepted > 0 && !simulate) {
            if (sample == null) sample = stack.withQuantity(1);
            count += accepted;
            dirty = true;
        }
        return accepted;
    }

    @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        return canExtract() ? withdraw(max, item -> filter.test(item) && canExtract(), simulate) : null;
    }

    @Nullable
    private ItemStack withdraw(int max, Predicate<ItemStack> filter, boolean simulate) {
        if (!available() || count <= 0 || max <= 0) return null;
        // The filter can empty, refill or pack this store through another handle.
        int before = count;
        ItemStack type = sample;
        ItemStack held = type.withQuantity(Math.min(before, type.getItem().getMaxStack()));
        if (!filter.test(held) || !available() || count != before || sample != type) return null;
        int taken = Math.min(held.getQuantity(), max);
        if (!simulate) {
            count -= taken;
            dirty = true;
            if (count == 0 && !locked) sample = null;
        }
        return held.withQuantity(taken);
    }

    private void route(World world, int x, int y, int z) {
        if (Blocks.sectionRef(world, x, y - 1, z) == null) return;
        var destination = ItemLookup.find(world, x, y - 1, z, Direction.UP);
        if (destination == null || !destination.canInsert()
                || destination.storageBase(BlockPos.pack(x, y - 1, z)) == BlockPos.pack(x, y, z)) return;
        routing = true;
        try {
            int sent = destination.insert(sample.withQuantity(queued()), false);
            if (sent > 0) {
                count -= Math.min(sent, queued());
                BlockEntities.markChanged(world, x, y, z);
            }
        } finally {
            routing = false;
        }
    }

    @Override String appearance(World world, int x, int y, int z) {
        if (canRoute() && Math.floorMod(world.getTick() + x + y + z, 4) == 0) {
            route(world, x, y, z);
        }
        if (count == 0) return locked ? "Locked" : Blocks.DEFAULT_STATE;
        String level = queued() > 0 ? "Overflow" : count == capacity ? "Full" : count >= capacity / 2 ? "Half" : "Low";
        return locked ? "Locked" + level : level;
    }
}
