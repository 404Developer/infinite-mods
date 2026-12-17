package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A one-parcel gate. Rejected mail stays in the supplying inventory for another route. */
record ParcelFilter(World world, long pos, StockMarket market, @Nullable Direction side) implements ItemPort {
    @Nullable
    static ItemPort find(World world, int x, int y, int z, @Nullable Direction side) {
        StockMarket market = StockMarket.at(world, x, y, z);
        return market == null || market.kind() != StockMarket.FILTER ? null
            : new ParcelFilter(world, BlockPos.pack(x, y, z), market, side);
    }

    private boolean live() {
        return market.enabled() && !market.paused() && StockMarket.at(world, x(pos), y(pos), z(pos)) == market;
    }

    @Override public boolean canInsert() {
        return live() && (side == null || side == FreightSystem.front(world, pos).opposite());
    }

    @Override public boolean canExtract() {
        return live() && (side == null || side == FreightSystem.front(world, pos));
    }

    private boolean accepts(ItemStack box) {
        return Parcel.box(box) && Parcel.matches(market.destination(), Parcel.destination(box)) == (market.mode == 0)
            && !Parcel.contents(box).isEmpty();
    }

    @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
        if (!canInsert() || !market.cargo.isEmpty() || !accepts(stack)) return 0;
        if (!simulate) receive(stack);
        return 1;
    }

    private void receive(ItemStack box) {
        market.cargo.add(box);
        market.start("Accepted · address " + Parcel.destination(box));
        FreightSystem.changed(world, pos);
    }

    @Override @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        if (max < 1 || !canExtract() || market.activity > 0 || market.cargo.isEmpty()) return null;
        ItemStack box = market.cargo.getFirst();
        if (!filter.test(box)) return null;
        if (!simulate) release(box);
        return box;
    }

    private void release(ItemStack box) {
        market.cargo.removeFirst();
        market.receipt = "Passed · address " + Parcel.destination(box);
        market.blocked = "";
        market.retry = 0;
        FreightSystem.changed(world, pos);
    }

    void tick() {
        market.retry = 7;
        market.blocked = "";
        if (!market.enabled()) return;
        Direction front = FreightSystem.front(world, pos);
        if (market.cargo.isEmpty()) {
            ItemPort source = FreightSystem.adjacent(world, pos, front.opposite());
            if (source != null && source.canExtract()) {
                ItemStack box = source.extract(1, this::accepts, false);
                if (!ItemStack.isEmpty(box)) receive(box);
            }
            return;
        }
        ItemStack box = market.cargo.getFirst();
        ItemPort target = FreightSystem.adjacent(world, pos, front);
        if (target != null && target.canInsert() && target.insert(box, false) == 1) release(box);
        else market.blocked = "Output blocked";
    }
}
