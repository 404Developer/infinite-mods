package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Containers;

/** One paid fuel item per refill. Only a committed departure from a rail centre can light the fire. */
final class FurnaceCart {
    private FurnaceCart() {}

    private static boolean fuel(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || !stack.isValid() || stack.getItem() == null || Containers.holdsItems(stack)) return false;
        double quality = com.hytaleinfinite.kinetic.mixing.Burner.quality(stack);
        return Double.isFinite(quality) && quality > 0;
    }

    private static void light(Wagon engine, ItemStack stack) {
        // Native charcoal has quality six. Match its hand-loaded range of 512 rail cells.
        double energy = stack.getItem().getFuelQuality() * Wagon.CHARGE / 6;
        engine.fuel = Math.clamp(Math.round(energy), 1, Wagon.MAX_CHARGE);
    }

    static void stoke(Train train) {
        Wagon engine = null;
        for (var car : train.cars()) {
            var wagon = car.wagon();
            if (wagon.spacer || !CartWorks.FURNACE.equals(wagon.frame.getItemId())) continue;
            if (engine == null) engine = wagon;
            if (!fuel(wagon.cargo)) continue;
            light(wagon, wagon.cargo);
            int left = wagon.cargo.getQuantity() - 1;
            wagon.cargo = left > 0 ? wagon.cargo.withQuantity(left) : null;
            return;
        }
        if (engine == null) return;
        for (var car : train.cars()) {
            if (car.wagon().spacer) continue;
            for (var hold : car.wagon().holds()) {
                var port = hold.port(null);
                if (port == null || !port.canExtract()) continue;
                var paid = port.extract(1, FurnaceCart::fuel, false);
                if (ItemStack.isEmpty(paid)) continue;
                light(engine, paid);
                return;
            }
        }
    }
}
