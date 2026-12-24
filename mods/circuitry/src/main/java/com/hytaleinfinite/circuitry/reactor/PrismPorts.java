package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** A physical layer lends its faces to one store. Old handles expire when that layer comes apart. */
record PrismPorts(World world, int x, int y, int z, int baseY, CrystalReactor owner, @Nullable PrismRing ring) {
    private boolean live() {
        if (!world.isInThread()) return false;
        if (ring == null) return owner.ports == this && Reactors.at(world, x, y, z) == owner;
        return ring.ports == this && Reactors.ring(world, x, y, z) == ring && Reactors.at(world, x, y, z) == owner;
    }

    private void save() {
        BlockEntities.markChanged(world, x, baseY, z);
    }

    @Nullable
    EnergyStorage energy(@Nullable Direction face) {
        if (!live()) return null;
        var port = new Export(this, face);
        return port.open() ? port : null;
    }

    private record Export(PrismPorts link, @Nullable Direction face) implements EnergyStorage {
        boolean open() {
            if (face == null) return true;
            var mode = BlockSides.energy(link.world, link.x, link.baseY, link.z, face);
            return mode != null && mode.out();
        }

        @Override public boolean canInsert() { return false; }
        @Override public boolean canExtract() { return link.live() && open(); }
        @Override public long insert(long n, boolean simulate) { return 0; }
        @Override public long getAmount() { return canExtract() ? link.owner.getAmount() : 0; }
        @Override public long getCapacity() { return canExtract() ? link.owner.getCapacity() : 0; }

        @Override
        public long extract(long n, boolean simulate) {
            if (!canExtract()) return 0;
            long taken = link.owner.extract(n, simulate);
            if (!simulate && taken > 0) link.save();
            return taken;
        }
    }

    @Nullable
    FluidPort fluidPort(@Nullable Direction face) {
        if (!live()) return null;
        return new Jacket(this, face == Direction.DOWN ? owner.steam() : owner.water());
    }

    private record Jacket(PrismPorts link, FluidPort tank) implements FluidPort {
        @Override @Nonnull public String fluid() { return link.live() ? tank.fluid() : ""; }
        @Override public int amount() { return link.live() ? tank.amount() : 0; }
        @Override public int capacity() { return link.live() ? tank.capacity() : 0; }
        @Override public boolean canExtract() { return link.live() && tank.canExtract(); }
        @Override public boolean canInsert() { return link.live() && tank.canInsert(); }

        @Override
        public int insert(@Nonnull String id, int amount, boolean simulate) {
            int n = link.live() ? tank.insert(id, amount, simulate) : 0;
            if (!simulate && n > 0) link.save();
            return n;
        }

        @Override
        public int extract(@Nonnull String id, int amount, boolean simulate) {
            int n = link.live() ? tank.extract(id, amount, simulate) : 0;
            if (!simulate && n > 0) link.save();
            return n;
        }
    }

    @Nullable
    ItemPort port(@Nullable Direction face) {
        return live() ? new Feed(this, PrismSlots.port(face, owner.fuel(), owner.repair(), owner.spent())) : null;
    }

    private record Feed(PrismPorts link, ItemPort target) implements ItemPort {
        @Override public boolean canInsert() { return link.live() && target.canInsert(); }
        @Override public boolean canExtract() { return link.live() && target.canExtract(); }
        @Override public long storageBase(long adjacent) {
            return BlockPos.pack(link.x, link.baseY, link.z);
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            int accepted = link.live() ? target.insert(stack, simulate) : 0;
            if (!simulate && accepted > 0) link.save();
            return accepted;
        }

        @Override @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            var item = canExtract() ? target.extract(max, stack -> filter.test(stack) && canExtract(), simulate) : null;
            if (!simulate && item != null) link.save();
            return item;
        }
    }
}
