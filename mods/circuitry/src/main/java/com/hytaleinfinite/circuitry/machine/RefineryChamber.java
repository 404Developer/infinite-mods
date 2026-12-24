package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The physical outlet never owns or copies the material in the controller. */
public final class RefineryChamber implements Component<ChunkStore>, FluidPorts {
    public static final String ID = "CircuitryRefineryChamber";
    public static final BuilderCodec<RefineryChamber> CODEC = BuilderCodec.builder(RefineryChamber.class, RefineryChamber::new)
        .append(new KeyedCodec<>("Fill", Codec.BOOLEAN), (c, v) -> c.fill = v, c -> c.fill)
        .documentation("Allow deposits into this fitted chamber as well as drawing its fraction.").add()
        .build();

    private boolean fill;
    private Outlet outlet;

    void bind(World world, @Nullable Vector3i base, int y) {
        if (base == null) {
            outlet = null;
        } else if (outlet == null || !outlet.matches(world, base, y) || outlet.controller.get() == null) {
            int index = y - base.y - 1;
            outlet = new Outlet(this, world, base.x, base.y, base.z, index,
                FluidProcessors.connection(world, base.x, base.y, base.z, index));
        }
    }

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return outlet != null && outlet.tank() != null ? outlet : null;
    }

    /** Expire cached pipe and screen handles on both transitions, even if the valve later returns to its old mode. */
    public boolean toggle(FluidPort expected) {
        if (expected == null || expected != fluidPort(null) || !outlet.fitted()) return false;
        var old = outlet;
        fill = !fill;
        outlet = new Outlet(this, old.world, old.x, old.y, old.z, old.index, old.controller);
        int height = old.y + old.index + 1;
        BlockEntities.markChanged(old.world, old.x, height, old.z);
        FluidProcessors.refreshPipes(old.world, old.x, height, old.z);
        return true;
    }

    @Override
    public RefineryChamber clone() {
        var copy = new RefineryChamber();
        copy.fill = fill;
        return copy;
    }

    private record Outlet(RefineryChamber deck, World world, int x, int y, int z, int index,
                          Supplier<FluidProcessor> controller) implements FluidPort {
        boolean matches(World current, Vector3i base, int height) {
            return world == current && base.equals(x, y, z) && height == y + index + 1;
        }

        /** A claim callback can remove a frame before the assembly index advances. */
        private boolean fitted() {
            for (int level = 0; level <= index; level++) {
                int height = level == 0 ? y : y + level + 1;
                for (long part : Assemblies.parts(world, BlockPos.pack(x, height, z))) {
                    if (!Blocks.state(world, BlockPos.x(part), BlockPos.y(part), BlockPos.z(part)).startsWith(Assembly.BUILT))
                        return false;
                }
            }
            return true;
        }

        @Nullable
        private FluidPort tank() {
            var processor = deck.outlet == this ? controller.get() : null;
            return processor == null ? null : processor.outlet(index);
        }

        @Override @Nonnull public String fluid() {
            var tank = tank();
            return tank == null ? "" : tank.fluid();
        }

        @Override public int amount() {
            var tank = tank();
            return tank == null ? 0 : tank.amount();
        }

        @Override public int capacity() {
            var tank = tank();
            return tank == null ? 0 : tank.capacity();
        }
        @Override public boolean canExtract() { return tank() != null; }
        @Override public boolean canInsert() { return deck.fill && tank() != null; }

        @Override public int insert(@Nonnull String id, int amount, boolean simulate) {
            var processor = deck.fill && deck.outlet == this ? controller.get() : null;
            if (processor == null || !fitted()) return 0;
            int paid = processor.insertDeck(index, id, amount, simulate);
            if (paid > 0 && !simulate) BlockEntities.markChanged(world, x, y, z);
            return paid;
        }

        @Override
        public int extract(@Nonnull String id, int amount, boolean simulate) {
            var tank = tank();
            int taken = tank == null ? 0 : tank.extract(id, amount, simulate);
            if (!simulate && taken > 0) {
                BlockEntities.markChanged(world, x, y, z);
            }
            return taken;
        }
    }
}
