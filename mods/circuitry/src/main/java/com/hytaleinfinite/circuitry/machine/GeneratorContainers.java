package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;
import java.util.function.Predicate;

/** One measured pour per generator step, with space reserved for the exact returned item. */
final class GeneratorContainers {
    private GeneratorContainers() {}

    static boolean shell(ItemStack stack) {
        return LiquidMeasure.empty(stack) || TankExchange.reservoir(stack);
    }

    static boolean unload(FluidStore tank, SimpleItemContainer fuel, int slots,
                          SimpleItemContainer returns, Predicate<ItemStack> accepts) {
        int room = tank.capacity() - tank.amount();
        if (room <= 0) return false;
        for (short slot = 0; slot < slots; slot++) {
            var held = fuel.getItemStack(slot);
            if (ItemStack.isEmpty(held) || !accepts.test(held)) continue;
            var dose = TankExchange.drain(held, Math.min(room, FluidContainers.VOLUME));
            if (dose == null || tank.insert(dose.liquid(), dose.amount(), true) != dose.amount()) continue;
            var result = dose.result();
            boolean reservoir = TankExchange.reservoir(held);
            if (reservoir && !returns.isEmpty() || !returns.canAddItemStack(result, false, true)) continue;
            // Keep pouring next tick until empty or the receiver is full. A stack of
            // packed tanks must never overwrite all of its other members with one partial tank.
            boolean again = reservoir && held.getQuantity() == 1 && dose.amount() < room
                && !TankExchange.supply(result).isEmpty();
            var previous = returns.getItemStack((short) 0);
            if (!held.equals(fuel.getItemStack(slot))) return false;
            if (again) {
                if (!fuel.replaceItemStackInSlot(slot, held, result).succeeded()) return false;
            } else {
                if (!fuel.removeItemStackFromSlot(slot, 1).succeeded()) return false;
                var added = returns.addItemStack(result, false, false, true);
                if (!added.succeeded() || !ItemStack.isEmpty(added.getRemainder())) {
                    returns.setItemStackForSlot((short) 0, previous, false);
                    fuel.setItemStackForSlot(slot, held, false);
                    return false;
                }
            }
            int moved = tank.insert(dose.liquid(), dose.amount(), false);
            if (moved == dose.amount()) return true;
            if (moved > 0) tank.extract(dose.liquid(), moved, false);
            returns.setItemStackForSlot((short) 0, previous, false);
            fuel.setItemStackForSlot(slot, held, false);
            return false;
        }
        return false;
    }
}
