package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A shop can expose its underside, a wall-mounted register its outward face. Both are opt-in. */
record PaymentOutlet(World world, int x, int y, int z, List<ItemStack> drawer, BooleanSupplier open) implements ItemPort {
    @Nullable
    static ItemPort find(World world, int x, int y, int z, @Nullable Direction side) {
        if (side == null) return null;
        if (side == Direction.DOWN) {
            var table = StockMarket.at(world, x, y, z);
            if (table != null && table.outlet()) return new PaymentOutlet(world, x, y, z, table.cargo,
                () -> table.outlet() && StockMarket.at(world, x, y, z) == table);
        }
        var link = Freight.at(world, x, y, z);
        if (link == null || !link.outlet() || !outside(world, x, y, z, side)) return null;
        return new PaymentOutlet(world, x, y, z, link.cargo, () -> link.outlet() && !link.reserving
            && Freight.at(world, x, y, z) == link && outside(world, x, y, z, side));
    }

    private static boolean outside(World world, int x, int y, int z, Direction side) {
        return Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 1, 0)) == side;
    }

    @Override public boolean canInsert() { return false; }
    @Override public int insert(@Nonnull ItemStack stack, boolean simulate) { return 0; }

    @Override public boolean canExtract() {
        return open.getAsBoolean();
    }

    @Override @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        if (max < 1 || !canExtract()) return null;
        for (int i = 0; i < drawer.size(); i++) {
            ItemStack held = drawer.get(i);
            if (!filter.test(held)) continue;
            int amount = Math.min(max, held.getQuantity());
            if (!simulate) {
                if (amount == held.getQuantity()) drawer.remove(i);
                else drawer.set(i, held.withQuantity(held.getQuantity() - amount));
                FreightSystem.changed(world, BlockPos.pack(x, y, z));
            }
            return held.withQuantity(amount);
        }
        return null;
    }
}
