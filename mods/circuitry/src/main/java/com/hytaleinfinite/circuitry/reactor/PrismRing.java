package com.hytaleinfinite.circuitry.reactor;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A fitted ring only lends faces to the base. It never owns a second copy of its inventory. */
public final class PrismRing implements Component<ChunkStore>, FluidPorts, ItemPorts {
    public static final String ID = "CircuitryPrismRing";
    public static final BuilderCodec<PrismRing> CODEC = BuilderCodec.builder(PrismRing.class, PrismRing::new)
        .documentation("A stackable extension of a crystal reactor.").build();

    private Link link;

    void bind(World world, int y, @Nullable Vector3i base, @Nullable CrystalReactor owner) {
        if (base == null || owner == null) {
            link = null;
        } else if (link == null || link.owner != owner || link.y != y || !link.base.equals(base) || link.world != world) {
            link = new Link(world, this, y, base, owner);
        }
    }

    private record Link(World world, PrismRing ring, int y, Vector3i base, CrystalReactor owner) {
        boolean live() {
            return ring.link == this && world.isInThread() && Reactors.ring(world, base.x, y, base.z) == ring
                && Reactors.at(world, base.x, y, base.z) == owner;
        }

        void save() {
            BlockEntities.markChanged(world, base.x, base.y, base.z);
        }
    }

    @Nullable
    EnergyStorage energy(@Nullable Direction face) {
        if (link == null || !link.live()) return null;
        var port = new Export(link, face);
        return port.open() ? port : null;
    }

    private record Export(Link link, @Nullable Direction face) implements EnergyStorage {
        boolean open() {
            var b = link.base;
            var mode = face == null ? null : BlockSides.energy(link.world, b.x, b.y, b.z, face);
            return mode == null || mode.out();
        }

        @Override public boolean canInsert() { return false; }
        @Override public long insert(long n, boolean simulate) { return 0; }
        @Override public long getAmount() { return link.live() ? link.owner.getAmount() : 0; }
        @Override public long getCapacity() { return link.live() ? link.owner.getCapacity() : 0; }

        @Override
        public long extract(long n, boolean simulate) {
            if (!link.live() || !open()) return 0;
            long taken = link.owner.extract(n, simulate);
            if (!simulate && taken > 0) link.save();
            return taken;
        }
    }

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction face) {
        return link == null || !link.live() ? null : new Jacket(link, link.owner.fluidPort(face));
    }

    private record Jacket(Link link, FluidPort tank) implements FluidPort {
        @Override @Nonnull public String fluid() { return link.live() ? tank.fluid() : ""; }
        @Override public int amount() { return link.live() ? tank.amount() : 0; }
        @Override public int capacity() { return tank.capacity(); }
        @Override public boolean canExtract() { return tank.canExtract(); }
        @Override public boolean canInsert() { return tank.canInsert(); }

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

    @Override @Nullable
    public ItemPort port(@Nullable Direction face) {
        return link == null || !link.live() ? null : new Feed(link, link.owner.port(face));
    }

    private record Feed(Link link, ItemPort target) implements ItemPort {
        @Override public boolean canInsert() { return target.canInsert(); }
        @Override public boolean canExtract() { return target.canExtract(); }
        @Override public long storageBase(long adjacent) {
            return BlockPos.pack(link.base.x, link.base.y, link.base.z);
        }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            int accepted = link.live() ? target.insert(stack, simulate) : 0;
            if (!simulate && accepted > 0) link.save();
            return accepted;
        }

        @Override @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            var item = link.live() ? target.extract(max, filter, simulate) : null;
            if (!simulate && item != null) link.save();
            return item;
        }
    }

    @Override public PrismRing clone() { return new PrismRing(); }
}
