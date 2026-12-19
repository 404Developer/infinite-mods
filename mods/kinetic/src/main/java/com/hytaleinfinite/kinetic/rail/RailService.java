package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.conveyor.ChainNode;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.logistics.SupplyCrate;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Each successful transfer has only one source and one destination, including partial deliveries. */
final class RailService {
    private RailService() {}

    static boolean freight(ItemStack stack) {
        return !ItemStack.isEmpty(stack) && stack.isValid() && stack.getItem() != null
            && stack.getQuantity() > 0 && stack.getQuantity() <= stack.getItem().getMaxStack();
    }

    /** Service every paid frame at the lead platform, returning the number carrying freight afterwards. */
    static int transfer(Train train, boolean unload) {
        int laden = 0;
        List<ItemPort> ports = null;
        for (var car : train.cars()) {
            Wagon wagon = car.wagon();
            if (wagon.spacer) continue;
            if (unload == (wagon.cargo != null)) {
                if (ports == null) ports = platform(train.world(), train.head().pos());
                exchange(train.world(), ports, unload, car);
            }
            if (wagon.cargo != null) laden++;
        }
        return laden;
    }

    /** Resolve the live ports once per visit or retry. Never keep a reference across world ticks. */
    private static List<ItemPort> platform(World world, long stop) {
        var ports = new ArrayList<ItemPort>(3);
        var seen = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (long point : RailPost.platforms(world, stop)) {
            Direction side = TrackPath.at(world, point).right();
            if (side == null || side.dy != 0) continue;
            for (Direction face : new Direction[]{side, side.opposite(), Direction.DOWN}) {
                if (!seen.add(offset(point, face))) continue;
                ItemPort port = adjacent(world, point, face);
                if (port != null) ports.add(port);
            }
        }
        return ports;
    }

    private static void exchange(World world, List<ItemPort> ports, boolean unload, Train.Car car) {
        Wagon w = car.wagon();
        for (ItemPort port : ports) {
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
                ItemStack removed = port.outputsOnly().extract(Wagon.LIMIT, RailService::freight, false);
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
        // The mail exchange handles both trays. A normal load task must never take the inbox away.
        var counter = Freight.at(world, x(base), y(base), z(base));
        if (counter != null && counter.kind() == Freight.POSTBOX) return null;
        var tray = ChainNode.at(world, x(base), y(base), z(base));
        if (tray != null && tray.atTrain()) return null;
        return ItemLookup.find(world, x(next), y(next), z(next), face.opposite());
    }
}
