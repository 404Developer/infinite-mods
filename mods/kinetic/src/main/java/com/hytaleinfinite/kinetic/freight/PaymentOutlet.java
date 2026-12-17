package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Only the underside of an opted-in table can expose the payment drawer. */
record PaymentOutlet(World world, int x, int y, int z, StockMarket table) implements ItemPort {
    @Nullable
    static ItemPort find(World world, int x, int y, int z, @Nullable Direction side) {
        if (side != Direction.DOWN) return null;
        var table = StockMarket.at(world, x, y, z);
        return table == null || !table.outlet() ? null : new PaymentOutlet(world, x, y, z, table);
    }

    @Override public boolean canInsert() { return false; }
    @Override public int insert(@Nonnull ItemStack stack, boolean simulate) { return 0; }

    @Override public boolean canExtract() {
        return table.outlet() && StockMarket.at(world, x, y, z) == table;
    }

    @Override @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        if (max < 1 || !canExtract()) return null;
        for (int i = 0; i < table.cargo.size(); i++) {
            ItemStack held = table.cargo.get(i);
            if (!filter.test(held)) continue;
            int amount = Math.min(max, held.getQuantity());
            if (!simulate) {
                if (amount == held.getQuantity()) table.cargo.remove(i);
                else table.cargo.set(i, held.withQuantity(held.getQuantity() - amount));
                FreightSystem.changed(world, BlockPos.pack(x, y, z));
            }
            return held.withQuantity(amount);
        }
        return null;
    }
}
