package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The physical outlet never owns or copies the material in the controller. */
public final class RefineryChamber implements Component<ChunkStore>, FluidPorts {
    public static final String ID = "CircuitryRefineryChamber";
    public static final BuilderCodec<RefineryChamber> CODEC = BuilderCodec.builder(RefineryChamber.class, RefineryChamber::new)
        .documentation("Draws a fraction from the refinery below.").build();

    private Outlet outlet;

    void bind(World world, @Nullable Vector3i base, int y) {
        if (base == null) {
            outlet = null;
        } else if (outlet == null || !outlet.matches(world, base, y)) {
            outlet = new Outlet(world, base.x, base.y, base.z, y - base.y - 1);
        }
    }

    @Override @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return outlet != null && outlet.tank() != null ? outlet : null;
    }

    @Override
    public RefineryChamber clone() {
        return new RefineryChamber();
    }

    private record Outlet(World world, int x, int y, int z, int index) implements FluidPort {
        boolean matches(World current, Vector3i base, int height) {
            return world == current && base.equals(x, y, z) && height == y + index + 1;
        }

        @Nullable
        private FluidPort tank() {
            if (!FluidProcessors.connected(world, x, y, z, index)) {
                return null;
            }
            return FluidProcessors.direct(world, x, y, z).outlet(index);
        }

        @Override @Nonnull public String fluid() {
            var tank = tank();
            return tank == null ? "" : tank.fluid();
        }

        @Override public int amount() {
            var tank = tank();
            return tank == null ? 0 : tank.amount();
        }

        @Override public int capacity() { return 4_000; }
        @Override public boolean canInsert() { return false; }
        @Override public int insert(@Nonnull String id, int amount, boolean simulate) { return 0; }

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
