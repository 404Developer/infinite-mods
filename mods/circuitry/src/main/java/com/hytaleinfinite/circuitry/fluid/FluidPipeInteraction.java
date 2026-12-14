package com.hytaleinfinite.circuitry.fluid;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.world.Direction;

/** Fluid settings for the Infinite Wrench. */
public final class FluidPipeInteraction {
    private FluidPipeInteraction() {}

    public static String adjust(World world, int x, int y, int z, FluidPipe pipe, BlockHit hit) {
        Direction side = WrenchInteraction.nearestEnd(hit, d ->
            FluidPipe.at(world, x + d.dx, y + d.dy, z + d.dz) != null
                || FluidLookup.find(world, x + d.dx, y + d.dy, z + d.dz, d.opposite()) != null);
        if (side == null) {
            return "circuitry.fluidRouting.none";
        }
        FluidPort port = FluidLookup.find(world, x + side.dx, y + side.dy, z + side.dz, side.opposite());
        if (port == null) {
            return toggleConnection(world, x, y, z, pipe, side) ? "circuitry.routing.open" : "circuitry.routing.closed";
        }

        SideMode current = !pipe.open(side) ? SideMode.OFF : pipe.pulls(side) ? SideMode.EXPORT : SideMode.IMPORT;
        SideMode next = current.next(port.canInsert(), port.canExtract(), false);
        pipe.setMode(side, next);
        FluidTransport.changed(world, x, y, z);
        if (next == SideMode.OFF) {
            return "circuitry.routing.closed";
        }
        return next.out() ? "circuitry.fluidRouting.pull" : "circuitry.fluidRouting.deliver";
    }

    /** Either end can reopen a joint, including one closed before its other pipe was placed. */
    private static boolean toggleConnection(World world, int x, int y, int z, FluidPipe pipe, Direction face) {
        int nx = x + face.dx, ny = y + face.dy, nz = z + face.dz;
        FluidPipe other = FluidPipe.at(world, nx, ny, nz);
        boolean open = !pipe.open(face);
        if (other != null && !other.open(face.opposite())) {
            other.setOpen(face.opposite(), true);
            FluidTransport.changed(world, nx, ny, nz);
            open = true;
        }
        pipe.setOpen(face, open);
        FluidTransport.changed(world, x, y, z);
        return open;
    }
}
