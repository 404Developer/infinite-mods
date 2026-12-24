package com.hytaleinfinite.circuitry.forge;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.InputMode;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Apply the current routing to a complete candidate charge before committing any tray or recipe change. */
record ForgePort(AtomicForge forge, @Nullable Direction side, ItemPort products) implements ItemPort {
    @Override public boolean canInsert() { return forge.inputMode().canInsert(side); }
    @Override public boolean canExtract() { return forge.inputMode().canExtract(side); }

    @Override @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        return canExtract() ? products.extract(max, item -> filter.test(item) && canExtract(), simulate) : null;
    }

    @Override
    public boolean canInsertAll(@Nonnull List<ItemStack> stacks) {
        if (stacks.size() <= 1) return ItemPort.super.canInsertAll(stacks);
        if (!canInsert()) return false;
        var trial = forge.clone().port(side);
        for (var stack : stacks) {
            if (ItemStack.isEmpty(stack) || trial.insert(stack, false) != stack.getQuantity()) return false;
        }
        return true;
    }

    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        if (!canInsert() || ItemStack.isEmpty(stack)) return 0;
        // A delivery to the wrong tray must not switch an otherwise compatible selection.
        int tray = forge.inputMode().target(side, 3);
        if (tray >= 0 && !forge.takes(tray, stack)) return 0;
        // Distinct charges can share two materials. In Auto, prefer a recipe that can
        // actually start over an earlier partial match. Never reroute a paid charge.
        Offer best = offer(forge.selected(), stack);
        if (forge.busy() || best != null && (forge.picked() || forge.inputMode() != InputMode.AUTO || best.plan.complete())) {
            return settle(best, simulate);
        }
        for (int index = 0; index < ForgeRecipe.ALL.size(); index++) {
            if (index == forge.selected()) continue;
            var next = offer(index, stack);
            if (next == null) continue;
            if (forge.inputMode() != InputMode.AUTO || next.plan.complete()) return settle(next, simulate);
            if (best == null) best = next;
        }
        return settle(best, simulate);
    }

    private record Offer(int index, Charge plan, int count) {}

    private int settle(@Nullable Offer offer, boolean simulate) {
        if (offer == null) return 0;
        if (!simulate) offer.plan.apply(forge, offer.index);
        return offer.count;
    }

    @Nullable private Offer offer(int index, ItemStack stack) {
        ForgeRecipe recipe = ForgeRecipe.ALL.get(index);
        if (slot(recipe, stack) < 0) return null;
        var plan = fit(forge, recipe);
        if (plan == null) return null;
        int count = plan.add(stack, forge.inputMode(), side);
        return count == 0 ? null : new Offer(index, plan, count);
    }

    static boolean acceptsUnordered(AtomicForge forge, ItemStack stack) {
        for (var recipe : ForgeRecipe.ALL) {
            if (slot(recipe, stack) < 0) continue;
            var plan = fit(forge, recipe);
            if (plan != null && plan.add(stack, InputMode.AUTO, null) == stack.getQuantity()) return true;
        }
        return false;
    }

    static boolean arrange(AtomicForge forge, int ordered) {
        Charge fallback = null;
        int choice = -1;
        for (int i = 0; i < ForgeRecipe.ALL.size(); i++) {
            if (i == forge.selected()) continue;
            var plan = fit(forge, ForgeRecipe.ALL.get(i));
            if (plan == null) continue;
            if (plan.complete()) {
                plan.apply(forge, i);
                return true;
            }
            if (fallback == null && ordered < 0) {
                fallback = plan;
                choice = i;
            }
        }
        if (fallback != null) {
            fallback.apply(forge, choice);
            return true;
        }
        return ordered >= 0 && ordered != forge.selected() && forge.select(ordered, false);
    }

    @Nullable private static Charge fit(AtomicForge forge, ForgeRecipe recipe) {
        var trays = forge.input();
        boolean ordered = true;
        for (short i = 0; i < 3; i++) {
            var held = trays.getItemStack(i);
            if (ItemStack.isEmpty(held) || recipe.ingredient(i).equals(held.getItemId())) continue;
            if (forge.busy() || forge.inputMode() != InputMode.AUTO || slot(recipe, held) < 0) return null;
            ordered = false;
        }
        // A first delivery of silicon can mean two wafer trays or the last tray of a dust recipe.
        // Try the complete reassignment off to the side. Retain every item and its metadata or reject it.
        var plan = new Charge(recipe, new ItemStack[3]);
        for (short i = 0; i < 3; i++) {
            var held = trays.getItemStack(i);
            if (ItemStack.isEmpty(held)) continue;
            if (ordered) plan.trays[i] = held;
            else if (plan.add(held, InputMode.AUTO, null) != held.getQuantity()) return null;
        }
        if (ordered && !forge.busy() && forge.inputMode() == InputMode.AUTO && recipe != forge.recipe()) {
            plan.pair();
        }
        return plan;
    }

    static int slot(ForgeRecipe recipe, ItemStack stack) {
        for (int i = 0; i < 3; i++) if (recipe.ingredient(i).equals(stack.getItemId())) return i;
        return -1;
    }

    private record Charge(ForgeRecipe recipe, ItemStack[] trays) {
        boolean complete() {
            for (int i = 0; i < trays.length; i++) {
                if (ItemStack.isEmpty(trays[i]) || trays[i].getQuantity() < recipe.quantity(i)) return false;
            }
            return true;
        }

        // A previously single-slot ingredient may now occupy a pair. Only split a
        // single stack. Already occupied trays may have different item metadata.
        void pair() {
            if (!recipe.ingredient(1).equals(recipe.ingredient(2))) return;
            int source = ItemStack.isEmpty(trays[1]) ? 2 : 1;
            var held = trays[source];
            if (ItemStack.isEmpty(held) || held.getQuantity() < 2 || !ItemStack.isEmpty(trays[3 - source])) return;
            int half = held.getQuantity() / 2;
            trays[source] = held.withQuantity(held.getQuantity() - half);
            trays[3 - source] = held.withQuantity(half);
        }

        void apply(AtomicForge forge, int index) {
            var input = forge.input();
            for (short i = 0; i < 3; i++) {
                if (trays[i] == input.getItemStack(i)) continue;
                if (trays[i] == null) input.removeItemStackFromSlot(i);
                else input.setItemStackForSlot(i, trays[i], false);
            }
            if (index != forge.selected()) forge.select(index, false);
            forge.delivered();
        }

        int add(ItemStack stack, InputMode mode, @Nullable Direction side) {
            int[] free = new int[trays.length];
            for (int i = 0; i < trays.length; i++) {
                if (recipe.ingredient(i).equals(stack.getItemId())) free[i] = room(i, stack);
            }
            int[] add = mode.plan(side, free, stack.getQuantity());
            int accepted = 0;
            for (int i = 0; i < trays.length; i++) {
                put(i, stack, add[i]);
                accepted += add[i];
            }
            return accepted;
        }

        private int room(int slot, ItemStack stack) {
            var held = trays[slot];
            int max = stack.getItem().getMaxStack();
            if (held == null) return Math.max(0, max);
            return stack.isStackableWith(held) ? Math.max(0, max - held.getQuantity()) : 0;
        }

        private void put(int slot, ItemStack stack, int count) {
            if (count <= 0) return;
            var held = trays[slot];
            trays[slot] = held == null ? stack.withQuantity(count) : held.withQuantity(held.getQuantity() + count);
        }
    }
}
