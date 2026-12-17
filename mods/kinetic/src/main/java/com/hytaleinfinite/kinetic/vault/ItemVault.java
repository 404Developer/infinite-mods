package com.hytaleinfinite.kinetic.vault;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * One section always owns its own twenty slots. A joined vault is a view over those slots.
 * Splitting or loading a structure never needs to move any items.
 */
public final class ItemVault implements Component<ChunkStore>, ItemPorts, ItemPort {
    public static final String BLOCK = "Kinetic_Item_Vault";
    public static final short SLOTS = 20;
    static ComponentType<ChunkStore, ItemVault> type;
    public static final BuilderCodec<ItemVault> CODEC = BuilderCodec.builder(ItemVault.class, ItemVault::new)
        .append(new KeyedCodec<>("Items", SimpleItemContainer.CODEC), (v, items) -> Containers.copy(items, v.items), v -> v.items)
        .documentation("Only the slots physically stored in this vault section.").add()
        .append(new KeyedCodec<>("Across", Codec.BOOLEAN), (v, b) -> v.across = b, v -> v.across)
        .documentation("The wrench turned this section a quarter turn.").add()
        .build();

    private final SimpleItemContainer items = new SimpleItemContainer(SLOTS);

    public ItemVault() {
        // A moving workshop can write directly into a section without going through the group port.
        items.registerChangeEvent(event -> changed());
    }

    @Nullable SimpleItemContainer localSlots() {
        return removed ? null : items;
    }

    private final ContainerPort local = ContainerPort.of(items);
    boolean across;

    // Live links are valid only while the block exists. Even cached ports consult these on each transfer.
    boolean removed;
    long pos;
    BlockModule.BlockStateInfo info;
    Direction front = Direction.SOUTH;
    VaultGroup group;
    int index;

    @Nullable
    public static ItemVault at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public int width() { return group == null ? 1 : group.width; }
    public int length() { return group == null ? 1 : group.length; }
    public int capacity() { return removed ? 0 : group == null ? SLOTS : group.sections.size() * SLOTS; }
    public Direction axis() { return front.axis() == 0 ? Direction.EAST : Direction.SOUTH; }

    public long[] layer(Direction side) {
        if (group == null || width() < 2 || side.axis() != axis().axis()
                || length() >= width() * 3 || index != (side.sign() > 0 ? length() - 1 : 0)) return new long[0];
        return group.sections.stream().filter(c -> c.index == index).mapToLong(c -> c.pos).toArray();
    }

    /** Only this section drops when broken. */
    @Nonnull
    public List<ItemStack> contents() {
        return Containers.stacks(items);
    }

    public SignalReadings.Reading reading() {
        return group == null ? SignalReadings.inventory(items) : group.reading();
    }

    double filled() {
        return SignalReadings.filledSlots(items, SLOTS);
    }

    void changed() {
        if (info != null) {
            info.markNeedsSaving();
        }
        if (group != null) {
            group.changed();
        }
    }

    @Override @Nonnull public ItemPort port(@Nullable Direction side) { return this; }
    @Override public boolean canInsert() { return !removed; }
    @Override public boolean canExtract() { return !removed; }

    @Override
    public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
        if (removed) return false;
        if (group == null) return local.canInsertAll(stacks);
        if (stacks.size() <= 1) return ItemPort.super.canInsertAll(stacks);
        // Copy only the sections a trial actually reaches, in the same order as insert.
        var trials = new java.util.ArrayList<ItemVault>();
        for (var stack : stacks) {
            if (ItemStack.isEmpty(stack)) return false;
            int left = stack.getQuantity(), index = 0;
            for (ItemVault section : group.sections) {
                if (section.removed) return false;
                if (index == trials.size()) trials.add(section.clone());
                left -= trials.get(index++).put(stack.withQuantity(left), false);
                if (left == 0) break;
            }
            if (left > 0) return false;
        }
        return true;
    }

    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        if (removed || ItemStack.isEmpty(stack)) {
            return 0;
        }
        if (group == null) {
            return put(stack, simulate);
        }
        int done = 0;
        for (ItemVault section : group.sections) {
            int left = stack.getQuantity() - done;
            if (left == 0) {
                break;
            }
            done += section.put(done == 0 ? stack : stack.withQuantity(left), simulate);
        }
        return done;
    }

    private int put(ItemStack stack, boolean simulate) {
        return local.insert(stack, simulate);
    }

    @Override
    @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        if (removed || max <= 0) {
            return null;
        }
        if (group == null) {
            return pull(max, filter, simulate);
        }
        for (ItemVault section : group.sections) {
            ItemStack taken = section.pull(max, filter, simulate);
            if (taken != null) {
                return taken;
            }
        }
        return null;
    }

    @Nullable
    private ItemStack pull(int max, Predicate<ItemStack> filter, boolean simulate) {
        return local.extract(max, filter, simulate);
    }

    @Override
    public ItemVault clone() {
        ItemVault copy = new ItemVault();
        Containers.copy(items, copy.items);
        copy.across = across;
        return copy;
    }
}
