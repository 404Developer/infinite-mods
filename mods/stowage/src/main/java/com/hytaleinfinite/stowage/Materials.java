package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.stowage.ReturnTrip.Slot;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Costs for a local action. Spend plain materials only, then validate the endpoint again.
 * If a change listener interferes, give back precisely the stacks already taken. */
final class Materials {
    private Materials() {}

    private record Share(Slot slot, ItemStack item, int count) {
        boolean pay() {
            return slot.get() == item && slot.container()
                .removeItemStackFromSlot(slot.index(), item, count, true, true).succeeded();
        }
    }

    static boolean spend(Carry carry, Map<String, Integer> costs, BooleanSupplier commit) {
        if (carry == null) return false;
        var shares = new ArrayList<Share>();
        for (var cost : costs.entrySet()) {
            int left = cost.getValue();
            if (left <= 0) return false;
            var sample = new ItemStack(cost.getKey());
            for (var source : List.of(carry.pockets(), carry.bar())) {
                for (short i = 0; i < source.getCapacity() && left > 0; i++) {
                    var here = source.getItemStack(i);
                    if (!Cargo.same(sample, here)) continue;
                    int count = Math.min(left, here.getQuantity());
                    shares.add(new Share(new Slot(source, i), here, count));
                    left -= count;
                }
            }
            if (left != 0) return false;
        }
        int paid = 0;
        boolean complete = false;
        try {
            for (var share : shares) {
                if (!share.pay()) return false;
                paid++;
            }
            complete = commit.getAsBoolean();
            return complete;
        } finally {
            if (!complete) {
                for (int i = 0; i < paid; i++) {
                    var share = shares.get(i);
                    carry.recover(share.item.withQuantity(share.count));
                }
            }
        }
    }
}
