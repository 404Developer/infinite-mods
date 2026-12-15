package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.logistics.SupplyCrate;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Each successful transfer has only one source and one destination, including partial deliveries. */
final class RailService {
    private RailService() {}

    static boolean freight(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && stack.isValid() && stack.getItem() != null
            && stack.getQuantity() > 0 && stack.getQuantity() <= stack.getItem().getMaxStack();
    }

    static void transfer(World world, long stop, boolean unload, Train.Car car) {
        Wagon w = car.wagon();
        if (unload != (w.cargo != null)) return;
        Direction side = TrackPath.at(world, stop).right();
        for (Direction face : new Direction[]{side, side.opposite(), Direction.DOWN}) {
            ItemPort port = adjacent(world, stop, face);
            if (port == null) continue;
            if (unload && port.canInsert()) {
                ItemStack offered = w.cargo;
                int accepted = port.insert(offered, false);
                if (accepted > 0) {
                    int left = offered.getQuantity() - accepted;
                    w.cargo = left > 0 ? offered.withQuantity(left) : null;
                    car.save(world);
                    if (w.cargo == null) return;
                }
            } else if (!unload && port.canExtract()) {
                ItemStack removed = port.extract(Wagon.LIMIT, RailService::freight, false);
                if (!ItemStack.isEmpty(removed)) {
                    w.cargo = removed;
                    car.save(world);
                    return;
                }
            }
        }
    }

    @Nullable
    private static ItemPort adjacent(World world, long stop, Direction face) {
        long next = offset(stop, face);
        if (!Railways.loaded(world, next)) return null;
        long base = Blocks.base(world, x(next), y(next), z(next));
        if (base == stop || !Railways.loaded(world, base)
            || SupplyCrate.at(world, x(base), y(base), z(base)) != null) return null;
        return ItemLookup.find(world, x(next), y(next), z(next), face.opposite());
    }
}
