package com.hytaleinfinite.circuitry.energy;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Service holds unfinished tools and crystals for targeted pulls. Buffer exposes the entire slot. */
record ChargingSocket(SimpleItemContainer items, BooleanSupplier active, boolean finished, boolean buffer) implements ItemPort {
    ChargingSocket(SimpleItemContainer items, BooleanSupplier active, boolean finished) {
        this(items, active, finished, false);
    }

    static boolean storable(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && stack.isValid() && stack.getQuantity() > 0
            && stack.getQuantity() <= stack.getItem().getMaxStack();
    }

    static boolean accepts(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (Battery.CRYSTAL.equals(stack.getItemId()) || Equipment.of(stack) != null);
    }

    static long charge(SimpleItemContainer items, long available) {
        var item = items.getItemStack((short) 0);
        var kind = Equipment.of(item);
        if (kind == null || item.getQuantity() != 1) return 0;
        long before = Equipment.energy(item);
        long add = Math.min(Math.min(kind.rate(), kind.capacity() - before), available);
        return add > 0 && Equipment.replace(items, (short) 0, item, Equipment.charged(item, before + add)) ? add : 0;
    }

    @Override @Nonnull public ItemPort outputsOnly() {
        return finished ? this : new ChargingSocket(items, active, true, buffer);
    }

    @Override public boolean canInsert() { return !finished && active.getAsBoolean(); }
    @Override public boolean canExtract() { return active.getAsBoolean(); }

    @Override public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
        return buffer ? canInsert() && !stacks.isEmpty() && stacks.stream().allMatch(ChargingSocket::storable)
            && ContainerPort.of(items).canInsertAll(stacks) : ItemPort.super.canInsertAll(stacks);
    }

    @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
        if (!canInsert() || ItemStack.isEmpty(stack)) return 0;
        if (buffer) return storable(stack) ? ContainerPort.of(items).insert(stack, simulate) : 0;
        if (!items.isEmpty()) return 0;
        var single = stack.withQuantity(1);
        return accepts(single) ? ContainerPort.of(items).insert(single, simulate) : 0;
    }

    @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        if (!canExtract()) return null;
        if (finished && !buffer) {
            var item = items.getItemStack((short) 0);
            var equipment = Equipment.of(item);
            if (equipment == null || Equipment.energy(item) < equipment.capacity()) return null;
        }
        return ContainerPort.of(items).extract(max, item -> filter.test(item) && canExtract(), simulate);
    }
}
