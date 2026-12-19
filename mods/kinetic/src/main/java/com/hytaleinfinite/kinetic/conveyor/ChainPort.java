package com.hytaleinfinite.kinetic.conveyor;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors.Site;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Side and bottom ports expose just the tray. Only the wheel can use its top. */
record ChainPort(Site tray) implements ItemPort {
    @Nullable
    static ItemPort find(World world, int x, int y, int z, @Nullable Direction side) {
        if (side == Direction.UP) return null;
        var at = ChainConveyors.site(world, BlockPos.pack(x, y, z));
        return at != null && at.node().station() ? new ChainPort(at) : null;
    }

    @Override public boolean canInsert() { return tray.live() && tray.node().sending() && !tray.paused(); }
    @Override public boolean canExtract() {
        return tray.live() && tray.node().readyToExtract() && !tray.paused();
    }

    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        var c = tray.node();
        if (!canInsert() || !c.room() || !c.canForward(stack)) return 0;
        if (!simulate) {
            c.outbox.add(stack);
            tray.save();
        }
        return stack.getQuantity();
    }

    @Nullable
    @Override
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        var c = tray.node();
        if (max <= 0 || !canExtract()) return null;
        for (int i = 0; i < c.inbox.size(); i++) {
            var item = c.inbox.get(i);
            if (!filter.test(item)) continue;
            var stack = item.withQuantity(Math.min(max, item.getQuantity()));
            if (!simulate) remove(tray, i, stack.getQuantity());
            return stack;
        }
        return null;
    }

    private static void remove(Site tray, int index, int count) {
        var inbox = tray.node().inbox;
        var item = inbox.get(index);
        int left = item.getQuantity() - count;
        if (left <= 0) inbox.remove(index);
        else inbox.set(index, item.withQuantity(left));
        tray.save();
    }

    @Nullable
    private static ItemPort below(Site tray) {
        int x = tray.x(), y = tray.y() - 1, z = tray.z();
        var world = tray.world();
        if (Blocks.sectionRef(world, x, y, z) == null) return null;
        long base = Blocks.base(world, x, y, z);
        if (Blocks.sectionRef(world, BlockPos.x(base), BlockPos.y(base), BlockPos.z(base)) == null) return null;
        return ItemLookup.find(world, x, y, z, Direction.UP);
    }

    static boolean blocked(@Nullable Site tray) {
        if (tray == null || tray.paused() || !tray.node().readyToExtract()) return false;
        var port = below(tray);
        if (port == null) return false;
        return !port.canInsert() || tray.node().inbox.stream().noneMatch(item -> port.insert(item, true) > 0);
    }

    static void push(Site tray) {
        var c = tray.node();
        if (c.inbox.isEmpty() || !c.readyToExtract() || tray.paused()) return;
        var to = below(tray);
        if (to == null || !to.canInsert()) return;
        for (int i = 0; i < c.inbox.size(); i++) {
            int sent = to.insert(c.inbox.get(i), false);
            if (sent > 0) {
                remove(tray, i, sent);
                return;
            }
        }
    }

    /** Don't remove an item from the inventory until a matching, reachable receiver exists. */
    static void pull(Site tray, Predicate<ItemStack> route) {
        var c = tray.node();
        if (!c.room() || !c.sending() || tray.paused()) return;
        var from = below(tray);
        if (from == null || !from.canExtract()) return;
        var cargo = from.outputsOnly().extract(c.loose ? 64 : 1, s -> c.canForward(s) && route.test(s), false);
        if (!ItemStack.isEmpty(cargo)) {
            c.outbox.add(cargo);
            tray.save();
        }
    }
}
