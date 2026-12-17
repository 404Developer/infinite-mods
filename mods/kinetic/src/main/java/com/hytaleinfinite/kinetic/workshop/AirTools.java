package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import java.util.function.Predicate;

/** Reserve one use before touching the world. Refund a rejected action only to the unchanged paying slot. */
final class AirTools {
    static final int GRIP = 9;

    private AirTools() {}

    static boolean run(WorkshopUse.Hand hand, int tenths, Predicate<WorkshopUse.Hand> action) {
        var ref = WorkshopKit.live(hand.world(), hand.player());
        if (ref == null || !hand.holding()) return false;
        if (hand.creative()) return action.test(hand);
        var tool = hand.item();
        if (tool.getMaxDurability() > 0 && tool.isBroken()) return hand.fail("repair");
        var armor = ref.getStore().getComponent(ref, InventoryComponent.Armor.getComponentType());
        var worn = armor == null ? null : armor.getInventory();
        var tank = worn == null || worn.getCapacity() <= Backtank.CHEST ? null : worn.getItemStack(Backtank.CHEST);
        var spent = Backtank.spend(tank, tenths);
        var items = spent == null ? hand.bar() : worn;
        short slot = spent == null ? hand.slot() : Backtank.CHEST;
        var before = spent == null ? tool : tank;
        boolean air = spent != null;
        if (!air) {
            double max = tool.getItem().getMaxDurability();
            if (max <= 0) return false;
            // A grip made before the wear meter was added starts with a full spring.
            if (tool.getMaxDurability() <= 0) tool = tool.withMaxDurability(max).withDurability(max);
            spent = tool.withDurability(Math.max(0, tool.getDurability() - 1));
        }
        if (!WorkshopKit.replace(items, slot, before, spent)) return false;
        boolean accepted = false;
        try {
            var paid = air ? hand : new WorkshopUse.Hand(hand.world(), hand.player(), hand.bar(), hand.slot(),
                spent, false, hand.crouch(), hand.context());
            accepted = action.test(paid);
            return accepted;
        } finally {
            if (!accepted) WorkshopKit.replace(items, slot, spent, before);
            if (!air) hand.sync();
        }
    }
}
