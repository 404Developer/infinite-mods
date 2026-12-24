package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A pipe can hold a port across clicks. Always consult the controller's current setting. */
record WorkshopPort(PoweredMachine machine, @Nullable Direction side, ItemPort products) implements ItemPort {
    @Override public boolean canInsert() { return machine.inputMode().canInsert(side); }
    @Override public boolean canExtract() { return machine.inputMode().canExtract(side); }

    @Override @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        return canExtract() ? products.extract(max, item -> filter.test(item) && canExtract(), simulate) : null;
    }

    @Override
    public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
        if (stacks.size() <= 1) return ItemPort.super.canInsertAll(stacks);
        if (!canInsert()) return false;
        var trial = ((PoweredMachine) machine.clone()).port(side);
        for (var stack : stacks) {
            if (ItemStack.isEmpty(stack) || trial.insert(stack, false) != stack.getQuantity()) return false;
        }
        return true;
    }

    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        if (!canInsert() || ItemStack.isEmpty(stack) || !machine.takes(stack)) return 0;
        var input = machine.input();
        int[] free = new int[machine.inputSlots()];
        int max = stack.getItem().getMaxStack();
        for (short i = 0; i < free.length; i++) {
            var held = input.getItemStack(i);
            if (ItemStack.isEmpty(held)) free[i] = max;
            else if (stack.isStackableWith(held)) free[i] = Math.max(0, max - held.getQuantity());
        }
        int[] plan = machine.inputMode().plan(side, free, stack.getQuantity());
        int done = 0;
        for (short i = 0; i < plan.length; i++) {
            if (plan[i] <= 0) continue;
            if (simulate) {
                done += plan[i];
                continue;
            }
            var add = input.addItemStackToSlot(i, stack.withQuantity(plan[i]), false, true);
            if (add.succeeded()) {
                var left = add.getRemainder();
                done += plan[i] - (ItemStack.isEmpty(left) ? 0 : left.getQuantity());
            }
        }
        return done;
    }
}
