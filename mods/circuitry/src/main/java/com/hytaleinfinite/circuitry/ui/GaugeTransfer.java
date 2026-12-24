package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;
import javax.annotation.Nullable;

/** Resolve the active hotbar slot when the world processes a gauge click. No client-supplied amounts. */
final class GaugeTransfer {
    private GaugeTransfer() {}

    /** Filled measures pour. Partly filled reservoirs keep their normal top-up unless set to export only. */
    record Offer(ItemContainer bar, short slot, ItemStack held) {
        boolean pay(PlayerRef player, FluidPort inlet) {
            var ref = player.getReference();
            if (ref == null || !ref.isValid() || !equals(offer(player)) || !inlet.canInsert()) return false;
            var all = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
            return FluidContainers.exchange(inlet, bar, slot, held, all);
        }
    }

    @Nullable static Offer offer(PlayerRef player) {
        var ref = player.getReference();
        if (ref == null || !ref.isValid()) return null;
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (bar == null) return null;
        short slot = bar.getActiveSlot();
        var items = bar.getInventory();
        if (slot < 0 || slot >= items.getCapacity()) return null;
        var stack = items.getItemStack(slot);
        if (ItemStack.isEmpty(stack)) return null;
        var tank = TankExchange.unpack(stack);
        if (tank == null) {
            if (LiquidMeasure.drain(stack) == null) return null;
        } else {
            var contents = tank.contents();
            if (!contents.canExtract() || contents.amount() <= 0
                    || contents.canInsert() && contents.amount() < contents.capacity()) return null;
        }
        return new Offer(items, slot, stack);
    }

    static boolean collect(PlayerRef player, @Nullable FluidPort source) {
        var ref = player.getReference();
        if (source == null || ref == null || !ref.isValid() || source.amount() == 0) return false;
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (bar == null) return false;
        short slot = bar.getActiveSlot();
        var items = bar.getInventory();
        if (slot < 0 || slot >= items.getCapacity()) return false;
        var all = InventoryComponent.getCombined(store, ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        return FluidContainers.collect(source, items, slot, items.getItemStack(slot), all);
    }
}
