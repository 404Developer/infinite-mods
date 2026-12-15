package com.hytaleinfinite.signals;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.signals.Tube.Kind;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A cached port rechecks the actual device, rotation, wrench and signal on each call. */
record TubePort(World world, long pos, @Nullable Direction side) implements ItemPort {
    @Nullable
    static ItemPort lookup(World world, int x, int y, int z, @Nullable Direction side) {
        long pos = pack(x, y, z);
        Tube tube = Tube.at(world, pos);
        if (tube == null || side != null && !tube.inlet(world, pos, side)
                && !(tube.kind == Kind.HOPPER && tube.outlet(world, pos, side))) {
            return null;
        }
        return new TubePort(world, pos, side);
    }

    @Override
    public boolean canInsert() {
        Tube tube = Tube.at(world, pos);
        return tube != null && !tube.locked() && (side == null || tube.inlet(world, pos, side));
    }

    @Override
    public boolean canExtract() {
        Tube tube = Tube.at(world, pos);
        return tube != null && tube.kind == Kind.HOPPER && !tube.locked()
            && (side == null || tube.outlet(world, pos, side));
    }

    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        Tube tube = Tube.at(world, pos);
        if (tube == null || ItemStack.isEmpty(stack) || !tube.accepts(stack)
                || side != null && !tube.inlet(world, pos, side)) {
            return 0;
        }
        int taken;
        if (tube.store()) {
            boolean emptyHopper = tube.kind == Kind.HOPPER && tube.inventory().isEmpty();
            taken = ContainerPort.of(tube.inventory()).insert(stack, simulate);
            if (emptyHopper && !simulate && taken > 0) {
                // A chain must not carry one item through every hopper in the same step.
                tube.receivedAt = SignalNetwork.of(world).stepCount();
                tube.cooldown = Tube.INTERVAL;
                tube.retry = 0;
            }
        } else {
            if (tube.cargo != null) {
                return 0;
            }
            Direction from = side != null ? side : tube.output(world, pos).opposite();
            long source = side == null ? pos : TubeRoutes.base(world, offset(pos, side));
            ItemStack single = stack.withQuantity(1);
            String route = TubeRoutes.find(world, pos, tube, from, source, single);
            if (route.isEmpty()) {
                return 0;
            }
            if (!simulate) {
                tube.receive(single, source, from, route);
            }
            taken = 1;
        }
        if (taken > 0 && !simulate) {
            Tubes.changed(world, pos);
        }
        return taken;
    }

    @Override
    @Nullable
    public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        Tube tube = Tube.at(world, pos);
        if (tube == null || !canExtract() || tube.cooldown != 0 || max <= 0) {
            return null;
        }
        ItemStack item = ContainerPort.of(tube.inventory()).extract(1, filter, simulate);
        if (item != null && !simulate) {
            tube.cooldown = Tube.INTERVAL;
            Tubes.changed(world, pos);
        }
        return item;
    }
}
