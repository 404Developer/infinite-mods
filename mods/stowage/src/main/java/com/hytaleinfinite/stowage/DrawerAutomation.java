package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.function.Predicate;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.stowage.DrawerUtility.Type.*;

/** Bounded work on loaded neighbours only. UI pulses use the same machine permissions as ticks. */
final class DrawerAutomation {
    private DrawerAutomation() {}

    static void tick(World world, long pos, Cabinet store, Cistern tank) {
        var tool = (store != null ? store.fittings() : tank.fittings()).tool();
        if (tool != null && tool.due(world.getTick())) pulse(world, pos, store, tank, tool);
    }

    private static boolean contact(World world, long pos, Direction side) {
        long next = offset(pos, side);
        return y(next) == y(pos) + side.dy && Wall.permitted(world, pos, side, null)
            && Wall.permitted(world, next, side.opposite(), null);
    }

    /** A natural source or a full bucket held in an accessible adjacent reservoir acts as a catalyst. */
    private static boolean source(World world, long pos, Direction side, String liquid) {
        if (!contact(world, pos, side)) return false;
        long next = offset(pos, side);
        var fluid = Fluids.fluid(world, x(next), y(next), z(next));
        if (WorldLiquids.source(fluid) && liquid.equals(WorldLiquids.liquid(fluid))) return true;
        for (var port : FluidLookup.findAll(world, x(next), y(next), z(next), side.opposite())) {
            if (port.canExtract() && port.extract(liquid, 1000, true) == 1000) return true;
        }
        return false;
    }

    static int pulse(World world, long pos, Cabinet store, Cistern tank, DrawerUtility tool) {
        var side = tool.face();
        if (!tool.type().timed() || !contact(world, pos, side)) return 0;
        if (tank != null) return liquid(world, pos, tank, tool);
        var home = Wall.open(world, pos, side, null);
        boolean push = tool.type() == Pusher;
        if (home == null || home.root != store || store.fittings().tool() != tool
                || (store.closed(side) & (push ? 2 : 1)) != 0) return 0;
        int n = items(world, pos, home, tool);
        if (n > 0) BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        return n;
    }

    private static int liquid(World world, long pos, Cistern tank, DrawerUtility tool) {
        var port = tank.body(tool.cell());
        var side = tool.face();
        if (port == null || !port.permitted(null, side) || tank.fittings().tool() != tool) return 0;
        if (tool.type() == Spring || tool.type() == Drip) {
            String id = tool.type() == Spring ? "Water" : "Lava";
            if (port.insert(id, 1, true) == 0 || !source(world, pos, side, id)
                    || !port.permitted(null, side) || tank.fittings().tool() != tool) return 0;
            return port.insert(id, tool.type() == Spring ? 250 : 25, false);
        }
        long next = offset(pos, side);
        for (var other : FluidLookup.findAll(world, x(next), y(next), z(next), side.opposite())) {
            if (!port.permitted(null, side) || tank.fittings().tool() != tool) return 0;
            int n = tool.type() == Pusher ? FluidLookup.move(port, other, 250) : FluidLookup.move(other, port, 250);
            if (n > 0) return n;
        }
        return 0;
    }

    private static int items(World world, long pos, Wall home, DrawerUtility tool) {
        var store = home.root;
        var side = tool.face();
        long next = offset(pos, side);
        int cell = tool.cell();
        if (tool.type() == Obsidian) {
            var glass = new ItemStack("Stowage_Obsidian");
            if (store.put(cell, glass, true) == 0 || (store.closed(side.opposite()) & 1) != 0
                    || !source(world, pos, side, "Water") || !source(world, pos, side.opposite(), "Lava")
                    || !home.live() || store.fittings().tool() != tool) return 0;
            return store.put(cell, glass, false);
        }
        if (tool.type() == Collector) {
            var corner = new Vector3d(x(next), y(next), z(next));
            return DroppedItems.collect(world, corner, new Vector3d(corner).add(1, 1, 1), new ItemPort() {
                int left = 16;
                @Override public ItemStack extract(int limit, Predicate<ItemStack> filter, boolean simulate) { return null; }
                @Override public boolean canExtract() { return false; }
                @Override public int insert(ItemStack offer, boolean simulate) {
                    if (left == 0 || !home.live() || store.fittings().tool() != tool) return 0;
                    int n = store.put(cell, offer.withQuantity(Math.min(left, offer.getQuantity())), simulate);
                    if (!simulate) left -= n;
                    return n;
                }
            });
        }
        var other = ItemLookup.find(world, x(next), y(next), z(next), side.opposite());
        if (other == null) return 0;
        var key = home.storageKey(pos);
        // Reject a path through our own controller, even when it also has other members.
        for (var source : other.stockSources()) if (key.equals(source.storageKey(next))) return 0;
        if (tool.type() == Pusher) {
            var sample = store.sample(cell);
            if (!other.canInsert() || sample == null || store.count(cell) == 0) return 0;
            var offer = sample.withQuantity(Math.min(16, Math.min(store.count(cell), sample.getItem().getMaxStack())));
            var revision = store.revision();
            int n = Math.min(offer.getQuantity(), other.previewInsertFrom(home, offer));
            if (n <= 0 || !home.live() || revision != store.revision() || store.fittings().tool() != tool) return 0;
            return store.withdraw(store.start(cell), n, other);
        }
        var source = other.outputsOnly();
        if (source == null || !source.canExtract()) return 0;
        var offer = source.extract(16, item -> store.put(cell, item, true) > 0, true);
        if (ItemStack.isEmpty(offer) || !home.live() || store.fittings().tool() != tool) return 0;
        int n = store.put(cell, offer, true);
        if (n <= 0) return 0;
        var taken = source.extract(n, item -> Cargo.same(item, offer), false);
        if (ItemStack.isEmpty(taken)) return 0;
        int received = home.live() && store.fittings().tool() == tool && Cargo.same(taken, offer)
            && (store.closed(side) & 1) == 0 ? store.put(cell, taken, false) : 0;
        int left = taken.getQuantity() - received;
        if (left > 0) {
            left -= other.insert(taken.withQuantity(left), false);
            if (left > 0) DroppedItems.drop(world, x(next) + .5, y(next) + .5, z(next) + .5, taken.withQuantity(left));
        }
        return received;
    }
}
