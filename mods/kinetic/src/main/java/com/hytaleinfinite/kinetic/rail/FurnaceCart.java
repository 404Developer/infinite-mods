package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.mixing.Burner;

/** One paid fuel item per refill. Only a committed departure from a rail centre can light the fire. */
final class FurnaceCart {
    private FurnaceCart() {}

    private static boolean fuel(ItemStack stack) {
        if (ItemStack.isEmpty(stack) || !stack.isValid() || stack.getItem() == null || Containers.holdsItems(stack)) return false;
        double quality = Burner.quality(stack);
        return Double.isFinite(quality) && quality > 0;
    }

    private static void light(Wagon engine, ItemStack stack) {
        // Native charcoal has quality six. Match its hand-loaded range.
        double energy = Burner.quality(stack) * Wagon.charge() / 6;
        engine.fuel = Math.clamp(Math.round(energy), 1, Wagon.MAX_CHARGE);
    }

    static void stoke(Train train) {
        Wagon engine = null;
        boolean service = train.head().wagon().schedule != null;
        for (var car : train.cars()) {
            var wagon = car.wagon();
            if (wagon.spacer) continue;
            if (!CartWorks.cart(wagon)) service = true;
            if (!CartWorks.FURNACE.equals(wagon.frame.getItemId())) continue;
            if (engine == null) engine = wagon;
            if (!fuel(wagon.cargo)) continue;
            light(wagon, wagon.cargo);
            int left = wagon.cargo.getQuantity() - 1;
            wagon.cargo = left > 0 ? wagon.cargo.withQuantity(left) : null;
            return;
        }
        // A free cart remains a carrier for its own supplies. A scheduled train or one
        // with a wagon or bogie may draw from its holds without a dedicated firebox.
        boolean dedicated = engine != null;
        if (engine == null) {
            if (!service || !KineticSettings.current().railStorageFuel()) return;
            engine = train.head().wagon();
        }
        // Shared workshop holds also contain harvested wood and finished orders. Only a
        // fitted firebox opts the train into burning those broader fuel categories.
        ItemStack charcoal = dedicated ? null : new ItemStack("Ingredient_Charcoal");
        for (var car : train.cars()) {
            if (car.wagon().spacer) continue;
            for (var hold : car.wagon().holds()) {
                var port = hold.port(null);
                if (port == null || !port.canExtract()) continue;
                var paid = port.extract(1, item -> fuel(item)
                    && (charcoal == null || charcoal.isStackableWith(item)), false);
                if (ItemStack.isEmpty(paid)) continue;
                light(engine, paid);
                return;
            }
        }
    }
}
