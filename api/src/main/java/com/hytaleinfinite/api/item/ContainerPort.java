package com.hytaleinfinite.api.item;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A port onto the game's item containers. Items go into the first of {@code into} that takes them,
 * and come out of {@code outOf}; the same container can be both. What each slot takes is up to the
 * container's own filters.
 */
public record ContainerPort(List<ItemContainer> into, List<ItemContainer> outOf) implements ItemPort {
    /** A port that puts items into a container and takes them out of it, as a chest's does. */
    @Nonnull
    public static ContainerPort of(@Nonnull ItemContainer container) {
        return new ContainerPort(List.of(container), List.of(container));
    }

    @Override
    public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
        if (stacks.size() <= 1) return ItemPort.super.canInsertAll(stacks);
        // A native item inventory cannot be cloned. Never simulate a batch on its live owner.
        if (into.stream().anyMatch(c -> contains(c, ItemStackItemContainer.class))) return false;
        var copies = new java.util.IdentityHashMap<ItemContainer, ItemContainer>();
        var trial = new ContainerPort(into.stream().map(c -> copies.computeIfAbsent(c, ItemContainer::clone)).toList(),
            List.of());
        for (var stack : stacks) {
            if (ItemStack.isEmpty(stack) || trial.insert(stack, false) != stack.getQuantity()) return false;
        }
        return true;
    }

    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        if (ItemStack.isEmpty(stack)) {
            return 0;
        }
        int wanted = stack.getQuantity();
        int done = 0;
        for (ItemContainer container : into) {
            ItemStack rest = done == 0 ? stack : stack.withQuantity(wanted - done);
            done += insert(container, rest, simulate);
            if (done >= wanted) {
                break;
            }
        }
        return done;
    }

    private static boolean contains(ItemContainer container, Class<?> kind) {
        if (kind.isInstance(container)) return true;
        if (container instanceof CombinedItemContainer group) {
            for (int i = 0; i < group.getContainersSize(); i++) {
                if (contains(group.getContainer(i), kind)) return true;
            }
        }
        return false;
    }

    private static int insert(ItemContainer container, ItemStack stack, boolean simulate) {
        // Check the tray at each level, including an intake next to a native item pocket.
        if (container instanceof Containers.Intake limited) {
            int room = limited.roomFor(stack);
            if (room <= 0) return 0;
            if (room < stack.getQuantity()) stack = stack.withQuantity(room);
        }
        if (container instanceof ItemStackItemContainer && Containers.holdsItems(stack)) return 0;
        if (container instanceof CombinedItemContainer group && (contains(group, Containers.Intake.class)
                || contains(group, ItemStackItemContainer.class) && Containers.holdsItems(stack))) {
            // Keep ordinary slots usable without bypassing a neighbouring machine or pocket.
            int done = 0;
            for (int i = 0; i < group.getContainersSize() && done < stack.getQuantity(); i++) {
                done += insert(group.getContainer(i), stack.withQuantity(stack.getQuantity() - done), simulate);
            }
            return done;
        }
        return simulate ? room(container, stack) : add(container, stack);
    }

    @Override
    @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        if (max <= 0) {
            return null;
        }
        for (ItemContainer container : outOf) {
            for (short slot = 0; slot < container.getCapacity(); slot++) {
                ItemStack held = container.getItemStack(slot);
                if (ItemStack.isEmpty(held) || !filter.test(held) || !held.equals(container.getItemStack(slot))) {
                    continue;
                }
                int amount = Math.min(max, held.getQuantity());
                if (simulate) {
                    return held.withQuantity(amount);
                }
                if (!container.removeItemStackFromSlot(slot, amount).succeeded()) continue;
                ItemStack left = container.getItemStack(slot);
                int taken = held.getQuantity() - (ItemStack.isEmpty(left) ? 0 : left.getQuantity());
                if (taken > 0) {
                    return held.withQuantity(taken);
                }
            }
        }
        return null;
    }

    @Override
    public boolean canInsert() {
        return !into.isEmpty();
    }

    @Override
    public boolean canExtract() {
        return !outOf.isEmpty();
    }

    /** Adds what fits of a stack to a container and returns how many that was. */
    private static int add(ItemContainer container, ItemStack stack) {
        ItemStackTransaction added = container.addItemStack(stack, false, false, true);
        if (!added.succeeded()) {
            return 0;
        }
        ItemStack left = added.getRemainder();
        return stack.getQuantity() - (ItemStack.isEmpty(left) ? 0 : left.getQuantity());
    }

    /** How many of a stack would fit in a container. */
    private static int room(ItemContainer container, ItemStack stack) {
        if (container.canAddItemStack(stack, false, true)) {
            return stack.getQuantity();
        }
        // The most that fits whole: at least `fits`, and fewer than `over`.
        int fits = 0;
        int over = stack.getQuantity();
        while (over - fits > 1) {
            int middle = (fits + over) / 2;
            if (container.canAddItemStack(stack.withQuantity(middle), false, true)) {
                fits = middle;
            } else {
                over = middle;
            }
        }
        return fits;
    }
}
