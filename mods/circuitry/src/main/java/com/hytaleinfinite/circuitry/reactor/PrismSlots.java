package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.inventory.container.filter.FilterActionType;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/** Filters belong to the real slots, so menus and every automatic loader agree. */
final class PrismSlots {
    private PrismSlots() {}

    static SimpleItemContainer slot(Predicate<ItemStack> accepts) {
        var slot = new SimpleItemContainer((short) 1);
        slot.setSlotFilter(FilterActionType.ADD, (short) 0, (action, inventory, index, stack) -> accepts.test(stack));
        return slot;
    }

    static boolean matches(@Nullable ItemStack stack, String id) {
        return !ItemStack.isEmpty(stack) && id.equals(stack.getItemId());
    }

    static boolean take(SimpleItemContainer slot, int count) {
        return slot.removeItemStackFromSlot((short) 0, count).succeeded();
    }

    /** Reserve a whole output batch before spending a spark or advancing the press. */
    static boolean fits(SimpleItemContainer slot, ItemStack batch) {
        var previous = slot.getItemStack((short) 0);
        int limit = batch.getItem().getMaxStack();
        return ItemStack.isEmpty(previous) ? batch.getQuantity() <= limit
            : batch.isStackableWith(previous) && batch.getQuantity() <= limit - previous.getQuantity();
    }

    static ItemPort port(@Nullable Direction face, SimpleItemContainer first, SimpleItemContainer second,
                         SimpleItemContainer output) {
        return new ContainerPort(face == Direction.DOWN ? List.of() : List.of(first, second),
            face == null || face == Direction.DOWN ? List.of(output) : List.of());
    }

    static List<ItemStack> contents(SimpleItemContainer first, SimpleItemContainer second, SimpleItemContainer output) {
        var items = Containers.stacks(first);
        items.addAll(Containers.stacks(second));
        items.addAll(Containers.stacks(output));
        return items;
    }
}
